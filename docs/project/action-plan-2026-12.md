# Able: action plan, December 2026

**Status:** proposal, waiting for the owner's decisions (§6)
**Date:** 17 December 2026
**Starting version:** 0.9.4-beta
**Sources:**
- Analysis of the decompiled apps the owner provided in `C:\Users\gianl\Desktop\` (Car Scanner, Fontanelle, Double Tap Screen Off). The analysis was for understanding how they work only; no code or data was copied.
- UI/UX audit: [`docs/ux/ui-ux-audit-2026-12.md`](../ux/ui-ux-audit-2026-12.md).

The plan has four work streams and one release roadmap. Each stream lists what was found, what to do, effort (d = person-days) and how it will be verified.

---

## 1. Home-screen double tap (bug)

### What we found
This time the reference app's `onAccessibilityEvent` function was recovered with jadx; the old decompilation had lost it. Able is about **twice as permissive** as DTSO, which explains the "too sensitive" report.

| | DTSO (works) | Able 0.9.4 |
|---|---|---|
| Time window (finger down → finger down) | **200 ms** default, range 100–750 | setting + 100 ms = **400 ms** by default |
| Blocked after a click or scroll | for **300 ms**, from **any app** (widgets included) | only events from the launcher, only from the first touch |
| Pause after returning to the Home screen | **300 ms**, taps ignored | none |
| Previous touch after a rejected pair | stays valid (taps 2 and 3 can form a pair) | reset |
| Pixel Launcher without `workspace` | rejected | accepted |
| Events requested | only windows, clicks and scrolls, 50 ms delay | also content changes, 0 ms delay (load on the main thread) |
| Vibration and lock | vibration off, lock after 10 ms | vibration on, lock after 80 ms |

### What to do *(1–1.5 d)*
1. Make the timing identical to DTSO: finger down → finger down below the chosen time, with **no margin**. Default 200 ms, range 100–750 ms in 50 ms steps. The Home time gets its own setting, separate from the lock screen and status bar times.
2. A "busy" flag, as in DTSO: block the gesture for 300 ms after any click or scroll in any app, and for 300 ms after returning to the Home screen.
3. The previous touch always becomes the last one seen. Pixel Launcher requires `workspace` to be visible.
4. Lighter events while the gesture is on: windows, clicks and scrolls only, 50 ms delay. Content changes only when the lock-screen gestures need them.
5. Lock after 10 ms. Vibration stays on by default but fires at the same moment, with no wait.
6. Optional "Sensitivity" setting with three levels: Low 150 ms / 400 ms block, **Normal 200 / 300 (as DTSO)**, High 300 / 250.
7. Local diagnostic log under the `AbleHomeTap` tag, behind a debug switch in Settings (nothing is sent): gap, busy time, focused window, decision.

### Verification
- Unit tests for the new rule.
- Emulator test with the six scenarios: empty space, icon, widget or search bar, swipe then tap, Home then tap, keyboard open.
- **Test on your Pixel** with `adb logcat -s AbleHomeTap`, 10 attempts per scenario.

---

## 2. Drinking fountains map (bug)

### What we found
- **The Fontanelle.org app does not use OpenStreetMap.** It reads from its own private server, using a token hard-coded into the app. Its data is "All Rights Reserved" (© Reinhard Spisser). It sends new fountains to Back4App with the author's keys. **Using it without permission is not allowed.** We can copy how it works, not its data:
  - it loads by radius around the map centre;
  - it reloads only after the map moves more than 2 km;
  - it opens at zoom 15.5 (Rome if there is no location);
  - markers are coloured by status;
  - there is place search with the Android Geocoder.
- **Why our map doesn't work:**
  1. Every map movement cancels the request in progress. The old connection isn't interrupted, so parallel requests pile up and Overpass answers "busy".
  2. The app waits 15 s, while the query allows the server 25 s.
  3. The public Overpass servers are often overloaded (502, 504, timeouts were seen on 24/11).
  4. It starts at zoom 6 on Italy and asks to "zoom in", so the map looks empty.
  5. When the network fails, the cache is not used at all.
  6. Location is slow (it asks for a fresh fix and also looks up the address).
  7. The error ends up under the navigation bar, where you can't see it.

### What to do
**Phase A: immediate fixes in Overpass mode** *(1 d)*
- One request at a time, never cancelled by a map movement.
- Read timeout 30 s, query `[timeout:20]`.
- Load in 0.1° cells, each cached.
- Show older data (up to 30 days) with "data from …" when the network fails.
- Reload logic as in Fontanelle (more than 2 km), zoom 15.5, last known location without the address lookup.
- Error visible inside the panel above the navigation bar, and announced by TalkBack.

**Phase B: pre-built OSM dataset (recommended)** *(3–4 d)*
- A weekly GitHub Action extracts drinking fountains from OpenStreetMap: `amenity=drinking_water`, taps and springs with `drinking_water=yes`.
- It produces an Italy file of a few MB (later other countries) with a manifest and SHA-256. It is published as a release asset, under ODbL with attribution.
- Able downloads it the first time the tool is opened, with consent and the size shown, and checks the hash.
- From then on the map is **instant and works offline**, with no zoom limit, plus marker clustering and place search.
- Overpass stays only as an "update this area" button.
- Requires a new ADR, because it publishes a data file and adds a download.

**Phase C (optional):** ask the author of Fontanelle.org for permission and a key of our own, to show fountain status and photos.

### Verification
- Unit tests for cells, cache and dataset parser.
- Test with the network off (offline dataset), in Rome and in a small town.

---

## 3. OBD-II car diagnostics, inspired by Car Scanner (new feature)

### What we found
- Car Scanner is a **.NET MAUI (C#)** app. Its databases (54 fault-code DBs, 366 VAG coding files, brand profiles) and its logic are proprietary and protected. **They are not copied.**
- What can be rebuilt from **public standards** (ELM327 datasheet, SAE J1979 / ISO 15031):
  - Bluetooth classic, BLE and Wi-Fi adapters;
  - the AT initialization;
  - standard PIDs;
  - fault codes;
  - readiness monitors, freeze frame and VIN.

### What to do (new "Car" tool, MVP)
| Phase | Content | Effort |
|---|---|---|
| 3.1 Connection | `ObdTransport`: Bluetooth classic (secure → insecure), BLE (writable/notify characteristics detected automatically), Wi-Fi TCP (presets 192.168.0.10:35000, 192.168.1.10:35000, 169.254.1.10:23). Permissions requested only when the tool is opened | 3–4 d |
| 3.2 ELM327 session | `ATZ, ATE0, ATL0, ATS0, ATH0, ATAT1, ATSP0`, then `0100` and `ATDPN`. Parser for the `>` prompt, multi-frame responses and errors (NO DATA, UNABLE TO CONNECT…). Bad-clone detection. Tests with an ELM327 simulator over TCP | 3 d |
| 3.3 Info and status | VIN, calibration and ECU name (Mode 09). Readiness monitors (`0101`). Battery voltage (`ATRV`) | 1–2 d |
| 3.4 Live data | Supported-PID discovery. Live list: RPM, speed, coolant temperature, intake air, MAF, MAP, load, throttle, trims, O2 sensors, fuel level. Simple charts | 3–4 d |
| 3.5 Fault codes | Stored, pending and permanent codes (03/07/0A) with **our own descriptions** for generic codes (P0/P2/U0…). Manufacturer codes marked "manufacturer-specific". Freeze frame (Mode 02) | 3 d |
| 3.6 Later | Gauge dashboard, CSV recording, MAF-based consumption (labelled "estimate"), Mode 06 | 5–8 d |

**Excluded** (risky or proprietary): manufacturer PIDs, coding, adaptations, service reset, DPF regeneration, actuator tests, J1939.

**Clearing fault codes (Mode 04):** only after a product decision, with a confirmation explaining what it wipes (monitors, freeze frame).

### Verification
- Unit tests on the parser.
- ELM327 simulator.
- **A real adapter and a car are needed.** The emulator can't test any of this.

### Documentation
New requirements `OBD-001…`, use cases, ADR, permission rationale, error states (no adapter, clone, protocol not supported).

---

## 4. UI/UX: findings and changes

The full report is in [`docs/ux/ui-ux-audit-2026-12.md`](../ux/ui-ux-audit-2026-12.md) (55 screenshots, light and dark theme, font scale 1.3, WCAG 2.2).

### Top issues
1. **Critical: "Memory"/storage shows conflicting numbers** between Home and the tool, and "Memory" means both storage and RAM.
2. **Critical: Fountains error hidden** under the navigation bar, and not announced.
3. Torch modes truncated ("Lampe", "Mors").
4. Navigation bar is icon-only, and the same icon is used for Apps and "All tools". Settings and Search highlight the wrong section.
5. "Shizuku required" states are dead ends, and each screen handles them differently.
6. Switches and radio buttons that open Android settings instead of acting; battery profiles that change nothing.
7. Text squeezed to ~20 characters per line (Screen lock, Diagnosis) because of cards nested inside cards.
8. Old DNS text left over after it moved to Network, and a duplicate search result.
9. The Apps list starts halfway down the screen (two rows of filters).
10. Repeated titles inside the cards, and the main action crammed into the bottom-right corner.

### What to do
- **Quick wins** *(4–5 d)*: Torch without truncation; DNS strings and search index; accessible names and headings; visible fountains error; search autofocus; localized "Recent actions" log; neutral pills and flat indicators for fixed values; consistent icons and terms; tiles of equal height; Downdetector order Service → Country → Open.
- **Redesign** *(17–26 d)*:
  - a single data source for storage and RAM;
  - labels in the navigation bar *(product decision)*;
  - a single "Set up Shizuku" pattern;
  - honest controls, and battery profiles marked "Preview";
  - compact Apps header;
  - denser Tools hub with no nested cards;
  - "control" hero with no duplicate title;
  - reduced motion when the system turns it off;
  - design system guidelines in `docs/ux/`.

---

## 5. Proposed roadmap

| Version | Content | Effort |
|---|---|---|
| **0.9.5** | Double tap matching DTSO (§1) · Fountains phase A (§2) · UI/UX quick wins (§4) | ~7 d |
| **0.10** | Fountains phase B, offline dataset (§2) · Single data source for storage/RAM · Shizuku pattern · honest controls | ~10 d |
| **0.11** | OBD MVP: connection, session, VIN, readiness, live data, fault codes (§3.1–3.5) | ~14 d + tests on a car |
| **0.12** | Remaining UI/UX redesign (navigation, Apps, Tools hub, hero, motion, design system) · OBD dashboard and recording | ~15 d |

Each version: unit tests, emulator smoke test, docs updated together (AGENTS.md), release + manifest, updater test from the previous version.

---

## 6. Decisions needed from the owner

1. **Double tap:** may I switch to DTSO's values (200 ms, 100–750 range) with the "Sensitivity" setting? Should vibration stay on by default?
2. **Fountains:** may I publish the OSM dataset as a release asset (ADR)? Should I contact Fontanelle.org for permission (phase C)?
3. **OBD:** which adapter do you have (Bluetooth classic, BLE, Wi-Fi, model) and which car to test on? Should clearing fault codes be included?
4. **UI:** labels in the navigation bar (taller bar) or icons only? Hide the bar on Settings/Search and on maps? Brand colours (Pulse) by default instead of Android's dynamic colours?
5. **Battery profiles:** mark them "Preview" until they act for real, or remove the editor?
