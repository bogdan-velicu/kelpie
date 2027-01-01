# ClickGUI styles and themes

The ClickGUI (the "Open ClickGUI" keybind, unbound by default: set it in Controls → Kelpie)
comes in several **styles** (layouts) and any number of **themes** (colours, shapes, effects).
Both are picked inside the GUI and remembered across restarts.

- [Part 1: user guide](#part-1-user-guide)
- [Part 2: theme JSON reference](#part-2-theme-json-reference)
- [Part 3: developer guide (adding a style)](#part-3-developer-guide)
- [Design credits](#design-credits)

---

## Part 1: user guide

### The dock

A small bar at the bottom of the screen is always visible while the GUI is open:

| Button | What it does |
|---|---|
| **Panels / Sidebar / Spotlight** | Switch the style. The active one is filled with the accent colour. |
| **● Theme name** | Left-click: next theme. Right-click: previous theme. |
| **Customize** | Opens the theme editor (click again or press Esc to close it). |

### Styles

| Style | Layout | Mouse |
|---|---|---|
| **Panels** | One floating panel per category (the classic look). Drag a title bar to move a panel; long panels scroll with the wheel. *Reset layout* (next to the search box) re-tiles them. | Left-click: toggle module. Right-click: show settings inline. Middle-click: bind a key. Right-click a title bar (or click its `−`/`+`): collapse. |
| **Sidebar** | One window: categories and the search box on the left, modules in the middle, the selected module's settings on the right. | Left-click a module: show its settings. Click its switch, or right-click the row: toggle. Middle-click: bind. |
| **Spotlight** | A search-first palette: big search box, category chips, one list of modules. | Left-click: toggle. Right-click: show settings inline. Middle-click: bind. Keyboard: ↑/↓ move the highlight, Enter toggles it, → / ← open / close its settings. |

**Search** works the same everywhere: just start typing (no need to click the box). It matches
module names, descriptions, categories and setting names; matching text is underlined in the
accent colour. Esc clears the search (a second Esc closes the GUI).

**Settings** (identical in every style):

| Setting | Interaction |
|---|---|
| On/off | Click the row. |
| Number | Click or drag along the slider. |
| Mode | Left-click: next option. Right-click: previous. |
| Text | Click, type, and press Enter. |
| String list | Click to expand. `×` removes an entry; type in the `+ add` field and press Enter to add one (comma-separated values add several). |
| Keybind | Click, then press a key, or a combo: hold Ctrl / Shift / Alt (either side) and press the key ("Ctrl+Shift+K"). A modifier pressed and released alone is bound by itself. Esc, Backspace or a right-click clears it. Key and modifiers are saved in the Kelpie config (`key::<Module>`, `keymods::<Module>`), not in vanilla Controls. In game the most specific bind wins (Ctrl+K over K while Ctrl is held; K alone still fires with Ctrl held when no Ctrl+K exists), and a press that completes a combo is hidden from vanilla, so Ctrl+Q toggles the module instead of dropping the stack. |

Hover a module or setting for a moment to see its description.

**What is remembered** (per style, so switching styles never scrambles another one): panel
positions, collapsed panels, which modules have their settings open, scroll positions, the selected
category/module (Sidebar) and category chip (Spotlight). It is stored in
`Kelpie/config/kelpie.properties` under `gui::` keys, together with the chosen style
(`gui::style`) and theme (`gui::theme`).

### Picking and editing a theme

Open **Customize**. It has three tabs; every change applies live.

- **Themes & Style**: click a style card or a theme. Each theme row shows a tiny preview of its
  palette and whether it is built in or custom.
- **Colours**: pick a colour on the left, then edit it with the saturation/value square, the hue
  bar and the alpha (transparency) bar, or type a hex value (`#RRGGBB` or `#AARRGGBB`).
- **Layout & Effects**: corner radii, padding, row height, panel width, font scale, header style,
  toggle style, how enabled modules look, shadow, outline, text shadow, whether toggles use the
  accent colour, backdrop dim and blur, and animation speeds.

Footer buttons:

| Button | What it does |
|---|---|
| **Save** | Writes the theme to its file, `Kelpie/themes/<id>.json`. |
| **Save as copy** | Saves your edits as a new theme (e.g. `kelpie-dark-custom.json`), selects it and leaves the original untouched. |
| **Reload folder** | Re-reads every file in `Kelpie/themes/`: hot reload after editing a file by hand. Unsaved edits to the current theme are dropped. Problems in files are listed in the Themes tab. |
| **Reset preset** | (built-in themes only) Restores the preset's original values. |

Unsaved edits are also saved automatically when you close the editor or the GUI. A `•` after the
theme name in the editor's title means there are unsaved edits.

### Built-in presets

| Id | Look |
|---|---|
| `kelpie-dark` | The default: dark sea-green panels, filled teal headers, sea-glass accent bar on enabled modules. |
| `kelpie-light` | Light surfaces, teal headers, dark text, outlines, no text shadow. |
| `midnight-purple` | Deep purple, gradient headers, magenta accent, filled enabled rows, blurred backdrop. |
| `ocean` | Teal/cyan, underlined headers, pill toggles. |
| `monochrome` | Black and white only: near-black panels, white headers with black text, white bar on enabled modules, checkboxes. |
| `high-contrast` | Black and white with yellow, square corners, thick enabled fills, checkboxes, no animation. |
| `terminal` | Green-on-black, square, outlined, minimal headers, checkboxes. |

On first run each preset is written to `<game dir>/Kelpie/themes/`. From then on the file is the
source of truth, so editing `kelpie-dark.json` changes Kelpie Dark. Delete a preset's file to get
the original back on the next start (or use *Reset preset*).

### Making your own theme without touching code

1. Open the folder `<game dir>/Kelpie/themes/` (`.minecraft/Kelpie/themes` for a vanilla launcher).
2. Copy a theme, e.g. `ocean.json` → `my-theme.json`. The file name (without `.json`) is the
   theme's id; use lower-case letters, digits and dashes.
3. Edit it in any text editor: change `"name"` and any values (reference below). Every field is
   optional: anything you delete falls back to the Kelpie Dark value.
4. In the game: **Customize → Reload folder**, then click your theme.

---

## Part 2: theme JSON reference

Colours are strings: `#RRGGBB` (opaque) or `#AARRGGBB` (`AA` = alpha, `00` transparent,
`FF` opaque). A leading `0x` is accepted instead of `#`. Numbers outside their range are clamped;
an unknown key is ignored; a malformed value is skipped and reported in the editor's Themes tab
(the rest of the file still loads).

```json
{
  "name": "Kelpie Dark",
  "author": "Kelpie",
  "colors": {
    "background": "#EE0E1A1E",
    "panel": "#14262B",
    "header": "#17626C",
    "headerText": "#FFFFFF",
    "accent": "#58BDA2",
    "moduleEnabled": "#8EDABF",
    "moduleDisabled": "#9BADB0",
    "text": "#E2EDEB",
    "mutedText": "#83989C",
    "outline": "#274249",
    "hover": "#1CFFFFFF",
    "sliderTrack": "#21383E",
    "sliderFill": "#2B9A90",
    "toggleOff": "#36525A",
    "shadow": "#70000000"
  },
  "layout": {
    "panelRadius": 4,
    "cornerRadius": 3,
    "padding": 5,
    "rowHeight": 14,
    "panelWidth": 112,
    "fontScale": 1.0,
    "headerStyle": "filled",
    "toggleStyle": "switch",
    "enabledStyle": "bar",
    "shadow": true,
    "outline": false,
    "textShadow": true,
    "accentToggles": true
  },
  "backdrop": { "color": "#000000", "dim": 0.45, "blur": false },
  "animation": { "openSpeed": 1.0, "hoverSpeed": 1.0 }
}
```

### Top level

| Key | Type | Meaning |
|---|---|---|
| `name` | string | Shown in the dock and the editor. Defaults to the file name. |
| `author` | string | Shown under the name in the theme list. |

### `colors`

| Key | Used for |
|---|---|
| `background` | Panel bodies, the Sidebar/Spotlight windows, the dock, the editor. |
| `panel` | Secondary surfaces: the settings area, inputs, buttons, cards, tooltips. |
| `header` | Panel and window title bars (and the gradient's start colour). |
| `headerText` | Text on a `filled` or `gradient` header. |
| `accent` | Selection, focus rings, active buttons and chips, search highlight, slider values, enabled-row bar/fill, and toggles when `accentToggles` is true. |
| `moduleEnabled` | Name of an enabled module (and toggles when `accentToggles` is false). |
| `moduleDisabled` | Name of a disabled module. |
| `text` | Regular text: setting names, titles. |
| `mutedText` | Descriptions, counts, hints, placeholders. |
| `outline` | Borders (when `outline` is on), separators, field borders. |
| `hover` | Overlay drawn over a hovered row; use a low alpha, e.g. `#1CFFFFFF`. |
| `sliderTrack` | Empty part of sliders and the scrollbar track. |
| `sliderFill` | Filled part of sliders. |
| `toggleOff` | Switch / checkbox / pill when off. |
| `shadow` | Drop shadow colour (when `shadow` is on). |

### `layout`

| Key | Type | Range | Default | Meaning |
|---|---|---|---|---|
| `panelRadius` | int | 0-10 | 4 | Corner radius of panels and windows, in GUI pixels. |
| `cornerRadius` | int | 0-6 | 3 | Corner radius of controls (rows, buttons, fields, chips). 0 also makes toggles square. |
| `padding` | int | 2-10 | 5 | Inner horizontal padding. |
| `rowHeight` | int | 11-22 | 14 | Height of a module / setting row. |
| `panelWidth` | int | 90-180 | 112 | Width of a Panels-style panel. Press *Reset layout* after a big change. |
| `fontScale` | number | 0.75-1.5 | 1.0 | Text size multiplier. Raise `rowHeight` with it. |
| `headerStyle` | string | `filled`, `gradient`, `underline`, `minimal` | `filled` | `filled`: solid `header` bar. `gradient`: `header` fading into `background`. `underline`: no fill, an accent line under the title. `minimal`: just the title in the accent colour. |
| `toggleStyle` | string | `switch`, `checkbox`, `pill` | `switch` | Look of on/off controls. |
| `enabledStyle` | string | `text`, `fill`, `bar` | `bar` | How an enabled module row stands out: only its text colour, a filled accent row, or an accent bar on the left. |
| `shadow` | bool | | true | Soft drop shadow under panels and windows. |
| `outline` | bool | | false | 1-pixel `outline` border around panels and windows. |
| `textShadow` | bool | | true | Vanilla text shadow. Turn off for light themes. |
| `accentToggles` | bool | | true | Toggles use `accent` (true) or `moduleEnabled` (false) when on. |

### `backdrop`

| Key | Type | Range | Default | Meaning |
|---|---|---|---|---|
| `color` | colour | | `#000000` | Colour laid over the world behind the GUI (its alpha is ignored; see `dim`). |
| `dim` | number | 0-0.9 | 0.45 | Strength of that colour (0 = none). |
| `blur` | bool | | false | Blur the world behind the GUI. Uses the vanilla *Menu Background Blur* strength (Options → Video), so it does nothing if that is 0. |

### `animation`

| Key | Type | Range | Default | Meaning |
|---|---|---|---|---|
| `openSpeed` | number | 0-3 | 1.0 | Fade/slide-in when the GUI opens and panel collapse speed. 0 = instant. |
| `hoverSpeed` | number | 0-3 | 1.0 | Hover highlights, toggle knobs, slider motion. 0 = instant. |

---

## Part 3: developer guide

All code lives in `src/main/java/io/github/bogdanvelicu/kelpie/gui/`:

| File | Role |
|---|---|
| `ClickGuiScreen` | Host screen: backdrop, open animation, input routing, shared search field, keybind capture, dock, editor overlay, tooltips. Handles the 26.2/26.4 render-signature split (both overloads, no `@Override`). |
| `Ui` | Immediate-mode toolkit: themed primitives (rounded rects, text with font scale, shadows), hit regions, clipping, animation. |
| `Widgets` | Shared controls: module row, the full settings editor (`settings`), toggles, sliders, buttons, text fields, scroll views, headers, search matching. |
| `StyleState` | Per-style persisted state (panels, scroll, expanded rows, values). |
| `ThemeEditor` | The Customize overlay. |
| `style/ClickGuiStyle`, `style/StyleRegistry` | The style interface and the list of styles. |
| `style/PanelsStyle`, `SidebarStyle`, `SpotlightStyle` | The built-in styles. |
| `theme/Theme`, `ThemeColor`, `ThemePresets`, `ThemeManager`, `ColorUtil` | Theme model + JSON, presets, file handling. |

Drawing goes through `util/hud/HudCanvas` only (never `GuiGraphicsExtractor` directly), so styles
compile unchanged on both Minecraft versions.

### How a frame works

Styles are immediate-mode. Every frame `ClickGuiScreen` calls `style.render(ui, state, query)`; the
style draws everything and, while drawing, registers clickable rectangles with
`ui.hit(x, y, w, h, tag, (button, mx, my) -> …)` and wheel areas with `ui.scrollHit(…)`. Clicks are
dispatched to the hits of the previous frame, topmost (last registered) first; a handler returns
`true` to consume the click. Hits are clipped to the current `ui.pushClip` area, so rows scrolled
out of view cannot be clicked. To keep receiving the mouse after a click (sliders, dragging), call
`ui.host().beginDrag((mx, my) -> …)` from the click handler.

The `tag` is a stable name ("module:Free Cam", "slider:Auto Experiments/Menu Delay", …). The gametest uses
`ClickGuiScreen.hitRect(tag)` to find and click things, so give every interactive element one.

### Adding a style

1. Create `gui/style/MyStyle.java`:

   ```java
   public final class MyStyle implements ClickGuiStyle {
       @Override public String id() { return "my-style"; }          // config + state key
       @Override public String displayName() { return "Mine"; }     // dock label
       @Override public String description() { return "One line for the picker"; }

       @Override
       public void render(Ui ui, StyleState st, String query) {
           Theme t = ui.t;
           int x = 20, y = 20, w = 200;
           ui.surface(x, y, w, 300, t.panelRadius, ui.col(ThemeColor.BACKGROUND));
           Widgets.header(ui, x, y, w, t.rowHeight + 4, t.panelRadius, "My modules", false);
           Widgets.textField(ui, ui.host().searchField(), x + 4, y + 22, w - 8, t.rowHeight, "Search…", "search");
           int top = y + 26 + t.rowHeight, h = 300 - (top - y) - 4;
           int off = Widgets.beginScroll(ui, st, "list", x, top, w, h);
           int ry = top - off;
           for (Module m : ModuleManager.getModules()) {
               if (!Widgets.matches(m, query)) continue;
               String key = "m:" + m.getName();
               Widgets.moduleRow(ui, m, x + 2, ry, w - 4, t.rowHeight, query,
                       new Widgets.RowOptions(false, true, st.expanded.contains(key), false, true, true),
                       "module:" + m.getName(), (b, mx, my) -> {
                           if (b == 0) m.toggle(); else st.toggleExpanded(key);
                           return true;
                       });
               ry += t.rowHeight;
               if (st.expanded.contains(key)) {
                   ry += Widgets.settings(ui, st, m, x + 4, ry, w - 8); // every setting type + keybind
               }
           }
           Widgets.endScroll(ui, st, "list", x, top, w, h, ry + off - top);
       }
   }
   ```

2. Register it in `StyleRegistry`'s static block: `register(new MyStyle());`. It appears in the
   dock and in the editor's style cards.

Rules of thumb:

- Read every colour and size from the theme (`ui.col(ThemeColor.X)`, `t.rowHeight`, `t.padding`,
  `t.panelRadius`, `t.cornerRadius`) so all themes work with your style.
- Keep clear of the dock: leave `ClickGuiStyle.DOCK_SPACE` pixels at the bottom.
- Put anything that should persist in `StyleState` (`panels`, `scroll`, `expanded`, `values`). It
  is saved after every click and when the GUI closes.
- Use `Widgets.settings` for module settings rather than drawing your own, so new setting types
  only need to be added in one place.
- Optional keyboard support: override `keyPressed(KeyEvent, StyleState, String)`.
- Add your style to `ClickGuiGameTest` (a screenshot and a click or two) and look at the shot.

### Adding a theme field

Add a field to `Theme` and one entry to `Theme.PROPERTIES` (section, key, label, range, getter,
setter). The JSON reader/writer and the editor's *Layout & Effects* tab pick it up automatically.
A new colour is one constant in `ThemeColor` (plus a value in each preset if the default does not
suit it). Document it in Part 2 above.

---

## Design credits

Some ideas were inspired by [LiquidBounce](https://github.com/CCBlueX/LiquidBounce)'s ClickGUI,
looked at for design only. LiquidBounce is GPL-3.0; no code, assets or text were copied, and
everything here was written from scratch for this project. The ideas taken:

- Offering both a floating-panels ClickGUI and a single-window tabbed alternative, selectable by
  the player (here: *Panels* and *Sidebar*).
- A search field that filters modules across all categories, so you never have to know where a
  module lives (here: type anywhere, in every style).
- Showing a module's description when hovering it.
- Remembering panel positions and expanded state between openings.
- Treating the GUI's look as user-replaceable theme data rather than hard-coded values (here:
  plain JSON files with a live in-game editor instead of a web theme).

The Spotlight style, the theme JSON format, the editor and the rendering toolkit are this
project's own design.
