# Able requirements traceability matrix

This matrix connects functional requirements (FR) to use cases (UC), stories (US), and planned verification cases (T). Verification cases are plans only; they have not been executed.

| Requirement IDs | Use case | User stories | Planned verification |
| --- | --- | --- | --- |
| SHELL-001 (navigation re-select revised 2026-11-22, ADR-040; floating navigation bar revised 2026-11-23, ADR-042) | UC-03, UC-48 | US-UI-01, US-UI-02, US-UI-03 | T-UI-01, T-UI-02, T-UI-03, T-TV-01 |
| HOME-001–HOME-003 (HOME-003 revised 2026-11-23: top safety banners, bottom failed-actions notice, ADR-048) | UC-01, UC-03, UC-20 | US-HOME-01 | T-HOME-01, T-HOME-02, T-UI-01 |
| TOOLS-001 (added 2026-11-23, ADR-048) | UC-52 | US-TOOLS-01 | T-TOOLS-01, T-MOTION-03, T-TV-01 |
| SET-001 | UC-02 | US-SET-01 | T-LOCALE-01 |
| SET-002 | UC-01 | US-SET-02 | T-PERM-01, T-PERM-02 |
| PRIV-001 | UC-18 | US-PRIV-01 | T-TELE-01 |
| UX-001 | UC-01, UC-34 | US-UX-01 | T-TOUR-01, T-TV-01 |
| UX-002 | UC-35 | US-UX-02 | T-HELP-01 |
| UX-003 (revised 2026-11-22; revised 2026-11-23: every tap, per-action patterns, intensity, ADR-043) | UC-36 | US-UX-03 | T-HAPTIC-01, T-HAPTIC-02 |
| UX-004 (revised 2026-11-22; small-card container-transform defect criteria) | UC-36 | US-UX-04 | T-MOTION-01, T-MOTION-02, T-MOTION-03 |
| SEARCH-001 (entry point next to the floating bar, revised 2026-11-23) | UC-42 | US-SEARCH-01, US-UI-03 | T-SEARCH-01, T-UI-03, T-TV-01 |
| BRAND-001 (concept "Pulse" decided 2026-11-23, ADR-027 revised) | UC-37 | US-BRAND-01, US-CUST-01 | T-BRAND-01 |
| ABOUT-001 (repository `https://github.com/dragolab/able`, 2026-11-22) | UC-19 | US-ABOUT-01, US-APP-03 | T-ABOUT-01, T-REPO-01 |
| UPD-001 (added 2026-11-23, ADR-051) | UC-53 | US-UPD-01 | T-UPD-01 |
| BAT-001–BAT-004 (BAT-001–BAT-003 revised 2026-11-22: custom profiles, concurrent activation, most restrictive wins; ADR-005) | UC-04, UC-05, UC-43 | US-BAT-01, US-BAT-07, US-BAT-08 | T-PROFILE-01, T-PROFILE-02, T-PROFILE-04, T-PROFILE-05 |
| BAT-005–BAT-008 (BAT-007 revised 2026-11-22: manual RAM tool allowed, automatic RAM cleaning excluded) | UC-05, UC-45 | US-BAT-02, US-BAT-08, US-MEM-01 | T-PROFILE-03, T-PROFILE-05, T-STATE-01, T-MEM-02 |
| MON-001–MON-008 | UC-06 | US-MON-01 | T-MON-01, T-MON-02, T-POWER-01 |
| MON-009 | UC-06 | US-MON-02 | T-MON-03 |
| BASE-001–BASE-002 | UC-16, UC-17 | US-BASE-01, US-BASE-02 | T-BASE-01, T-BASE-02 |
| BAT-REV-001–BAT-REV-002 | UC-22 | US-BAT-03 | T-BAT-REV-01 |
| BAT-CHG-001, BAT-NOTE-001 | UC-23 | US-BAT-04 | T-BAT-CHG-01 |
| BAT-CHK-001 | UC-24 | US-BAT-05 | T-BAT-CHK-01 |
| BAT-HLT-001–BAT-HLT-002 | UC-25 | US-BAT-06 | T-BAT-HLT-01, T-CAP-01 |
| BAT-UI-001 (added 2026-11-23, ADR-048) | UC-50 | US-BAT-09 | T-BAT-UI-01, T-TV-01 |
| LOCK-001–LOCK-002 | UC-07 | US-LOCK-01 | T-LOCK-01 |
| LOCK-003 (platform-dependent; single non-intercepting watcher, ADR-050, 2026-11-23; Precise mode of ADR-039 withdrawn) | UC-39, UC-07 (UC-47 withdrawn) | US-LOCK-02 (US-LOCK-03 withdrawn) | T-LOCK-02, T-LOCK-03, T-LOCK-06 (T-LOCK-04/05 withdrawn) |
| CMD-001 | UC-38 | US-CMD-01 | T-CMD-01, T-CMD-02, T-SHIZUKU-01 |
| APPLOCK-001 | UC-40 | US-APPLOCK-01 | T-APPLOCK-01, T-APPLOCK-02 |
| KEY-001 | UC-41 | US-KEY-01 | T-KEY-01 |
| TORCH-001–TORCH-002 | UC-08 | US-TORCH-01 | T-TORCH-01, T-CAP-01 |
| HOT-001–HOT-002 (revised 2026-11-22: Shizuku control and SoftAP configuration, ADR-038) | UC-09, UC-46 | US-HOT-01, US-HOT-02 | T-HOT-01, T-HOT-02, T-HOT-03, T-SHIZUKU-01 |
| APP-001–APP-005 | UC-10 | US-APP-01 | T-APP-01, T-APP-02, T-SHIZUKU-01 |
| APP-004 (archive/restore, revised 2026-11-22; APK backup for user apps, ADR-033), APP-005 | UC-32 | US-APP-02 | T-APP-03, T-APP-05, T-SHIZUKU-01 |
| APP-006 | UC-33 | US-APP-03 | T-APP-04 |
| APP-007 (added 2026-11-22, ADR-036) | UC-44 | US-APP-04 | T-APP-06, T-APP-07, T-SHIZUKU-01 |
| MEM-001 (added 2026-11-22, ADR-037; app rows and bulk layout revised 2026-11-23) | UC-45 | US-MEM-01 | T-MEM-01, T-MEM-02, T-STORAGE-06, T-SHIZUKU-01 |
| STO-001–STO-002 (STO-001 large-file finder fix and filters revised 2026-11-23, ADR-019) | UC-11 | US-STO-01 | T-STORAGE-01, T-STORAGE-02, T-STORAGE-05 |
| STO-002 (system-wide cache, revised 2026-11-22; per-app bulk cache clear revised 2026-11-23) | UC-31 | US-STO-03 | T-STORAGE-04, T-STORAGE-06, T-SHIZUKU-01 |
| STO-003 (app row icons, 2026-11-23) | UC-30 | US-STO-02 | T-STORAGE-03 |
| ACT-001–ACT-002 | UC-12 | US-ACT-01 | T-ACT-01 |
| SHORT-001–SHORT-003 | UC-12, UC-13 | US-ACT-01, US-SHORT-01 | T-SHORT-01, T-TV-01 |
| PIX-001–PIX-006 | UC-21 | US-PIX-01 | T-PIXEL-01, T-CAP-01 |
| GPS-001, GPS-002 | UC-26 | US-GPS-01 | T-GPS-01 |
| GPS-003 (Fake GPS, added 2026-11-23, ADR-045) | UC-49 | US-GPS-02 | T-GPS-02, T-GPS-03, T-SHIZUKU-01 |
| SENS-001, SENS-002, SENS-003 | UC-27 | US-SENS-01 | T-SENS-01, T-CAP-01 |
| SYS-001, SYS-002, SYS-003, SYS-004 (SYS-001 NFC routes and SYS-003 Wireless debugging page revised 2026-11-22; SYS-001 Shizuku self-grant and SYS-003 live state revised 2026-11-23, ADR-044) | UC-28, UC-51 | US-SYS-01 | T-SYS-01, T-SYS-02, T-SYS-03, T-SYS-04, T-SYS-05, T-SHIZUKU-01 |
| CUST-001, CUST-002 | UC-29 | US-CUST-01 | T-CUST-01, T-BRAND-01 |
| CFG-001–CFG-003 (revised 2026-11-23: profile section, optional battery history, schema 2, ADR-046) | UC-14 | US-CFG-01, US-CFG-03 | T-EXPORT-01, T-EXPORT-02 |
| CFG-004–CFG-007 (CFG-004 battery-history validation and dedup revised 2026-11-23) | UC-15 | US-CFG-02, US-CFG-03 | T-IMPORT-01, T-IMPORT-02, T-IMPORT-03, T-IMPORT-04 |
| OBD-013, UX-007, STO-004 (added 2026-12-18, v0.27) | UC-54 | US-UI-04 | T-UI-011-01 |
| HOME-004, HOME-005 (added 2026-12-18, v0.27) | UC-55 | US-HOME-02 | T-HOME-04 |
| MON-010, MON-011 (added 2026-12-18, v0.27) | UC-56 | US-MON-04 | T-MON-10 |
| UPD-003, UPD-004 (added 2026-12-18, v0.27) | UC-57 | US-UPD-02 | T-UPD-03 |

## Non-functional traceability

| NFR IDs | Related requirements | Planned verification |
| --- | --- | --- |
| NFR-PRIV-001-003, NFR-SEC-003 | PRIV-001, APP-001, APP-006, CFG-001-CFG-007 (optional battery-history export, 2026-11-23), MON-009, BAT-CHG-001, BAT-NOTE-001, GPS-001–GPS-003 (GPS-003: OSM tile requests are Able's only network use), CMD-001 (history/output), SEARCH-001 (recent searches), APP-004 (APK backups never exported) | T-TELE-01, T-EXPORT-01, T-EXPORT-02, T-IMPORT-01, T-IMPORT-04, T-MON-03, T-BAT-CHG-01, T-GPS-01, T-GPS-03, T-CMD-02, T-SEARCH-01, T-APP-05 |
| NFR-SEC-001 | CFG-002, CFG-004 | T-IMPORT-01 |
| NFR-SEC-003 (hotspot password) | HOT-001 (SoftAP configuration, QR), CFG-003 | T-HOT-02, T-EXPORT-01 |
| NFR-SEC-002 | SET-002, LOCK-001, LOCK-003, MON-008, HOT-002, BASE-001, BASE-002, GPS-001, GPS-003 (mock-location selection), SYS-001–SYS-004 (`WRITE_SECURE_SETTINGS` self-grant and revoke), CMD-001, APPLOCK-001, KEY-001 | T-PERM-01, T-BASE-01, T-BASE-02, T-GPS-01, T-GPS-02, T-SYS-01, T-SYS-04, T-CMD-01, T-APPLOCK-01, T-KEY-01 |
| NFR-REL-001–002 | BAT-002, BAT-005–BAT-008, APP-003–APP-005, APP-007, MEM-001, HOT-001, STO-002, CFG-005–CFG-007, CMD-001 | T-STATE-01, T-PROFILE-05, T-APP-02, T-APP-05, T-APP-06, T-MEM-01, T-HOT-02, T-IMPORT-03, T-CMD-01 |
| NFR-PWR-001–002 | BAT-007–BAT-008, MEM-001 (honest copy), MON-001–MON-008, BAT-REV-001–002, BAT-HLT-001–002, PIX-006, SENS-001–SENS-003 | T-MON-02, T-POWER-01, T-BAT-REV-01, T-BAT-HLT-01, T-PIXEL-01, T-SENS-01, T-MEM-02 |
| NFR-UI-001, NFR-TV-001 | SHELL-001 (re-select, floating bar), BAT-002 (Status screen), BAT-UI-001, TOOLS-001, HOME-001, SHORT-003, ABOUT-001, BAT-CHK-001, CUST-001–CUST-002, UX-001, UX-004, SEARCH-001 | T-UI-01, T-UI-03, T-TV-01, T-ABOUT-01, T-BAT-CHK-01, T-BAT-UI-01, T-TOOLS-01, T-CUST-01, T-TOUR-01, T-MOTION-01, T-UI-02 |
| NFR-I18N-001 | ABOUT-001 | T-LOCALE-01, T-ABOUT-01 |
| NFR-ACC-001, NFR-I18N-001 | SHELL-001, HOME-001, SET-001, UX-001, UX-002, SEARCH-001 | T-LOCALE-01, T-ACCESS-01, T-HELP-01, T-SEARCH-01 |
| NFR-ACC-002 (revised 2026-11-22: card headers, human-formatted values) | SET-002, SHELL-001 (contrast over blur), UX-001–UX-004, BRAND-001, TOOLS-001, STO-003, BAT-HLT-001–BAT-HLT-002, BAT-UI-001, APP-006 | T-ACCESS-02, T-ACCESS-03, T-PERM-02, T-MOTION-01, T-BRAND-01, T-UI-03, T-TOOLS-01 |
| NFR-COMPAT-001 | TORCH-001, HOT-001–HOT-002, APP-007, MEM-001, LOCK-001, LOCK-003, APPLOCK-001, KEY-001, CMD-001, PIX-001–PIX-006, BAT-HLT-001–BAT-HLT-002, SENS-001–SENS-003, SYS-001–SYS-004, UX-003 (vibration primitives), GPS-003 (mock locations) | T-CAP-01, T-TORCH-01, T-HOT-01, T-PIXEL-01, T-BAT-HLT-01, T-SENS-01, T-SYS-01, T-SYS-02, T-SYS-03, T-SYS-04, T-LOCK-02, T-LOCK-03, T-LOCK-04, T-LOCK-05, T-APPLOCK-02, T-KEY-01, T-HOT-02, T-APP-07, T-MEM-01, T-HAPTIC-02, T-GPS-02 |
| NFR-MAINT-001 | All FRs; public repository hygiene (ADR-011 revised; commit authorship, ADR-047) | Traceability review for each requirement change; T-REPO-01 |
| NFR-PERF-001 | APP-001, APP-006, STO-001 (finder filters), STO-003, CFG-004, CMD-001 (streaming output), SEARCH-001, SHELL-001 (blur cost), LOCK-003 (no touch delay), GPS-003 (map rendering) | T-PERF-01, T-STORAGE-03, T-STORAGE-05, T-APP-04, T-CMD-01, T-SEARCH-01, T-UI-03, T-LOCK-05, T-GPS-02 |

## ID notes

- The owner's 2026-11-22 request labelled the command shell tool "SHELL-001". SHELL-001 already identifies the app shell/navigation requirement, so the tool is CMD-001; SHELL-001 is unchanged.
- v0.18 (2026-11-22) adds APP-007, MEM-001, UC-43–UC-48, US-BAT-07, US-BAT-08, US-HOT-02, US-LOCK-03, US-UI-02, US-APP-04, US-MEM-01, and the verification plans listed above; BAT-001–BAT-003, BAT-007, SHELL-001, UX-004, LOCK-003, HOT-001–HOT-002, SYS-001, SYS-003, ABOUT-001, and BRAND-001 keep their IDs and are revised in place. The superseded fixed profile priority is kept as a history note in the specification and ADR-005.

- v0.19 (2026-11-23) adds GPS-003, BAT-UI-001, TOOLS-001, UC-49–UC-52, US-UI-03, US-TOOLS-01, US-BAT-09, US-GPS-02, US-CFG-03, and the verification plans T-UI-03, T-HOME-02, T-TOOLS-01, T-BAT-UI-01, T-HAPTIC-02, T-LOCK-05, T-STORAGE-05, T-STORAGE-06, T-SYS-04, T-SYS-05, T-GPS-02, T-GPS-03, T-EXPORT-02, T-IMPORT-04. SHELL-001, HOME-003, UX-003, SEARCH-001, BRAND-001, LOCK-003, STO-001–STO-003, MEM-001, SYS-001, SYS-003, and CFG-001–CFG-004 keep their IDs and are revised in place. The owner proposed "GPS-003 or MOCK-001" for Fake GPS; GPS-003 was free and keeps the GPS family together, and MOCK-001 is not used.

## Change control

When a requirement changes, update the product specification, linked story/use case, verification plan, and this matrix in the same change. If a requirement is removed, retain its ID as deprecated with a reason; do not reuse it.

## Candidate features added 2026-12-19 (status: implemented, NOT verified on device)

Source: docs/research/candidate-features-analysis.md (sections 2 and 3.1, 3.3, 3.4 partial). Acceptance criteria below are proposals until tested on named devices; none is marked passed.

| ID | Name | Scope and limits | Surface |
| --- | --- | --- | --- |
| WALLET-001 | Cards & passes | Loyalty cards with barcode/QR stored locally, max brightness when shown, light .pkpass import (no OCR/OpenCV) | tool: Codes and cards › Cards |
| NET-004 | Wake-on-LAN | Saved devices, UDP magic packet on port 9; Quick SSH commands deferred to v2 | tool: Network tools › Wake |
| NFC-003 | Encrypted NFC note | AES-256-GCM note (PBKDF2-SHA256) on a single tag; no multi-tag, no photos | tool: NFC tags › Note |
| NFC-001 | NFC tags | Read UID/tech/NDEF, write link/text, erase | tool: NFC tags |
| NFC-002 | NFC action tags | Tag written by Able runs a catalog action or opens a tool after user confirmation (`able://action/<id>`) | tool: NFC tags + NfcActionActivity |
| QR-001 | QR scanner | Camera and image scan with ZXing, local history; CAMERA asked only when opening the scanner | tool: Codes and cards › Scan / Create |
| QR-002 | QR generator | QR, Code 128, EAN-13, PDF417, Data Matrix; share as PNG image | tool: Codes and cards › Scan / Create |
| GPS-004 | GPS track recording | Explicit start/pause/stop, foreground service type location, 2/5/15 s interval, stats, waypoints | tool: GPS points and tracks › Tracks |
| GPS-005 | GPX import/export | GPX 1.1 via Storage Access Framework; tracks stored on device | tool: GPS points and tracks › Tracks |
| NET-001 | Network info | IP, gateway, DNS, Private DNS, Wi-Fi signal | tool: Network tools |
| NET-002 | Ping and DNS lookup | TCP ping and DNS lookup (no ICMP) | tool: Network tools |
| NET-003 | LAN scan | Concurrent TCP/reachability scan of the local subnet; mDNS not yet implemented | tool: Network tools |
| FOC-001 | Mindful pause | Pause screen before chosen apps via Accessibility; off by default | tool: App lock and Focus › Focus |
| FOC-002 | Daily app limit | Per-app daily limit via Usage access; in-app section blocking not implemented | tool: App lock and Focus › Focus |
| GEST-001 | Status-bar gestures | Three status-bar zones (left, centre, right), double tap and hold mapped to any Shortcuts-and-gestures target (action, camera, app, activity); off by default; only while unlocked and the bar is visible; swipe down still opens the shade | tool: Shortcuts and gestures › Status bar |
| WIDGET-002 | System widget | One Glance widget with RAM and internal storage in use, styled like the battery widget, each row opening its tool | widgets |

Unsupported/error states: no NFC hardware or NFC off (banner with settings link); no camera permission (scanner stays closed); GPS off (recording refuses to start); Accessibility service off (App lock and Focus show the requirement and a settings button); Usage access missing (limits not enforced, banner shown); wrong password or non-Able tag (NFC note). Deferred: Quick SSH commands, NFC multi-tag archive, mDNS discovery, OCR.

## 0.12.2 revision (2026-12-19, owner review; status: implemented, NOT verified on device)

Every function of the reference apps chosen in docs/research/candidate-features-analysis.md (TagMacro, NFC Archiver, Atharok Barcode Scanner, OSS Card Wallet light, NetLens + Android IP Scanner, Shellwave Wake-on-LAN, Nudge, Tapbar) is now covered, except: Chameleon Ultra hardware, multi-step NFC macros, NTAG passwords and UID cloning (no standard Android API), OCR/OpenCV for cards, map tiles for tracks, Quick SSH commands (v2). Rows below supersede the same IDs in the table above.

| ID | Name | Scope and limits | Surface |
| --- | --- | --- | --- |
| NFC-001 | Read tags | UID, chip (NTAG213/215/216, MIFARE, ISO-DEP), techs, ATQA/SAK, NDEF type, capacity, writable, lockable, every record decoded; history of the last 20 reads | NFC tags › Read |
| NFC-002 | Write and bind | Write URL, text, call, SMS, email, place, Wi-Fi (WSC), vCard, app (AAR), any Able target; read back after write. Bind any tag by UID to a target without writing (alias enabled only while bindings exist); always confirmed before running | NFC tags › Write, Automations |
| NFC-003 | Encrypted archive | Text or file ≤32 KB, GZIP + AES-256-GCM, split across up to 64 NTAG tags, reassembled in any order; 0.12 notes readable | NFC tags › Archive |
| NFC-004 | Tag operations | Copy tag to tag, erase, format, permanent read-only behind confirmation | NFC tags |
| NFC-005 | Turn NFC on | With Able's own switch (WRITE_SECURE_SETTINGS / Shizuku) with read-back, else NFC settings | NFC tags |
| QR-001 | Scanner | Every ZXing format, camera (torch, tap-to-focus, zoom) or image; content recognition with system-confirmed actions (URL, Wi-Fi, vCard/MeCard, geo, email, SMS, tel, VEVENT, product) | Codes and cards › Scan |
| QR-002 | Generator | 9 content types, 13 formats with validation; colours with contrast warning, module/corner shape, error correction, margin, size, Able logo; share/save PNG, copy, history | Codes and cards › Create |
| QR-003 | History | Search, filters, favourites, details, delete one/all with confirmation; 500 entries + favourites | Codes and cards |
| QR-004 | Scanner options | Continuous scan, beep, vibration | Codes and cards › Scan |
| QR-005 | geo: to GPS | Save a scanned location as a GPS point | Codes and cards |
| WALLET-001 | Cards | Name, code, format, colour, note; scan, type or .pkpass; search, sort, edit, delete; full-screen at max brightness | Codes and cards › Cards |
| NET-001 | Connection details | IPv4/IPv6, mask, gateway, DNS, Private DNS, metered/validated/VPN/captive; Wi-Fi SSID/BSSID (location asked in context), standard, band/channel, speeds, signal; copy; public IP only on tap (speed.cloudflare.com) | Network tools |
| NET-002 | Test a host | ICMP ping via system ping (TCP fallback), jitter/loss; DNS A/AAAA/MX/TXT/CNAME/NS via system or typed resolver; host history | Network tools › Test |
| NET-003 | LAN scan | Concurrent probes, reverse DNS + mDNS names, ports, sort/filter, host details; keeps running after leaving the screen, results kept until the process ends | Network tools › Devices |
| NET-004 | Wake-on-LAN | Saved devices with edit, SecureOn, port 7/9, confirmation, pinned launcher shortcut per device | Network tools › Wake |
| NET-005 | Traceroute | Increasing TTL up to 30 hops with IP, name, RTT (unsupported banner when ping -t is refused) | Network tools › Test |
| NET-006 | Port tools | TCP port check and per-host port scan (top 100 or range) | Network tools |
| GPS-004 | Track recording | Start/pause/stop, notification with live distance/time and actions, noise filter, full live stats | GPS › Tracks |
| GPS-005 | Saved tracks | Details, elevation and speed charts, waypoints, rename, delete, GPX import/export/share; 0.12.0 tracks readable | GPS › Tracks |
| GPS-006 | Update a point's position | Fresh fix, old/new and distance shown, confirm, Undo; name/tags/notes kept | GPS › Points |
| GPS-007 | Waypoints as points | Named track waypoints saved to the points catalog | GPS › Tracks |
| FOC-001 | Mindful pause | 5–60 s countdown, optional breathing; Continue lasts the visit; off by default | App lock and Focus › Focus |
| FOC-002 | Daily budget | Per app via Usage access; reminder with Close or Open 5 minutes after 15 s | App lock and Focus › Focus |
| FOC-004 | Scheduled block | Days + time window (may cross midnight) | App lock and Focus › Focus |
| FOC-005 | Short-video blocking | YouTube Shorts, Instagram/Facebook Reels, TikTok feed by view IDs; best effort | App lock and Focus › Focus |
| FOC-006 | Today summary | Opens and time per chosen app | App lock and Focus › Focus |
| GEST-001 | Status-bar gestures | 1–3 zones with widths; single (opt-in), double, triple tap, hold; any target incl. Take screenshot | Shortcuts and gestures |
| GEST-002 | Status-bar swipe | Swipe along the bar for brightness (Modify system settings) or media volume | Shortcuts and gestures |

Unsupported/error states: no NFC hardware; NFC off without advanced access (settings fallback); invalid fields; tag too small, read-only, not NDEF, lost; random-UID tags warned for bindings; archive too big, missing parts, wrong password. Camera denied (image fallback); no app for an action; low-contrast code warning. ICMP refused (TCP fallback, traceroute unsupported); SSID hidden without location; MAC of other devices not readable on Android 10+; Wake-on-LAN cannot confirm power-on. Location off, approximate-only location, no fix; GPX unreadable. Accessibility off (Focus and bar inactive); no Usage access (budgets skipped); short-video IDs changed by app updates; brightness without permission.
