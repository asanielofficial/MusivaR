# Theming instructions

How to give any app this look: web, desktop or mobile, in any toolkit.
Colour values are in [`themes.json`](themes.json). This repository also has ready-made libraries for JUCE, Web, Qt,
.NET, Dear ImGui and egui: see the [root README](../README.md). This document is the specification they follow.

## Use with a coding assistant

Add `spec/THEMING.md` and `spec/themes.json` to the project, then ask:

> Theme this app by following THEMING.md, using the values in themes.json (or use the matching library from this repository). Use semantic tokens only,
> offer Mode, Theme and Color as separate settings, and finish by working through the checklist.

## 1. Rules

- Three built-in themes: **Bevel** (`bevel`), **Gel** (`gel`),
  **Glass** (`glass`). Each has a light and a dark version.
- Three separate settings: **Mode** (light, dark), **Theme** (`bevel`, `gel`, `glass`) and **Color**
  (`default`, `teal`, `green`, `purple`, `red`, `orange`, `graphite`). Default: light, `bevel`, `default`.
- A theme is **colours plus a style**. The style decides how edges and surfaces are drawn.
- Draw controls yourself so each theme matches on every OS.
- Components read tokens by role. Put colour literals only in the theme file and the fixed values in section 4.
- Switching takes effect at once in every open window, without a restart.
- An unknown theme id falls back to `bevel`, keeping the chosen mode.

## 2. Tokens

| Token | Role |
|---|---|
| `face` | Window, dialog, toolbar and button background |
| `window` | Content background: lists, fields, trees |
| `text` | Normal text and glyphs |
| `light` | Inner highlight; scrollbar track; back tabs |
| `shadow` | Inner shade; separators; thin outline of raised areas in `gel` and `glass` |
| `dark` | Outermost 3D shade; button outline in `glass` |
| `edge` | Outermost 3D highlight |
| `border` | Thin outline of fields in `gel` and `glass`; tree lines |
| `selection` | Selected rows, menu highlight, progress and slider fill |
| `selectionText` | Text on `selection` |
| `title1`, `title2` | Title bar gradient, start and end |
| `titleText` | Title bar text |
| `wave` | Data accent, such as an audio waveform |
| `buttonTop`, `buttonBottom` | Button gradient (`gel`, `glass`) |
| `hover` | Hover accent (`gel`, `glass`) |

| Token | bevel light | bevel dark | gel light | gel dark | glass light | glass dark |
|---|---|---|---|---|---|---|
| `face` | #c0c0c0 | #3c3c3c | #ece9d8 | #37352e | #f0f0f0 | #2d2f33 |
| `window` | #ffffff | #1e1e1e | #ffffff | #1f1e1a | #ffffff | #1b1d20 |
| `text` | #000000 | #e4e4e4 | #000000 | #ece9dc | #000000 | #e6e9ee |
| `light` | #dfdfdf | #4a4a4a | #f6f5ee | #45433a | #e8e8e8 | #3a3d42 |
| `shadow` | #808080 | #1a1a1a | #aca899 | #1a1916 | #c8c8c8 | #141517 |
| `dark` | #000000 | #000000 | #716f64 | #8a8674 | #707070 | #7a808a |
| `edge` | #ffffff | #707070 | #ffffff | #5c594d | #ffffff | #50545b |
| `border` | #808080 | #707070 | #7f9db9 | #5d7391 | #abadb3 | #4d525a |
| `selection` | #000080 | #2f62b5 | #316ac5 | #316ac5 | #3399ff | #2f7fd1 |
| `selectionText` | #ffffff | #ffffff | #ffffff | #ffffff | #ffffff | #ffffff |
| `title1` | #000080 | #101850 | #3a93ff | #2468c4 | #d6e6f7 | #45596e |
| `title2` | #1084d0 | #2a5a8a | #0053e1 | #0a2f78 | #a9c4e0 | #232f3d |
| `titleText` | #ffffff | #ffffff | #ffffff | #ffffff | #000000 | #ffffff |
| `wave` | #000080 | #6fb3ff | #316ac5 | #6ea8ff | #2b78c5 | #62b0f5 |
| `buttonTop` | #c0c0c0 | #3c3c3c | #ffffff | #56534a | #f3f3f3 | #4a4e55 |
| `buttonBottom` | #c0c0c0 | #3c3c3c | #e3e1d4 | #3c3a33 | #d2d2d2 | #33363c |
| `hover` | #c0c0c0 | #3c3c3c | #f8b331 | #c98f24 | #3c7fb1 | #4f9fd6 |

Optional tokens override a fixed value from section 4 when a theme sets them: `buttonOutline`, `hoverTop`,
`hoverBottom`, `closeButton`, `titleButton`, `titleGlyph`, `tooltip`, `tooltipText`, `tooltipOutline`.

A palette is **dark** when `sqrt(0.241 r² + 0.691 g² + 0.068 b²) < 0.5` for `face` (channels 0 to 1).

### Color

Color values are under `colours` in `themes.json`. `default` changes nothing. Otherwise, starting from the
palette for the chosen theme and mode:

1. `selection` = the color. `selectionText` = white or black, whichever contrasts more.
   `wave` = the color, or `brighter(color, 0.5)` in dark mode.
2. `strength` = `min(1, 2 × HSB saturation of the color)`.
3. `tint(c)` = the color's hue, saturation `c.saturation × strength`, with HSB brightness adjusted until the
   relative luminance equals that of `c`. If full brightness is still too dark, lower the saturation.
4. Apply `tint` to `title1`, `title2` and `border`. If `titleText` now contrasts less than 3:1 with either
   title color, replace it with white or black.
5. In `gel` and `glass`, also tint the button outline and title buttons; in `glass`, also `hover` and the
   hover gradient. Starting values are the fixed ones in section 4.

## 3. Metrics

Logical pixels (CSS px, pt or dp).

- Font: 13, regular; bold for headings and window titles. the system sans-serif.
- Corner radius: 0 in `bevel`, 3 for raised controls in `gel` and `glass`.
- Title bar 22; tab bar 24; dialog buttons 80 × 24.
- Scrollbar 16 wide, arrow buttons 16, minimum thumb 16.
- Checkbox and radio 13; label starts 20 from the left.
- Settings rows 22 high with a 2 gap; page padding 12 horizontal, 10 vertical.

## 4. Drawing recipes

`darker(c, a)` = `c / (1 + a)` per channel. `brighter(c, a)` = `255 − (255 − c) / (1 + a)`.

### Edges

`bevel` style uses two 1 px rings. Listed as top and left / bottom and right:

| | Outer ring | Inner ring |
|---|---|---|
| Raised | `edge` / `dark` | `light` / `shadow` |
| Sunken | `shadow` / `edge` | `dark` / `light` |

`gel` and `glass` use one 1 px outline: `border` when sunken, `shadow` when raised.

Fields, lists and trees are sunken. Menus, dialogs, window frames and table headers are raised.

### Raised surfaces (buttons, scroll and slider thumbs)

- **bevel:** fill `face`, raised edge. Pressed: same fill, sunken edge. No hover change.
- **gel:** vertical gradient `buttonTop` → `buttonBottom`, outline `#24518f` (dark: `#6d8fc2`).
  Hover adds a 1.5 ring in `hover`, inset 1.5, radius 2.
- **glass:** the same gradient with a glass split: a stop at 48% of `darker(top, 0.03)` and at 52% of
  `brighter(bottom, 0.05)`. Outline `dark`. Hover: outline `hover`, gradient `#eaf6fd` → `#a7d9f5`
  (dark: `#40637f` → `#27465f`).
- **Pressed or toggled on, gel and glass:** top = `darker(buttonBottom, 0.08)`,
  bottom = `darker(buttonTop, 0.08)`. In `glass`, the hover gradient wins while hovering.

### Controls

- **Title bar:** `bevel` fades left to right, the others top to bottom. `glass` adds white over the top half
  (35% opacity, dark 8%). Inactive windows keep 30% of each gradient colour's HSB saturation.
- **Title buttons:** `bevel` uses raised surfaces with `text` glyphs. Otherwise: radius 3, gradient from
  `brighter(base, 0.25)` to `base`, white outline at 80%. Close base: `#e0603c` gel, `#c75050` glass.
  Other buttons: `#2f6fea` gel, `#bdd3ea` glass (dark: `#46627f`). Glyphs are white, except black on
  the minimise and maximise buttons of light `glass`.
- **Checkbox:** `window` fill, sunken edge, `text` tick. **Radio:** `window` circle with a `text` dot;
  ring is `border`, or in `bevel` `shadow` mixed 20% toward `text`. Disabled: tick and label at 50% opacity.
- **Combo box:** sunken `window` field with a raised drop button, 16 wide.
- **Menus:** background `face` in `bevel`, otherwise `window`. Highlight `selection` with `selectionText`.
- **Lists:** background `window`; selected row `selection` with `selectionText`.
- **Tabs:** front tab `face`; back tabs `light` and 3 lower. In `gel` and `glass`, the front or hovered
  tab has a 2 px top stripe (`hover` in gel, `selection` in glass).
- **Scrollbar:** `light` track, raised thumb and arrow buttons.
- **Slider:** sunken `window` track 6 high, `selection` fill up to a raised 11 × 20 thumb.
- **Progress:** sunken `face` trough with `selection` blocks 8 wide, 2 apart, inset 3.
- **Table header:** raised cells; sort arrow in `text` at 55%.
- **Tree:** 9 × 9 box with `border` outline, `window` fill and a `text` plus or minus; connecting lines in `border`.
- **Dialog:** `face`, raised edge, 5 px stripe inset 3 in `title1` (`glass`: `title2`).
- **Tooltip:** light: `#ffffe1` with a black outline. Dark: `window` with a `border` outline.

### Effects: gradients and overlays

The gel and glass looks are built from a base fill plus a few translucent overlays. Their strengths are the
`effects` in `themes.json` (defaults per style) and a theme file may override any of them in its own `effects`
object. All fifteen names are optional; a value left out keeps the style's default. Radii are pixels (0 to 32), the
rest are strengths from 0 to 1. Highlights, glosses, rims and sheens are halved on dark palettes (the window gradient, selection lift, sink, outline, inactive mix and field shade are not).

| Effect | bevel | gel | glass | What it draws |
| --- | --- | --- | --- | --- |
| `radius` | 0 | 3 | 3 | Corner radius of buttons |
| `titleRadius` | 0 | 7 | 6 | Rounded top corners of the caption bar |
| `gloss` | 0 | 0.28 | 0.45 | White overlay on the upper half of buttons. Gel fades out over 55% of the height; glass is a hard edge at 50%. On glass caption bars `gloss` is the upper-half overlay |
| `innerHighlight` | 0 | 0.55 | 0.7 | A 1 px white line just inside the top edge of buttons and caption bars (not on a pressed button) |
| `glow` | 0 | 0.6 | 0.8 | Soft ring in the hover colour around a hovered button, about 6 px wide |
| `titleSheen` | 0 | 0.18 | 0.4 | Gel: a white fade over the top 45% of the caption. Glass: two diagonal reflections, centred at 30% and 70% of the width (the second at 0.6 strength), brightest down the middle |
| `windowSheen` | 0 | 0 | 0.22 | Glass: a white diagonal gradient from the top-left corner of the window body, fading out by 38% of the width |
| `windowGradient` | 0 | 0.03 | 0.06 | The window face lightens by this fraction toward white at the top, reaching the plain face colour at 60% of the height |
| `selectionLift` | 0 | 0.18 | 0.1 | The top of a selection is `brighter(base, selectionLift)` (0: no change) |
| `selectionSink` | 0 | 0.12 | 0.15 | The bottom is `darker(base, selectionSink)` (0: no change) |
| `selectionOutline` | 0 | 0.4 | 0.4 | The 1 px outline is `darker(base, selectionOutline)`; 0 draws none. Inactive selections use 0.625 of it |
| `selectionRim` | 0 | 0.33 | 0.32 | White strength of the top line (gel) or the rim just inside the edge (glass) |
| `selectionGloss` | 0 | 0 | 0.27 | White strength over the upper half of a selection |
| `inactiveSelection` | 0.55 | 0.55 | 0.55 | How far a selection without focus is mixed toward `face` |
| `fieldShade` | 0 | 0.08 | 0.08 | Shadow inside the top edge of lists, fields and menus (times 3.75 on dark palettes, at most 1) |

Draw order for a window: face colour, `windowGradient`, `windowSheen`, then the content. For a button: base gradient,
`gloss`, `innerHighlight`, outline, `glow`. A press removes the highlight and cuts `gloss` to 30%.

### Selection and backgrounds

Selection highlights use the `selection` colour in every style; the effects above decide the look. Every port computes
the same numbers with `selectionLook(palette, active)`, and the JUCE module dumps them for every theme, mode and
colour into `golden.json` so each port can be tested against them:

```
base      = active ? selection : mix(withMultipliedSaturation(selection, 0.3), face, inactiveSelection)
top       = selectionLift > 0 ? brighter(base, selectionLift) : base
bottom    = selectionSink > 0 ? darker(base, selectionSink)   : base
outline   = darker(base, selectionOutline * (active ? 1 : 0.625))     (drawn only if selectionOutline > 0)
rimAlpha  = selectionRim   * (dark palette ? 0.5 : 1)
glossAlpha= selectionGloss * (dark palette ? 0.5 : 1)
```

`mix(a, b, t)` is `a + (b - a) * t` per channel in single precision, rounded to the nearest whole number (halves away
from zero). `darker(c, a)` is `c / (1 + a)` per channel, truncated. Draw: fill a rounded rectangle (corner `radius`,
inset 0.5 px) with the top-to-bottom gradient; add the gloss as white over the upper half; add the rim (glass: a 1 px
rounded line 1 px inside the edge; gel: a 1 px line along the top between the corners); then the outline. With
every strength at 0 the result is a flat fill, which is how bevel looks. The table below gives the defaults' character.

| Style | Selected row, menu item or bar |
| --- | --- |
| bevel | Flat fill |
| gel | Soft gradient, a thin outline and a light line along the top |
| glass | Glossy two-tone with a rim and an outline |

Progress-bar blocks and the filled part of a slider are drawn the same way, so they follow the style too.

**Inactive selection.** A list or window that does not have focus shows its selection muted: `selection` with its
saturation cut to 30% and mixed toward `face` by `inactiveSelection`, drawn in every style with `text` as the text
colour. In gel and glass it keeps the gradient and a lighter outline.

**Tabs.** Bevel tabs are flat with a bevelled edge. In gel and glass the tab has rounded top corners (`radius`); the
front tab is `face` lightened toward the top by `windowGradient` × 6 and carries a 4 px selection bar along its top
edge, the other tabs shade from `light` down 5%, and a hovered tab gets the bar in the inactive colour.

**Checked state.** Gel and glass tick marks use `darker(selection, 0.3)` and the radio dot is a selection gradient
from `brighter(selection, 0.25)` to `darker(selection, 0.3)`. Bevel keeps `text`.

**Backgrounds of lists, fields, combo boxes and menus.** The `window` colour, plus a 6 px shadow just inside the top
edge, black at `fieldShade` (times 3.75 on dark palettes), so the control reads as sunken.
Menus also get a `border` outline and a soft drop shadow in the web version. The window body background is the
`face` colour with the `windowGradient` and `windowSheen` overlays (see Effects).

## 5. Settings and menus

- Save `theme` (string id), `darkMode` (boolean) and `colour` (string id). Load and apply them before the first window appears.
- Menu: **Options > Theme** and **Options > Color** submenus, **Options > Dark Mode** as a checkable item,
  and **Options > Preferences...** (Ctrl+, or Cmd+,).
- Preferences has a **Themes** tab: **Mode** (Light, Dark), then **Theme**, then **Color**, then a live preview showing a
  title bar, a list with one selected row and a button.
- Choosing in Preferences changes only the preview until **OK** or **Apply**. **Cancel** discards.
  Menu choices apply at once.

## 6. Porting to another toolkit

1. Load `themes.json`, or generate constants from it at build time.
2. Map each token to a variable. Keep the names.
3. Write two primitives first: `edge(rect, sunken)` and `raised(rect, pressed, hovered)`.
4. Build every control from those two and the tokens.
5. Add the three settings, the menu and the Themes tab.

| Toolkit | Tokens | Drawing |
|---|---|---|
| Web (any framework) | CSS custom properties, switched by `data-theme` and `data-mode` on `<html>` | CSS, see below |
| Qt | Struct fed into `QPalette` | `QProxyStyle` subclass; style sheets for simple cases |
| .NET (WPF, Avalonia) | One resource dictionary per theme and mode | Control templates |
| SwiftUI | `Theme` struct in the environment | Custom `ButtonStyle`, `ToggleStyle` and so on |
| Android Compose | Data class in a `CompositionLocal` | Own composables or `drawBehind` |
| Immediate-mode (Dear ImGui, egui) | Fill the library's style colours | Custom draw calls for bevels and gradients |

The toolkit mappings are starting points and have not been built or tested.

CSS for the bevel light button and field:

```css
:root[data-theme="bevel"][data-mode="light"] {
  --face: #c0c0c0; --window: #ffffff; --text: #000000; --light: #dfdfdf;
  --shadow: #808080; --dark: #000000; --edge: #ffffff;
}
[data-theme="bevel"] button {
  background: var(--face); color: var(--text); border: 0; border-radius: 0; padding: 4px 16px;
  box-shadow: inset -1px -1px var(--dark), inset 1px 1px var(--edge),
              inset -2px -2px var(--shadow), inset 2px 2px var(--light);
}
[data-theme="bevel"] button:active, [data-theme="bevel"] input {
  box-shadow: inset -1px -1px var(--edge), inset 1px 1px var(--shadow),
              inset -2px -2px var(--light), inset 2px 2px var(--dark);
}
[data-theme="bevel"] input { background: var(--window); color: var(--text); border: 0; padding: 4px; }
```

## 7. Customising

- Let users and projects add themes without editing code: load files shaped like `themes.json`.
- A theme file may name a `base` theme and override only some colours. Validate the whole file before
  applying any of it, and report unknown token names.
- An `accent` colour sets `selection`, picks black or white for `selectionText` by contrast, and sets
  `wave` (`brighter(accent, 0.5)` in dark palettes).
- A theme can carry its own `effects` (see section 4); validate names and ranges like colours.
- Keep font size, typeface, corner radius and scrollbar width as settings next to the palettes.
- A theme needs a light and a dark version. The built-in values in `themes.json` and in `classic_LookAndFeel.h`
  are checked against each other by the module's tests. Every other framework is generated from `themes.json`
  and tested against `golden.json`, the palettes the JUCE module produces for every combination (see the root README).

## 8. Checklist

- [ ] Every Mode, Theme and Color combination renders each control, including disabled, hover and pressed states.
- [ ] Switching updates every open window, menu and dialog at once.
- [ ] All three choices survive a restart; a bad saved id falls back to `bevel` or `default`.
- [ ] No stray colour literals in component code.
- [ ] Custom-drawn content and cached text colours refresh on switch.
- [ ] Keyboard focus is visible. These recipes do not define a focus style, so choose one per project.
- [ ] Text contrast is checked. Below 4.5:1 in the current palettes: glass light selected text (2.9),
      gel light title (3.1 at the top), bevel light title (4.0 at the right end), glass dark selected text (4.1).
