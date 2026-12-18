# Hermes Mobile Design System

## Personal phone edition

The [phone client](docs/personal-hermes.md) takes precedence over the dashboard guidance below for the active Android app. Each bot has one continuing conversation. Launch returns to the selected bot’s last thread. Back reveals the Bots list, the Hermes mark opens settings, and search stays inside the current transcript. The drawer, dashboard, session picker, model controls and permanent tool counters stay out of it.

- **Look.** The style is "Sentence + Ink", chosen by A/B comparison of HTML mockups ([design study](design/Hermes.html), [reference renders](design/reference/)). It follows the system light and dark modes and uses DM Sans throughout, with black ink on white paper that inverts in dark mode. Agent cards stay neutral grey rather than tinted, and the Hermes mark is a dotted sphere drawn in code. Body text is 16 sp on 22 sp lines, bubbles have 20 dp corners and cards 28 dp.
- **Layout.** Outgoing ink bubbles sit on the right at up to 80 percent of the screen width and incoming grey bubbles on the left, while interactive content gets most of the width. Controls are at least 48 dp across, and multiline drafts grow above the keyboard.
- **Copy.** Don't put eyebrow labels or kicker lines above a heading or group when the content already says what it is, and don't add helper or footer notes the screen doesn't need. Write in whole, natural sentences instead of clipped fragments. Keep a label only where it carries meaning, such as a field label, and put anything that is only for screen readers in semantics.
- **Motion.** Use `MaterialTheme.motionScheme` so movement stays calm and consistent. New messages rise and fade in, cards and details expand in place, the header and search field swap with a transition, and controls such as the Watch / Take over switch slide rather than jump. When Android's animator scale is zero, skip decorative motion and keep only what explains a change of state.
- **Activity.** A turn shows a single activity line led by the bot’s working mascot, and tapping it reveals the tools or the live screen. Live voice shows a bar waveform rather than an orb. Questions, risk warnings and real approval requests stay inline, and an approval always shows the original command next to any generated summary.
- **Generated replies.** Hermes's replies render as native content. Choices and fields fill a draft, a screen block opens watch mode on the connected host, and sending, taking control and handing back each need an explicit tap. A generated block can't choose the target, pose as a gateway permission or send a keystroke.
- **Remote screen.** The remote desktop opens in a secure full-window dialog that shows the gateway host. It blocks input until you confirm control, and it keeps a dropped connection distinct from a deliberate handback.

## Scope and sources of truth

This document defines visual and interaction requirements for new or changed UI.
It is not an architecture manual or a claim that every existing screen already
meets every requirement. Flag existing deviations when touching the relevant UI;
do not silently redesign unrelated screens.

- [README.md](README.md): installation and product overview; connection details live in the [wiki](https://github.com/Hy4ri/hermes-mobile/wiki).
- [CONTRIBUTING.md](CONTRIBUTING.md): contribution workflow and verification.
- [AGENTS.md](AGENTS.md): operational rules and architecture conventions.
- [THEMES.md](app/src/main/java/com/m57/hermescontrol/theme/THEMES.md): theme implementation and extension guide.

Kotlin sources are authoritative for implemented token values and component APIs.
Use this document for intent; investigate and report conflicts rather than assuming
that either stale prose or an existing deviation grants permission to change behavior.

## Token source map

Use semantic Kotlin tokens, not copied hex values or a parallel web/CSS token set.
Android layout dimensions use `dp`; text sizes, line heights, and tracking use `sp`.

| Concern | Authoritative source |
| --- | --- |
| Presets and mode selection | [ThemeRegistry.kt](app/src/main/java/com/m57/hermescontrol/theme/ThemeRegistry.kt), [Theme.kt](app/src/main/java/com/m57/hermescontrol/theme/Theme.kt) |
| Material slot mapping | [PaletteTemplate.kt](app/src/main/java/com/m57/hermescontrol/theme/PaletteTemplate.kt) |
| Palette values | [presets/](app/src/main/java/com/m57/hermescontrol/theme/presets/) |
| Semantic status model | [HermesStatusColors.kt](app/src/main/java/com/m57/hermescontrol/theme/HermesStatusColors.kt) |
| Terminal, code, and diff colors | [Color.kt](app/src/main/java/com/m57/hermescontrol/theme/Color.kt) |
| Typography | [Type.kt](app/src/main/java/com/m57/hermescontrol/theme/Type.kt) |
| Spacing and shapes | [Spacing.kt](app/src/main/java/com/m57/hermescontrol/theme/Spacing.kt), [Shapes.kt](app/src/main/java/com/m57/hermescontrol/theme/Shapes.kt) |
| Motion | [Motion.kt](app/src/main/java/com/m57/hermescontrol/theme/Motion.kt) |

## Overview
Hermes Mobile (`com.m57.hermescontrol`) is a native Android client for the Hermes Agent platform. Prioritize useful information density, clear touch interactions, and timely, honest feedback over decorative visual noise. Density must not compromise accessibility.

The visual language adopts applicable Material 3 Expressive components, adapted for developer utilities:
- **Tone**: Technical, focused, utilitarian, crisp.
- **Form Factors**: Verify changed layouts at narrow phone widths and larger window sizes; Navigation 3 alone does not establish adaptive-layout support.
- **Core Principle**: Zero fluff. Fast render cycles, explicit states, flat surfaces, and zero visual ambiguity.

### Material 3 Expressive

`MaterialExpressiveTheme` receives the existing explicit palettes, typography,
shape scale, and Expressive motion scheme. It does not replace those tokens with
baseline Expressive colors or type sizes. Use native components and the shared
adapters in `ui/common/`; do not draw parallel approximations of Material controls.
Compose animations respect the platform's animator duration scale; do not add
independent animation loops.

- **Settings index**: interactive segmented Material list rows group destinations
  with native press-shape feedback, tonal surfaces, and `titleMedium` labels.
  Current-setting summaries, profile-lock visibility, and destinations are unchanged.
- **Chat composer**: standard action buttons use Material's expressive press
  shapes. The primary action changes its outline between voice, send, and stop
  using the theme's fast spatial motion; glyph crossfades use fast effects motion.
  Its gesture-owning container stays composed throughout voice recording.
- **Density**: composer actions have 48dp targets. At narrow widths or enlarged
  system text, the model/reasoning pill gets its own line rather than losing its
  label to fixed action targets. Normal-width chat keeps the single-row toolbar.
  Chat text, message surfaces, global type sizes, B4 scaffolding, dropdowns, and
  the no-FAB rule stay unchanged.
- **Buttons**: filled, tonal, outlined, text, and standard icon actions use shared
  native press-shape adapters. Existing explicit shapes, padding, colors, enabled
  states, callbacks, and tooltips remain owned by the caller. Disabled icon actions
  inherit Material's disabled foreground rather than the enabled tint.
- **Progress**: inline circular and linear progress use native wavy indicators.
  Determinate values stay determinate; unknown-length work stays indeterminate.
  Give linear waves their native height; do not squash or clip them into a thin
  straight-bar slot. Shared full-screen `LoadingState` uses the native morphing
  loading indicator. Existing skeleton loading remains a content placeholder.
- **Choices**: existing single-choice segmented groups use connected native
  `ButtonGroup` / `ToggleButton` shapes and press motion, retaining one real
  selection. Narrow or enlarged-text groups scroll horizontally rather than hide
  options. Unselected choice labels use the existing `onSurface` token because
  native `onSurfaceVariant` misses normal-text contrast on Gruvbox's container.
  Other native state colors are retained. Switches retain native motion and show a decorative check in the
  checked thumb, in addition to their native accessibility state.
- **Other native controls**: sliders retain Material's current thumb, track,
  ticks, stop indicator, ranges, steps, and callbacks. Existing checkboxes, radios,
  chips, tabs, menus, dialogs, sheets, tooltips, and navigation keep their native
  implementations and themed motion. They have no separate Expressive variant
  to substitute in the pinned dependency.
- **Applicability**: do not add carousels without matching content, split buttons
  without a primary-plus-menu action, or floating toolbars without an existing
  job. FAB variants remain prohibited. Broad adoption is not permission to add
  redundant controls, alter the B4 scaffold, or replace the composer gesture owner.

## Colors
The app supports 7 built-in presets (`Default/Slate`, `Monochrome`, `Gruvbox`, `Catppuccin`, `AMOLED`, `Nord`, `Garnet`), plus optional Android 12+ wallpaper theming. `Theme.kt` selects the preset; `PaletteTemplate.kt` maps its colors to Material slots. AMOLED is dark-only; light mode falls back to Default.

1. **Surfaces**:
   - `MaterialTheme.colorScheme.background`: Main canvas and full-bleed chat background.
   - `surface` and `surfaceContainer*`: Use the existing component's semantic surface tier for bars, panels, cards, and sheets.
   - Pair surfaces with their corresponding foreground tokens; do not assume Default Dark values apply to light or dynamic themes.
2. **Accents & Tints**:
   - Primary accent is reserved for interactive controls, user bubbles, selected drawer icons, and active tabs.
   - Selected navigation drawer items MUST tint icons directly to `primary` to prevent low-contrast grey-on-grey visual loss.
3. **Semantic Status Colors (`HermesStatusColors`)**:
   - Access semantic status colors through `LocalHermesStatusColors.current`, including when dynamic Material colors are active. Do not substitute Material accent colors for success/warning/error/info.
   - Pair status colors with icons or labels; color alone is insufficient. AMOLED and custom accents keep Default's semantic palette.
   - Custom theme applies one optional accent, one optional background, and one sent-message bubble style over a preset.
     Background changes the screen and main surface, not raised cards or status colors. Use one inline color editor at a time, keep both mode previews available, and identify which colors were adjusted for contrast in each.
   - Every preset must explicitly define `onErrorContainer`. Apply the accessibility contrast requirements below to the actual foreground/background pair.

## Typography
- **UI Fonts**: `FontFamily.Default`, using Material typography roles. Do not assume a particular system font on every device.
- **Code & Logs**: `FontFamily.Monospace`; do not promise JetBrains Mono or another named face without a bundled font and explicit wiring.
- **Scale Discipline (`Type.kt`)**:
  - Screen titles: `20sp` (`title-large`) with 0.1sp tracking.
  - Card headings: `16sp` (`title-medium`) with 0.15sp tracking.
  - Chat content: `16sp` (`body-large`) with 24sp line-height for readability.
  - Metadata & Subtitles: `14sp` (`body-medium`) or `12sp` (`body-small` / `label-medium`).
  - Hero stats & Display numbers: `44sp` (`display-large`) down to `30sp` (`display-small`).

## Layout
- **Scaffolding (`HermesScaffold`)**:
  - Use the shared scaffold's top bar and supported action slots; do not duplicate its insets or hardcode a parallel top-bar height.
  - **No Floating Action Buttons (FABs)**: Primary triggers live in the top-bar actions or fixed bottom composer docks.
  - **Scaffold Padding Rule**: Do not reapply the supplied `paddingValues` inside the content lambda — the scaffold already handles insets. This includes loading, error, and empty branches. Content-specific spacing is separate from scaffold insets.
- **Spacing Scale (`Spacing.kt`)**:
  - `xs: 2dp`: Hairline gaps, micro dividers.
  - `sm: 6dp`: Default inner padding, icon-to-text gap.
  - `md: 12dp`: Card content, screen edge, section gaps.
  - `lg: 18dp`: Hero spacing, between major sections.
  - `xl: 24dp`: Full-feature spacing, large section break.
  - `xxl: 36dp`: Maximum outer margin.
- **Controls & Navigation**:
  - Horizontal chip bars must be single-row with `horizontalScroll()`. Never stack chips vertically into multi-row wraps.
  - Dropdown pickers take precedence over cycle buttons to ensure all options are discoverable in one tap.

## Elevation & Depth
- **Elevation Language**: Surface luminance layering (`surfaceContainer` tiers) and restrained `dp` borders (`outline` / `outlineVariant`) replace heavy drop shadows.
- **Flat Surface Rule**:
  - Chat background is flat `colorScheme.background`.
  - User message bubbles default to solid primary. The custom theme can use a soft accent tint or a neutral surface instead. All fills stay flat with automatically readable text; status colors and assistant messages are unaffected.
  - Shimmer effects (`StateViews.kt`) are used strictly as animated loading states, never as static background decorations.

## Shapes
- **Corner Radii Hierarchy (`Shapes.kt`)**:
  - `MaterialTheme.shapes.extraSmall`: `4dp`.
  - `MaterialTheme.shapes.small`: `8dp`.
  - `MaterialTheme.shapes.medium`: `12dp`.
  - `MaterialTheme.shapes.large`: `16dp`.
  - `MaterialTheme.shapes.extraLarge`: `28dp`.
  - Use the existing component's shape contract. Square and circular shapes are component choices, not additional `HermesShapes` tokens.

## Components
- **Top App Bar**: Flat surface; reuse `HermesScaffold` and its supported slots instead of duplicating dimensions or controls.
- **Chat Timeline**:
  - **User Bubbles**: Right-aligned, solid primary fill, high-contrast text (`onPrimary`).
  - **Assistant Content**: Preserve the active renderer's layout. Full-bleed prose renders on the chat background; do not force every assistant message into a filled card. Reuse the existing Markdown renderer.
  - **Tool Bubbles**: Expandable rows with tool vector icon, execution state indicator, parameter summary, and full payload bottom sheet.
- **Action & Filter Chips**:
  - Must represent real system state (e.g., active model, selected profile, filter criteria).
  - Active chips: `primaryContainer` fill with `onPrimaryContainer` text/icon.
  - Inactive chips: Use the component's Material surface and foreground tokens.
  - Disabled controls: Use the component's disabled styling and semantics; do not treat a single alpha as a universal contract.
- **Dialogs & Bottom Sheets**:
  - Standard CRUD flows must provide all 4 operations (Create, Read, Update, Delete) with confirmation gates for destructive actions.
  - Every managed resource must have a discoverable navigation surface in the UI.

## Do's and Don'ts

### Do's
- **DO** use vector icons for app-owned controls and status indicators, reusing existing Material icons or project vector assets.
- **DO** use `Icons.AutoMirrored.Filled.*` for directional icons (`ArrowBack`, `Send`, `VolumeUp`, `MenuBook`).
- **DO** verify contrast for the actual foreground/background pairs under the accessibility requirements below.
- **DO** use Android string `<plurals>` for count labels (`1 agent` vs `2 agents`).
- **DO** grey out disabled controls (`enabled = false`) visibly.
- **DO** ensure every created resource has a discoverable UI list or navigation tab.

### Don'ts
- **DON'T** use emoji glyphs as app-owned status icons or controls; use vectors. This does not prohibit emoji in user/assistant messages or other user-authored content.
- **DON'T** use Floating Action Buttons (FABs); anchor actions in top bars or fixed docks.
- **DON'T** apply `Modifier.padding(paddingValues)` inside `HermesScaffold` content lambdas.
- **DON'T** use gradient backgrounds on chat surfaces or message bubbles.
- **DON'T** create multi-layer nested cards or unnecessary decorative borders.
- **DON'T** use cycle buttons where a dropdown menu provides immediate option visibility.

## Accessibility and verification requirements

These are requirements for UI work, not a declaration that the entire app has
passed an accessibility audit.

- **Touch targets**: Interactive targets must be at least `48dp` in each dimension. A smaller visible icon is fine when its actual hit target meets this requirement.
- **Text scaling**: Use `sp` and semantic typography. Exercise larger system font/display sizes; essential labels, values, and actions must remain readable and reachable rather than clipped into fixed-height containers.
- **TalkBack**: Give meaningful images and icon-only actions localized labels. Decorative icons use `contentDescription = null`; avoid announcing the same label twice. Verify focus order and state announcements in the changed flow.
- **RTL**: Use start/end spacing and auto-mirrored directional icons where appropriate. Check Arabic layout, mixed-direction text, and action order; do not mirror non-directional icons arbitrarily.
- **Contrast**: Target at least `4.5:1` for normal text, `3:1` for large text, and `3:1` for meaningful non-text indicators/control boundaries against adjacent colors. This is not a blanket requirement that every decorative container contrast with every other container by `3:1`.
- **Themes**: Check relevant light/dark presets and dynamic colors. Do not rely on color alone to convey selection, failure, or success.
- **Narrow layouts**: Check long localized labels, keyboard-open states, and scrolling at small widths; density must not hide essential actions.

[ThemePaletteTest.kt](app/src/test/java/com/m57/hermescontrol/theme/ThemePaletteTest.kt)
guards normal-text slot pairs, full-bleed prose/header contrast, complete Material
role mapping, registry coverage, fixed-role mode invariance, and theme-mode invariants.
[ThemeComponentContrastTest.kt](app/src/test/java/com/m57/hermescontrol/theme/ThemeComponentContrastTest.kt)
and the instrumented component gallery also guard enabled Material control states.
Those tests are useful but do not establish contrast or accessibility
compliance for every rendered component, alpha blend, or dynamic palette.
Record device/emulator steps and observed results for changed UI; explicitly name
any gate that could not be verified.
