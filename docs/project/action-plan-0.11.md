# Able: action plan for 0.11

**Status:** done in 0.11.0-beta (18 December 2026), accepted with the recommended choices in §5
**Date:** 18 December 2026
**Starting version:** 0.10.0-beta
**Sources:** the owner's feedback of 18 December 2026 (list and five phone screenshots: battery Monitor, a third-party battery notification used as a reference, two Screen lock screenshots, the App detail background section), and a read of the code for each item.

Already done for 0.11 (not released yet): per-app rule names in the English UI were still Italian ("Osserva", "Limita in background", "Arresta quando esco"). They are now "Observe", "Limit in background" and "Stop when I leave" in English; Italian is unchanged.

Effort is in person-days (d). Every item ends with an emulator check on a 1080×2400 phone at font scale 1.0 and 1.3, light and dark theme, Italian and English, and a check on the owner's Pixel 8 Pro where real hardware matters.

---

## 1. Layout and contrast defects (from the screenshots)

| # | Where | What is wrong | Cause in code | Fix | Effort |
|---|---|---|---|---|---|
| 1.1 | Battery → Monitor, live card | "Last updated 15:49" and the "off" hint are almost invisible in dark theme | `SupportingText` (`BatteryComponents.kt`) is hard-coded to `onSurfaceVariant`, but the running card uses the Hero style (`primaryContainer`) | Supporting text inherits the card's content colour (`LocalContentColor` at reduced emphasis). Audit `MetricTiles` and every other `SupportingText` used on Hero/tonal cards. Add a contrast check (WCAG 4.5:1) for supporting text on each card style to the design-system rules | 0.5 d |
| 1.2 | Tools → Screen lock, option rows | The text column is squeezed into a narrow strip; the long status text wraps into 8+ lines; "(recommended)" overlaps "No widget placed." | `GestureToggleRow` and the widget item are `ListItem`s with a 48 dp help button **and** a switch as trailing content, inside an outlined card with its own padding; the widget item also puts a full-size button inside `supportingContent` | New option-row layout: icon, then title with the "?" next to it, switch alone on the right; summary and status use the full width below; "(recommended)" becomes a small pill; the "Add widget to Home screen" button moves below the text at full width. The status line ("Last double tap: too slow…") becomes a short chip-style line | 1 d |
| 1.3 | Apps → app detail → Battery usage | "Con limitazion / Ottimizza ta / Senza limitazion": labels break mid-word | `AbleSingleChoiceToggleGroup` gives each button a third of the width with default padding; Italian labels don't fit | Shorter labels ("Limitata / Ottimizzata / Libera" in Italian; same idea in English), smaller content padding, and a rule in the shared component: if a label doesn't fit on one line, the group switches to a vertical list of choices instead of wrapping. Check every use of the component | 0.5 d |
| 1.4 | Fake GPS, joystick mode | The joystick is hidden behind the settings sheet | The joystick is placed 236 dp from the bottom (sheet peek) but ignores the bottom bar inset, and stays put when the sheet is expanded | Place the joystick relative to the sheet's real top edge, and collapse the sheet to its peek height when joystick mode starts | 0.5 d |

Each fix goes into the design system where possible (`core/designsystem`), so the same defect can't come back on other screens.

## 2. Tools hub order

| # | Change | Where | Effort |
|---|---|---|---|
| 2.1 | Move the **Vehicle** section to the end, after **Advanced** | `ToolSection` enum order in `ToolsRoute.kt` | 0.1 d |
| 2.2 | In **Measure & location**, put **Drinking fountains** right after **Fake GPS** | `buildToolEntries` in `ToolsRoute.kt` | 0.1 d |

## 3. Feature changes

### 3.1 Drinking fountains: remove the Bottle and Wheelchair filters *(0.3 d)*
The filter code works, but very few fountains in OpenStreetMap carry `bottle` or `wheelchair` tags, so turning a filter on empties the map. We remove the two chips, their empty states, events and strings. The tags stay visible on a fountain's detail when OSM has them. Update the README and the spec.

### 3.2 Car diagnostics: keep the scroll position and add transitions *(1 d)*
Today every sub-screen (Recordings, Fault codes…) shares one scroll state and swaps instantly. Each section gets its own saved scroll state, so going back returns to where you were. Sections change with the app's standard forward/back transition (shared axis, respecting reduced motion), including the Dashboard, and predictive back works.

### 3.3 Storage: compact file filters *(1.5 d)*
The file review shows Type, Size, Age, Location and Sort as five blocks of chips before the first file. New layout:
- search field, then one row: **Type** menu, **Sort** menu, **Filters** button with a count of active filters;
- Size, Age and Location move into a bottom sheet (same pattern as the Apps list);
- active filters appear as removable chips under the row;
- the file list shows the first 50 results with "Show more".

### 3.4 Home: drag to reorder, customisable quick actions *(2 d)*
- In **Customize Home**, cards can be dragged by a handle (long press) to reorder. The arrows stay for TalkBack and keyboard users, as accessibility actions.
- **Quick actions** become customisable: in Customize Home, pick up to 8 tools from the full tool list and reorder them the same way. Default: today's six. Saved locally and included in the `.ablebackup` export.
- Drag implementation: the `sh.calvin.reorderable` library (Apache-2.0), or our own long-press drag if we prefer no new dependency (§5).

### 3.5 Battery Monitor: shorter history *(0.5 d)*
The tab shows only the latest 3 sessions with "Show all sessions", which opens a separate History screen with the existing filters (All / On battery / Charging) and the session detail.

### 3.6 Battery Monitor: customisable, with active and idle drain *(2 d)*
Taking ideas from the reference notification (no code or design copied):
- **New readings:**
  - **active drain** and **idle drain** in %/h (the numbers already exist in "Statistics since reset"; they move to the live card too);
  - screen-on and screen-off time **with % used** in each state;
  - **awake** and **deep sleep** time. Android exposes these without root: time since boot minus uptime equals deep sleep, measured while the monitor runs. If a device reports odd values, we hide the reading.
- **Customisation:** a "Customize monitor" sheet to choose and order the tiles on the live card **and** the lines in the notification (for example: level · temperature · current in the title; active/idle drain and screen on/off below).
- The values stay labelled as estimates where they are estimates; no battery-saving claims.

### 3.7 Battery → Checks: app icons in "Battery use by app" *(0.5 d)*
Each row gets the app icon. We move the shared `AppIcon` (now copied in Tools and Apps) into `core/designsystem`, so all three areas use one version with caching.

### 3.8 Apps → Background: one Filters button *(0.5 d)*
Replace the row of chips with the same controls as All apps: a **Type** menu chip and a **Filters** button that opens a sheet with Restricted only, Background data blocked and Hide reviewed, with an active-filter count. `MenuFilterChip` and the filter sheet become shared components.

### 3.9 Updates: system notification and a better in-app notice *(1.5 d)*
- **System notification:** a background check once a day (WorkManager, only with internet, respects the existing auto-check switch) posts a notification on a new "Updates" channel when a new version is out. Tap → Settings → Updates; action button "Download". Each version is announced once.
- **Notification permission:** asked only when the user turns on "Notify me about updates" in Settings → Updates (new switch, on by default only if the permission is already granted), never at first launch.
- **In-app notice:** the plain snackbar becomes a card at the top of Home with the version, the first lines of the release notes, **Update** and **Later**. "Later" hides it until the next version.

## 4. Release 0.11 roadmap

| Order | Work | Effort |
|---|---|---|
| 1 | §1 layout and contrast defects, §2 tools order, §3.1 fountains filters | 3 d |
| 2 | §3.2 car diagnostics navigation, §3.8 background filters, §3.7 app icons | 2 d |
| 3 | §3.3 storage filters, §3.5 monitor history | 2 d |
| 4 | §3.4 Home drag and quick actions | 2 d |
| 5 | §3.6 customisable monitor | 2 d |
| 6 | §3.9 update notifications | 1.5 d |
| 7 | Full test pass, documentation, What's new, release `able-0.11-beta` | 1 d |

About **13–14 person-days**. Release as **0.11.0-beta** (versionCode 16). The in-app updater picks it up as usual.

**Documentation to update together** (AGENTS.md): product specification (new IDs for the monitor customisation, quick-action customisation and update notifications; changed text for fountains filters and history), user stories, use cases, traceability matrix, verification strategy, `docs/ux/design-system.md` (option row, toggle group fallback, supporting-text contrast) and the README feature list.

## 5. Decisions needed from the owner

1. **Drag to reorder:** add the small `sh.calvin.reorderable` library (Apache-2.0, needs a line in the licenses screen) or write our own? *Recommended: the library; it handles auto-scroll and accessibility.*
2. **Quick actions:** maximum 8 tiles. OK?
3. **Monitor notification:** should the notification lines be customisable too, or only the in-app tiles? *Recommended: both.*
4. **Update notification:** daily background check on by default when auto-check is on and notifications are allowed. OK?
5. **Toggle labels in Italian:** "Limitata / Ottimizzata / Libera" instead of Android's "Con limitazioni / Ottimizzata / Senza limitazioni". OK, or keep Android's wording with the vertical layout?
