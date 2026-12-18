# Able design system rules

Status: accepted for 0.12 (UX redesign). Source findings: [`ui-ux-audit-2026-12.md`](ui-ux-audit-2026-12.md) §5 and §9, [`../project/action-plan-2026-12.md`](../project/action-plan-2026-12.md) §4.
Code: `core/designsystem` (`theme/Theme.kt`, `theme/Color.kt`, `theme/IconShapes.kt`, `component/*`).

These rules are product constraints for new and changed screens. A screen that cannot follow a rule records the exception and the reason in its pull request.

## 1. Tokens

### 1.1 Spacing

Spacing comes only from `AbleSpacing` (4 dp grid). No raw `dp` literals for padding, gaps or arrangement.

| Token | Value | Use |
|---|---|---|
| `xxs` | 2 dp | Gap between connected rows (`ListGroup`, hub rows), label/value stacks in `MetricTile` |
| `xs` | 4 dp | Icon-to-text in pills, tight stacks |
| `sm` | 8 dp | Between chips, under a search field, between tiles of one group |
| `md` | 12 dp | Inner padding of compact tiles, header row gaps |
| `lg` | 16 dp | Card padding, between sections of one screen, `AbleFloatingGap` |
| `xl` | 24 dp | Horizontal padding of primary buttons, rail header |
| `xxl` | 32 dp | End-of-list padding |
| `screenGutter` | 16 dp | Horizontal screen margin on compact windows |

Sizes of components (icon containers 40/44/72 dp, 56 dp button and field heights, corner radii) are not spacing; they are named constants next to the component that owns them.

### 1.2 Floating elements and the navigation bar

- Owner rule: a FAB, a snackbar, a sheet peek or a map control never touches the floating navigation bar.
- `LocalAbleBottomBarPadding` is the space the bar covers **plus `AbleFloatingGap` (16 dp)**.
- `AbleTopLevelScaffold` and `AbleDetailScaffold` place their snackbar and FAB themselves at `ableFloatingBottomPadding()`: 16 dp above the bar (snackbars add their own 12 dp margin), or 16 dp above the bottom of the content area when there is no bar (rail, TV).
- Screens with their own `Scaffold`/`BottomSheetScaffold` (maps) must offset their snackbar host, sheet peek and floating controls by `ableFloatingBottomPadding()`.
- Prefer no FAB at all on tool screens: the primary action belongs in the control hero (§5).

### 1.3 Typography roles

Material type scale on Google Sans Flex (`AbleMaterialTypography`) plus Able roles in `AbleTypography`:

| Role | Base | Use |
|---|---|---|
| `AbleTypography.metricHero` | `displayLarge` + `tnum` | The main live value of a hero (speed gauge) |
| `AbleTypography.metric` | `titleLarge` + `tnum` | `MetricTile` values, secondary measurements |
| `AbleTypography.metricSmall` | `titleSmall` + `tnum` | Values inside rows and pills |

Every numeric measurement uses a metric role (tabular figures, so values do not jitter while they change). Prose never uses a metric role. State headlines in heroes use `headlineMedium`.

### 1.4 Color

- Material roles from the dynamic or Pulse fallback scheme; status uses `AbleThemeExtras.semantic` (success, warning) and the error roles, always with an icon and a label.
- Charts use `AbleThemeExtras.chart` (`AbleChartColors`): six categorical series colors per theme, assigned in order, each with at least 3:1 contrast against the surface containers (checked 2026-12-18: light 3.7–5.4:1, dark 5.8–11.5:1). One series: `colorScheme.primary`. Gridlines and tracks: `chart.grid`. Status meaning is never encoded with series colors. Every series has a legend or direct label.

### 1.5 Icon shapes per category

The expressive shape of an icon container says which area it belongs to; the container color says its state. Use `AbleIconShapes`:

| Category | Shape | Examples |
|---|---|---|
| `device` | Cookie9Sided | Torch, Screen lock, System toggles, Button shortcuts |
| `network` | Clover4Leaf | Speed test, Hotspot, Private DNS, Downdetector |
| `filesAndApps` | Square | Storage, RAM, Shortcuts, Activities |
| `measure` | Circle | GPS, Level, Ruler, Compass, Fountains |
| `advanced` | Gem | Shell, App lock |
| `battery` | Pill | Battery cards and profiles |
| `apps` | Cookie4Sided | App and package cards |
| `status` | Cookie12Sided | Neutral, empty and informational states |
| `active` | Sunny | A hero while its feature runs (lit torch) |

The Tools hub derives the shape from the tool's section (`ToolSection.iconShape()`), so a new `ToolEntry` gets the right shape without extra code. Other screens migrate to `AbleIconShapes` when they are next touched.

## 2. Containers

- **One container level.** A card never contains another card, `MetricTile`, `ExpandableRow` or `ListGroup` surface. Inner sections are separated by spacing (`AbleSpacing.lg`) or a divider. Nested containers double the padding and squeeze text to about 20 characters per line (audit §2, §9).
- A hero (`AbleCardStyle.Hero`) is the only emphasized container on a screen.
- Lists of navigation or settings rows use `ListGroup` (connected rows, 2 dp gaps) directly on the screen surface.

## 3. Sub-navigation patterns

| Pattern | Component | When |
|---|---|---|
| Tabs | `PrimaryTabRow` | Parallel views of the same section, each a full page (Battery: Overview / Monitor / Health / Diagnosis) |
| Segmented / connected buttons | `SingleChoiceSegmentedButtonRow`, `ButtonGroup` | Choosing one mode among 2–4 short options that changes the content below (All apps / Background, Torch mode) |
| Filter chips | `FilterChip` (with a menu or a sheet for many values) | Narrowing a list; never for navigation or modes |
| Radio rows | `RadioRow` in a `ListGroup` | A setting with a persistent single choice (theme, retention) |

Rules: one pattern per purpose on a screen; labels never truncate (wrap to a second row of the group instead, as in Torch modes); a filter row is one line, with extra filters in a "Filters" sheet; a result count appears only while a search or filter narrows the list.

## 4. Lists and hubs

- Hub rows are 72 dp minimum: category icon (40 dp), title (`titleMedium`, up to 2 lines), one-line hint, chevron. All rows of a hub have the same height (the tallest title at the current width and font scale).
- On compact windows hub rows are connected (`listGroupItemShape`); on wide windows they flow into columns of at least 320 dp.
- A filter field at the top of a long hub filters on title and hint, ignoring case and accents; no match shows an empty state with "Clear filter".
- List screens whose first result matters (Apps) use `AbleTopLevelScaffold(compactHeader = true)`, a single filter row, and a search action that appears in the top app bar once the field scrolls away. The first result must be visible in the top third of a 1080×2400 screen at font scale 1.0.

## 5. Control hero

For tools with one primary control (Torch, Speed test, Private DNS):

- The hero shows the **state** as its headline ("Off", "On", "Ready to measure", the live phase), not the screen title again.
- Supporting text gives the current mode or context (mode and level, connection).
- The primary action is a full-width button at the bottom of the hero, at least 56 dp tall, with icon and label; destructive/stop actions use the error colors. Labels wrap at large font scales instead of overlapping other content. No FAB in the corner.
- State changes are announced (`liveRegion = Polite` on the state text).

## 6. Motion

- Use `MaterialTheme.motionScheme` specs for component motion (they become `snap()` with reduced motion).
- Reduced motion: `LocalAbleReducedMotion` is true when the system animator duration scale is 0 ("Remove animations"). `AbleTheme` reads it once and updates it only when the setting changes. With it:
  - the motion scheme snaps;
  - the card-to-screen container transform is off (`AbleSharedBounds` renders plain boxes);
  - NavHost transitions are `None`;
  - progress uses `AbleLinearProgress`, which is flat instead of wavy;
  - custom springs (gauges, logo level) snap.
- Wavy progress only for active, ongoing work (tests, scans, downloads); static measurements use flat indicators.

## 7. Navigation bar

- Icon-only floating bar (owner decision); every item has its destination name as the TalkBack label.
- The section that owns the current stack is highlighted on its own screens and on tools opened from it. Settings, Search, Tiles & widgets and Licenses highlight no section.

## 8. Review checklist

- [ ] No raw spacing `dp`; tokens from `AbleSpacing`.
- [ ] No card inside a card.
- [ ] Icon shape from `AbleIconShapes` for the screen's category.
- [ ] Numeric values use an `AbleTypography` metric role.
- [ ] Primary action in the hero or full width at the end of content; nothing floats on the navigation bar.
- [ ] Reduced motion checked (Developer options → Animator duration scale off).
- [ ] Font scale 2.0 checked: no overlap, no truncated mode labels.
- [ ] Italian and English strings in sync.

## Additions for 0.11 (18 December 2026, UX-007)

- **Supporting text on tinted cards:** secondary text takes the card's content colour at reduced emphasis (about 80%), never a fixed `onSurfaceVariant`, so it stays readable on Hero and Tonal cards in both themes.
- **Missing values in metric tiles:** the value is "—"; the reason ("Not recorded", "Not enough data") goes in the small supporting line, never in the large value style.
- **Option rows:** leading icon, title with the "?" right after it, only the switch trailing; summary, status chips and buttons use the full width below. "Recommended" is a pill, not part of the title.
- **Single-choice toggle groups:** labels stay on one line; when one doesn't fit, the group becomes a vertical list of radio rows. Never break a word.
- **Tile grids:** tiles in one grid share one height (labels reserve two lines with `reserveTwoLabelLines`).
- **Long filter sets:** one row of menu chips plus a "Filters" chip with an active count that opens a bottom sheet; active filters show as removable chips; long result lists load in pages.
