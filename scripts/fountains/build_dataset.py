#!/usr/bin/env python3
"""Build Able's offline drinking-fountains dataset from an OpenStreetMap extract.

Reads a Geofabrik ``.osm.pbf`` extract (downloaded or local), keeps the drinking-water
points with the same rules as the app's Overpass query and parser (MAP-001, ADR-056),
and writes:

* ``fountains-<CC>.tsv.gz``: gzip'd UTF-8 TSV, one point per line, sorted by 0.1 degree
  cell (row, col) and then by id, so the app can build its grid index in one pass;
* ``fountains-manifest.json``: dataset list with size, SHA-256, OSM timestamp and licence
  (an existing manifest is updated in place, keyed by country).

Data: (c) OpenStreetMap contributors, ODbL 1.0. Requires pyosmium (``pip install osmium``).
When the ``osmium`` command-line tool is on PATH, the extract is first reduced with
``osmium tags-filter`` (much faster on large extracts); the result is the same.
"""

from __future__ import annotations

import argparse
import datetime as dt
import gzip
import hashlib
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path

import osmium
import osmium.filter

FORMAT_VERSION = 1
MAGIC = "#able-fountains"
LICENSE = "ODbL 1.0, © OpenStreetMap contributors"
CELLS_PER_DEG = 10
RELEASE_BASE = "https://github.com/dragolab/able/releases/download/fountains-data"
USER_AGENT = "Able-fountains-dataset/1 (+https://github.com/dragolab/able)"

COUNTRIES = {
    "IT": {
        "name": "Italia",
        "pbf_url": "https://download.geofabrik.de/europe/italy-latest.osm.pbf",
    },
}

# (key, value) pairs that may make an object a drinking-water point; the exact rules are in kind_of().
CANDIDATE_TAGS = [
    ("amenity", "drinking_water"),
    ("fountain", "drinking"),
    ("man_made", "water_tap"),
    ("natural", "spring"),
    ("amenity", "fountain"),
]

COLUMNS = [
    "id", "lat_e6", "lon_e6", "kind", "bottle", "wheelchair", "fee",
    "seasonal", "check_date", "name", "opening_hours", "operator",
]


def kind_of(tags: dict[str, str]) -> str | None:
    """Same rules as OverpassParser.kindOf / the Overpass query (d=drinking water, t=tap, s=spring, f=fountain)."""
    drinking = tags.get("drinking_water", "").strip().lower()
    if drinking == "no":
        return None
    if tags.get("amenity") == "drinking_water" or tags.get("fountain") == "drinking":
        return "d"
    if drinking != "yes":
        return None
    if tags.get("man_made") == "water_tap":
        return "t"
    if tags.get("natural") == "spring":
        return "s"
    if tags.get("amenity") == "fountain":
        return "f"
    return None


def tri(value: str | None) -> str:
    """OSM yes/limited/no as y/l/n (empty when missing or unknown), as OverpassParser.triState."""
    v = (value or "").strip().lower()
    if v in ("yes", "designated", "permissive"):
        return "y"
    if v in ("limited", "partial"):
        return "l"
    if v == "no":
        return "n"
    return ""


def clean(value: str | None, limit: int = 120) -> str:
    if not value:
        return ""
    text = " ".join(value.replace("\t", " ").replace("\r", " ").replace("\n", " ").split())
    return text[:limit]


@dataclass
class Point:
    osm_type: str  # n / w / r
    osm_id: int
    lat: float
    lon: float
    tags: dict[str, str]

    def row(self) -> list[str]:
        t = self.tags
        lat_e6 = round(self.lat * 1_000_000)
        lon_e6 = round(self.lon * 1_000_000)
        check = (t.get("check_date:drinking_water") or t.get("check_date")
                 or t.get("survey:date") or t.get("survey_date"))
        return [
            f"{self.osm_type}{self.osm_id}", str(lat_e6), str(lon_e6), kind_of(t) or "",
            tri(t.get("bottle")), tri(t.get("wheelchair")), tri(t.get("fee")),
            clean(t.get("seasonal"), 40), clean(check, 20), clean(t.get("name")),
            clean(t.get("opening_hours"), 80), clean(t.get("operator"), 80),
        ]

    def cell(self) -> tuple[int, int]:
        lat_e6 = round(self.lat * 1_000_000)
        lon_e6 = round(self.lon * 1_000_000)
        # Same cell as FountainCells.cellOf on the rounded coordinates the app reads back.
        return (math.floor(lat_e6 / 100_000 + 1e-7), math.floor(lon_e6 / 100_000 + 1e-7))


@dataclass
class Collected:
    nodes: list[Point] = field(default_factory=list)
    ways: dict[int, tuple[list[int], dict[str, str]]] = field(default_factory=dict)
    relations: dict[int, tuple[list[int], list[int], dict[str, str]]] = field(default_factory=dict)


def log(msg: str) -> None:
    print(f"[{time.strftime('%H:%M:%S')}] {msg}", flush=True)


def download(url: str, dest: Path) -> None:
    log(f"Downloading {url}")
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=120) as resp, open(dest, "wb") as out:
        shutil.copyfileobj(resp, out, length=4 * 1024 * 1024)
    log(f"Downloaded {dest.stat().st_size / 1e6:.1f} MB")


def prefilter(pbf: Path, workdir: Path) -> Path:
    """Reduce the extract with the osmium CLI when available (keeps referenced nodes/ways)."""
    exe = shutil.which("osmium")
    if not exe:
        log("osmium CLI not found: reading the whole extract with pyosmium")
        return pbf
    out = workdir / "candidates.osm.pbf"
    expressions = ["nwr/amenity=drinking_water,fountain", "nwr/fountain=drinking",
                   "nwr/man_made=water_tap", "nwr/natural=spring"]
    log("osmium tags-filter " + " ".join(expressions))
    subprocess.run([exe, "tags-filter", str(pbf), *expressions, "-o", str(out), "--overwrite"], check=True)
    log(f"Candidates: {out.stat().st_size / 1e6:.1f} MB")
    return out


def osm_timestamp(pbf: Path) -> str | None:
    """`osmosis_replication_timestamp` from the PBF header (Geofabrik sets it)."""
    try:
        header = osmium.io.Reader(str(pbf), osmium.osm.NOTHING).header()
        value = header.get("osmosis_replication_timestamp")
        return value or None
    except Exception:  # noqa: BLE001 - header is optional
        return None


def collect(pbf: Path) -> Collected:
    """Pass 1: candidate objects (filtered in C++ by tag, rules applied in Python)."""
    result = Collected()
    fp = osmium.FileProcessor(str(pbf)).with_filter(osmium.filter.TagFilter(*CANDIDATE_TAGS))
    for obj in fp:
        tags = {t.k: t.v for t in obj.tags}
        if kind_of(tags) is None:
            continue
        if obj.is_node():
            if obj.location.valid():
                result.nodes.append(Point("n", obj.id, obj.location.lat, obj.location.lon, tags))
        elif obj.is_way():
            result.ways[obj.id] = ([n.ref for n in obj.nodes], tags)
        elif obj.is_relation():
            way_ids = [m.ref for m in obj.members if m.type == "w"]
            node_ids = [m.ref for m in obj.members if m.type == "n"]
            result.relations[obj.id] = (way_ids, node_ids, tags)
    log(f"Candidates: {len(result.nodes)} nodes, {len(result.ways)} ways, {len(result.relations)} relations")
    return result


def resolve_geometry(pbf: Path, data: Collected) -> list[Point]:
    """Passes 2-3: node refs of relation member ways, then the locations of every needed node."""
    points = list(data.nodes)
    member_ways: dict[int, list[int]] = {}
    wanted_ways = {w for (ways, _, _) in data.relations.values() for w in ways} - set(data.ways)
    if wanted_ways:
        fp = osmium.FileProcessor(str(pbf), osmium.osm.WAY).with_filter(osmium.filter.IdFilter(wanted_ways))
        for way in fp:
            member_ways[way.id] = [n.ref for n in way.nodes]
    for wid, (refs, _) in data.ways.items():
        member_ways[wid] = refs

    wanted_nodes: set[int] = set()
    for refs in member_ways.values():
        wanted_nodes.update(refs)
    for (_, nodes, _) in data.relations.values():
        wanted_nodes.update(nodes)
    locations: dict[int, tuple[float, float]] = {}
    if wanted_nodes:
        fp = osmium.FileProcessor(str(pbf), osmium.osm.NODE).with_filter(osmium.filter.IdFilter(wanted_nodes))
        for node in fp:
            if node.location.valid():
                locations[node.id] = (node.location.lat, node.location.lon)

    def centroid(refs: list[int]) -> tuple[float, float] | None:
        if len(refs) > 1 and refs[0] == refs[-1]:
            refs = refs[:-1]  # closed way: do not count the first node twice
        coords = [locations[r] for r in refs if r in locations]
        if not coords:
            return None
        return (sum(c[0] for c in coords) / len(coords), sum(c[1] for c in coords) / len(coords))

    for wid, (refs, tags) in data.ways.items():
        c = centroid(refs)
        if c:
            points.append(Point("w", wid, c[0], c[1], tags))
    for rid, (ways, nodes, tags) in data.relations.items():
        refs = [r for w in ways for r in member_ways.get(w, [])] + nodes
        c = centroid(refs)
        if c:
            points.append(Point("r", rid, c[0], c[1], tags))
    return points


def write_dataset(points: list[Point], country: str, timestamp: str | None, out: Path) -> int:
    type_order = {"n": 0, "w": 1, "r": 2}
    points.sort(key=lambda p: (*p.cell(), type_order[p.osm_type], p.osm_id))
    header = "\t".join([MAGIC, str(FORMAT_VERSION), country, timestamp or ""])
    # mtime=0 and no file name: the same data gives the same bytes (and the same SHA-256).
    with open(out, "wb") as raw, gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0, compresslevel=9) as gz:
        gz.write((header + "\n" + "\t".join(COLUMNS) + "\n").encode("utf-8"))
        for p in points:
            gz.write(("\t".join(p.row()) + "\n").encode("utf-8"))
    return len(points)


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def update_manifest(manifest_path: Path, entry: dict) -> dict:
    manifest = {"format": FORMAT_VERSION, "license": LICENSE, "datasets": []}
    if manifest_path.exists():
        try:
            old = json.loads(manifest_path.read_text(encoding="utf-8"))
            manifest["datasets"] = [d for d in old.get("datasets", []) if d.get("country") != entry["country"]]
        except (ValueError, OSError):
            pass
    manifest["datasets"].append(entry)
    manifest["datasets"].sort(key=lambda d: d["country"])
    manifest["generated_at"] = entry["generated_at"]
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--country", default="IT", choices=sorted(COUNTRIES))
    parser.add_argument("--pbf", type=Path, help="local .osm.pbf (skips the download)")
    parser.add_argument("--pbf-url", help="extract to download (default: the country's Geofabrik extract)")
    parser.add_argument("--out", type=Path, default=Path("dist"), help="output directory")
    parser.add_argument("--base-url", default=RELEASE_BASE, help="where the dataset will be published")
    parser.add_argument("--keep-pbf", action="store_true", help="keep the downloaded extract")
    parser.add_argument("--no-prefilter", action="store_true", help="do not use the osmium CLI even if present")
    args = parser.parse_args()

    country = args.country
    args.out.mkdir(parents=True, exist_ok=True)
    started = time.time()
    with tempfile.TemporaryDirectory(prefix="fountains-") as tmp:
        work = Path(tmp)
        pbf = args.pbf
        if pbf is None:
            pbf = (args.out if args.keep_pbf else work) / f"{country.lower()}-latest.osm.pbf"
            download(args.pbf_url or COUNTRIES[country]["pbf_url"], pbf)
        timestamp = osm_timestamp(pbf)
        log(f"OSM data timestamp: {timestamp or 'unknown'}")
        source = pbf if args.no_prefilter else prefilter(pbf, work)
        data = collect(source)
        points = resolve_geometry(source, data)

    name = f"fountains-{country}.tsv.gz"
    dataset = args.out / name
    count = write_dataset(points, country, timestamp, dataset)
    now = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    entry = {
        "country": country,
        "name": COUNTRIES[country]["name"],
        "format": FORMAT_VERSION,
        "generated_at": now,
        "osm_timestamp": timestamp,
        "count": count,
        "size": dataset.stat().st_size,
        "sha256": sha256(dataset),
        "url": f"{args.base_url.rstrip('/')}/{name}",
        "license": LICENSE,
        "source": (args.pbf_url or COUNTRIES[country]["pbf_url"]) if args.pbf is None else args.pbf.name,
    }
    update_manifest(args.out / "fountains-manifest.json", entry)
    kinds: dict[str, int] = {}
    for p in points:
        kinds[kind_of(p.tags) or "?"] = kinds.get(kind_of(p.tags) or "?", 0) + 1
    log(f"Wrote {dataset} ({entry['size'] / 1e6:.2f} MB, {count} points, kinds {kinds}) "
        f"in {time.time() - started:.0f} s")
    if count == 0:
        log("ERROR: no fountains found")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
