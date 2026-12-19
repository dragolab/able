<p align="center">
  <img src="docs/assets/able-icon.svg" width="128" height="128" alt="Able logo">
</p>

<h1 align="center">able</h1>

<p align="center">
  <b>One calm, honest toolbox for your Android phone.</b><br>
  Battery, apps, storage and everyday device tools — without the bloat, the fake promises or the bulk permission requests.
</p>

<p align="center">
  <a href="https://github.com/dragolab/able/releases"><img alt="Release" src="https://img.shields.io/github/v/release/dragolab/able?include_prereleases&filter=able-*&label=release&color=1FC98E"></a>
  <img alt="Android 13+" src="https://img.shields.io/badge/Android-13%2B-101418">
  <a href="LICENSE"><img alt="License GPLv3" src="https://img.shields.io/badge/license-GPLv3-101418"></a>
</p>

---

## Why Able

- **Too many single-purpose apps.** Torch, battery monitor, app manager, storage cleaner, hotspot settings, shortcut maker, GPS tools… Able puts them in one place with one consistent design.
- **Battery tools that overpromise.** Able shows what Android actually reports, labels estimates as estimates, and never claims savings it can't measure.
- **System settings buried five menus deep.** Quick Settings tiles, widgets, gestures and volume-key shortcuts get you there in one tap.
- **Power tools that feel risky.** Advanced actions are optional (Shizuku), explained with a "?" next to them, confirmed before running, verified afterwards and reversible where Android allows it.
- **Privacy.** Everything stays on the device. No account, no cloud, no analytics. Crash reports are opt-in and sent only if you choose to email them.

## Screenshots

<p align="center">
  <img src="docs/assets/screenshots/home.jpg" width="200" alt="Home dashboard">
  <img src="docs/assets/screenshots/battery.jpg" width="200" alt="Battery status">
  <img src="docs/assets/screenshots/apps.jpg" width="200" alt="Apps list with safety labels">
  <img src="docs/assets/screenshots/tools.jpg" width="200" alt="Tools list with search">
</p>
<p align="center">
  <img src="docs/assets/screenshots/car-fault-codes.jpg" width="200" alt="Car diagnostics: fault codes and freeze frame">
  <img src="docs/assets/screenshots/car-live-data.jpg" width="200" alt="Car diagnostics: live data chart">
  <img src="docs/assets/screenshots/fountains.jpg" width="200" alt="Drinking fountains map">
  <img src="docs/assets/screenshots/storage.jpg" width="200" alt="Storage overview">
</p>

<details>
<summary><b>More screenshots</b> (20 more screens)</summary>
<br>

**Car diagnostics**

<p align="center">
  <img src="docs/assets/screenshots/car-diagnostics.jpg" width="180" alt="Car diagnostics connected to the demo car">
  <img src="docs/assets/screenshots/car-adapters.jpg" width="180" alt="Choose an ELM327 adapter">
  <img src="docs/assets/screenshots/car-readiness.jpg" width="180" alt="Readiness monitors">
  <img src="docs/assets/screenshots/car-dashboard.jpg" width="180" alt="Dashboard gauges">
</p>

**Device and network**

<p align="center">
  <img src="docs/assets/screenshots/torch.jpg" width="180" alt="Torch">
  <img src="docs/assets/screenshots/screen-lock.jpg" width="180" alt="Screen lock and double tap">
  <img src="docs/assets/screenshots/system-toggles.jpg" width="180" alt="System toggles">
  <img src="docs/assets/screenshots/button-shortcuts.jpg" width="180" alt="Volume-key shortcuts">
</p>
<p align="center">
  <img src="docs/assets/screenshots/app-lock.jpg" width="180" alt="App lock">
  <img src="docs/assets/screenshots/speed-test.jpg" width="180" alt="Speed test">
  <img src="docs/assets/screenshots/hotspot.jpg" width="180" alt="Hotspot">
  <img src="docs/assets/screenshots/private-dns.jpg" width="180" alt="Private DNS">
</p>

**Files, apps and system**

<p align="center">
  <img src="docs/assets/screenshots/ram.jpg" width="180" alt="RAM and processes">
  <img src="docs/assets/screenshots/activity-launcher.jpg" width="180" alt="Activity Launcher">
  <img src="docs/assets/screenshots/downdetector.jpg" width="180" alt="Downdetector">
  <img src="docs/assets/screenshots/settings.jpg" width="180" alt="Settings">
</p>

**Measure and location**

<p align="center">
  <img src="docs/assets/screenshots/fake-gps.jpg" width="180" alt="Fake GPS">
  <img src="docs/assets/screenshots/level.jpg" width="180" alt="Spirit level">
  <img src="docs/assets/screenshots/compass.jpg" width="180" alt="Compass">
  <img src="docs/assets/screenshots/ruler.jpg" width="180" alt="Screen ruler">
</p>

</details>

## Features

Legend: 🔧 needs [Shizuku](https://shizuku.rikka.app/) · ♿ needs Able's Accessibility service · 🌐 uses the internet. Everything else works out of the box. Able never needs root, and asks for each access only when you open the feature that uses it.

### Home
- Modular dashboard: show, hide and drag cards into any order; an update card appears when a new version is out.
- Battery and active profile, and up to 8 quick actions you choose.
- Access status (Shizuku, Accessibility, Usage access, Notifications), storage, favourite shortcuts, sensors and saved position.
- Recent actions with their real outcome: applied, not confirmed, skipped or failed.

### Battery
- **Status:** level, temperature, voltage, current with direction, power, time to full, Android health.
- **Monitor:** optional live notification and card you can customise (current, active and idle drain, screen-on/off time with % used, awake and deep-sleep time…), charging speed, your usual idle range with alerts, a history screen and charging diary with temperature, current and power, notes and tags per session.
- **Health:** charge cycles, capacity versus design capacity, manufacture and first-use dates and charging policy (🔧 for kernel values).
- **Checks:** anomaly checklist (drain, signal, hotspot, screen time, background apps) and 24-hour battery use by app.
- **Profiles (preview):** built-in and custom profiles with level, schedule, screen-off and charging triggers and per-app rules. In this version profiles only show what would apply; they don't change any app yet.

### Apps
- Every installed package with search, filters by type, state and package list, and safety labels from the Universal Android Debloater list (Recommended, Advanced, Expert, Unsafe) with descriptions and dependencies.
- App detail with 7-day usage and last used time.
- 🔧 Force stop, stop, disable/enable, uninstall for this user with APK backup, and one-tap restore from the Able archive. Every action is confirmed first and checked afterwards.
- 🔧 Background activity: battery mode (restricted, optimized, unrestricted), background run and data, standby bucket, bulk changes, and a warning when an update or Android changes settings you reviewed.

### Tools

**Device**
- **Torch:** steady, SOS, Morse and strobe, brightness levels where the flash supports them.
- **Screen lock** ♿: double tap on the lock screen, on the home screen (invisible widget or launcher-wide), or on the status bar, with sensitivity settings, a practice area and a Quick Settings tile.
- **App lock** ♿: ask for fingerprint, face or PIN before chosen apps open, with a grace period.
- **Button shortcuts** ♿: volume-key gestures (both keys, double press, long press) that run Able actions, apps or activities, also on the lock screen.
- **System toggles:** NFC, auto-brightness, USB and wireless debugging, controlled directly with Shizuku or a one-time ADB grant, otherwise opening the right Android page.

**Network**
- **Speed test** 🌐: ping, jitter, download and upload via Cloudflare, with data used and the last 20 results.
- **Hotspot:** status, and with 🔧 on/off, name, password, security, band, QR code to join, connected devices and blocking.
- **Private DNS:** Quad9, Cloudflare, AdGuard, Google or your own hostnames, applied in one tap.
- **Downdetector** 🌐: check whether a service is down for everyone, with your country detected and favourites.

**Vehicle**
- **Car diagnostics (OBD-II)** with an ELM327 adapter over Bluetooth, Bluetooth LE or Wi-Fi, plus a demo car to try it without one:
  - stored, pending and permanent fault codes with descriptions and freeze frame, from the engine and from every other control unit (UDS), with verified clearing;
  - readiness monitors, Mode 06 monitor tests, vehicle info (VIN decode, calibration IDs, control units);
  - live data with min/avg/max and charts, dashboard with up to 6 pages of gauges and a mirrored HUD;
  - trip and fuel computer, performance timing (0–100, 80–120, quarter mile, braking), CSV recordings with GPS;
  - garage with several cars, custom PIDs with CSV import, and a terminal with a safe mode.
  - Not included: coding, adaptations, DPF regeneration, service resets, actuator tests and ECU programming.

**Files and apps**
- **Storage:** used and free space by category, largest apps, review and delete large or old files with compact filters, clear Able's cache, and with 🔧 clear app caches with the freed space measured.
- **RAM and processes:** memory, swap and low-memory threshold, and with 🔧 running apps and stopping them.
- **Shortcut Maker:** home-screen shortcuts to apps, app screens, Android settings, files, folders, websites and Able tools, with custom icons, shapes and colours, favourites and collections.
- **Activity Launcher:** every exported screen of every app, to open directly or pin as a shortcut.
- **Command shell** 🔧: run shell commands with live output, history, snippets and a warning before risky commands.

**Measure and location**
- **GPS coordinates:** one-shot position, saved points with tags and notes, copy as decimal or DMS, share or open in a map app.
- **Fake GPS:** simulate a location on a map as a fixed point, with a joystick or along a route at walking, cycling or driving speed.
- **Drinking fountains** 🌐: nearest fountains on an OpenStreetMap map, and an offline map of Italy (1.1 MB, refreshed weekly).
- **Spirit level**, **Screen ruler** (cm or inch, calibrated against a bank card) and **Compass** (magnetic or true north).

### New in 0.12 (untested on devices, please report issues)
- **Codes and cards:** scan and create QR codes and barcodes; keep loyalty cards to show at the till.
- **NFC tags:** read, write links, text or Able actions, erase, and keep an encrypted note on a tag.
- **Network tools:** connection details, ping, DNS lookup, devices on your Wi-Fi and Wake-on-LAN.
- **GPS points and tracks:** routes with distance, speed and climb, GPX import and export.
- **App lock and Focus:** a mindful pause and optional daily limits for the apps you choose.
- **Shortcuts and gestures:** status-bar zones (1 to 3) with tap, double, triple tap, hold and swipe for brightness or volume, next to the volume-key gestures.
- 0.12.2 completes these tools: NFC copy/lock/UID automations and encrypted multi-tag archives, a fully styled code generator, traceroute and port scans, a background network scan, GPS point relocation, Focus budgets, schedules and Shorts/Reels blocking.

### Everywhere
- **Quick Settings tiles:** Torch, Screen lock, NFC, Auto-brightness, USB debugging, Wireless debugging, Private DNS, and 4 slots for any Able action.
- **Widgets:** battery and profile, system (RAM and storage), quick actions, custom actions (up to 8) and an invisible double-tap-to-lock area.
- **Search** across about 90 tools and settings, in English and Italian.
- **Settings:** light, dark or system theme, wallpaper colours, haptic strength, English or Italian, a permissions checklist with a Shizuku setup guide.
- **Backup:** export and import a local `.ablebackup` file (profiles, Home layout, GPS points, DNS profiles, shortcuts), with preview, merge or replace, and undo.
- **Updates** 🌐 from GitHub inside the app, with an optional daily notification and the download checked before install.
- **Privacy:** no account, no analytics; crash reports are off by default and only sent if you choose to email them.
- Phone, tablet and Android TV layouts. Android 13 or newer.

## Download

Get the latest APK from **[Releases](https://github.com/dragolab/able/releases)**. Able is in **beta** (current: 0.12) — expect rough edges and please report issues. From 0.9, Able can update itself from Settings → Updates.

---

<details>
<summary><b>For developers</b></summary>

### Build

Requirements: Android Studio with JDK 21, Android SDK platform 37.1.

```bash
./gradlew :app:assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest         # JVM unit tests
```

### Stack

Kotlin, Jetpack Compose, Material 3 Expressive, Navigation Compose, Room, DataStore, Glance widgets, Compose for TV · AGP 9, Gradle 9.6 · minSdk 33, targetSdk 35.

### Modules

| Module | Role |
| --- | --- |
| `:app` | Application, adaptive shell and navigation, Accessibility service, tiles, widgets, search |
| `:core:model` / `:core:common` | Pure Kotlin models and utilities |
| `:core:database` | Room database and preferences |
| `:core:capability` | Hardware, permission, Shizuku and system-settings adapters |
| `:core:data` | Dependency container and shared repositories |
| `:core:designsystem` | Theme, brand and shared Compose components |
| `:feature:home`, `:battery`, `:apps`, `:tools`, `:settings` | Feature screens |

### Documentation

Product and engineering docs live in [`docs/`](docs): start from the [product specification](docs/product/ABLE_PRODUCT_SPECIFICATION.md), the [code structure](docs/architecture/code-structure.md) and the [decision log](docs/architecture/decisions.md). Contributors should read [`AGENTS.md`](AGENTS.md) first: requirement IDs are stable and every user-visible change updates the spec, stories, use cases and traceability together.

</details>

## License

Source code: [GNU GPL v3](LICENSE). The **Able** and **Drago Labs** names, logo and brand assets are reserved and not covered by the GPL — see [`NOTICE.md`](NOTICE.md).

Made by [Drago Labs](https://dragolabs.it).
