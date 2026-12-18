# Drinking-fountains dataset

`build_dataset.py` builds the offline dataset used by the Drinking fountains tool (MAP-001, ADR-056).
It reads a Geofabrik OpenStreetMap extract and keeps the drinking-water points with the same rules as
the app's Overpass query:

- `amenity=drinking_water` or `fountain=drinking` (nodes, ways and relations);
- `man_made=water_tap`, `natural=spring` or `amenity=fountain`, only with `drinking_water=yes`;
- never anything tagged `drinking_water=no`.

Ways and relations become one point at the average of their nodes.

## Output

| File | Content |
| --- | --- |
| `fountains-<CC>.tsv.gz` | gzip'd UTF-8 TSV, sorted by 0.1° cell (row, col) and then by OSM id |
| `fountains-manifest.json` | `{format, license, generated_at, datasets: [{country, name, format, generated_at, osm_timestamp, count, size, sha256, url, license, source}]}` |

TSV layout (format 1):

```text
#able-fountains<TAB>1<TAB>IT<TAB><osm timestamp>
id  lat_e6  lon_e6  kind  bottle  wheelchair  fee  seasonal  check_date  name  opening_hours  operator
n123  41902800  12496400  d  y  l  n  summer  2024-05-01  Nasone  Mo-Su 08:00-20:00  Acea
```

- `id`: `n`/`w`/`r` plus the OSM id; `lat_e6`/`lon_e6`: degrees × 10⁶ (integers);
- `kind`: `d` drinking water, `t` tap, `s` spring, `f` fountain;
- `bottle`, `wheelchair`, `fee`: `y`, `l` (limited), `n` or empty (unknown);
- text columns are trimmed, without tabs or line breaks; empty means not tagged.

The gzip header has no name and no time, so the same data always gives the same SHA-256 and the app
downloads it again only when the data changed.

## Running it

```sh
python -m venv .venv && .venv/bin/pip install osmium   # pyosmium
python scripts/fountains/build_dataset.py --country IT --out dist
# or with a local extract:
python scripts/fountains/build_dataset.py --pbf italy-latest.osm.pbf --out dist
```

If the `osmium` command-line tool (osmium-tool) is on `PATH`, the extract is first reduced with
`osmium tags-filter`, which is much faster; the output is the same.

## Publishing

`.github/workflows/fountains-dataset.yml` runs the script every week (and on demand from the Actions
tab) and replaces the assets of the GitHub release with tag `fountains-data`. The app reads
`https://github.com/dragolab/able/releases/download/fountains-data/fountains-manifest.json`. The tag does
not look like an app version, so the in-app updater ignores this release.

Data © OpenStreetMap contributors, available under the Open Database License (ODbL 1.0). The published
file is a derived database and is distributed under the same licence.
