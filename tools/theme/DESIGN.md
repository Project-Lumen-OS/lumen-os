# The Lumen theme

Кратко. Весь внешний вид Lumen OS задаётся в одном файле `tools/theme/tokens.json`: цвета, прозрачность,
размеры и насыщенность шрифта, радиусы углов, отступы, тени, длительности и кривые анимаций, масштаб фокуса, окна
поверх видео. Из него генератор пишет Java-классы `Theme`, `Curves`, `Palette` и цвета для XML. Код приложений берёт
только имена из темы (`Theme.Radius.CARD`, `Theme.Text.TITLE`), а не числа. Проверка `check_theme.py` считает
оставшиеся «сырые» числа в каждом файле и не пускает новые: число может только уменьшаться, пока не станет 0. Карточки
поверх видео (сигнал, источник, уведомления) теперь всегда в полном цвете, система больше не приглушает их до 80 %.
Одна тема на всех моделях: размеры считаются от экрана 1920x1080 и одинаково масштабируются на 1080p и 4K.

## Where things are

| what | file |
|---|---|
| the one source of every value | `tools/theme/tokens.json` |
| generator: `--write` the outputs (also the token table of this file), `--check` they are current | `tools/theme/gen_theme.py` |
| generated tokens (plain Java, host tests use them too) | `apps/core/lumen-ui/src/org/lumen/ui/theme/Theme.java` |
| generated interpolators | `apps/core/lumen-ui/src/org/lumen/ui/theme/Curves.java` |
| generated light / dark colour sets | `apps/core/lumen-ui/src/org/lumen/ui/Palette.java` |
| generated resource colours; an app's own generated values (`xml.outputs` with `values`) | `apps/core/lumen-ui/share/tokens.xml`, e.g. `apps/keyboard/res/values/lumen_theme.xml` |
| applying tokens: design px, Inter at a role, text views, paints, reduced motion | `org.lumen.ui.theme.Ui` |
| overlay windows (never dimmed) | `org.lumen.ui.theme.Overlays`, `OverlayRule`; projector apps: `OverlayHost` |
| a text role (size + weight) | `org.lumen.ui.theme.TextStyle` |
| annotations for token-only fields and parameters | `@ThemeColor`, `@ThemeDimen`, `@ThemeAlpha`, `@ThemeWeight`, `@ThemeMs`, `@ThemeScale` |
| raw value scanner, ratchet check, its baseline | `tools/theme/scan.py`, `tools/theme/check_theme.py`, `tools/theme/baseline.tsv` |
| inventory of every raw value with near-duplicate clusters | `tools/theme/inventory.py` |
| tests | `tools/theme/test/theme_test.py`, `tools/theme/test/mutate.py`, `apps/core/lumen-ui/test/run.sh` (ThemeTest, ThemeApiTest) |
| gates | `tools/release/z9x_gate.sh` section 6, `tools/arch/run_full.sh` (gen_theme, check_theme) |

Outputs carry a GENERATED header: edit `tokens.json`, run `python3 tools/theme/gen_theme.py --write`, never edit an
output by hand (`--check` names an edited output and the gate turns red).

## Units

Every size is a design px of the 1920x1080 interface: 1 real px on the 1080p UI, 2 at the 4K default, 1 dp = 2 design
px. `Ui.px(context, design)` (int, rounded) and `Ui.pxf(context, design)` (float) turn a token into real pixels; a
screen never keeps a scale or a dp helper of its own. Text sizes are design px too and go through `Ui.text` /
`Ui.paint` (`Ui.textSp` / `Ui.sp` for text that follows the user's text size, see rule 4). Durations are ms, alphas are 0..1 floats (two decimals), colours are ARGB ints.

## Rules

1. Take a ROLE (`Theme.Radius.CARD`, `Theme.Space.ROW_GAP`, `Theme.Motion.PANEL`), never a number. A role names where
   a value is used, a step names the value itself. Two screens that mean the same thing use the same role, so changing
   the role changes both. Text, spacing, radius and opacity are roles only: a screen names `Theme.Text.X`,
   `Theme.Space.X`, `Theme.Radius.X`, `Theme.Alpha.X` (white or black at a role's opacity: `Theme.Color.WHITE_<ROLE>`),
   never `Type.T22`, `Weight.MEDIUM`, `Space.S24`, `Radius.R20`, `Alpha.A50` or `Color.WHITE_A20`; those steps only
   build the roles in tokens.json and `check_theme.py` refuses them in code (category `step`). A place whose value
   differs from its role today is a variant of it (`Space.ROW_GAP_SETUP`, `ROLE_PLACE`, its exact value; the stock
   copies `XGIMI`, `EYE_MASK`, `FIT_GUIDE`, `NOTIFY`, `KEYBOARD` are kept exact): ROLES.md proposes the unified value.
   The other kinds (stroke, elevation, motion) still take a step where no role fits.
2. Colours that follow light / dark come from the palette (`LumenTheme.palette(c).panel`); colours that are the same in
   both themes from `Theme.Color`; white or black at an opacity by its alpha role (`Theme.Color.WHITE_MUTED`); a palette
   colour at an opacity with `Palette.alpha(color, Theme.Alpha.X)`. Never `Color.rgb`, `parseColor` or a hex literal.
3. Opacity: a surface is `Theme.Alpha.OPAQUE` unless it is a card over video (`CARD_OVER_VIDEO`, `MENU_CARD`). A greyed
   item is an opaque grey (`Theme.Color.DISABLED_DARK` / `DISABLED_LIGHT`), never an alpha copy of the enabled colour.
4. Text: a role (`Theme.Text.X`, a `TextStyle`) is size, Inter weight, line height and letter spacing in one value;
   one call applies it with a colour: `Ui.text(view, Theme.Text.TITLE, p.text1)`, drawn text
   `Ui.paint(c, Theme.Text.CAPTION, p.text2)` (an existing paint: `Ui.style`), a face alone `Ui.font(c, role)`, a size
   alone `Ui.size(c, role)`, a new text view `Ui.label(c, text, role, colour)`. The face is always Inter
   (`Theme.Type.FAMILY`) through `Inter.of`: no screen builds its own face (`ThemeApiTest`); its optical size follows
   the text size unless the role names one (`opsz`). `Inter.of` reports the weight, so a glyph Inter lacks (Arabic,
   Chinese) falls back at the role's weight. Every place takes its role's value (owner 2026-11-29: one value
   per text role). A text variant (`ROLE_PLACE`, its place and reason in tokens.json) exists only for a stock copy
   (text.exact) or a step the role cannot be: a shrink-to-fit floor or start size (`Text.MENU_LABEL_GAME_FIT_MIN`,
   `MENU_LABEL_QUICK_TILE_MIN`), Home's small shelf hero, the Lumen Info overlay size setting; or a place whose
   role is 30 % or more from its size today and no role of its purpose is closer (it keeps today's size until the owner
   picks a value; `tools/theme/test/text_places_test.py` pins those places); a text that does not
   fit gets room from its layout (wrap, a growing row), never a smaller variant. **One font scale rule**: menus, cards and panels over the picture (fixed boxes) take
   `Ui.text` / `Ui.paint` in real px and never follow the user's text size; a full screen page of reading text
   (Home, Setup, the parental and safe mode pages, the installers, Info, the X50 1.x screens, casting) takes
   `Ui.textSp` / `Ui.label` / `Ui.sp` / `Ui.sizeSp`, which hand the role's size to Android in sp: the same px at font
   scale 1, scaled by Android above and below it (linear at the Android TV text sizes 0.85..1.3; Android 14 bends
   sp only above 1.3). No screen keeps a clamp or a scale of its own. `ThemeApiTest` lists the sp screens.
5. Motion: a duration is a `Theme.Motion` role or `MSxx` step, a curve is a `Curves` constant (one shared instance;
   never `new PathInterpolator`). When the user turned animations off (`Ui.reducedMotion(c)`), moves and scales become a
   `Theme.Motion.REDUCED` fade. The owner's taste is calm: a plain cross-fade before any effect.
6. Focus: a focused element grows by a `Theme.Focus` scale (`CARD` 1.06, `ROW` 1.02); popups start from
   `Theme.Focus.POPUP_FROM`.
7. Windows: an overlay that never takes keys (notice card, signal and source cards, the menu's own overlays) is
   `Overlays.passive(...)` (projector apps: `OverlayHost.passive(c, w, h, gravity)` / `fullscreenPassive(c)`). It is
   never focusable and keeps full colour: trusted when the app holds INTERNAL_SYSTEM_WINDOW, otherwise it takes the
   touches on its own area (`OverlayRule`), because Android draws an untrusted see-through overlay at 0.8 at most. A
   window that takes keys is `Overlays.panel(...)` / `OverlayHost.params(w, h, gravity)`. A window that must cover
   the whole system, status bar and volume UI included (the power curtain), is `Overlays.system(w, h, extra)`
   (TYPE_SYSTEM_OVERLAY, never a key or a touch). No screen builds `WindowManager.LayoutParams` with its own flags.
8. XML reads the colours listed in the `apps/core/lumen-ui/share/tokens.xml` output of tokens.json (`lumen_light_*`,
   `lumen_dark_*`, `z9x_*`, each a token; a layout that needs another one adds its row); a dimension in XML is a raw value, so
   layouts that need theme sizes are built in code or read the size from the theme in code. An app whose XML must
   keep its own names (an AOSP keyboard's key sizes) gets a generated values file: an entry of `xml.outputs` in
   tokens.json with `"values": [[kind, name, token, doc]]` (`dimen` writes design px / 2 as dp, a `Type` size as
   sp; `color` an ARGB token or `light.<field>` / `dark.<field>`), and the layouts read `@dimen/<name>`. The scan
   skips every generated output.
9. Shared APIs annotate what must be a token: a parameter marked `@ThemeColor`, `@ThemeDimen`, `@ThemeAlpha`,
   `@ThemeWeight`, `@ThemeMs` or `@ThemeScale` counts every literal passed to it as a raw value, the theme package's
   own API (`Ui.text`, `Ui.paint`, `Ui.sp`) included. On a field the annotation documents the kind; nothing checks it.
   `Ui.px` / `Ui.pxf` carry none: they also take the geometry of a drawing (reported as `size`).
10. A value that is data, not look (a stock vendor colour code, a QR card, a test pattern), carries a waiver on its
    own line: `// theme: <reason>` in Java, `<!-- theme: <reason> -->` in XML. A waiver without a reason is a bug.
11. One look on every model: no model, family or vendor check picks a value. A model differs only in data
    (`menu.json`, descriptors); the theme is the same for all.

Examples:

```java
// before
card.setCornerRadius(24 * dp);
title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26 * scale);
title.setTypeface(Inter.of(c, 600, 26));
v.animate().alpha(1f).setDuration(280).setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
bg.setColor(0xF216171A);

// after
card.setCornerRadius(Ui.pxf(c, Theme.Radius.OVERLAY_CARD));
Ui.text(title, Theme.Text.OVERLAY_TITLE, look.ink);
v.animate().alpha(1f).setDuration(Theme.Motion.PANEL).setInterpolator(Curves.EMPHASIZED);
bg.setColor(Palette.alpha(p.panel, Theme.Alpha.CARD_OVER_VIDEO));
```

```java
// a passive overlay (never takes keys, full colour)
WindowManager.LayoutParams lp = Overlays.passive(app, MATCH_PARENT, WRAP_CONTENT, 0);
// projector apps go through OverlayHost
host.addStatic(card, OverlayHost.fullscreenPassive(app));
```

## Near-duplicates: one value, one token

The inventory (`tools/theme/inventory.py`) lists clusters of values that look the same on the wall. A migration folds
each cluster into ONE token:

- colours: alpha within 10/255 and every rgb channel within 8 of the most used value of the cluster;
- sizes, radii, strokes, spacing, shadows, durations: within 7 % or 1 unit (whichever is larger) of the most used value;
  alphas, scales and curve points: within 0.02 + 7 %;
- the most used value of the cluster wins; when a role already exists for that use, the role's value wins.

Kept exact (never folded): the stock parity values (`XGIMI_*` roles, `BOOST_*`), colours whose contrast a test checks
(text on the light field, the focus fills, the disabled greys), and the brand blue. A fold changes pixels, so the
branch that folds lists every fold (file, old value, new token, new value) in its parity report next to the before and
after renders, and a visible change the owner did not ask for is undone. A value with no token within the tolerance
gets a new scale step (or role), never a raw number.

## Adding a token

1. Prefer an existing role or step. Add a ROLE when a new kind of use appears (name the use: `OVERLAY_TITLE`, not
   `SIZE_26`), a STEP when only a value is missing.
2. Edit `tools/theme/tokens.json`: a role is `[NAME, value, "where it is used"]` (text roles `[NAME, size, weight,
   doc, {line, track, opsz}]` in `text.roles`; a place that differs from its role today is a `text.variants` row
   `[ROLE_PLACE, ROLE, size, weight, where, {..}]`, in `space` / `radius` / `alpha` / `size` a `variants` row
   `[ROLE_PLACE, ROLE, value, where]`; an alpha role or variant with `{"ladder": ["WHITE", "BLACK"]}` also writes
   `Theme.Color.WHITE_<NAME>`), names in UPPER_SNAKE. The generator refuses a role whose value is off its scale (text sizes, durations), an
   unnamed weight, an alpha with three decimals, a falling scale, a curve without four points and an `expr` role that
   names anything but a `Grid` constant.
3. `python3 tools/theme/gen_theme.py --write`: it rewrites Theme.java, Curves.java, Palette.java, tokens.xml and the
   token table at the end of this file. Two branches that both add tokens resolve only tokens.json and run `--write`.
4. Use it, then `python3 tools/theme/check_theme.py --update` to lock in the lower count.
5. Run `sh apps/core/lumen-ui/test/run.sh`, `python3 tools/theme/test/theme_test.py`,
   `python3 tools/theme/test/mutate.py`, the suites of the changed modules, and record the gates when APKs change.

## How check_theme works

`scan.py` reads every Java file and resource XML under `apps/` and `tools/base_patch/` (not tests, build output,
translations, `strings*.xml`, `AndroidManifest.xml`, assets, libraries or the theme package itself) and reports each
raw UI value with its category. Counted (themed): colour, alpha, text_size, typeface, radius, stroke, spacing,
elevation, motion, curve, scale, window, dimen. Reported only: size (geometry through px()/dp() no style call claims),
tracking (letter spacing, until `TextStyle` carries it), icon_color and icon_motion (a vector icon's own drawing).
`0`, `1` and halving are not values; a `// theme:` waiver keeps a line out. Category `step` (every mode, no
baseline): a numbered step of a migrated kind (text: `Type.T<n>`, `Type.L<n>`, `Type.TRACK<n>`, `Weight.<X>`; spacing
`Space.S<n>`; radius `Radius.R<n>`; opacity `Alpha.A<nn>`, `Color.WHITE_A<nn>`, `Color.BLACK_A<nn>`) in Java outside the
theme package is red; take the role or a variant. A constant named `*_MS` is a time, never
spacing, and a key guard, debounce, focus grace or sound time (`*_GAP_MS`, `*_GUARD_MS`, `AUDIO_FADE_MS`) is not motion.

- `python3 tools/theme/check_theme.py`: the ratchet. Every file must hold exactly its count of
  `tools/theme/baseline.tsv`. More is red (a new raw value). Fewer is red too until `--update` locks the progress in,
  so the baseline can only fall.
- `--update`: rewrite the baseline from the tree (only after a migration lowered counts).
- `--file PATH`: every raw value of one file with the token that replaces it, e.g.
  `QpdStyle.java:27 color #731E50BE -> Theme.Color.MENU_SHADOW_ACCENT`, `spacing 12dp -> Theme.Space.S24 (12dp = 24
  design px)`.
- `--strict`: the end state, red while any raw value is left anywhere (the last step of the migration). One rule,
  `STRICT_EXEMPT` in `check_theme.py`, leaves out `apps/installer/` (Lumen OS Live): a separate public app with
  its own repo and its own `TvFocus` copy, which moves onto the theme together with its next Live release. `--strict`
  lists its files without counting them; the ratchet still holds their counts, so they never gain a raw value.

The gate runs `gen_theme.py --check`, `check_theme.py` and `check_theme.py --strict` (z9x_gate section 6,
`tools/arch/run_full.sh`): no raw value outside the theme, the exempt app held by its baseline row.

## Tokens

The full list with every scale step is `Theme.java`. The table below is written by `gen_theme.py --write`
from tokens.json (every role, every palette field), so it never drifts from the tokens: do not edit it by hand.

<!-- tokens: written by tools/theme/gen_theme.py from tokens.json, everything below this line -->

### Theme.Color (fixed colours, both themes)

| token | ARGB | use |
|---|---|---|
| `WHITE` | #FFFFFFFF | White: text and glyphs on the filled focus, the QR card. |
| `BLACK` | #FF000000 | Black: the video curtain, shadows (with an Alpha step). |
| `LUMEN_BLUE` | #FF3B78E7 | The Lumen accent (owner decision D3): focus fill on the dark menu, progress, selection. |
| `LUMEN_BLUE_PRESSED` | #FF3062BD | The accent while pressed (0.82 of LUMEN_BLUE per channel). |
| `QR_CARD` | #FFFFFFFF | The card under a QR code stays white in both themes: phone cameras read black on white best. |
| `BOOST_A` | #FFFFE07A | Brightness Boost (stock yellow): bar start. |
| `BOOST_B` | #FFFFB300 | Brightness Boost: bar end. |
| `BOOST_KNOB` | #FFFFD24A | Brightness Boost: the slider knob. |
| `BOOST_TEXT` | #FFFFC93A | Brightness Boost: value and label text; the game menu's performance colour; the warning note of the remote buttons page (a key that cannot be given). |
| `BOOST_RING` | #FFFFC21A | Brightness Boost: the frame. |
| `PERF_DARK` | #FF1B1400 | Text on the game menu's performance fill. |
| `MENU_SHADOW_ACCENT` | #731E50BE | The glow under a focused quick menu tile, rgba(30,80,190,.45). |
| `DISABLED_DARK` | #FF616161 | A greyed row on a dark surface: an opaque neutral grey, never a see-through copy. |
| `XGIMI_PANEL` | #EB1C1C1C | The stock XGIMI overlay panel (SystemUI quick panel, VERIFIED). |
| `XGIMI_TILE` | #E5545454 | The stock XGIMI quick panel tile. |
| `XGIMI_NOTIFY` | #FA292929 | The stock XGIMI capsule notifier. |
| `XGIMI_TEXT` | #E5FFFFFF | The stock XGIMI panel: row text. |
| `XGIMI_TEXT_DIM` | #B2FFFFFF | The stock XGIMI panel: tile and value text, the notifier title. |
| `XGIMI_TEXT_FOCUSED` | #E5000000 | The stock XGIMI panel: text on a focused (white) row. |
| `IDLE` | #FF262D38 | 1.x dark look (installers, X50 apps): an unfocused button. |
| `IDLE_TEXT` | #FFA9B2BF | 1.x: text of an unfocused button. |
| `OFF` | #FF1A1E25 | 1.x: a disabled button. |
| `OFF_TEXT` | #FF5D6570 | 1.x: text of a disabled button. |
| `PANEL_1X` | #FF161A21 | 1.x: cards, dialogs, notices. |
| `TITLE_1X` | #FFE6E9EE | 1.x: title text on PANEL_1X. |
| `BODY_1X` | #FFB4BCC8 | 1.x: body text on PANEL_1X. |
| `ART_PLACEHOLDER` | #FF2A2F38 | A Home card whose art has not come yet and that brings no colour of its own. |
| `INK_ON_WHITE` | #FF0E1116 | Text and glyphs on a white pill: the focused hero buttons over art, a focused chip of the dark Home. |
| `FILM_BUTTON_INK` | #FF141A27 | Text on the focused white button of Home's film card (details). |
| `TILE_SHADOW` | #FF101828 | The tint of a Home tile's shadow on the light field (black on the dark field); the focus sets its alpha. |
| `INK_ON_WHITE_QUIET` | #FF5A6170 | Quiet text on a white pill: the device line of a focused input chip of the dark Home. |
| `BANNER_TILE` | #FF2A2520 | The banner Home draws for an app without one, when the app's icon gives no colour: a warm neutral. |
| `NIGHT_BG` | #FF0A0908 | Lumen's warm night page: the screensaver behind its sky, Home's safe mode page (also the ink of its focused button). Text on a focused (light) pill of the projector's night sky page. |
| `PARENTAL_BG` | #FF14110F | The page of the parental PIN and rest screens. |
| `NIGHT_CARD` | #FF221D1A | A card or an idle button on the night page (parental screens, safe mode). |
| `NIGHT_TEXT` | #FFF4EFE6 | Text on the night page and over the screensaver's sky; the name on a banner Home draws; the focused button of the safe mode page. The titles of the projector's night sky page (interface resolution). |
| `NIGHT_SUB` | #FFA79E94 | Quiet text of the parental screens. |
| `NIGHT_BODY` | #FFC9C1B4 | Body text on the night page: the explanation line of Home's safe mode, the projector's night sky page (interface resolution). |
| `NIGHT_DATE` | #FFEADFCF | The screensaver's date line. |
| `NIGHT_FOCUS` | #FFF3E3C3 | The cream focus of the parental screens. |
| `NIGHT_ON_FOCUS` | #FF1B1613 | Text on NIGHT_FOCUS. |
| `TEXT_1X` | #FFE8EAED | 1.x: text on the dark field (Recents; XML z9x_text). |
| `TEXT_DIM_1X` | #FF9AA0A6 | 1.x: quiet text on the dark field (XML z9x_text_dim). |
| `FOCUS_TEXT_1X` | #FF0E0E0F | 1.x: text on a focused (light) pill (XML z9x_focus_text). |
| `SURFACE_1X` | #FF1E232C | 1.x: a card on the dark field (XML z9x_surface). Also under an app's own see-through banner (Home keeps such banners on disk). |
| `SURFACE2_1X` | #FF263041 | 1.x: a raised card or pill on the dark field (XML z9x_surface2). |
| `ACCENT_1X` | #FF8AB4F8 | 1.x: the light blue accent (XML z9x_accent): section headers of the X50 menu. |
| `TEXT_HIGHLIGHT` | #662A5CC4 | Selected text in Home's text fields (XML z9x_text_highlight). |
| `BANNER_END_1X` | #FF1B2A4A | 1.x: the end of the banner gradient Home draws for an app without one (XML z9x_banner_end). |
| `SHEET_1X` | #F2101418 | 1.x: the X50 menu sheet and its cards over the picture. |
| `VALUE_1X` | #FFC9D3DA | 1.x: a row value of the X50 menu. |
| `HAL_WARN_1X` | #FFFFB74D | 1.x: the amber line of the X50 menu when the projector service does not answer. |
| `KEY_HINT_TEXT` | #FFF2F5FA | 1.x: text of the key hint pill at the bottom of the manual focus screen. |
| `KEY_HINT_BG` | #E6121A26 | 1.x: fill of the manual focus key hint pill. |
| `KEY_HINT_EDGE` | #556FB1FF | 1.x: hairline edge of the manual focus key hint pill. |
| `SKY_TOP` | #FF05080D | The night sky page of the projector app (interface resolution): the sky's top. |
| `SKY_MID` | #FF0D1A26 | The night sky page: the sky's middle. |
| `SKY_GROUND` | #FF070A0E | The night sky page: the ground under the sky. |
| `SKY_TEXT_3` | #FF9D9587 | The night sky page: quiet text. |
| `SKY_ACCENT` | #FFF2B26B | The night sky page: the warm accent (the running choice, the countdown). |
| `SKY_ON_LIGHT_2` | #FF3A352E | The night sky page: quiet text on a focused pill. |
| `SKY_LINE` | #66F4EFE6 | The night sky page: the outline of an unfocused pill. |
| `EYE_MASK_DISC` | #FF242424 | The stock eye protection mask (HDNativeUI_MultTof): the disc behind the eye. |
| `EYE_MASK_TITLE` | #FFB3B3B3 | The stock eye protection mask: its title. |
| `EYE_MASK_TEXT` | #FF999999 | The stock eye protection mask: its text. |
| `EYE_MASK_HINT` | #FF808080 | The stock eye protection mask: the key hint at the bottom. |
| `PLAY_CUE` | #E0141414 | The capsule that tells a game started (game mode cue) over the picture. |
| `KEYSTONE_GRID` | #FF8A8A8A | The alignment grid of manual keystone: its field (grey, a white frame dazzles). |
| `KEYSTONE_GRID_LINE` | #FFE6E6E6 | The alignment grid of manual keystone: its lines. |
| `KEYSTONE_EDGE` | #FFFFD000 | Manual keystone: the yellow edge of the corner being moved. |
| `VOICE_BLUE` | #FF4C8DFF | The voice assistant orb: the blue wave and the ring's start. |
| `VOICE_BLUE_CLEAR` | #004C8DFF | The voice assistant orb: the ring's see-through start (the blue at 0). |
| `VOICE_PINK` | #FFFF5E9C | The voice assistant orb: the pink wave. |
| `VOICE_PURPLE` | #FFA86BFF | The voice assistant orb: the purple wave. |
| `VOICE_ORANGE` | #FFFFA24C | The voice assistant orb: the orange wave. |
| `VOICE_GLASS_TOP` | #F51D1D25 | The voice assistant orb: the top of its glass capsule. |
| `VOICE_GLASS_BOTTOM` | #F00A0A0F | The voice assistant orb: the bottom of its glass capsule. |
| `VOICE_PLATE` | #B80C0C10 | The voice assistant: the plate under the live text. |
| `MUTED_1X` | #FF7D8794 | 1.x: quiet text (a hint, an empty list) on the dark page. |
| `GOOD_1X` | #FF5BD68A | 1.x: a done note and its icon (saved). |
| `GOOD_BG_1X` | #FF1F3A2B | 1.x: the pill behind a done note. |
| `TILE_1X` | #FF2C3542 | 1.x: the tile behind an action's icon in a list row. |
| `XGIMI_PAGE` | #FF4A4A4A | The stock grey page of the corner tool (color_bg_pure_2). |
| `STATUS_ON` | #FF34C759 | A row's status dot when the thing is on or connected (green). |
| `HINT_PICTURE_A` | #FF1D2433 | The backdrop of a menu hint picture (projection setup, remote focus key): top left. |
| `HINT_PICTURE_B` | #FF10131A | The backdrop of a menu hint picture: bottom right. |
| `GAME_CHIP_TEXT` | #FFCFE0FF | Text on the blue chip of the game menu card (the signal format). |
| `PERF_FOCUSED` | #FFFFE08A | The game menu's performance colour on a focused preset. |
| `GAME_PILL` | #B80A0A0E | The pill of the game frame counter over the picture. |
| `KEYBOARD_BG` | #FF384248 | Lumen Keyboard (AOSP LeanbackIME look): the keyboard's panel. |
| `KEYBOARD_ACCENT` | #FF30C6B4 | Lumen Keyboard: the suggestions and the enter key's label. |
| `KEYBOARD_VOICE_GUIDE` | #FFCCCCCC | Lumen Keyboard: the guide ring of the voice input level. |
| `BG_1X` | #FF0F1115 | 1.x: the dark page of the in-Live install and the updater (XML z9x_bg). |
| `SURFACE3_1X` | #FF323C4F | 1.x: an idle pill on a raised card (the in-Live install's Google switch; XML z9x_surface3). |
| `OK_1X` | #FF81C995 | 1.x: a passed check or a done step (the in-Live install, the updater). |
| `ERROR_1X` | #FFF28B82 | 1.x: a failed check or an error line (the in-Live install, the updater). |
| `CAUTION_1X` | #FFFDD663 | 1.x: a check that passed with a remark (the in-Live install's details). |
| `UPDATE_WARN` | #FFF6AE2D | The updater's warning line (a firmware part the update cannot check). |
| `INFO_FOCUS` | #FF2B3B5C | Lumen Info: the focused section or row (a dark blue on the dark page). |

Ladders: `Theme.Color.WHITE_Axx` and `BLACK_Axx` = white / black at every `Theme.Alpha` step (`WHITE_A20` = white at .20): they only build the named ones, code takes `Theme.Color.WHITE_<ALPHA ROLE OR VARIANT>`: `WHITE_MUTED`, `WHITE_TRANSPARENT`, `BLACK_TRANSPARENT`, `WHITE_ART`, `WHITE_HAIRLINE`, `WHITE_INK`, `BLACK_SCRIM`, `BLACK_SHADOW`, `WHITE_TINT`, `WHITE_TRACK`, `BLACK_TRACK`, `WHITE_ART_CORNER_DOT`, `WHITE_ART_CORNER_LINE`, `WHITE_ART_EDIT_ICON`, `WHITE_ART_GAME_AIM_ROWS`, `WHITE_ART_GAME_AIM_ROWS_A`, `WHITE_ART_GAME_AIM_ROWS_B`, `WHITE_ART_GAME_AIM_ROWS_FILL`, `WHITE_ART_GAME_FILL`, `WHITE_ART_GAME_GM_OVERLAYS`, `WHITE_ART_GAME_OPTION_ROW`, `WHITE_ART_GAME_T_VALUE`, `WHITE_ART_HOME`, `WHITE_ART_LIST_QPD_STYLE`, `WHITE_ART_LIST_RIGHT`, `WHITE_ART_SHIFT_ARROW`, `WHITE_ART_SHIFT_ARROW_SPENT`, `WHITE_ART_SHIFT_AXIS`, `WHITE_ART_SHIFT_DIGITAL_FILL`, `WHITE_ART_SHIFT_DISC`, `WHITE_ART_SHIFT_DISC_EDGE`, `WHITE_ART_SHIFT_OUTLINE`, `WHITE_ART_SHIFT_PANEL_EDGE`, `WHITE_ART_SHIFT_PANEL_FILL`, `WHITE_ART_SHIFT_TICK_DIM`, `WHITE_ART_TIP_PICTURE_MODES`, `BLACK_ART_TIP_PICTURE_MODES`, `WHITE_ART_TIP_ROOM`, `WHITE_ART_ZOOM_TAB_OFF`, `BLACK_ART_ZOOM_TAB_ON`, `WHITE_GLOW_VOICE_A`, `WHITE_GLOW_VOICE_B`, `WHITE_HAIRLINE_CAST`, `WHITE_HAIRLINE_CUE`, `BLACK_HAIRLINE_FIT_GUIDE`, `WHITE_HAIRLINE_GAME`, `WHITE_HAIRLINE_HOME`, `WHITE_HAIRLINE_POWER`, `WHITE_HAIRLINE_VOICE`, `WHITE_INK_CUE_PLAY_CUE`, `WHITE_INK_CUE_TITLE_PAINT`, `BLACK_INK_FIT_GUIDE`, `WHITE_INK_HOME`, `WHITE_MUTED_AIRPLAY`, `WHITE_MUTED_CAST`, `WHITE_MUTED_CUE`, `WHITE_MUTED_DREAM`, `BLACK_MUTED_FIT_GUIDE_CARD`, `BLACK_MUTED_FIT_GUIDE_DESC`, `WHITE_MUTED_GAME_TILE`, `WHITE_MUTED_GAME_T_SHIFT`, `WHITE_MUTED_HOME_A`, `WHITE_MUTED_HOME_B`, `WHITE_MUTED_HOME_C`, `WHITE_MUTED_HOME_EYEBROW_TEXT`, `WHITE_MUTED_HOME_THEME`, `WHITE_MUTED_HOME_THEME_A`, `WHITE_MUTED_INPUT`, `WHITE_MUTED_MIRACAST`, `WHITE_MUTED_PANEL_TEXT_FOCUSED_DIM`, `BLACK_MUTED_PANEL_TEXT_FOCUSED_DIM`, `WHITE_MUTED_PANEL_THEME`, `WHITE_MUTED_VOICE`, `WHITE_MUTED_X50_HINT`, `WHITE_MUTED_X50_MASK`, `BLACK_SCRIM_FIELD`, `BLACK_SCRIM_FILES_BAR`, `BLACK_SCRIM_GAME_CONFIRM`, `BLACK_SCRIM_GAME_SHADE`, `BLACK_SCRIM_GAME_SHADE_A`, `BLACK_SCRIM_GAME_SHIFT`, `BLACK_SCRIM_HOME_CONTEXT_PANEL`, `BLACK_SCRIM_HOME_D`, `BLACK_SCRIM_HOME_TOP_SCRIM`, `BLACK_SCRIM_POWER_A`, `BLACK_SCRIM_POWER_B`, `BLACK_SCRIM_RECENTS`, `BLACK_SCRIM_SLEEP_A`, `BLACK_SCRIM_SLEEP_B`, `BLACK_SCRIM_UPDATER`, `BLACK_SCRIM_X50`, `BLACK_SHADOW_FILES`, `BLACK_SHADOW_GAME`, `BLACK_SHADOW_HOME_CLOCK`, `BLACK_SHADOW_HOME_META`, `BLACK_SHADOW_HOME_STILL`, `BLACK_SHADOW_HOME_TITLE`, `BLACK_SHADOW_PANEL`, `BLACK_SHADOW_QPD`, `BLACK_SHADOW_SLIDER`, `WHITE_TINT_CAST`, `WHITE_TINT_CUE_A`, `WHITE_TINT_CUE_CHIP_FILL`, `WHITE_TINT_GAME_CHIP`, `WHITE_TINT_HOME_BUTTON_FOCUS`, `WHITE_TINT_HOME_STILL`, `WHITE_TINT_KEYBOARD`, `WHITE_TINT_LANGUAGES`, `WHITE_TINT_OVERLAY_SIGNAL_LOOK`, `WHITE_TINT_X50`, `WHITE_TRACK_CUE`, `WHITE_TRACK_HOME_OFF`, `WHITE_TRACK_HOME_OFF_A`, `WHITE_TRACK_LANGUAGES_SWITCH_FOCUSED`, `WHITE_TRACK_LANGUAGES_SWITCH_OFF`, `WHITE_TRACK_PANEL_SIZE_BAR`, `BLACK_TRACK_PANEL_THEME`, `WHITE_TRACK_PANEL_TRACK`, `WHITE_TRACK_QPD_RAIL_CIRCLE_FOCUSED`, `WHITE_TRACK_QPD_SWITCH_ON_FOCUSED`, `WHITE_TRACK_X50`.

### Palette (follows the light / dark theme: `LumenTheme.palette(context)`)

| field | light | dark | group |
|---|---|---|---|
| `bg` | #FFCFC4B0 | #FF0E1014 | The field |
| `bgGlow` | #FFD8CEBB | #FF161A21 | The field |
| `bgLow` | #FFC5BAA6 | #FF0B0C10 | The field |
| `surface` | #FFDBD2C2 | #FF1B1E25 | Tiles on the field (inputs, setup tiles) and a raised tile |
| `surface2` | #FFE4DDD0 | #FF242830 | Tiles on the field (inputs, setup tiles) and a raised tile |
| `panel` | #FFD6CDBD | #FF1E2128 | Menus, dialogs, the source list, and their line and outline |
| `panelLine` | #FFB8AD99 | #FF2E333C | Menus, dialogs, the source list, and their line and outline |
| `text1` | #FF211C13 | #FFF2F4F7 | Text on the field and on tiles |
| `text2` | #FF463F33 | #FFB9BFC9 | Text on the field and on tiles |
| `text3` | #FF544C3F | #FF8E95A1 | Text on the field and on tiles |
| `ptext1` | #FF211C13 | #FFF2F4F7 | Text on a panel |
| `ptext2` | #FF463F33 | #FFB9BFC9 | Text on a panel |
| `ptext3` | #FF544C3F | #FF8E95A1 | Text on a panel |
| `focus` | #FF211C13 | #FFF2F4F7 | Focused pill or list row fill and its text; a focused row inside a pan |
| `onFocus` | #FFE4DDD0 | #FF0E1014 | Focused pill or list row fill and its text; a focused row inside a pan |
| `pfocus` | #FF2F62D0 | #FFF2F4F7 | Focused pill or list row fill and its text; a focused row inside a pan |
| `onPfocus` | #FFFFFFFF | #FF0E1014 | Focused pill or list row fill and its text; a focused row inside a pan |
| `ring` | #FF2F62D0 | #FFFFFFFF | The focus ring of a card and the gap between card and ring |
| `ringGap` | #FFCFC4B0 | #FF0E1014 | The focus ring of a card and the gap between card and ring |
| `accent` | #FF1D4AA3 | #FF6E9BF2 | Accent on a panel (check mark, link) and on the field |
| `accentOnBg` | #FF1D4AA3 | #FF6E9BF2 | Accent on a panel (check mark, link) and on the field |
| `progress` | #FF3B78E7 | #FFFFFFFF | Progress bar and its track |
| `track` | #66FFFFFF | #4CFFFFFF | Progress bar and its track |
| `error` | #FF962019 | #FFFFB4AB | Error and success on the field and on a panel |
| `errorPanel` | #FF962019 | #FFFFB4AB | Error and success on the field and on a panel |
| `ok` | #FF155A2C | #FF9BE3B0 | Error and success on the field and on a panel |
| `okPanel` | #FF155A2C | #FF9BE3B0 | Error and success on the field and on a panel |
| `shadow` | #421E1810 | #8C000000 | Focus shadow colour, offset and blur (design px) |
| `shadowY` | 18 | 26 | Focus shadow colour, offset and blur (design px) |
| `shadowBlur` | 40 | 56 | Focus shadow colour, offset and blur (design px) |
| `scrim` | #FF0E0B07 | #FF07080A | Scrim over artwork (opaque rgb, apply with an alpha), the brand mark f |
| `markA` | #FF211C13 | #FFF4EFE6 | Scrim over artwork (opaque rgb, apply with an alpha), the brand mark f |
| `markB` | #FF5E5545 | #FFCFC7BA | Scrim over artwork (opaque rgb, apply with an alpha), the brand mark f |
| `markCore` | #FFF2B26B | #FFF2B26B | Scrim over artwork (opaque rgb, apply with an alpha), the brand mark f |
| `word` | #FF211C13 | #FFF4EFE6 | Scrim over artwork (opaque rgb, apply with an alpha), the brand mark f |
| `bannerLine` | #14000000 | #1AFFFFFF | Hairline around app banners, the header pill, the active nav item and  |
| `pill` | #0F211C13 | #21FFFFFF | Hairline around app banners, the header pill, the active nav item and  |
| `navActive` | #14211C13 | #2EFFFFFF | Hairline around app banners, the header pill, the active nav item and  |
| `navText` | #FF463F33 | #C7FFFFFF | Hairline around app banners, the header pill, the active nav item and  |
| `navActiveText` | #FF211C13 | #FFFFFFFF | Hairline around app banners, the header pill, the active nav item and  |
| `focusRing` | #FF2F62D0 | #FF3B78E7 | The focus ring every focusable of Home and the quick menu wears (Lumen |
| `warn` | #FF754400 | #FFF2B544 | The focus ring every focusable of Home and the quick menu wears (Lumen |
| `elevation` | #1C1E1810 | #00000000 | The focus ring every focusable of Home and the quick menu wears (Lumen |
| `focusFill` | #FF2F62D0 | #FF3B78E7 | The filled focus of the quick menu (a focused tile, popup row, rail it |
| `menuPanel` | panel @ 0.97 | #F016171A | The quick menu of layout D (qp_design/proto_d3 |
| `menuTile` | surface | #FF34353A | The quick menu of layout D (qp_design/proto_d3 |
| `menuTileHi` | surface2 | #FF3E3F45 | The quick menu of layout D (qp_design/proto_d3 |
| `menuInk` | ptext1 | #FFF4F4F6 | The quick menu of layout D (qp_design/proto_d3 |
| `menuMute` | ptext1 @ 0.68 | #8FF4F4F6 | The quick menu of layout D (qp_design/proto_d3 |
| `menuTrack` | ptext1 @ 0.14 | #24FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuRing` | focusRing | #D9FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuDotOff` | ptext1 @ 0.45 | #73FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuSwitchOff` | ptext1 @ 0.2 | #33FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuDivider` | ptext1 @ 0.08 | #14FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuRowTrack` | ptext1 @ 0.2 | #33FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuRailCircle` | ptext1 @ 0.08 | #14FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuRailCurrent` | ptext1 @ 0.06 | #14FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuIcon` | ptext1 | #FFFFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuFill` | ptext1 | #FFFFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuSelected` | focusRing | #FF8FB4FF | The quick menu of layout D (qp_design/proto_d3 |
| `menuFaint` | ptext1 @ 0.4 | #57F4F4F6 | The quick menu of layout D (qp_design/proto_d3 |
| `menuAccent` | focusFill | focusFill | The quick menu of layout D (qp_design/proto_d3 |
| `menuValueFocused` | #E0FFFFFF | #D1FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuRowValueFocused` | #E0FFFFFF | #D9FFFFFF | The quick menu of layout D (qp_design/proto_d3 |
| `menuDisabled` | #FF828282 | #FF616161 | The quick menu of layout D (qp_design/proto_d3 |

XML: the colours listed in the `apps/core/lumen-ui/share/tokens.xml` output of tokens.json (`lumen_light_*`, `lumen_dark_*`, `z9x_*`), each one a token; a layout that needs another colour adds its row.

### Theme.Alpha (opacity)

| role | variant of | value | use |
|---|---|---|---|
| `OPAQUE` |  | 1 | A surface that never shows what is under it. |
| `CARD_OVER_VIDEO` |  | 0.95 | A card over video (signal card, source card, the input cards): a little see-through. |
| `MENU_CARD` |  | 0.94 | The quick menu card over video (layout D). |
| `MUTED` |  | 0.68 | Quiet text drawn with ink at an opacity: a second line, a hint, a caption (4.5:1 on the light menu card). |
| `TRANSPARENT` |  | 0 | Fully see-through (the start or end of a fade). |
| `ART` |  | 0.2 | An illustration or a painted picture (hint pictures, the voice orb, the sky). |
| `DIM` |  | 0.6 | An element dimmed: busy, not allowed, lost, not the current page. |
| `FADED` |  | 0.05 | Below this opacity a view counts as faded out (Home's hit test). |
| `GLOW` |  | 0.6 | A glow, a light or a shimmer. |
| `HAIRLINE` |  | 0.1 | A line, outline, stroke or grid. |
| `INK` |  | 0.92 | Text, a glyph or a ring drawn white or ink at an opacity (over art, a dark card, the game menu). |
| `SCRIM` |  | 0.55 | A dim layer under a sheet, a prompt, a dialog or over art under text. |
| `SHADOW` |  | 0.55 | A shadow colour. |
| `SURFACE` |  | 0.98 | A see-through page, panel or card: a little of what is under it shows. |
| `TINT` |  | 0.12 | A light fill of a colour behind an item: picked, selected, a chip, a status pill, an idle button. |
| `TRACK` |  | 0.3 | The off part of a switch, slider, bar or ring. |
| `ART_CORNER_DOT` | `ART` | 0.8 | CornerView:28 |
| `ART_CORNER_LINE` | `ART` | 0.6 | CornerView:28 |
| `ART_EDIT_ICON` | `ART` | 0.25 | QuickEditSheet:500 |
| `ART_EDIT_PREVIEW` | `ART` | 0.42 | QuickEditSheet:406,423 |
| `ART_GAME_AIM_ROWS` | `ART` | 0.06 | GmView:958 |
| `ART_GAME_AIM_ROWS_A` | `ART` | 0.55 | GmView:960 |
| `ART_GAME_AIM_ROWS_B` | `ART` | 0.95 | GmView:939 |
| `ART_GAME_AIM_ROWS_FILL` | `ART` | 0.75 | GmView:977 |
| `ART_GAME_FILL` | `ART` | 0.08 | GmView:986 |
| `ART_GAME_GM_OVERLAYS` | `ART` | 0.5 | GmOverlays:57 |
| `ART_GAME_OPTION_ROW` | `ART` | 0.45 | GmView:909 |
| `ART_GAME_T_VALUE` | `ART` | 0.85 | GmView:997,1000 |
| `ART_HOME` | `ART` | 0.18 | DetailsView:141 |
| `ART_KEYSTONE` | `ART` | 0.35 | AkWarpView:239 |
| `ART_LIST_QPD_STYLE` | `ART` | 0.5 | QpdRowFrame:626 |
| `ART_LIST_RIGHT` | `ART` | 0.35 | QpdRowFrame:626 |
| `ART_SETUP` | `ART` | 0.85 | GridArt:24 |
| `ART_SHIFT_ARROW` | `ART` | 0.9 | ShiftRangeView:28 |
| `ART_SHIFT_ARROW_SPENT` | `ART` | 0.25 | ShiftRangeView:28 |
| `ART_SHIFT_AXIS` | `ART` | 0.35 | ShiftRangeView:27 |
| `ART_SHIFT_DIGITAL_FILL` | `ART` | 0.16 | ShiftRangeView:42 |
| `ART_SHIFT_DISC` | `ART` | 0.08 | ShiftRangeView:41 |
| `ART_SHIFT_DISC_EDGE` | `ART` | 0.35 | ShiftRangeView:41 |
| `ART_SHIFT_OUTLINE` | `ART` | 0.4 | ShiftRangeView:27 |
| `ART_SHIFT_PANEL_EDGE` | `ART` | 0.6 | ShiftRangeView:42 |
| `ART_SHIFT_PANEL_FILL` | `ART` | 0.08 | ShiftRangeView:42 |
| `ART_SHIFT_PIC_FILL` | `ART` | 0.18 | ShiftRangeView:28 |
| `ART_SHIFT_TICK_DIM` | `ART` | 0.3 | ShiftRangeView:27 |
| `ART_SHIFT_UNKNOWN` | `ART` | 0.5 | ShiftRangeView:195 |
| `ART_TIP_PICTURE_MODES` | `ART` | 0.4 | QpdTip:32,194 |
| `ART_TIP_ROOM` | `ART` | 0.08 | QpdTip:31 |
| `ART_VOICE_WAVES` | `ART` | 0.3 | OrbView:346 |
| `ART_VOICE_WAVES_A` | `ART` | 0.5 | OrbView:346 |
| `ART_VOICE_WAVES_B` | `ART` | 0.85 | OrbView:338 |
| `ART_ZOOM_TAB_OFF` | `ART` | 0.5 | ZoomStage:50 |
| `ART_ZOOM_TAB_ON` | `ART` | 0.9 | ZoomStage:49 |
| `CARD_OVER_VIDEO_INFO` | `CARD_OVER_VIDEO` | 0.8 | OverlayView:38 |
| `CARD_OVER_VIDEO_INPUT` | `CARD_OVER_VIDEO` | 0.9 | BrandCard:64, PlugTipWindow:173 |
| `DIM_KEYBOARD` | `DIM` | 0.1 | RecognizerView:225 (kept exact) |
| `DIM_REMOTE` | `DIM` | 0.25 | RemotePrompt:329 |
| `DIM_SETUP_BUSY` | `DIM` | 0.45 | Pill:56, Row:149, Tile:65 |
| `DIM_SETUP_LOST` | `DIM` | 0.55 | RemoteArt:68 |
| `DIM_SKY` | `DIM` | 0.45 | SkyDreamService:47 |
| `DIM_TILE` | `DIM` | 0.4 | QpdTile:142 |
| `DIM_X50` | `DIM` | 0.5 | MenuActivity:769 |
| `GLOW_HOME_SHOWCASE` | `GLOW` | 0.08 | TileView:285 |
| `GLOW_HOME_SHOWCASE_A` | `GLOW` | 0.14 | TileView:285 |
| `GLOW_HOME_SHOWCASE_B` | `GLOW` | 0.22 | TileView:286 |
| `GLOW_HOME_SHOWCASE_C` | `GLOW` | 0.28 | TileView:285 |
| `GLOW_HOME_SHOWCASE_D` | `GLOW` | 0.3 | TileView:286 |
| `GLOW_HOME_SHOWCASE_E` | `GLOW` | 0.5 | TileView:286 |
| `GLOW_HOME_SHOWCASE_F` | `GLOW` | 0.55 | TileView:286 |
| `GLOW_VOICE_A` | `GLOW` | 0.15 | OrbView:70 |
| `GLOW_VOICE_B` | `GLOW` | 0.8 | OrbView:74 |
| `HAIRLINE_CAST` | `HAIRLINE` | 0.2 | PromptOverlay:192 |
| `HAIRLINE_CUE` | `HAIRLINE` | 0.12 | PlayCueView:138 |
| `HAIRLINE_FIT_GUIDE` | `HAIRLINE` | 0.4 | CurtainAlignOverlay:165,184 (kept exact) |
| `HAIRLINE_GAME` | `HAIRLINE` | 0.5 | GmView:581 |
| `HAIRLINE_HOME` | `HAIRLINE` | 0.07 | TileView:483 |
| `HAIRLINE_POWER` | `HAIRLINE` | 0.14 | RoundTile:63 |
| `HAIRLINE_SETUP_FIELD_LINE` | `HAIRLINE` | 0.8 | Ui:78 |
| `HAIRLINE_SETUP_GRID_ART` | `HAIRLINE` | 0.07 | GridArt:22 |
| `HAIRLINE_SETUP_LINE` | `HAIRLINE` | 0.14 | Ui:75 |
| `HAIRLINE_SETUP_THEME_PREVIEW` | `HAIRLINE` | 0.35 | ThemePreview:42 |
| `HAIRLINE_VOICE` | `HAIRLINE` | 0.2 | OrbView:100 |
| `INK_CUE_PLAY_CUE` | `INK` | 0.85 | PlayCueView:140 |
| `INK_CUE_TITLE_PAINT` | `INK` | 0.95 | PlayCueView:142 |
| `INK_FIT_GUIDE` | `INK` | 0.9 | CurtainAlignOverlay:126 (kept exact) |
| `INK_HOME` | `INK` | 0.9 | TileView:383,450 |
| `MUTED_AIRPLAY` | `MUTED` | 0.7 | MirrorActivity:403 |
| `MUTED_CAST` | `MUTED` | 0.8 | PromptOverlay:203 |
| `MUTED_CUE` | `MUTED` | 0.8 | PlayCueView:143 |
| `MUTED_DREAM` | `MUTED` | 0.55 | ClockView:83,84 |
| `MUTED_FIT_GUIDE_CARD` | `MUTED` | 0.4 | CurtainAlignOverlay:132 (kept exact) |
| `MUTED_FIT_GUIDE_DESC` | `MUTED` | 0.5 | CurtainAlignOverlay:130 (kept exact) |
| `MUTED_GAME_CHIP` | `MUTED` | 0.86 | GmView:83,99,525 |
| `MUTED_GAME_TILE` | `MUTED` | 0.85 | GmView:675 |
| `MUTED_GAME_T_POP_DESC` | `MUTED` | 0.74 | GmView:92,96 |
| `MUTED_GAME_T_SHIFT` | `MUTED` | 0.65 | GmView:100 |
| `MUTED_HOME_A` | `MUTED` | 0.82 | ShelfView:182 |
| `MUTED_HOME_B` | `MUTED` | 0.88 | ShelfView:181 |
| `MUTED_HOME_C` | `MUTED` | 0.9 | StatusView:62 |
| `MUTED_HOME_EYEBROW_TEXT` | `MUTED` | 0.45 | ShelfView:212 |
| `MUTED_HOME_THEME` | `MUTED` | 0.6 | DetailsView:100 |
| `MUTED_HOME_THEME_A` | `MUTED` | 0.84 | DetailsView:92,93 |
| `MUTED_INPUT` | `MUTED` | 0.7 | BrandCard:105 |
| `MUTED_LANGUAGES` | `MUTED` | 0.7 | LanguagesActivity:42 |
| `MUTED_MIRACAST` | `MUTED` | 0.8 | MirrorActivity:42 |
| `MUTED_PANE` | `MUTED` | 0.72 | PaneStyle:46 |
| `MUTED_PANEL_TEXT_FOCUSED_DIM` | `MUTED` | 0.6 | Theme:58,67 |
| `MUTED_PANEL_THEME` | `MUTED` | 0.5 | Theme:54 |
| `MUTED_SETUP` | `MUTED` | 0.75 | Ui:130 |
| `MUTED_SKY` | `MUTED` | 0.78 | SkyDreamService:44 |
| `MUTED_VOICE` | `MUTED` | 0.6 | OrbView:111,272 |
| `MUTED_X50_HINT` | `MUTED` | 0.7 | FocusActivity:162 |
| `MUTED_X50_HINT_A` | `MUTED` | 0.75 | LensActivity:124,132, LensMemoryActivity:84, MoveActivity:97,100 +1 |
| `MUTED_X50_MASK` | `MUTED` | 0.78 | SubtitleMaskActivity:185 |
| `SCRIM_FIELD` | `SCRIM` | 0.45 | TextEditActivity:41 |
| `SCRIM_FILES_A` | `SCRIM` | 0.45 | Sheet:69 |
| `SCRIM_FILES_BAR` | `SCRIM` | 0.6 | PlayerActivity:91 |
| `SCRIM_GAME_CONFIRM` | `SCRIM` | 0.4 | GmView:1007 |
| `SCRIM_GAME_SHADE` | `SCRIM` | 0.35 | GmView:409 |
| `SCRIM_GAME_SHADE_A` | `SCRIM` | 0.72 | GmView:409 |
| `SCRIM_GAME_SHIFT` | `SCRIM` | 0.5 | GmView:1056 |
| `SCRIM_HOME_A` | `SCRIM` | 0.12 | BackdropView:53 |
| `SCRIM_HOME_B` | `SCRIM` | 0.2 | BackdropView:55 |
| `SCRIM_HOME_C` | `SCRIM` | 0.35 | BackdropView:55 |
| `SCRIM_HOME_CONTEXT_PANEL` | `SCRIM` | 0.4 | ContextPanel:50 |
| `SCRIM_HOME_D` | `SCRIM` | 0.5 | TileView:409 |
| `SCRIM_HOME_E` | `SCRIM` | 0.62 | BackdropView:55 |
| `SCRIM_HOME_F` | `SCRIM` | 0.8 | BackdropView:53 |
| `SCRIM_HOME_FADE_MID_DARK` | `SCRIM` | 0.78 | BackdropView:58 |
| `SCRIM_HOME_FADE_MID_LIGHT` | `SCRIM` | 0.66 | BackdropView:58 |
| `SCRIM_HOME_TOP_SCRIM` | `SCRIM` | 0.42 | BackdropView:57 |
| `SCRIM_HOME_VEIL_PAINT` | `SCRIM` | 0.92 | BackdropView:181, DetailsView:88 |
| `SCRIM_POWER_A` | `SCRIM` | 0.7 | RoundTilePanel:205 |
| `SCRIM_POWER_B` | `SCRIM` | 0.85 | RoundTilePanel:205 |
| `SCRIM_RECENTS` | `SCRIM` | 0.88 | RecentsView:68 |
| `SCRIM_SETUP` | `SCRIM` | 0.6 | Sheet:30 |
| `SCRIM_SKY_SCRIM` | `SCRIM` | 0.22 | SkyView:308 |
| `SCRIM_SKY_SCRIM_A` | `SCRIM` | 0.8 | SkyView:308 |
| `SCRIM_SKY_SCRIM_B` | `SCRIM` | 0.94 | SkyView:308 |
| `SCRIM_SLEEP_A` | `SCRIM` | 0.7 | HbSleepTimerPanel:89 |
| `SCRIM_SLEEP_B` | `SCRIM` | 0.85 | HbSleepTimerPanel:89 |
| `SCRIM_UPDATER` | `SCRIM` | 0.6 | NoticeActivity:30 |
| `SCRIM_WALL_INTRO` | `SCRIM` | 0.72 | WallColorWindows:70 |
| `SCRIM_WALL_SAVE_ASK` | `SCRIM` | 0.5 | WallColorWindows:174 |
| `SCRIM_X50` | `SCRIM` | 0.56 | SubtitleMaskActivity:173 |
| `SHADOW_FILES` | `SHADOW` | 0.8 | PhotoActivity:79 |
| `SHADOW_GAME` | `SHADOW` | 0.8 | GmOverlays:156 |
| `SHADOW_HOME_CLOCK` | `SHADOW` | 0.35 | StatusView:71,72 |
| `SHADOW_HOME_META` | `SHADOW` | 0.2 | ShelfView:195 |
| `SHADOW_HOME_STILL` | `SHADOW` | 0.45 | BackdropView:293 |
| `SHADOW_HOME_TITLE` | `SHADOW` | 0.25 | ShelfView:194 |
| `SHADOW_PANEL` | `SHADOW` | 0.8 | LensMode:392 |
| `SHADOW_QPD` | `SHADOW` | 0.3 | QpdStyle:34 |
| `SHADOW_SLIDER` | `SHADOW` | 0.35 | QpdSliderRow:67 |
| `SURFACE_SETUP` | `SURFACE` | 0.92 | SetupActivity:545 |
| `TINT_CAST` | `TINT` | 0.2 | PromptOverlay:224 |
| `TINT_CUE_A` | `TINT` | 0.18 | PlayCueView:202 |
| `TINT_CUE_CHIP_FILL` | `TINT` | 0.14 | PlayCueView:83 |
| `TINT_FILES` | `TINT` | 0.16 | FilesActivity:767 |
| `TINT_GAME_CHIP` | `TINT` | 0.08 | GmView:524,1026 |
| `TINT_GAME_CHIP_A` | `TINT` | 0.22 | GmView:524 |
| `TINT_GAME_FILL` | `TINT` | 0.16 | GmView:524,919 |
| `TINT_HOME_A` | `TINT` | 0.08 | SearchActivity:836 |
| `TINT_HOME_B` | `TINT` | 0.25 | SearchActivity:833 |
| `TINT_HOME_BUTTON_FOCUS` | `TINT` | 0.16 | ShelfView:278 |
| `TINT_HOME_FACE` | `TINT` | 0.22 | TileView:475 |
| `TINT_HOME_STILL` | `TINT` | 0.28 | BackdropView:306, TileView:462 |
| `TINT_KEYBOARD` | `TINT` | 0.4 | BitmapSoundLevelView:96 (kept exact) |
| `TINT_KEYS` | `TINT` | 0.2 | KeyBindView:155 |
| `TINT_LANGUAGES` | `TINT` | 0.08 | LanguagesActivity:165 |
| `TINT_OVERLAY_SIGNAL_LOOK` | `TINT` | 0.1 | SignalLook:22 |
| `TINT_OVERLAY_WARN_BG` | `TINT` | 0.14 | SignalLook:29 |
| `TINT_SETUP_FIELD` | `TINT` | 0.4 | Field:39 |
| `TINT_SETUP_LIST` | `TINT` | 0.06 | NetworkStep:356 |
| `TINT_X50` | `TINT` | 0.2 | LensMemoryActivity:251 |
| `TRACK_CUE` | `TRACK` | 0.15 | PlayCueView:139 |
| `TRACK_HOME_A` | `TRACK` | 0.14 | ShelfView:396 |
| `TRACK_HOME_OFF` | `TRACK` | 0.28 | ShelfView:369,396 |
| `TRACK_HOME_OFF_A` | `TRACK` | 0.45 | ShelfView:369 |
| `TRACK_HOME_SWITCH` | `TRACK` | 0.16 | ListPanel:620 |
| `TRACK_HOME_SWITCH_A` | `TRACK` | 0.6 | ListPanel:626 |
| `TRACK_HOME_SWITCH_B` | `TRACK` | 0.85 | ListPanel:627 |
| `TRACK_HOME_TRACK` | `TRACK` | 0.2 | ListPanel:620 |
| `TRACK_LANGUAGES_SWITCH_FOCUSED` | `TRACK` | 0.95 | LanguagesActivity:44 |
| `TRACK_LANGUAGES_SWITCH_OFF` | `TRACK` | 0.55 | LanguagesActivity:45 |
| `TRACK_PANEL_SIZE_BAR` | `TRACK` | 0.25 | OpticalZoomPanel:624 |
| `TRACK_PANEL_THEME` | `TRACK` | 0.15 | Theme:63 |
| `TRACK_PANEL_TRACK` | `TRACK` | 0.2 | Theme:62 |
| `TRACK_PANE_KNOB` | `TRACK` | 0.6 | PaneRow:178 |
| `TRACK_PANE_TRACK` | `TRACK` | 0.25 | PaneRow:177 |
| `TRACK_QPD_RAIL_CIRCLE_FOCUSED` | `TRACK` | 0.2 | QpdStyle:35 |
| `TRACK_QPD_SWITCH_ON_FOCUSED` | `TRACK` | 0.95 | QpdStyle:33 |
| `TRACK_X50` | `TRACK` | 0.28 | ColorUniformityView:40 |

Steps `A03` .. `A98`: 0, 0.05, 0.06, 0.07, 0.08, 0.1, 0.12, 0.14, 0.15, 0.16, 0.18, 0.2, 0.22, 0.25, 0.28, 0.3, 0.35, 0.4, 0.42, 0.45, 0.5, 0.55, 0.56, 0.6, 0.62, 0.65, 0.66, 0.68, 0.7, 0.72, 0.74, 0.75, 0.78, 0.8, 0.82, 0.84, 0.85, 0.86, 0.88, 0.9, 0.92, 0.94, 0.95, 0.96, 0.98. Code takes a role or a variant, never a step (check_theme, category step); a named white / black is `Theme.Color.WHITE_<NAME>` (an alpha role or variant with a `ladder`).

### Theme.Text (text roles), Theme.Type and Theme.Weight (their steps)

Family `Theme.Type.FAMILY` = `fonts/InterVariable.ttf`. A text role is one `TextStyle` (`Text.X`): size, Inter weight, line height and letter spacing. Code takes a role; the steps below only build the roles. A variant (`ROLE_PLACE`) is a stock copy (text.exact) or a step the role cannot be: a shrink-to-fit floor or start size, a size a user setting picks, or a place whose role is 30 % or more from its size today and no role of its purpose is near it (kept at that size until the owner picks a value); every other place takes its role (owner, 2026-11-29).

| text | variant of | size | weight | line | tracking | use |
|---|---|---|---|---|---|---|
| `BODY` |  | 24 | 400 |  |  | Body text of a full screen page: descriptions, explanations, the lines under a title. |
| `BODY_STRONG` |  | 26 | 600 |  |  | Body text with weight: the lead line of a page, the main line of a notice. |
| `BUTTON` |  | 22 | 600 |  |  | The label of a button on a full screen page. |
| `CAPTION` |  | 20 | 520 |  |  | Small text of a page: meta lines, notes, a caption under a value. |
| `CHIP` |  | 20 | 650 |  |  | Text on a small pill or chip of a page (a state, a count). |
| `CLOCK` |  | 168 | 200 |  | -6 px | The calm screen clock, tabular digits. |
| `DISPLAY` |  | 44 | 650 |  | 4 px | Very large digits or a code (a PIN, a clock). |
| `HEADLINE` |  | 56 | 680 |  | -1.2 px | The title of a full screen page. |
| `HERO` |  | 80 | 700 |  | -2.2 px | The title over the art of Home's showcase (Витрина). |
| `HINT` |  | 32 | 400 |  |  | A quiet hint line of a page (what a key does, what to do next). |
| `KEYBOARD` |  | 36 | 300 |  |  | Lumen Keyboard: a letter on a key. |
| `LABEL` |  | 22 | 600 |  |  | The name of a row, tile or list item on a page. |
| `MENU_BODY` |  | 18 | 450 | 1.45 |  | Body text inside a menu card or popup over the picture. |
| `MENU_BUTTON` |  | 22 | 600 |  |  | A button inside a menu card. |
| `MENU_CAPTION` |  | 19 | 450 |  |  | Small text of a menu card: meta, units, crumbs. |
| `MENU_CHIP` |  | 15 | 600 |  |  | Text on a small pill or badge inside the menus. |
| `MENU_DISPLAY` |  | 64 | 300 |  | -1.5 px | Large digits inside a menu (the game menu clock). |
| `MENU_HINT` |  | 15 | 450 |  |  | A quiet hint line inside a menu. |
| `MENU_LABEL` |  | 24 | 500 |  |  | A row or tile title inside the quick menu, the game menu and their popups. |
| `MENU_SECTION` |  | 18 | 600 |  | 0.2 px | A section header inside a menu. |
| `MENU_TITLE` |  | 34 | 650 |  | -0.4 px | The title of a menu card, popup or sheet. |
| `MENU_VALUE` |  | 19 | 450 |  |  | A value at the end of a menu row or under a tile. |
| `SECTION` |  | 22 | 600 |  |  | A section header of a page. |
| `TITLE` |  | 28 | 620 |  | -0.3 px | The title of a card, sheet or panel on a page. |
| `VALUE` |  | 22 | 500 |  |  | A value next to or under a label on a page. |
| `WORDMARK` |  | 84 | 200 |  | 0.42 em | The Lumen word (the power curtain). |
| `XGIMI_DIALOG_TITLE` |  | 36 | 400 |  |  | The stock XGIMI dialog title (0.9 of the panel title, regular). |
| `EYE_MASK` |  | 40 | 500 |  |  | The stock eye protection mask: its title. |
| `FIT_GUIDE` |  | 40 | 700 |  |  | The stock fit guide (curtain alignment), drawn on a design px canvas: its title. |
| `VIDEO_TIP` |  | 32 | 700 |  |  | The stock video format screen tip (a Dolby Vision or HDR video starts), drawn on the notifier capsule: its title. |
| `VIDEO_LOGO` |  | 26 | 700 |  |  | The stock video format logo (Dolby Vision, Dolby Audio, Dolby Atmos): its name. |
| `AF_TIPS` |  | 32 | 500 |  |  | The stock autofocus tips (AutoFocusingTipsDialog, focus event 336): the text on the blue pill over the picture. |
| `XGIMI_HEADER` |  | 24 | 700 |  |  | The stock XGIMI panel header (bold). |
| `XGIMI_NOTIFY_TEXT` |  | 24 | 400 |  |  | The stock XGIMI notifier text. |
| `XGIMI_NOTIFY_TITLE` |  | 30 | 700 |  |  | The stock XGIMI notifier title. |
| `XGIMI_PANEL_TITLE` |  | 40 | 700 |  |  | The stock XGIMI panel title. |
| `XGIMI_ROW_TITLE` |  | 30 | 400 |  |  | The stock XGIMI panel row title. |
| `XGIMI_ROW_VALUE` |  | 26 | 400 |  |  | The stock XGIMI panel row value. |
| `STORE_BODY` |  | 26 | 400 | 1.45 |  | Lumen Store: what a module does (passport and page). |
| `STORE_BUTTON` |  | 26 | 620 |  |  | Lumen Store: a button of a module's page. |
| `STORE_HERO` |  | 64 | 700 | 1.05 | -1.4 px | Lumen Store: the module's name on its page. |
| `STORE_LIST` |  | 24 | 400 | 1.45 |  | Lumen Store: a line of what is new or of what comes next. |
| `STORE_META` |  | 24 | 520 |  |  | Lumen Store: the author line, the pin places, a fact's name, the menu preview's rows and the notes. |
| `STORE_PROGRESS` |  | 32 | 660 |  |  | Lumen Store: the title over the install bar. |
| `STORE_STATE` |  | 24 | 560 |  |  | Lumen Store: the state line of a card, the install steps, a fact's value. |
| `STORE_STRONG` |  | 24 | 650 |  |  | Lumen Store: the beta tag, the updates badge, the menu preview's page and row. |
| `STORE_TAB` |  | 26 | 560 |  |  | Lumen Store: a category tab. |
| `STORE_TAB_ON` |  | 26 | 650 |  |  | Lumen Store: the selected or focused category tab. |
| `STORE_TITLE` |  | 36 | 680 |  | -0.5 px | Lumen Store: the app's name in the header, the module's name on the passport. |
| `BODY_AIRPLAY_ALBUM` | `BODY` | 40 | 400 |  |  | MirrorActivity ALBUM (kept at today's size: the now playing screen is read across the room; the role's 24 would be 40 % smaller) |
| `BODY_AIRPLAY_STATUS` | `BODY` | 44 | 400 |  |  | MirrorActivity STATUS (kept at today's size: the receiver screen's only line; the role's 24 would be 45 % smaller) |
| `BODY_INFO_OVERLAY` | `BODY` | 28 | 400 |  |  | OverlayView (medium; monospace values) |
| `BODY_INFO_OVERLAY_LARGE` | `BODY` | 34 | 400 |  |  | OverlayView (large) |
| `BODY_INFO_OVERLAY_SMALL` | `BODY` | 22 | 400 |  |  | OverlayView (small) |
| `BODY_LIVE` | `BODY` | 38 | 400 | 1.18 |  | Look BODY (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `BODY_LIVE_LINE` | `BODY` | 36 | 400 | 1.18 |  | Look LINE (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `BODY_MIRACAST_STATUS` | `BODY` | 40 | 400 |  |  | MirrorActivity:42 (kept at today's size: the mirroring screen's only line; the role's 24 would be 40 % smaller) |
| `BODY_STRONG_LIVE_LINE` | `BODY_STRONG` | 36 | 500 | 1.18 |  | Look LINE_TITLE (Lumen OS Live (system face)); kept at today's size with the line it heads (BODY_LIVE_LINE 36): on BODY_STRONG 26 the bold title read smaller than its text |
| `BODY_STRONG_VOICE` | `BODY_STRONG` | 40 | 500 |  |  | OrbView:104 (the reply); kept at today's size: its role is 30 % or more away (owner question) |
| `BODY_UIRES` | `BODY` | 38 | 400 |  |  | UiResPanel; kept at today's size: its role is 30 % or more away (owner question) |
| `BODY_UIRES_SMALL` | `BODY` | 36 | 400 |  |  | UiResPanel; kept at today's size: its role is 30 % or more away (owner question) |
| `BODY_UPDATER` | `BODY` | 36 | 400 | 1.18 |  | Ui BODY (the updater (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `BUTTON_CAST_PROMPT` | `BUTTON` | 32 | 500 |  |  | PromptOverlay BUTTON (kept at today's size: Allow / Decline under a 40 px title, read over a video; the role's 22 would be 31 % smaller) |
| `BUTTON_HOME_SAFE` | `BUTTON` | 34 | 400 |  |  | SafeModeView (the system face) (kept at today's size: the safe mode list rows (840 x 88); the role's 22 would be 35 % smaller) |
| `BUTTON_LIVE` | `BUTTON` | 38 | 500 |  |  | Look BUTTON_TEXT (TvFocus: system medium); kept at today's size: its role is 30 % or more away (owner question) |
| `BUTTON_LIVE_INFO` | `BUTTON` | 40 | 700 | 1.18 |  | Look INFO (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `BUTTON_LIVE_PILL` | `BUTTON` | 34 | 500 | 1.18 |  | Look PILL (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `BUTTON_UIRES` | `BUTTON` | 38 | 500 |  |  | UiResPanel:394; kept at today's size: its role is 30 % or more away (owner question) |
| `BUTTON_UPDATER` | `BUTTON` | 34 | 500 | 1.18 |  | Ui BUTTON (the updater (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `CAPTION_AIRPLAY_TIME` | `CAPTION` | 32 | 400 |  |  | MirrorActivity TIME (kept at today's size: the now playing time, read across the room; the role's 20 would be 38 % smaller) |
| `CAPTION_DREAM_AMPM` | `CAPTION` | 44 | 300 |  |  | ClockView:47; kept at today's size: its role is 30 % or more away (owner question) |
| `CAPTION_DREAM_DATE` | `CAPTION` | 34 | 400 |  |  | ClockView:48 (letter spacing set on the paint); kept at today's size: its role is 30 % or more away (owner question) |
| `CAPTION_LIVE` | `CAPTION` | 32 | 400 | 1.18 |  | Look SUB (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `DISPLAY_AIRPLAY_PIN` | `DISPLAY` | 220 | 700 |  |  | MirrorActivity PIN_CODE (kept at today's size: the pairing code typed on the phone from the couch; the role's 44 would be 80 % smaller) |
| `DISPLAY_CAST_PIN` | `DISPLAY` | 84 | 700 |  |  | PromptOverlay PIN (kept at today's size: the PIN typed on the phone; the role's 44 would be 48 % smaller) |
| `DISPLAY_PANE_CODE` | `DISPLAY` | 92 | 600 |  | 0.01 em | PaneStyle:59; kept at today's size: its role is 30 % or more away (owner question) |
| `DISPLAY_SKY_CLOCK` | `DISPLAY` | 132 | 200 |  | -0.015 em | SkyDreamService:81 (kept at today's size: the screensaver's clock; the role's 44/650 would be 67 % smaller and bold) |
| `HERO_SMALL` | `HERO` | 52 | 700 |  | -1.4 px | ShelfView:186 |
| `LABEL_INFO_ACTION` | `LABEL` | 32 | 400 |  |  | MainActivity (Lumen Info (system face, in sp)); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_INFO_OVERLAY` | `LABEL` | 34 | 400 |  |  | MainActivity (Lumen Info (system face, in sp)); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_INFO_ROW` | `LABEL` | 32 | 400 |  |  | MainActivity (Lumen Info (system face, in sp)); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_INFO_SECTION` | `LABEL` | 36 | 400 |  |  | MainActivity (Lumen Info (system face, in sp)); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_LIVE_ITEM` | `LABEL` | 34 | 400 | 1.18 |  | Look ITEM (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_PANE` | `LABEL` | 32 | 500 |  |  | PaneStyle:45; kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_UPDATER_ROW` | `LABEL` | 34 | 400 | 1.18 |  | Ui ROW (the updater (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_X50` | `LABEL` | 36 | 400 |  |  | MenuActivity (X50 1.x menu, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_X50_FOCUSED` | `LABEL` | 36 | 700 |  |  | MenuActivity (X50 1.x menu, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_X50_ROW` | `LABEL` | 40 | 400 |  |  | LensMemoryActivity (X50 1.x screens, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_X50_ROW_CURRENT` | `LABEL` | 40 | 700 |  |  | LensMemoryActivity (X50 1.x screens, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `LABEL_X50_TAB` | `LABEL` | 40 | 700 |  |  | LensActivity, FocusActivity:154 (X50 1.x screens, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_EYE_COVER` | `TITLE` | 44 | 500 |  |  | CoverActivity (the system face (sans-serif-medium)); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_EYE_NOTICE` | `TITLE` | 40 | 500 |  |  | NoticeActivity (the system face (sans-serif-medium)); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_LIVE_CARD` | `TITLE` | 42 | 500 | 1.18 |  | Look CARD_TITLE (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_LIVE_STEP` | `TITLE` | 44 | 500 | 1.18 |  | Look STEP (Lumen OS Live (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_PANEL` | `TITLE` | 40 | 400 |  |  | RotatePanel, Play6ZoomShiftPanel, ZoomShiftPanel +2 (the system face (EdgeGrid / panel text)); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_UPDATER_NOTICE` | `TITLE` | 52 | 400 | 1.18 |  | Ui NOTICE_TITLE (the updater (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_WALL` | `TITLE` | 40 | 500 |  |  | WallColorWindows:72; kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_X50` | `TITLE` | 44 | 700 |  |  | MoveActivity, LensActivity, RotateActivity (X50 1.x screens, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `TITLE_X50_MEMORY` | `TITLE` | 48 | 700 |  |  | LensMemoryActivity (X50 1.x screens, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `VALUE_INFO` | `VALUE` | 32 | 400 |  |  | MainActivity (Lumen Info (system face, in sp)); kept at today's size: its role is 30 % or more away (owner question) |
| `VALUE_INFO_OVERLAY` | `VALUE` | 34 | 400 |  |  | MainActivity (Lumen Info (system face, in sp)); kept at today's size: its role is 30 % or more away (owner question) |
| `VALUE_UIRES` | `VALUE` | 40 | 500 |  |  | UiResPanel; kept at today's size: its role is 30 % or more away (owner question) |
| `VALUE_UPDATER` | `VALUE` | 32 | 400 | 1.18 |  | Ui ROW_VALUE (the updater (system face)); kept at today's size: its role is 30 % or more away (owner question) |
| `DISPLAY_UPDATER_PROGRESS` | `DISPLAY` | 80 | 300 | 1.05 |  | UpdaterActivity progress figure: the share done of a download or an install, read across the room beside the bytes and the time left |
| `VALUE_X50_BIG` | `VALUE` | 60 | 700 |  |  | RotateActivity (X50 1.x screens, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `VALUE_X50_CHOICE` | `VALUE` | 36 | 400 |  |  | MenuActivity (X50 1.x menu, in sp); kept at today's size: its role is 30 % or more away (owner question) |
| `KEYBOARD_ENTER` | `KEYBOARD` | 36 | 400 |  |  | xml the enter key's label |
| `KEYBOARD_HINT` | `KEYBOARD` | 20 | 400 |  |  | xml the long press hint in a key's corner |
| `KEYBOARD_LABEL` | `KEYBOARD` | 32 | 400 |  |  | xml a word on a key (mode change, the space bar's language) |
| `KEYBOARD_LANGUAGE` | `KEYBOARD` | 32 | 500 |  |  | xml the language key's code |
| `KEYBOARD_SUGGESTION` | `KEYBOARD` | 36 | 400 |  |  | xml a suggestion |
| `LABEL_KEYBOARD_LANGUAGE` | `LABEL` | 36 | 400 |  |  | LanguagesActivity NAME (kept at today's size: a language row next to its 88 px switch; the role's 22 would be 39 % smaller) |
| `LABEL_KEYS` | `LABEL` | 34 | 400 |  |  | KeyBindView:133 (a row name of the remote buttons page, sized for its 88 px rows and 56 px icons: no role names a row at this size) |
| `MENU_LABEL_GAME` | `MENU_LABEL` | 17 | 600 | 1.12 |  | GmView:86, GmView:697 (the start of a two-line tile title: the fit shrinks it from here) |
| `MENU_LABEL_GAME_3_LINES` | `MENU_LABEL` | 15 | 600 | 1.12 |  | GmView:695 (three lines of a long tile title) |
| `MENU_LABEL_GAME_FIT_MIN` | `MENU_LABEL` | 12 | 600 | 1.12 |  | GmView:695 (the least a tile title shrinks to) |
| `MENU_LABEL_QUICK_TILE_MIN` | `MENU_LABEL` | 18 | 400 |  |  | Tile:49 (the least the label shrinks to) |
| `MENU_VALUE_QUICK_TILE_MIN` | `MENU_VALUE` | 16 | 400 |  |  | Tile:50 (the least the value shrinks to) |
| `TITLE_AIRPLAY_ARTIST` | `TITLE` | 48 | 400 |  |  | MirrorActivity ARTIST (kept at today's size: the now playing artist under a 56 px track title; the role's 28 would be 42 % smaller) |
| `TITLE_CAST_PROMPT` | `TITLE` | 40 | 700 |  |  | PromptOverlay TITLE (kept at today's size: the casting question over a video; the role's 28 would be 30 % smaller) |
| `VALUE_HOME_CLOCK` | `VALUE` | 34 | 600 |  | -0.6 px | StatusView:64 (kept at today's size: Home's clock; the role's 22 would be 35 % smaller) |
| `EYE_MASK_HINT` | `EYE_MASK` | 28 | 400 |  |  | EyeGuard:451 (the system face) |
| `EYE_MASK_TEXT` | `EYE_MASK` | 30 | 400 |  |  | EyeGuard:444 (the system face) |
| `FIT_GUIDE_HINT` | `FIT_GUIDE` | 26 | 400 |  |  | CurtainAlignOverlay:132 |
| `FIT_GUIDE_KEY` | `FIT_GUIDE` | 14 | 400 |  |  | CurtainAlignOverlay:187 |
| `FIT_GUIDE_TEXT` | `FIT_GUIDE` | 30 | 400 |  |  | CurtainAlignOverlay:130 (the paint's face) |
| `VIDEO_TIP_ACTION` | `VIDEO_TIP` | 26 | 600 |  |  | VideoCards (the tip's OK line) |
| `VIDEO_TIP_TEXT` | `VIDEO_TIP` | 26 | 400 |  |  | VideoCards (the tip's text) |
| `XGIMI_NOTIFY_TEXT_BOLD` | `XGIMI_NOTIFY_TEXT` | 24 | 700 |  |  | EqBandsRow:78 |
| `XGIMI_PANEL_TITLE_REGULAR` | `XGIMI_PANEL_TITLE` | 40 | 400 |  |  | BatteryNotices:461 (a TextRow: regular) |
| `XGIMI_ROW_TITLE_BOLD` | `XGIMI_ROW_TITLE` | 30 | 700 |  |  | Play6KeystonePanel (keystone panel title), ManualKeystonePanel (keystone panel title) |
| `XGIMI_ROW_VALUE_BOLD` | `XGIMI_ROW_VALUE` | 26 | 700 |  |  | Play6KeystonePanel (keystone panel value), ManualKeystonePanel (keystone panel value) |
| `BODY_ZOOM_LINE` | `BODY` | 28 | 400 |  |  | ZoomStage LINE (the stock ZoomMoveAutoTextView quiet line, 28 px) |
| `HINT_KEY_GUIDE` | `HINT` | 28 | 400 |  |  | KeyGuide TEXT (the stock GuideZoomMoveView word, 28 px) |
| `LABEL_ZOOM_DIAL` | `LABEL` | 20 | 400 |  |  | ZoomDialView LABEL (the stock dial ratios, 20 px) |
| `LABEL_ZOOM_TAB` | `LABEL` | 30 | 400 |  |  | ZoomStage TAB (the stock Size / Position tabs, 30 px) |
| `TITLE_ZOOM` | `TITLE` | 40 | 500 |  |  | ZoomStage TITLE (the stock ZoomMoveAutoTextView title, 40 px) |

Size steps `T<size>`: 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 30, 32, 34, 36, 38, 40, 42, 44, 48, 52, 56, 60, 64, 68, 80, 84, 92, 132, 168, 200, 220.
Line height steps `L<value>` (`L1_45` = 1.45 times the font's own line): 1.05, 1.12, 1.15, 1.18, 1.25, 1.3, 1.35, 1.45, 1.5.
Letter spacing steps `TRACK<value>` (`TRACK0_08` = 0.08 em): 0.08, 0.42.
Weights: `THIN` 200, `LIGHT` 300, `REGULAR` 400, `W420` 420, `W450` 450, `W480` 480, `MEDIUM` 500, `W520` 520, `W540` 540, `W550` 550, `W560` 560, `SEMIBOLD` 600, `W620` 620, `W650` 650, `W660` 660, `W680` 680, `BOLD` 700.

System faces (`Theme.Type.X`, `org.lumen.ui.Inter.face`): `SYSTEM` sans-serif: The system sans: screens whose APK carries no Inter file (the 1.x installers, the updater, TvFocus) and the framework's own screens (power off); `MONO` monospace: The fixed-width face of raw data and logs (EDID bytes, the flasher and dump logs).

### Theme.Radius (corner radii)

| role | variant of | value | use |
|---|---|---|---|
| `PILL` |  | 1000 | A pill: half of any height. |
| `CARD` |  | 20 | A card: Home's landscape cards, a card on a page (a QR card, a details card). |
| `BANNER` |  | 16 | App banners. |
| `TILE` |  | 20 | A tile or a picture on the field (Home tiles, previews). |
| `BUTTON` |  | 28 | A button. |
| `PANEL` |  | 28 | A panel, dialog, notice or sheet. |
| `ROW` |  | 20 | A list row and its focus fill. |
| `FIELD` |  | 16 | A text field or an input box. |
| `OVERLAY_CARD` |  | 24 | A developer overlay card (signal, sensors). |
| `XGIMI_PANEL` |  | 36 | The stock XGIMI panel and notifier. |
| `XGIMI_ROW` |  | 24 | The stock XGIMI panel row. |
| `ART` |  | 8 | The corners inside an illustration drawn in code (hint pictures, previews, the remote). |
| `BAR` |  | 3 | A bar, a track, a switch or a slot. |
| `CHIP` |  | 10 | A small chip, badge, tab or key cap. |
| `FOCUS` |  | 40 | A focus fill or ring around an element. |
| `MENU_BAR` |  | 16 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a bar, a track, a switch or a slot. |
| `MENU_BUTTON` |  | 22 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a button. |
| `MENU_CARD` |  | 22 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a card on a page or the box of a dialog, notice or panel. |
| `MENU_CHIP` |  | 9 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a small chip, badge, tab or key cap. |
| `MENU_FIELD` |  | 16 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a text field or an input box. |
| `MENU_PANEL` |  | 32 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a panel, dialog, notice or sheet. |
| `MENU_ROW` |  | 22 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a list row and its focus fill. |
| `MENU_TILE` |  | 20 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a tile or a picture (Home tiles, previews, cells). |
| `ART_EDIT_ICON` | `ART` | 13 | QuickEditSheet:502 |
| `ART_EDIT_PREVIEW` | `ART` | 3 | QuickEditSheet:407,410,422,425 |
| `ART_EDIT_PREVIEW_A` | `ART` | 12 | QuickEditSheet:402,517 |
| `ART_EDIT_PREVIEW_B` | `ART` | 14 | QuickEditSheet:417,431,536 |
| `ART_KEYS` | `ART` | 60 | KeyBindView:167 |
| `ART_LIVE` | `ART` | 6 | InstallActivity:281 |
| `ART_SKY` | `ART` | 1.5 | SkyView:1140 |
| `ART_TIP` | `ART` | 4 | QpdTip:227 |
| `ART_WALL` | `ART` | 16 | WallColorWindows:76 |
| `BAR_HOME` | `BAR` | 8 | ShelfView:79 |
| `BUTTON_CAST` | `BUTTON` | 44 | PromptOverlay:222,225 |
| `BUTTON_HOME_SAFE` | `BUTTON` | 44 | SafeModeView:85 |
| `BUTTON_LIVE_INFO_BUTTON` | `BUTTON` | 44 | Look:117,119 |
| `BUTTON_LIVE_PILL` | `BUTTON` | 32 | Look:106 |
| `BUTTON_PARENTAL` | `BUTTON` | 44 | Look:54 |
| `BUTTON_RECENTS` | `BUTTON` | 32 | RecentsView:263 |
| `BUTTON_SETUP` | `BUTTON` | 32 | Setup buttons |
| `BUTTON_TV` | `BUTTON` | 48 | TvFocus:36 |
| `BUTTON_UIRES` | `BUTTON` | 44 | UiResPanel:406 |
| `BUTTON_UPDATER` | `BUTTON` | 48 | Ui:95 |
| `BUTTON_WALL` | `BUTTON` | 38 | WallColorWindows:272 |
| `CARD_CAST` | `CARD` | 32 | PromptOverlay:191 |
| `CARD_HOME` | `CARD` | 24 | ListPanel:570 |
| `CARD_INPUT` | `CARD` | 36 | BrandCard:91, PlugTipWindow:174 |
| `CARD_LANGUAGES` | `CARD` | 24 | LanguagesActivity:172 |
| `CARD_LIVE_DETAILS` | `CARD` | 28 | InstallActivity:527 |
| `CARD_LIVE_FOCUS_ROW` | `CARD` | 36 | InstallActivity:196, Look:83,94,95 |
| `CARD_PANE` | `CARD` | 24 | PaneStyle:59 |
| `CARD_PANEL` | `CARD` | 24 | OpticalZoomPanel:548 |
| `CARD_SETUP_A` | `CARD` | 24 | GoogleStep:219 |
| `CARD_SETUP_B` | `CARD` | 28 | AliceStep:67 |
| `CARD_STORE` | `CARD` | 28 | StoreStyle |
| `CARD_STORE_MENU` | `CARD` | 24 | StoreStyle |
| `CARD_UPDATER_CARD` | `CARD` | 36 | Ui:174 |
| `CARD_UPDATER_CARD_A` | `CARD` | 40 | NoticeActivity:35 |
| `CARD_X50` | `CARD` | 56 | LensActivity:108, LensMemoryActivity:73, MoveActivity:88 +1 |
| `CHIP_FOCUS` | `CHIP` | 32 | ManualFocusActivity:109 |
| `CHIP_X50_A` | `CHIP` | 64 | FocusActivity:148 |
| `CHIP_X50_INTRO` | `CHIP` | 28 | SubtitleMaskActivity:254 |
| `CHIP_X50_TABS` | `CHIP` | 20 | SubtitleMaskActivity:226 |
| `FIELD_FILES` | `FIELD` | 14 | Prompt:207,208 |
| `FIELD_HOME` | `FIELD` | 44 | SearchActivity:782 |
| `MENU_BAR_GAME` | `MENU_BAR` | 30 | GmView:437 |
| `MENU_CARD_QUICK` | `MENU_CARD` | 24 | Tile:47 |
| `MENU_CHIP_GAME_A` | `MENU_CHIP` | 26 | GmOverlays:209 |
| `MENU_CHIP_GAME_CHIP` | `MENU_CHIP` | 17 | GmView:528 |
| `MENU_CHIP_OUT` | `MENU_CHIP` | 20 | OutputSheet:298 |
| `MENU_PANEL_GAME_HINT` | `MENU_PANEL` | 22 | GmView:1090 |
| `MENU_PANEL_GAME_POPUP` | `MENU_PANEL` | 34 | GmView:866 |
| `MENU_PANEL_GAME_STATUS` | `MENU_PANEL` | 40 | GmView:428,617,1013 |
| `MENU_PANEL_GAME_TOAST` | `MENU_PANEL` | 24 | GmView:1040 |
| `MENU_ROW_STRIP` | `MENU_ROW` | 34 | AdjustStrip:56 |
| `MENU_TILE_GAME` | `MENU_TILE` | 26 | GmView:653 |
| `PANEL_EYE` | `PANEL` | 32 | CoverActivity:64, NoticeActivity:51 |
| `PANEL_HOME` | `PANEL` | 32 | ContextPanel:56 |
| `PANEL_KEYS_CAPTURE` | `PANEL` | 40 | KeyBindView:156 |
| `PANEL_KEYS_SAVED` | `PANEL` | 32 | KeyBindView:191 |
| `PANEL_PANEL` | `PANEL` | 24 | EdgeGrid:47, SpeakerMode:526 |
| `PANEL_STORE_PASSPORT` | `PANEL` | 36 | StoreStyle |
| `PANEL_TV_DIALOG` | `PANEL` | 32 | TvFocus:104 |
| `PANEL_TV_NOTICE` | `PANEL` | 48 | TvFocus:176 |
| `PANEL_TV_PANEL` | `PANEL` | 20 | TvFocus:186 |
| `PANEL_VOICE` | `PANEL` | 26 | OrbView:298 |
| `PANEL_WALL` | `PANEL` | 86 | WallColorWindows:150 |
| `PANEL_X50` | `PANEL` | 20 | ColorUniformityView:83 |
| `ROW_FIT_GUIDE` | `ROW` | 8 | CurtainAlignOverlay:168 (kept exact) |
| `ROW_KEYS` | `ROW` | 18 | KeyBindView:45 |
| `ROW_UIRES` | `ROW` | 28 | UiResPanel:423 |
| `ROW_UPDATER` | `ROW` | 28 | Ui:142 |
| `ROW_X50_PANEL` | `ROW` | 12 | ColorUniformityView:90 |
| `ROW_X50_ROW` | `ROW` | 32 | LensMemoryActivity:252 |
| `TILE_HOME` | `TILE` | 8 | FolderFace:25 |
| `TILE_INPUT` | `TILE` | 26 | BrandCard:95 |
| `TILE_RECENTS` | `TILE` | 16 | RecentsView:71 |
| `TILE_SETUP` | `TILE` | 24 | Setup tiles; LauncherStep:108, ThemePreview:27 |
| `TILE_STORE_CARD` | `TILE` | 16 | StoreStyle |
| `TILE_STORE_HERO` | `TILE` | 38 | StoreStyle |

Steps `R<value>` (`R1_5` = 1.5): 1.5, 3, 4, 6, 8, 9, 10, 12, 13, 14, 16, 17, 18, 20, 22, 24, 26, 28, 30, 32, 34, 36, 38, 40, 44, 48, 56, 60, 64, 86. Code takes a role or a variant, never a step (check_theme, category step).

### Theme.Stroke (line widths)

| role | value | use |
|---|---|---|
| `FOCUS_RING` | 3 | The focus ring of Home and the quick menu (owner 2026-11-19, both themes). |
| `FOCUS_RING_GAP` | 3 | The clear gap between the element and its focus ring. |
| `RING` | 4 | The 2.0 card ring. |
| `RING_GAP` | 4 | The gap of the 2.0 card ring. |
| `XGIMI` | 3 | The stock XGIMI panel and notifier outline. |

Steps `W<value>` (`W1_5` = 1.5): 1.5, 2, 2.2, 2.5, 3, 3.2, 4, 4.5, 5, 6, 7, 8, 12.

### Theme.Space (gaps, paddings and margins)

| role | variant of | value | use |
|---|---|---|---|
| `MARGIN` |  | 96 | The 5 % title safe margin Setup lays out on (Home lays out on Grid). |
| `SAFE` |  | `Grid.SAFE_Y` | The title safe height (Grid.SAFE_Y). |
| `ROW_TITLE_GAP` |  | `Grid.ROW_TITLE_GAP` | Row title to its cards (Grid). |
| `PANEL_PAD` |  | 12 | Inside a 2.0 panel. |
| `PANEL_SLIDE` |  | 24 | How far a 2.0 panel slides in. |
| `STEP_SLIDE` |  | 24 | How far a Setup step slides in. |
| `XGIMI_PANEL_MARGIN` |  | 24 | The stock XGIMI panel's margin. |
| `XGIMI_PANEL_PAD_H` |  | 28 | The stock XGIMI panel's side padding. |
| `XGIMI_PANEL_PAD_TOP` |  | 40 | The stock XGIMI panel's top padding. |
| `XGIMI_ROW_PAD_H` |  | 28 | The stock XGIMI row's side padding. |
| `XGIMI_ROW_GAP` |  | 6 | Between stock XGIMI rows. |
| `XGIMI_NOTIFY_MARGIN` |  | 48 | The stock XGIMI notifier's margin. |
| `XGIMI_PANEL_SLIDE` |  | 608 | How far the stock XGIMI panel slides in. |
| `PAGE_MARGIN` |  | `Grid.MARGIN` | The side margin of a page on Home's grid (Files). |
| `KEYBOARD_GAP` |  | 24 | Lumen Keyboard: between two keys of a row. |
| `KEYBOARD_GAP_12` |  | 17.34 | Lumen Keyboard: between two keys of a 12 key row, as wide as 11 keys (12 x (56 + 17.34)). |
| `KEYBOARD_ROW_GAP` |  | 16 | Lumen Keyboard: between two rows. |
| `BUTTON_PAD_H` |  | 40 | Inside a button or a pill: side padding. |
| `BUTTON_PAD_V` |  | 16 | Inside a button or a pill: top and bottom padding. |
| `CARD_PAD_H` |  | 48 | Inside a card, sheet, dialog or panel: side padding. |
| `CARD_PAD_V` |  | 24 | Inside a card, sheet, dialog or panel: top and bottom padding. |
| `CHIP_PAD_H` |  | 40 | Inside a small chip, badge or tab: side padding. |
| `CHIP_PAD_V` |  | 6 | Inside a small chip, badge or tab: top and bottom padding. |
| `EDGE` |  | 96 | A window or card from the screen's edge. |
| `ICON_GAP` |  | 16 | Between an icon and its label. |
| `INSET` |  | 24 | A small inset inside a control: a knob in its track, a bar in its frame, a divider's ends. |
| `ITEM_GAP` |  | 16 | Between two items side by side: buttons, chips, tiles. |
| `LIST_PAD` |  | 8 | Around a list or a scroller: the room a focused item grows into (negative margins too). |
| `OFFSET` |  | 2 | A shift: how far something lifts, drops or slides. |
| `PAGE_PAD_H` |  | 96 | A full screen page: its side padding (the content column). |
| `PAGE_PAD_V` |  | 40 | A full screen page: its top and bottom padding. |
| `ROW_GAP` |  | 36 | Between two rows of a list. |
| `ROW_PAD_H` |  | 24 | Inside a list row: side padding. |
| `ROW_PAD_V` |  | 20 | Inside a list row: top and bottom padding. |
| `SECTION_GAP` |  | 12 | Between two blocks of a page or card: above a title, a list, a button block. |
| `TEXT_GAP` |  | 16 | Between two lines of one item: a name and its meta, a label and its value. |
| `TITLE_GAP` |  | 22 | Under a title: to its subtitle or its content. |
| `MENU_CARD_PAD_H` |  | 22 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): inside a card, sheet, dialog or panel: side padding. |
| `MENU_CARD_PAD_V` |  | 18 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): inside a card, sheet, dialog or panel: top and bottom padding. |
| `MENU_CHIP_PAD_H` |  | 9 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): inside a small chip, badge or tab: side padding. |
| `MENU_EDGE` |  | 36 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a window or card from the screen's edge. |
| `MENU_ICON_GAP` |  | 6 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): between an icon and its label. |
| `MENU_INSET` |  | 22 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a small inset inside a control: a knob in its track, a bar in its frame, a divider's ends. |
| `MENU_ITEM_GAP` |  | 16 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): between two items side by side: buttons, chips, tiles. |
| `MENU_LIST_PAD` |  | 16 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): around a list or a scroller: the room a focused item grows into (negative margins too). |
| `MENU_PAGE_PAD_H` |  | 24 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a full screen page: its side padding (the content column). |
| `MENU_PAGE_PAD_V` |  | 16 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): a full screen page: its top and bottom padding. |
| `MENU_ROW_GAP` |  | 16 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): between two rows of a list. |
| `MENU_ROW_PAD_H` |  | 22 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): inside a list row: side padding. |
| `MENU_ROW_PAD_V` |  | 3 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): inside a list row: top and bottom padding. |
| `MENU_SECTION_GAP` |  | 10 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): between two blocks of a page or card: above a title, a list, a button block. |
| `MENU_TEXT_GAP` |  | 4 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): between two lines of one item: a name and its meta, a label and its value. |
| `MENU_TITLE_GAP` |  | 10 | In a menu over the picture (the quick menu, the game menu, their sheets and cards): under a title: to its subtitle or its content. |
| `BUTTON_PAD_H_FILES_BAR_PILL` | `BUTTON_PAD_H` | 20 | FilesActivity:844 |
| `BUTTON_PAD_H_FILES_BAR_PILL_END` | `BUTTON_PAD_H` | 24 | FilesActivity:844 |
| `BUTTON_PAD_H_FILES_PILL` | `BUTTON_PAD_H` | 22 | FilesActivity:349 |
| `BUTTON_PAD_H_FILES_PILL_END` | `BUTTON_PAD_H` | 26 | FilesActivity:349 |
| `BUTTON_PAD_H_HOME_DETAILS` | `BUTTON_PAD_H` | 30 | DetailsView:59 |
| `BUTTON_PAD_H_HOME_END` | `BUTTON_PAD_H` | 34 | ShelfView:134 |
| `BUTTON_PAD_H_HOME_START` | `BUTTON_PAD_H` | 26 | ShelfView:134 |
| `BUTTON_PAD_H_LANGUAGES` | `BUTTON_PAD_H` | 8 | LanguagesActivity:83 |
| `BUTTON_PAD_H_LIVE_CARD` | `BUTTON_PAD_H` | 60 | AboutActivity:64, InstallActivity:554 |
| `BUTTON_PAD_H_LIVE_PILL` | `BUTTON_PAD_H` | 36 | Look:107 |
| `BUTTON_PAD_H_PARENTAL` | `BUTTON_PAD_H` | 56 | Look:52 |
| `BUTTON_PAD_H_RECENTS` | `BUTTON_PAD_H` | 32 | RecentsView:258 |
| `BUTTON_PAD_H_SETUP_PILL` | `BUTTON_PAD_H` | 34 | Pill:33 |
| `BUTTON_PAD_H_SETUP_START` | `BUTTON_PAD_H` | 28 | DoneStep:166 |
| `BUTTON_PAD_H_STORE` | `BUTTON_PAD_H` | 34 | StoreStyle |
| `BUTTON_PAD_H_STORE_TAB` | `BUTTON_PAD_H` | 26 | StoreStyle |
| `BUTTON_PAD_H_TV` | `BUTTON_PAD_H` | 48 | TvFocus:62 |
| `BUTTON_PAD_H_UIRES` | `BUTTON_PAD_H` | 52 | UiResPanel:405 |
| `BUTTON_PAD_H_UPDATER_BUTTON` | `BUTTON_PAD_H` | 52 | Ui:91 |
| `BUTTON_PAD_H_UPDATER_BUTTONS` | `BUTTON_PAD_H` | 16 | UpdaterActivity:326 |
| `BUTTON_PAD_H_ZOOM_TAB` | `BUTTON_PAD_H` | 26 | ZoomStage:149 |
| `BUTTON_PAD_V_AIRPLAY` | `BUTTON_PAD_V` | 32 | MirrorActivity:412 |
| `BUTTON_PAD_V_PANEL` | `BUTTON_PAD_V` | 20 | PagedPanel:112 |
| `BUTTON_PAD_V_PARENTAL` | `BUTTON_PAD_V` | 20 | Look:52 |
| `BUTTON_PAD_V_SLEEP_SUB` | `BUTTON_PAD_V` | 6 | SleepTimerCard:78 |
| `BUTTON_PAD_V_SLEEP_SUB_BOTTOM` | `BUTTON_PAD_V` | 18 | SleepTimerCard:79 |
| `BUTTON_PAD_V_UPDATER` | `BUTTON_PAD_V` | 24 | Ui:91 |
| `CARD_PAD_H_AIRPLAY_AUDIO_BOX` | `CARD_PAD_H` | 120 | MirrorActivity:430 |
| `CARD_PAD_H_AIRPLAY_OVERLAYS` | `CARD_PAD_H` | 64 | MirrorActivity:408 |
| `CARD_PAD_H_CAST_CARD` | `CARD_PAD_H` | 36 | CastActivity:376 |
| `CARD_PAD_H_CAST_CARD_A` | `CARD_PAD_H` | 44 | PromptOverlay:187 |
| `CARD_PAD_H_EYE` | `CARD_PAD_H` | 64 | CoverActivity:62 |
| `CARD_PAD_H_FILES_A` | `CARD_PAD_H` | 20 | Sheet:93 |
| `CARD_PAD_H_FILES_BUTTON` | `CARD_PAD_H` | 32 | Prompt:131 |
| `CARD_PAD_H_FILES_CARD` | `CARD_PAD_H` | 22 | FilesActivity:441 |
| `CARD_PAD_H_FILES_SHEET` | `CARD_PAD_H` | 40 | Sheet:48 |
| `CARD_PAD_H_HOME` | `CARD_PAD_H` | 14 | FolderFace:25 |
| `CARD_PAD_H_INFO_DETAILS` | `CARD_PAD_H` | 40 | MainActivity:288 |
| `CARD_PAD_H_INFO_SETTING` | `CARD_PAD_H` | 24 | MainActivity:349 |
| `CARD_PAD_H_INPUT_A` | `CARD_PAD_H` | 28 | BrandCard:92 |
| `CARD_PAD_H_INPUT_END` | `CARD_PAD_H` | 32 | BrandCard:93 |
| `CARD_PAD_H_LIVE_CARD` | `CARD_PAD_H` | 44 | Look:84 |
| `CARD_PAD_H_LIVE_DETAILS` | `CARD_PAD_H` | 32 | InstallActivity:526 |
| `CARD_PAD_H_NOTIFY` | `CARD_PAD_H` | 32 | Notify:70 (kept exact) |
| `CARD_PAD_H_SETUP_DONE` | `CARD_PAD_H` | 28 | GoogleStep:168, NetworkStep:302 |
| `CARD_PAD_H_SETUP_QR_CARD` | `CARD_PAD_H` | 20 | GoogleStep:220 |
| `CARD_PAD_H_STORE` | `CARD_PAD_H` | 26 | StoreStyle |
| `CARD_PAD_H_STORE_PASSPORT` | `CARD_PAD_H` | 36 | StoreStyle |
| `CARD_PAD_H_UPDATER_A` | `CARD_PAD_H` | 64 | NoticeActivity:33 |
| `CARD_PAD_H_UPDATER_CARD` | `CARD_PAD_H` | 16 | Ui:172 |
| `CARD_PAD_H_WALL_INTRO` | `CARD_PAD_H` | 56 | WallColorWindows:72,176 |
| `CARD_PAD_H_WALL_RESULT` | `CARD_PAD_H` | 18 | WallColorWindows:147 |
| `CARD_PAD_H_X50` | `CARD_PAD_H` | 64 | LensActivity:104, MoveActivity:84, RotateActivity:81 |
| `CARD_PAD_V_AIRPLAY_ARTIST` | `CARD_PAD_V` | 16 | AirPlayDialogs:94,116, MirrorActivity:447,461 |
| `CARD_PAD_V_AIRPLAY_AUDIO_BOX` | `CARD_PAD_V` | 96 | MirrorActivity:430 |
| `CARD_PAD_V_AIRPLAY_CENTER_BOX` | `CARD_PAD_V` | 48 | MirrorActivity:408 |
| `CARD_PAD_V_AIRPLAY_OVERLAYS` | `CARD_PAD_V` | 8 | MirrorActivity:453 |
| `CARD_PAD_V_CAST` | `CARD_PAD_V` | 28 | CastActivity:376 |
| `CARD_PAD_V_EYE` | `CARD_PAD_V` | 56 | CoverActivity:63 |
| `CARD_PAD_V_FILES_CARD` | `CARD_PAD_V` | 12 | FilesActivity:441 |
| `CARD_PAD_V_FILES_CARD_TOP` | `CARD_PAD_V` | 14 | FilesActivity:441 |
| `CARD_PAD_V_FILES_PROMPT` | `CARD_PAD_V` | 40 | Prompt:64 |
| `CARD_PAD_V_INFO_HINT` | `CARD_PAD_V` | 32 | MainActivity:349 |
| `CARD_PAD_V_INFO_SETTING` | `CARD_PAD_V` | 16 | MainActivity:349 |
| `CARD_PAD_V_LANGUAGES_HINT` | `CARD_PAD_V` | 12 | LanguagesActivity:71 |
| `CARD_PAD_V_LANGUAGES_HINT_BOTTOM` | `CARD_PAD_V` | 32 | LanguagesActivity:71 |
| `CARD_PAD_V_LIVE` | `CARD_PAD_V` | 36 | Look:85 |
| `CARD_PAD_V_NOTIFY` | `CARD_PAD_V` | 28 | Notify:71 (kept exact) |
| `CARD_PAD_V_PANEL` | `CARD_PAD_V` | 12 | LensMode:356 |
| `CARD_PAD_V_SETUP_CARD` | `CARD_PAD_V` | 44 | Sheet:34 |
| `CARD_PAD_V_SETUP_QR_CARD` | `CARD_PAD_V` | 20 | GoogleStep:220 |
| `CARD_PAD_V_SETUP_SHEET` | `CARD_PAD_V` | 40 | Sheet:34 |
| `CARD_PAD_V_SLEEP` | `CARD_PAD_V` | 36 | SleepTimerCard:63 |
| `CARD_PAD_V_STORE_MENU` | `CARD_PAD_V` | 18 | StoreStyle |
| `CARD_PAD_V_STORE_PASSPORT` | `CARD_PAD_V` | 34 | StoreStyle |
| `CARD_PAD_V_UIRES` | `CARD_PAD_V` | 48 | UiResPanel:148 |
| `CARD_PAD_V_UPDATER` | `CARD_PAD_V` | 56 | NoticeActivity:34 |
| `CARD_PAD_V_VIDEO_TIP` | `CARD_PAD_V` | 36 | VideoCards (the video format screen tip) (kept exact) |
| `CARD_PAD_V_WALL_INTRO` | `CARD_PAD_V` | 56 | WallColorWindows:72 |
| `CARD_PAD_V_WALL_RESULT` | `CARD_PAD_V` | 18 | WallColorWindows:147 |
| `CARD_PAD_V_WALL_SAVE_ASK` | `CARD_PAD_V` | 48 | WallColorWindows:72,176 |
| `CARD_PAD_V_X50_ASK_NAME` | `CARD_PAD_V` | 16 | LensMemoryActivity:201 |
| `CARD_PAD_V_X50_CARD` | `CARD_PAD_V` | 36 | LensActivity:104,105, MoveActivity:84,85, RotateActivity:81,82 |
| `CARD_PAD_V_X50_CARD_A` | `CARD_PAD_V` | 40 | LensMemoryActivity:69,70 |
| `CARD_PAD_V_X50_HINT` | `CARD_PAD_V` | 20 | RotateActivity:95 |
| `CHIP_PAD_H_CAST` | `CHIP_PAD_H` | 18 | CastActivity:406 |
| `CHIP_PAD_H_FOCUS` | `CHIP_PAD_H` | 64 | ManualFocusActivity:112 |
| `CHIP_PAD_H_HOME_UPDATE` | `CHIP_PAD_H` | 20 | UpdateChip: the update chip in Home's corner, before its icon and after its dot |
| `CHIP_PAD_H_SETUP` | `CHIP_PAD_H` | 12 | LauncherStep:126 |
| `CHIP_PAD_H_STORE_BADGE` | `CHIP_PAD_H` | 9 | StoreStyle |
| `CHIP_PAD_H_STORE_TAG` | `CHIP_PAD_H` | 12 | StoreStyle |
| `CHIP_PAD_V_FOCUS` | `CHIP_PAD_V` | 32 | ManualFocusActivity:112,113 |
| `CHIP_PAD_V_X50` | `CHIP_PAD_V` | 16 | LensActivity:116,117,118,119 |
| `EDGE_CAST` | `EDGE` | 80 | PromptOverlay:172,173 |
| `EDGE_HOME_LIST_PANEL` | `EDGE` | 10 | ListPanel:116 |
| `EDGE_HOME_SOURCE_MENU` | `EDGE` | 124 | SourceMenu:67 |
| `EDGE_INPUT_SIZE_OVERLAYS` | `EDGE` | 48 | PassthroughActivity:295 |
| `EDGE_INPUT_SIZE_OVERLAYS_START` | `EDGE` | 64 | PassthroughActivity:296 |
| `EDGE_PANEL` | `EDGE` | 64 | LensMode:372 |
| `EDGE_SKY_CAPL` | `EDGE` | 104 | SkyDreamService:101 |
| `EDGE_SKY_CAPL_A` | `EDGE` | 110 | SkyDreamService:92,100 |
| `EDGE_X50_A` | `EDGE` | 300 | RotateActivity:102 |
| `EDGE_X50_BOTTOM` | `EDGE` | 112 | FocusActivity:168 |
| `EDGE_ZOOM_ARROWS` | `EDGE` | 16 | EdgeArrowsView:22 |
| `ICON_GAP_FILES_BAR_PILL` | `ICON_GAP` | 10 | FilesActivity:849 |
| `ICON_GAP_FILES_BASE_ROW` | `ICON_GAP` | 24 | FilesActivity:744,758 |
| `ICON_GAP_FILES_CRUMBS` | `ICON_GAP` | 8 | FilesActivity:793,794 |
| `ICON_GAP_FILES_INFO` | `ICON_GAP` | 20 | FilesActivity:729, Sheet:98 |
| `ICON_GAP_FILES_PILL` | `ICON_GAP` | 12 | FilesActivity:354 |
| `ICON_GAP_HOME_A` | `ICON_GAP` | 12 | ShelfView:84,129 |
| `ICON_GAP_HOME_B` | `ICON_GAP` | 14 | CalmView:52,53 |
| `ICON_GAP_HOME_C` | `ICON_GAP` | 32 | ShelfView:146 |
| `ICON_GAP_HOME_START` | `ICON_GAP` | 8 | SearchActivity:252 |
| `ICON_GAP_HOME_STATUS` | `ICON_GAP` | 10 | CalmView:59, StatusView:47 |
| `ICON_GAP_INPUT` | `ICON_GAP` | 32 | BrandCard:101 |
| `ICON_GAP_KEY_GUIDE` | `ICON_GAP` | 8 | KeyGuide:23 |
| `ICON_GAP_NOTIFY` | `ICON_GAP` | 24 | Notify:72 (kept exact) |
| `ICON_GAP_PANE` | `ICON_GAP` | 28 | PaneStyle:43 |
| `ICON_GAP_SETUP_A` | `ICON_GAP` | 60 | RemoteStep:94 |
| `ICON_GAP_SETUP_ACTION` | `ICON_GAP` | 28 | PictureStep:149 |
| `ICON_GAP_SETUP_CONNECTED` | `ICON_GAP` | 24 | NetworkStep:311 |
| `ICON_GAP_SETUP_PASSWORD` | `ICON_GAP` | 12 | NetworkStep:599, PictureStep:90, Pill:43 +1 |
| `ICON_GAP_SETUP_START` | `ICON_GAP` | 14 | LauncherStep:128 |
| `ICON_GAP_SETUP_WAIT` | `ICON_GAP` | 20 | GoogleStep:157,188 |
| `ICON_GAP_STORE_BULLET` | `ICON_GAP` | 17 | StoreStyle |
| `ICON_GAP_STORE_BUTTON` | `ICON_GAP` | 14 | StoreStyle |
| `ICON_GAP_STORE_HEADER` | `ICON_GAP` | 18 | StoreStyle |
| `ICON_GAP_STORE_HERO` | `ICON_GAP` | 36 | StoreStyle |
| `ICON_GAP_STORE_PASSPORT` | `ICON_GAP` | 24 | StoreStyle |
| `ICON_GAP_STORE_STATE` | `ICON_GAP` | 10 | StoreStyle |
| `ICON_GAP_STORE_STATE_STEPS` | `ICON_GAP` | 20 | StoreStyle |
| `ICON_GAP_UPDATER_ROW` | `ICON_GAP` | 32 | Ui:137 |
| `ICON_GAP_UPDATER_SIDE` | `ICON_GAP` | 40 | UpdaterActivity:608 |
| `ICON_GAP_X50` | `ICON_GAP` | 24 | MenuActivity:226 |
| `INSET_CAST_CARD` | `INSET` | 12 | CastActivity:388 |
| `INSET_CAST_CARD_START` | `INSET` | 20 | CastActivity:388 |
| `INSET_HOME_A` | `INSET` | 18 | SourceMenu:132,140 |
| `INSET_HOME_BAR_INSET` | `INSET` | 20 | BackdropView:60 |
| `INSET_INFO` | `INSET` | 16 | MainActivity:293,299 |
| `INSET_PANE` | `INSET` | 5 | PaneStyle:48 |
| `INSET_PANEL` | `INSET` | 36 | LensMode:363 |
| `INSET_SETUP_HEAD` | `INSET` | 6 | LauncherStep:114,140 |
| `INSET_SETUP_HEADER` | `INSET` | 28 | NetworkStep:586, Ui:209 |
| `INSET_X50_TITLE` | `INSET` | 32 | LensMemoryActivity:76,85 |
| `INSET_X50_TITLE_A` | `INSET` | 48 | FocusActivity:156 |
| `ITEM_GAP_CAST_ASK` | `ITEM_GAP` | 24 | PromptOverlay:81 |
| `ITEM_GAP_CAST_START` | `ITEM_GAP` | 64 | CastActivity:325 |
| `ITEM_GAP_EYE_MASK_MASK` | `ITEM_GAP` | 24 | EyeGuard:445 (kept exact) |
| `ITEM_GAP_EYE_MASK_MASK_A` | `ITEM_GAP` | 60 | EyeGuard:443 (kept exact) |
| `ITEM_GAP_FILES` | `ITEM_GAP` | 14 | FilesActivity:854 |
| `ITEM_GAP_HOME_DESIGN_HEIGHT` | `ITEM_GAP` | 12 | SearchActivity:204, TvKeyboard:183 |
| `ITEM_GAP_HOME_GAP` | `ITEM_GAP` | 8 | FolderFace:25 |
| `ITEM_GAP_HOME_START` | `ITEM_GAP` | 18 | SourceMenu:165 |
| `ITEM_GAP_HOME_STATUS` | `ITEM_GAP` | 4 | StatusView:38 |
| `ITEM_GAP_HOME_STATUS_GAP` | `ITEM_GAP` | 24 | StatusView:48, Theme:54 |
| `ITEM_GAP_HOME_TITLE` | `ITEM_GAP` | 9 | ShelfView:91 |
| `ITEM_GAP_INFO` | `ITEM_GAP` | 48 | MainActivity:128 |
| `ITEM_GAP_INPUT` | `ITEM_GAP` | 20 | BrandCard:96 |
| `ITEM_GAP_KEYS` | `ITEM_GAP` | 12 | KeyBindView:45 |
| `ITEM_GAP_KEY_GUIDE` | `ITEM_GAP` | 48 | KeyGuide:23 |
| `ITEM_GAP_LIVE_BUTTONS` | `ITEM_GAP` | 36 | InstallActivity:570,571 |
| `ITEM_GAP_LIVE_CHECKED` | `ITEM_GAP` | 24 | InstallActivity:281 |
| `ITEM_GAP_PANEL` | `ITEM_GAP` | 96 | Play6ZoomShiftPanel:469 |
| `ITEM_GAP_PANE_GAP` | `ITEM_GAP` | 12 | PaneStyle:25 |
| `ITEM_GAP_PANE_GAP_DENSE` | `ITEM_GAP` | 4 | PaneStyle:26 |
| `ITEM_GAP_PANE_ITEM_GAP` | `ITEM_GAP` | 22 | PaneStyle:55 |
| `ITEM_GAP_RECENTS` | `ITEM_GAP` | 32 | RecentsView:71 |
| `ITEM_GAP_REMOTE` | `ITEM_GAP` | 140 | RemotePrompt:67 |
| `ITEM_GAP_SETUP_A` | `ITEM_GAP` | 56 | AliceStep:99 |
| `ITEM_GAP_SETUP_B` | `ITEM_GAP` | 84 | RemoteStep:133 |
| `ITEM_GAP_SETUP_C` | `ITEM_GAP` | 88 | LauncherStep:73 |
| `ITEM_GAP_SETUP_DOTS` | `ITEM_GAP` | 18 | Dots:35 |
| `ITEM_GAP_SETUP_GAP` | `ITEM_GAP` | 14 | LauncherPreview:19 |
| `ITEM_GAP_SETUP_MANUAL` | `ITEM_GAP` | 20 | NetworkStep:688, Row:98,114, Sheet:55 |
| `ITEM_GAP_SETUP_SEPARATOR` | `ITEM_GAP` | 28 | Ui:235 |
| `ITEM_GAP_SETUP_START` | `ITEM_GAP` | 36 | GoogleStep:238 |
| `ITEM_GAP_SETUP_START_ICON` | `ITEM_GAP` | 22 | Row:86,140 |
| `ITEM_GAP_STORE_BUTTONS` | `ITEM_GAP` | 18 | StoreStyle |
| `ITEM_GAP_STORE_COLUMNS` | `ITEM_GAP` | 48 | StoreStyle |
| `ITEM_GAP_STORE_GRID` | `ITEM_GAP` | 24 | StoreStyle |
| `ITEM_GAP_STORE_PINS` | `ITEM_GAP` | 26 | StoreStyle |
| `ITEM_GAP_STORE_STEPS` | `ITEM_GAP` | 34 | StoreStyle |
| `ITEM_GAP_STORE_TAB` | `ITEM_GAP` | 10 | StoreStyle |
| `ITEM_GAP_UIRES_OPTION` | `ITEM_GAP` | 24 | UiResPanel:442 |
| `ITEM_GAP_UIRES_START_GAP` | `ITEM_GAP` | 28 | UiResPanel:379 |
| `ITEM_GAP_UPDATER_BUTTON` | `ITEM_GAP` | 28 | NoticeActivity:56, UpdaterActivity:334 |
| `ITEM_GAP_UPDATER_PROBLEM` | `ITEM_GAP` | 48 | UpdaterActivity:477,494 |
| `ITEM_GAP_WALL_INTRO` | `ITEM_GAP` | 48 | WallColorWindows:97 |
| `ITEM_GAP_WALL_RESULT` | `ITEM_GAP` | 12 | WallColorWindows:157 |
| `ITEM_GAP_X50` | `ITEM_GAP` | 96 | LensMemoryActivity:89 |
| `ITEM_GAP_ZOOM_TAB` | `ITEM_GAP` | 10 | ZoomStage:154 |
| `LIST_PAD_FILES` | `LIST_PAD` | 12 | FilesActivity:283 |
| `LIST_PAD_HOME` | `LIST_PAD` | 40 | ListPanel:115 |
| `LIST_PAD_INFO_SCROLL` | `LIST_PAD` | 28 | MainActivity:123 |
| `LIST_PAD_INFO_SCROLL_A` | `LIST_PAD` | 36 | MainActivity:123 |
| `LIST_PAD_PANEL` | `LIST_PAD` | 6 | EdgeGrid:58 |
| `LIST_PAD_SETUP_EMPTY` | `LIST_PAD` | 28 | NetworkStep:354, ThemeStep:86 |
| `LIST_PAD_SETUP_LIST` | `LIST_PAD` | 4 | Sheet:73 |
| `LIST_PAD_SETUP_LIST_EMPTY` | `LIST_PAD` | 40 | NetworkStep:354 |
| `MENU_CARD_PAD_H_CUE_PAD_L` | `MENU_CARD_PAD_H` | 24 | PlayCueView:57 |
| `MENU_CARD_PAD_H_CUE_PAD_R` | `MENU_CARD_PAD_H` | 44 | PlayCueView:57 |
| `MENU_CARD_PAD_H_FIELD` | `MENU_CARD_PAD_H` | 40 | TextEditActivity:93 |
| `MENU_CARD_PAD_H_OUT_CARD` | `MENU_CARD_PAD_H` | 24 | OutputSheet:183 |
| `MENU_CARD_PAD_H_OUT_OUTPUT_SHEET` | `MENU_CARD_PAD_H` | 16 | OutputSheet:91 |
| `MENU_CARD_PAD_H_OVERLAY_CHIPS` | `MENU_CARD_PAD_H` | 12 | SignalWindow:176,188 |
| `MENU_CARD_PAD_H_OVERLAY_SHEET` | `MENU_CARD_PAD_H` | 28 | SensorWindow:127, SignalWindow:93 |
| `MENU_CARD_PAD_H_QUICK_PAD_H` | `MENU_CARD_PAD_H` | 14 | Tile:48 |
| `MENU_CARD_PAD_H_QUICK_WIDE_PAD_H` | `MENU_CARD_PAD_H` | 32 | Tile:49 |
| `MENU_CARD_PAD_H_SOURCE_PAD_END` | `MENU_CARD_PAD_H` | 28 | SourceOsd:43 |
| `MENU_CARD_PAD_H_SOURCE_PAD_START` | `MENU_CARD_PAD_H` | 12 | SourceOsd:42 |
| `MENU_CARD_PAD_V_FIELD_CARD` | `MENU_CARD_PAD_V` | 30 | TextEditActivity:93 |
| `MENU_CARD_PAD_V_FIELD_CARD_TOP` | `MENU_CARD_PAD_V` | 34 | TextEditActivity:93 |
| `MENU_CARD_PAD_V_OUT_CARD` | `MENU_CARD_PAD_V` | 22 | OutputSheet:183 |
| `MENU_CARD_PAD_V_OUT_OUTPUT_SHEET` | `MENU_CARD_PAD_V` | 30 | OutputSheet:91 |
| `MENU_CARD_PAD_V_OVERLAY_BOX` | `MENU_CARD_PAD_V` | 24 | SensorWindow:127, SignalWindow:93 |
| `MENU_CARD_PAD_V_OVERLAY_SHEET` | `MENU_CARD_PAD_V` | 20 | SensorWindow:127, SignalWindow:93 |
| `MENU_CARD_PAD_V_OVERLAY_STATUS` | `MENU_CARD_PAD_V` | 9 | SignalWindow:188 |
| `MENU_CARD_PAD_V_OVERLAY_TEXT` | `MENU_CARD_PAD_V` | 3 | SensorWindow:89 |
| `MENU_CHIP_PAD_H_CUE` | `MENU_CHIP_PAD_H` | 14 | PlayCueView:60 |
| `MENU_CHIP_PAD_H_OUT` | `MENU_CHIP_PAD_H` | 18 | OutputSheet:291 |
| `MENU_EDGE_CUE` | `MENU_EDGE` | 120 | PlayCueView:58 |
| `MENU_EDGE_FIELD` | `MENU_EDGE` | 150 | TextEditActivity:146 |
| `MENU_EDGE_OUT` | `MENU_EDGE` | 40 | OutputSheet:74 |
| `MENU_ICON_GAP_CUE` | `MENU_ICON_GAP` | 24 | PlayCueView:58 |
| `MENU_ICON_GAP_OUT_ROW` | `MENU_ICON_GAP` | 8 | OutputSheet:265 |
| `MENU_ICON_GAP_OUT_ROW_END` | `MENU_ICON_GAP` | 18 | OutputSheet:254 |
| `MENU_ICON_GAP_OUT_SEPARATOR` | `MENU_ICON_GAP` | 22 | OutputSheet:219 |
| `MENU_ICON_GAP_OVERLAY` | `MENU_ICON_GAP` | 10 | SignalWindow:164 |
| `MENU_INSET_OUT` | `MENU_INSET` | 10 | OutputSheet:102 |
| `MENU_ITEM_GAP_CUE` | `MENU_ITEM_GAP` | 10 | PlayCueView:61 |
| `MENU_ITEM_GAP_GAME` | `MENU_ITEM_GAP` | 12 | GmView:316 |
| `MENU_ITEM_GAP_OVERLAY_CHIPS` | `MENU_ITEM_GAP` | 6 | SignalWindow:171 |
| `MENU_ITEM_GAP_OVERLAY_ICON_LINE` | `MENU_ITEM_GAP` | 10 | OverlayWindow:362 |
| `MENU_ITEM_GAP_PIN` | `MENU_ITEM_GAP` | 20 | PinRow:28 |
| `MENU_ITEM_GAP_QUICK` | `MENU_ITEM_GAP` | 14 | TileGrid:30 |
| `MENU_LIST_PAD_EDIT` | `MENU_LIST_PAD` | 6 | QuickEditSheet:61 |
| `MENU_LIST_PAD_GAME` | `MENU_LIST_PAD` | 22 | GmView:316,317 |
| `MENU_LIST_PAD_OUT` | `MENU_LIST_PAD` | 4 | OutputSheet:112 |
| `MENU_LIST_PAD_QUICK` | `MENU_LIST_PAD` | 10 | TileGrid:30 |
| `MENU_ROW_PAD_H_OUT_ROW` | `MENU_ROW_PAD_H` | 12 | OutputSheet:242 |
| `MENU_ROW_PAD_H_OUT_ROW_START` | `MENU_ROW_PAD_H` | 20 | OutputSheet:242 |
| `MENU_ROW_PAD_H_OVERLAY_POPUP_ROW` | `MENU_ROW_PAD_H` | 10 | SignalWindow:153 |
| `MENU_ROW_PAD_H_OVERLAY_POPUP_ROW_START` | `MENU_ROW_PAD_H` | 14 | SignalWindow:153 |
| `MENU_ROW_PAD_H_STRIP` | `MENU_ROW_PAD_H` | 18 | AdjustStrip:56 |
| `MENU_ROW_PAD_V_OUT` | `MENU_ROW_PAD_V` | 4 | OutputSheet:247 |
| `MENU_ROW_PAD_V_OVERLAY` | `MENU_ROW_PAD_V` | 8 | SignalWindow:153 |
| `MENU_SECTION_GAP_EDIT` | `MENU_SECTION_GAP` | 12 | QuickEditSheet:78 |
| `MENU_SECTION_GAP_GAME` | `MENU_SECTION_GAP` | 26 | GmView:316 |
| `MENU_SECTION_GAP_LIST` | `MENU_SECTION_GAP` | 6 | QpdAll:72 |
| `MENU_SECTION_GAP_OUT_CARD` | `MENU_SECTION_GAP` | 2 | OutputSheet:201 |
| `MENU_SECTION_GAP_OUT_CARD_BOTTOM` | `MENU_SECTION_GAP` | 16 | OutputSheet:210 |
| `MENU_SECTION_GAP_OUT_OUTPUT_SHEET` | `MENU_SECTION_GAP` | 8 | OutputSheet:106 |
| `MENU_TEXT_GAP_EDIT` | `MENU_TEXT_GAP` | 12 | QuickEditSheet:189 |
| `MENU_TEXT_GAP_FIELD_A` | `MENU_TEXT_GAP` | 22 | TextEditActivity:136 |
| `MENU_TEXT_GAP_FIELD_TOP` | `MENU_TEXT_GAP` | 14 | TextEditActivity:141 |
| `MENU_TEXT_GAP_QUICK_LABEL_GAP` | `MENU_TEXT_GAP` | 16 | Tile:48 |
| `MENU_TEXT_GAP_QUICK_VALUE_GAP` | `MENU_TEXT_GAP` | 6 | Tile:48 |
| `MENU_TITLE_GAP_OUT` | `MENU_TITLE_GAP` | 20 | OutputSheet:106 |
| `MENU_TITLE_GAP_OVERLAY` | `MENU_TITLE_GAP` | 24 | SignalPlace:18 |
| `OFFSET_HOME` | `OFFSET` | 6 | TileView:48 |
| `OFFSET_ZOOM_GUIDE` | `OFFSET` | 72 | ZoomStage:54 |
| `OFFSET_ZOOM_TABS` | `OFFSET` | 72 | ZoomStage:139 |
| `PAGE_PAD_H_CAST` | `PAGE_PAD_H` | 48 | CastActivity:602 |
| `PAGE_PAD_H_FILES` | `PAGE_PAD_H` | 24 | FilesActivity:722 |
| `PAGE_PAD_H_HOME_DETAILS` | `PAGE_PAD_H` | 48 | DetailsView:42 |
| `PAGE_PAD_H_HOME_START` | `PAGE_PAD_H` | 100 | SearchActivity:243 |
| `PAGE_PAD_H_INPUT` | `PAGE_PAD_H` | 40 | PlugTipWindow:176 |
| `PAGE_PAD_H_LANGUAGES` | `PAGE_PAD_H` | 192 | LanguagesActivity:68 |
| `PAGE_PAD_H_LIVE` | `PAGE_PAD_H` | 128 | AboutActivity:35, InstallActivity:82 |
| `PAGE_PAD_H_PANE_CODE_PAD_H` | `PAGE_PAD_H` | 44 | PaneStyle:58 |
| `PAGE_PAD_H_PANE_GUIDE_PAD_END` | `PAGE_PAD_H` | 72 | PaneStyle:23 |
| `PAGE_PAD_H_PANE_GUIDE_PAD_START` | `PAGE_PAD_H` | 120 | PaneStyle:23,25 |
| `PAGE_PAD_H_PANE_PAD_START` | `PAGE_PAD_H` | 64 | PaneStyle:25 |
| `PAGE_PAD_H_PARENTAL` | `PAGE_PAD_H` | 28 | PinActivity:81 |
| `PAGE_PAD_H_SETUP_FIELD` | `PAGE_PAD_H` | 28 | NetworkStep:343, Field:37 |
| `PAGE_PAD_H_SETUP_NOTE` | `PAGE_PAD_H` | 24 | DoneStep:185 |
| `PAGE_PAD_H_SETUP_TILE` | `PAGE_PAD_H` | 26 | Tile:33 |
| `PAGE_PAD_H_SLEEP` | `PAGE_PAD_H` | 24 | SleepTimerCard:62 |
| `PAGE_PAD_H_UPDATER_A` | `PAGE_PAD_H` | 16 | UpdaterActivity:57 |
| `PAGE_PAD_H_UPDATER_CHANGELOG` | `PAGE_PAD_H` | 24 | UpdaterActivity:513 |
| `PAGE_PAD_H_UPDATER_SIDE` | `PAGE_PAD_H` | 40 | UpdaterActivity:595 |
| `PAGE_PAD_H_X50_BAR` | `PAGE_PAD_H` | 56 | FocusActivity:144 |
| `PAGE_PAD_H_X50_PAGE` | `PAGE_PAD_H` | 40 | MenuActivity:198 |
| `PAGE_PAD_V_CAST_COLS` | `PAGE_PAD_V` | 64 | CastActivity:294 |
| `PAGE_PAD_V_CAST_COLS_TOP` | `PAGE_PAD_V` | 80 | CastActivity:294 |
| `PAGE_PAD_V_CAST_EDIT_PROJECTOR_NAME` | `PAGE_PAD_V` | 16 | CastActivity:602 |
| `PAGE_PAD_V_CAST_HEADLINE` | `PAGE_PAD_V` | 8 | CastActivity:310 |
| `PAGE_PAD_V_CAST_HEADLINE_BOTTOM` | `PAGE_PAD_V` | 28 | CastActivity:310 |
| `PAGE_PAD_V_FILES_BAR` | `PAGE_PAD_V` | 24 | PlayerActivity:90 |
| `PAGE_PAD_V_FILES_COL` | `PAGE_PAD_V` | 28 | FilesActivity:263 |
| `PAGE_PAD_V_FILES_COL_TOP` | `PAGE_PAD_V` | 44 | FilesActivity:263 |
| `PAGE_PAD_V_HOME_SAFE` | `PAGE_PAD_V` | 64 | SafeModeView:46 |
| `PAGE_PAD_V_INPUT` | `PAGE_PAD_V` | 24 | PlugTipWindow:176 |
| `PAGE_PAD_V_LANGUAGES_COL` | `PAGE_PAD_V` | 48 | LanguagesActivity:68 |
| `PAGE_PAD_V_LANGUAGES_COL_TOP` | `PAGE_PAD_V` | 64 | LanguagesActivity:68 |
| `PAGE_PAD_V_LIVE_COL` | `PAGE_PAD_V` | 72 | InstallActivity:82 |
| `PAGE_PAD_V_LIVE_COL_A` | `PAGE_PAD_V` | 80 | AboutActivity:35, InstallActivity:82 |
| `PAGE_PAD_V_PANEL_CAPTION` | `PAGE_PAD_V` | 80 | LensMode:350 |
| `PAGE_PAD_V_PANEL_TEXT` | `PAGE_PAD_V` | 6 | SpeakerMode:545 |
| `PAGE_PAD_V_PANE_FOOT_BOTTOM` | `PAGE_PAD_V` | 72 | PaneStyle:27 |
| `PAGE_PAD_V_PANE_PAD_BOTTOM` | `PAGE_PAD_V` | 120 | PaneStyle:24 |
| `PAGE_PAD_V_PANE_PROG_PAD_BOTTOM` | `PAGE_PAD_V` | 28 | PaneStyle:56 |
| `PAGE_PAD_V_PANE_PROG_PAD_TOP` | `PAGE_PAD_V` | 8 | PaneStyle:56 |
| `PAGE_PAD_V_RECENTS_A` | `PAGE_PAD_V` | 96 | RecentsView:94 |
| `PAGE_PAD_V_RECENTS_TOP` | `PAGE_PAD_V` | 92 | RecentsView:101 |
| `PAGE_PAD_V_SETUP_LEFT` | `PAGE_PAD_V` | 300 | SetupActivity:483 |
| `PAGE_PAD_V_SETUP_LEFT_HEAD` | `PAGE_PAD_V` | 72 | WelcomeStep:59 |
| `PAGE_PAD_V_SETUP_LIST` | `PAGE_PAD_V` | 12 | NetworkStep:343 |
| `PAGE_PAD_V_SETUP_NOTE` | `PAGE_PAD_V` | 8 | DoneStep:185 |
| `PAGE_PAD_V_SETUP_NOTE_TOP` | `PAGE_PAD_V` | 14 | DoneStep:185 |
| `PAGE_PAD_V_SETUP_TILE` | `PAGE_PAD_V` | 22 | Tile:33 |
| `PAGE_PAD_V_SETUP_TILE_TOP` | `PAGE_PAD_V` | 26 | Tile:33 |
| `PAGE_PAD_V_SETUP_TITLES` | `PAGE_PAD_V` | 110 | SetupActivity:483,697 |
| `PAGE_PAD_V_SETUP_TOP` | `PAGE_PAD_V` | 18 | LauncherStep:78 |
| `PAGE_PAD_V_UPDATER` | `PAGE_PAD_V` | 64 | UpdaterActivity:50 |
| `PAGE_PAD_V_X50_BAR` | `PAGE_PAD_V` | 28 | FocusActivity:144,145 |
| `PAGE_PAD_V_X50_PAGE` | `PAGE_PAD_V` | 48 | MenuActivity:199 |
| `ROW_GAP_CAST` | `ROW_GAP` | 24 | CastActivity:399 |
| `ROW_GAP_EYE_MASK` | `ROW_GAP` | 60 | EyeGuard:448 (kept exact) |
| `ROW_GAP_FILES` | `ROW_GAP` | 16 | FilesActivity:302 |
| `ROW_GAP_HOME_A` | `ROW_GAP` | 12 | CalmView:62 |
| `ROW_GAP_HOME_ROW_GAP` | `ROW_GAP` | 76 | SearchActivity:90 |
| `ROW_GAP_HOME_TOP` | `ROW_GAP` | 8 | ShelfView:104 |
| `ROW_GAP_LANGUAGES` | `ROW_GAP` | 12 | LanguagesActivity:100 |
| `ROW_GAP_LIVE_CARD` | `ROW_GAP` | 16 | AboutActivity:78 |
| `ROW_GAP_LIVE_CARD_A` | `ROW_GAP` | 28 | AboutActivity:70,79 |
| `ROW_GAP_LIVE_GOOGLE_ROW` | `ROW_GAP` | 8 | InstallActivity:197,283 |
| `ROW_GAP_LIVE_GOOGLE_ROW_A` | `ROW_GAP` | 20 | InstallActivity:197,283 |
| `ROW_GAP_LIVE_TITLE` | `ROW_GAP` | 40 | InstallActivity:513 |
| `ROW_GAP_PANE_BOTTOM` | `ROW_GAP` | 16 | PaneRow:81 |
| `ROW_GAP_PANE_ROW_SUB_GAP` | `ROW_GAP` | 6 | PaneStyle:45 |
| `ROW_GAP_PARENTAL_A` | `ROW_GAP` | 56 | PinActivity:64 |
| `ROW_GAP_PARENTAL_B` | `ROW_GAP` | 60 | RestActivity:41 |
| `ROW_GAP_PARENTAL_BOTTOM` | `ROW_GAP` | 44 | PinActivity:65 |
| `ROW_GAP_PARENTAL_TOP` | `ROW_GAP` | 24 | RestActivity:40 |
| `ROW_GAP_SETUP_A` | `ROW_GAP` | 26 | LauncherStep:135 |
| `ROW_GAP_SETUP_B` | `ROW_GAP` | 30 | DoneStep:168 |
| `ROW_GAP_SETUP_BOTTOM` | `ROW_GAP` | 6 | ThemeStep:81 |
| `ROW_GAP_SETUP_C` | `ROW_GAP` | 48 | AliceStep:97 |
| `ROW_GAP_SETUP_D` | `ROW_GAP` | 56 | SetupActivity:515 |
| `ROW_GAP_SETUP_FAILED` | `ROW_GAP` | 28 | GoogleStep:201,236, NetworkStep:690, Sheet:46 |
| `ROW_GAP_SETUP_FAILED_TOP` | `ROW_GAP` | 32 | GoogleStep:195, NetworkStep:939 |
| `ROW_GAP_SETUP_MANUAL` | `ROW_GAP` | 12 | NetworkStep:676 |
| `ROW_GAP_SETUP_PASSWORD` | `ROW_GAP` | 34 | NetworkStep:624 |
| `ROW_GAP_SETUP_SHEET` | `ROW_GAP` | 24 | Sheet:43 |
| `ROW_GAP_SETUP_TOP` | `ROW_GAP` | 20 | PictureStep:92 |
| `ROW_GAP_UIRES` | `ROW_GAP` | 64 | UiResPanel:388 |
| `ROW_GAP_UPDATER_CHANGELOG` | `ROW_GAP` | 28 | UpdaterActivity:520 |
| `ROW_GAP_UPDATER_PROBLEM` | `ROW_GAP` | 20 | UpdaterActivity:479 |
| `ROW_GAP_UPDATER_PROGRESS` | `ROW_GAP` | 24 | UpdaterActivity:341 |
| `ROW_GAP_WALL` | `ROW_GAP` | 48 | WallColorWindows:97 |
| `ROW_PAD_H_CAST` | `ROW_PAD_H` | 20 | CastActivity:531 |
| `ROW_PAD_H_FILES_BASE_ROW` | `ROW_PAD_H` | 28 | FilesActivity:739 |
| `ROW_PAD_H_FILES_FORM` | `ROW_PAD_H` | 20 | Prompt:206 |
| `ROW_PAD_H_HOME` | `ROW_PAD_H` | 20 | SourceMenu:146 |
| `ROW_PAD_H_INFO` | `ROW_PAD_H` | 28 | MainActivity:158 |
| `ROW_PAD_H_LANGUAGES` | `ROW_PAD_H` | 40 | LanguagesActivity:96 |
| `ROW_PAD_H_LIVE_GOOGLE_ROW` | `ROW_PAD_H` | 36 | InstallActivity:176 |
| `ROW_PAD_H_LIVE_ROW` | `ROW_PAD_H` | 44 | InstallActivity:176 |
| `ROW_PAD_H_PANE` | `ROW_PAD_H` | 32 | PaneStyle:42 |
| `ROW_PAD_H_SETUP` | `ROW_PAD_H` | 28 | Row:34,59 |
| `ROW_PAD_H_UIRES` | `ROW_PAD_H` | 40 | UiResPanel:424 |
| `ROW_PAD_H_UPDATER` | `ROW_PAD_H` | 40 | Ui:122 |
| `ROW_PAD_H_X50` | `ROW_PAD_H` | 32 | LensMemoryActivity:244 |
| `ROW_PAD_V_CAST` | `ROW_PAD_V` | 28 | PromptOverlay:76 |
| `ROW_PAD_V_FILES` | `ROW_PAD_V` | 14 | Prompt:206 |
| `ROW_PAD_V_INFO` | `ROW_PAD_V` | 16 | MainActivity:204 |
| `ROW_PAD_V_LANGUAGES` | `ROW_PAD_V` | 12 | LanguagesActivity:96 |
| `ROW_PAD_V_LIVE` | `ROW_PAD_V` | 32 | InstallActivity:176 |
| `ROW_PAD_V_PANE` | `ROW_PAD_V` | 7 | PaneStyle:55 |
| `ROW_PAD_V_PANEL` | `ROW_PAD_V` | 6 | OpticalZoomPanel:577 |
| `ROW_PAD_V_SETUP_COMPACT` | `ROW_PAD_V` | 6 | Row:59 |
| `ROW_PAD_V_SETUP_ROW` | `ROW_PAD_V` | 12 | Row:34 |
| `ROW_PAD_V_UIRES_OPTION` | `ROW_PAD_V` | 22 | UiResPanel:424 |
| `ROW_PAD_V_UIRES_ROW` | `ROW_PAD_V` | 24 | UiResPanel:424 |
| `ROW_PAD_V_UPDATER_QR_ROW` | `ROW_PAD_V` | 12 | UpdaterActivity:618 |
| `ROW_PAD_V_UPDATER_ROW` | `ROW_PAD_V` | 26 | Ui:122 |
| `ROW_PAD_V_UPDATER_SIDE` | `ROW_PAD_V` | 8 | UpdaterActivity:602 |
| `ROW_PAD_V_X50` | `ROW_PAD_V` | 24 | LensMemoryActivity:244,245 |
| `SECTION_GAP_AIRPLAY` | `SECTION_GAP` | 64 | MirrorActivity:457 |
| `SECTION_GAP_EYE` | `SECTION_GAP` | 40 | NoticeActivity:76 |
| `SECTION_GAP_FILES_A` | `SECTION_GAP` | 20 | FilesActivity:289 |
| `SECTION_GAP_FILES_INFO` | `SECTION_GAP` | 14 | Prompt:176 |
| `SECTION_GAP_FILES_PROMPT` | `SECTION_GAP` | 24 | Prompt:80 |
| `SECTION_GAP_FILES_PROMPT_TOP` | `SECTION_GAP` | 36 | Prompt:91 |
| `SECTION_GAP_FILES_TOP` | `SECTION_GAP` | 16 | PlayerActivity:99 |
| `SECTION_GAP_HOME_A` | `SECTION_GAP` | 8 | SourceMenu:140 |
| `SECTION_GAP_HOME_B` | `SECTION_GAP` | 28 | ShelfView:111 |
| `SECTION_GAP_HOME_BODY` | `SECTION_GAP` | 24 | DetailsView:47 |
| `SECTION_GAP_HOME_C` | `SECTION_GAP` | 72 | SearchActivity:200,244 |
| `SECTION_GAP_HOME_D` | `SECTION_GAP` | 84 | SearchActivity:205 |
| `SECTION_GAP_HOME_DETAILS` | `SECTION_GAP` | 10 | DetailsView:46 |
| `SECTION_GAP_HOME_E` | `SECTION_GAP` | 180 | SearchActivity:253 |
| `SECTION_GAP_HOME_META` | `SECTION_GAP` | 18 | DetailsView:45 |
| `SECTION_GAP_HOME_TOP` | `SECTION_GAP` | 14 | SourceMenu:132 |
| `SECTION_GAP_LIVE_DOWNLOAD` | `SECTION_GAP` | 20 | InstallActivity:211,257,282 |
| `SECTION_GAP_LIVE_DOWNLOAD_TOP` | `SECTION_GAP` | 28 | InstallActivity:211,405 |
| `SECTION_GAP_LIVE_PROGRESS` | `SECTION_GAP` | 24 | InstallActivity:405 |
| `SECTION_GAP_PANEL` | `SECTION_GAP` | 8 | OpticalZoomPanel:554,555 |
| `SECTION_GAP_PANE_BAR_GAP` | `SECTION_GAP` | 28 | PaneStyle:57 |
| `SECTION_GAP_PANE_CODE_BOTTOM` | `SECTION_GAP` | 18 | PaneStyle:59 |
| `SECTION_GAP_PANE_CODE_GAP` | `SECTION_GAP` | 10 | PaneStyle:58 |
| `SECTION_GAP_PANE_FOOT_GAP` | `SECTION_GAP` | 14 | PaneStyle:27 |
| `SECTION_GAP_PANE_SECTION_BOTTOM` | `SECTION_GAP` | 4 | PaneStyle:54 |
| `SECTION_GAP_PANE_SECTION_BREAK` | `SECTION_GAP` | 26 | PaneStyle:54 |
| `SECTION_GAP_PANE_SECTION_TOP` | `SECTION_GAP` | 6 | PaneStyle:54 |
| `SECTION_GAP_RECENTS` | `SECTION_GAP` | 40 | RecentsView:119 |
| `SECTION_GAP_REMOTE` | `SECTION_GAP` | 48 | RemotePrompt:195 |
| `SECTION_GAP_SETUP_A` | `SECTION_GAP` | 44 | ThemeStep:85 |
| `SECTION_GAP_SETUP_B` | `SECTION_GAP` | 64 | LauncherStep:75 |
| `SECTION_GAP_SETUP_BOTTOM` | `SECTION_GAP` | 6 | GoogleStep:324, NetworkStep:415, WelcomeStep:135 |
| `SECTION_GAP_SETUP_LIST` | `SECTION_GAP` | 28 | SetupActivity:491, NetworkStep:362,664 |
| `SECTION_GAP_SETUP_PASSWORD` | `SECTION_GAP` | 18 | NetworkStep:605 |
| `SECTION_GAP_SETUP_TOP` | `SECTION_GAP` | 10 | AliceStep:86 |
| `SECTION_GAP_STORE_PINS` | `SECTION_GAP` | 14 | StoreStyle |
| `SECTION_GAP_UPDATER_BOTTOM` | `SECTION_GAP` | 44 | NoticeActivity:45 |
| `SECTION_GAP_UPDATER_MAIN` | `SECTION_GAP` | 24 | NoticeActivity:41, UpdaterActivity:414 |
| `SECTION_GAP_UPDATER_PROBLEM` | `SECTION_GAP` | 20 | NoticeActivity:43, UpdaterActivity:467,471 |
| `SECTION_GAP_UPDATER_SIDE` | `SECTION_GAP` | 32 | UpdaterActivity:623 |
| `SECTION_GAP_VIDEO_TIP` | `SECTION_GAP` | 20 | VideoCards (the screen tip: above its OK line) (kept exact) |
| `SECTION_GAP_WALL_INTRO` | `SECTION_GAP` | 16 | WallColorWindows:93,188 |
| `SECTION_GAP_WALL_INTRO_TOP` | `SECTION_GAP` | 32 | WallColorWindows:80 |
| `SECTION_GAP_WALL_SAVE_ASK` | `SECTION_GAP` | 36 | WallColorWindows:185 |
| `SECTION_GAP_WALL_TOP` | `SECTION_GAP` | 40 | WallColorWindows:90 |
| `SECTION_GAP_X50` | `SECTION_GAP` | 28 | MenuActivity:133 |
| `TEXT_GAP_CAST_CAP` | `TEXT_GAP` | 40 | CastActivity:305 |
| `TEXT_GAP_CAST_HEADER` | `TEXT_GAP` | 10 | CastActivity:520 |
| `TEXT_GAP_CAST_HEADER_TOP` | `TEXT_GAP` | 28 | CastActivity:520 |
| `TEXT_GAP_CAST_SUB` | `TEXT_GAP` | 12 | CastActivity:302 |
| `TEXT_GAP_DREAM_AMPM_GAP` | `TEXT_GAP` | 18 | ClockView:51 |
| `TEXT_GAP_DREAM_DATE_GAP` | `TEXT_GAP` | 44 | ClockView:52 |
| `TEXT_GAP_EYE` | `TEXT_GAP` | 24 | CoverActivity:79, NoticeActivity:67 |
| `TEXT_GAP_EYE_MASK` | `TEXT_GAP` | 56 | EyeGuard:455 (kept exact) |
| `TEXT_GAP_FILES_CARD` | `TEXT_GAP` | 6 | FilesActivity:453,715 |
| `TEXT_GAP_FILES_CARD_TOP` | `TEXT_GAP` | 10 | FilesActivity:447 |
| `TEXT_GAP_FILES_FORM` | `TEXT_GAP` | 8 | Prompt:210 |
| `TEXT_GAP_FILES_FORM_TOP` | `TEXT_GAP` | 22 | Prompt:195 |
| `TEXT_GAP_FILES_SHEET` | `TEXT_GAP` | 28 | Sheet:54 |
| `TEXT_GAP_HOME_CALM` | `TEXT_GAP` | 6 | CalmView:35 |
| `TEXT_GAP_HOME_SAFE_BUTTON` | `TEXT_GAP` | 12 | SafeModeView:91 |
| `TEXT_GAP_HOME_SAFE_SAFE_MODE` | `TEXT_GAP` | 32 | SafeModeView:57 |
| `TEXT_GAP_HOME_TOP` | `TEXT_GAP` | 3 | SourceMenu:161 |
| `TEXT_GAP_INFO_DETAILS` | `TEXT_GAP` | 8 | MainActivity:104,293,299 |
| `TEXT_GAP_INFO_HDMI_PAGE` | `TEXT_GAP` | 32 | MainActivity:255,260 |
| `TEXT_GAP_INFO_SUB` | `TEXT_GAP` | 40 | MainActivity:104 |
| `TEXT_GAP_INPUT` | `TEXT_GAP` | 56 | PlugTipWindow:180 |
| `TEXT_GAP_LIVE_BODY` | `TEXT_GAP` | 24 | InstallActivity:518 |
| `TEXT_GAP_LIVE_BOTTOM` | `TEXT_GAP` | 36 | AboutActivity:40 |
| `TEXT_GAP_LIVE_GOOGLE_ROW` | `TEXT_GAP` | 8 | InstallActivity:183 |
| `TEXT_GAP_LIVE_PROGRESS` | `TEXT_GAP` | 12 | InstallActivity:407 |
| `TEXT_GAP_NOTIFY` | `TEXT_GAP` | 6 | Notify:73 (kept exact) |
| `TEXT_GAP_PANEL` | `TEXT_GAP` | 18 | LensMode:363,364 |
| `TEXT_GAP_PANE_META_GAP` | `TEXT_GAP` | 56 | PaneStyle:36 |
| `TEXT_GAP_PANE_META_VALUE_GAP` | `TEXT_GAP` | 8 | PaneStyle:37 |
| `TEXT_GAP_PANE_PROG_SUB_GAP` | `TEXT_GAP` | 18 | PaneStyle:57 |
| `TEXT_GAP_RECENTS_COLUMN` | `TEXT_GAP` | 4 | RecentsView:297 |
| `TEXT_GAP_RECENTS_COLUMN_TOP` | `TEXT_GAP` | 20 | RecentsView:303 |
| `TEXT_GAP_RECENTS_TOP` | `TEXT_GAP` | 22 | RecentsView:293 |
| `TEXT_GAP_REMOTE_A` | `TEXT_GAP` | 20 | RemotePrompt:199 |
| `TEXT_GAP_REMOTE_B` | `TEXT_GAP` | 28 | RemotePrompt:169 |
| `TEXT_GAP_REMOTE_TOP` | `TEXT_GAP` | 56 | RemotePrompt:220 |
| `TEXT_GAP_SETUP_A` | `TEXT_GAP` | 6 | PictureStep:171 |
| `TEXT_GAP_SETUP_B` | `TEXT_GAP` | 14 | GoogleStep:228 |
| `TEXT_GAP_SETUP_BOTTOM` | `TEXT_GAP` | 2 | DoneStep:196 |
| `TEXT_GAP_SETUP_C` | `TEXT_GAP` | 18 | RemoteStep:113 |
| `TEXT_GAP_SETUP_D` | `TEXT_GAP` | 24 | GoogleStep:232 |
| `TEXT_GAP_SETUP_E` | `TEXT_GAP` | 56 | SetupActivity:521 |
| `TEXT_GAP_SETUP_LIST` | `TEXT_GAP` | 12 | NetworkStep:365,680 |
| `TEXT_GAP_SETUP_PASSWORD` | `TEXT_GAP` | 10 | NetworkStep:586 |
| `TEXT_GAP_SETUP_SHEET` | `TEXT_GAP` | 20 | AliceStep:82, Sheet:40 |
| `TEXT_GAP_SETUP_TOP` | `TEXT_GAP` | 8 | GoogleStep:233, LauncherStep:141 |
| `TEXT_GAP_SETUP_WORKING` | `TEXT_GAP` | 28 | SetupActivity:551 |
| `TEXT_GAP_STORE_BY` | `TEXT_GAP` | 8 | StoreStyle |
| `TEXT_GAP_STORE_HERO_BY` | `TEXT_GAP` | 14 | StoreStyle |
| `TEXT_GAP_UIRES_OPTION` | `TEXT_GAP` | 6 | UiResPanel:452 |
| `TEXT_GAP_UIRES_TEXT` | `TEXT_GAP` | 8 | UiResPanel:364 |
| `TEXT_GAP_UPDATER_BODY` | `TEXT_GAP` | 20 | NoticeActivity:39, UpdaterActivity:316 |
| `TEXT_GAP_UPDATER_BRAND` | `TEXT_GAP` | 28 | UpdaterActivity:304 |
| `TEXT_GAP_UPDATER_NOTES` | `TEXT_GAP` | 10 | UpdaterActivity changelog: the air between two lines of the notes list |
| `TEXT_GAP_UPDATER_SIDE` | `TEXT_GAP` | 44 | UpdaterActivity:608 |
| `TEXT_GAP_UPDATER_TITLE` | `TEXT_GAP` | 24 | UpdaterActivity:310 |
| `TEXT_GAP_X50` | `TEXT_GAP` | 20 | LensMemoryActivity:85 |
| `TEXT_GAP_ZOOM` | `TEXT_GAP` | 24 | ZoomStage:54 |
| `TITLE_GAP_FILES` | `TITLE_GAP` | 8 | Sheet:53 |
| `TITLE_GAP_HOME` | `TITLE_GAP` | 10 | SourceMenu:132 |
| `TITLE_GAP_PANE` | `TITLE_GAP` | 28 | PaneStyle:36 |
| `TITLE_GAP_SETUP_HEADER` | `TITLE_GAP` | 12 | Ui:209 |
| `TITLE_GAP_SETUP_ROW` | `TITLE_GAP` | 4 | Row:52, Tile:47 |
| `TITLE_GAP_VIDEO_TIP` | `TITLE_GAP` | 12 | VideoCards (the screen tip: its text under the title) (kept exact) |
| `TITLE_GAP_WALL_INTRO` | `TITLE_GAP` | 28 | WallColorWindows:85 |
| `TITLE_GAP_WALL_SAVE_ASK` | `TITLE_GAP` | 20 | WallColorWindows:180 |
| `TITLE_GAP_X50_PLACEMENT_LIST` | `TITLE_GAP` | 24 | LensMemoryActivity:76, MenuActivity:538,792 |
| `TITLE_GAP_X50_TITLE` | `TITLE_GAP` | 8 | MenuActivity:121,134 |

Steps `S<value>` (`S1_5` = 1.5): 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 14, 16, 18, 20, 22, 24, 26, 28, 30, 32, 34, 36, 40, 44, 46, 48, 52, 56, 60, 64, 72, 76, 80, 84, 88, 92, 96, 100, 104, 110, 112, 120, 124, 128, 140, 144, 150, 180, 192, 220, 240, 300. Code takes a role or a variant, never a step (check_theme, category step).

### Theme.Elevation (shadows: blur and offset)

| role | value | use |
|---|---|---|
| `NONE` | 0 | No shadow: a flat panel or window. |
| `E1_Y` | 6 | Resting elevation of tiles in the light theme: offset (colour Palette.elevation). |
| `E1_BLUR` | 16 | Resting elevation of tiles in the light theme: blur. |

Steps `E<value>` (`E1_5` = 1.5): 2, 4, 5, 6, 8, 10, 12, 14, 15, 16, 18, 20, 24, 30, 35, 40.

### Theme.Size (component sizes, roles only)

| role | variant of | value | use |
|---|---|---|---|
| `LIST_ROW_H` |  | 84 | A list row. |
| `LIST_ROW_H_SHORT` |  | 62 | A short list row. |
| `SETUP_SPLIT_X` |  | 880 | Where Setup's two columns split. |
| `CARD_W` |  | `Grid.CARD_W` | Landscape card (Grid). |
| `CARD_H` |  | `Grid.CARD_H` | Landscape card (Grid). |
| `BANNER_W` |  | `Grid.BANNER_W` | App banner (Grid). |
| `BANNER_H` |  | `Grid.BANNER_H` | App banner (Grid). |
| `INPUT_W` |  | `Grid.INPUT_W` | Input tile (Grid). |
| `INPUT_H` |  | `Grid.INPUT_H` | Input tile (Grid). |
| `BUTTON_H` |  | 56 | A button. |
| `BUTTON_H_SETUP` |  | 64 | A Setup button. |
| `BUTTON_MIN_W` |  | 220 | The least width of a 2.0 button. |
| `PANEL_W` |  | 540 | A 2.0 side panel. |
| `PANEL_ROW_H` |  | 80 | A 2.0 side panel row. |
| `XGIMI_ROW_H` |  | 92 | The stock XGIMI panel row. |
| `XGIMI_ROW_SLIDER_H` |  | 120 | The stock XGIMI slider row. |
| `XGIMI_HEADER_H` |  | 64 | The stock XGIMI panel header. |
| `XGIMI_NOTIFY_W` |  | 468 | The stock XGIMI notifier. |
| `XGIMI_NOTIFY_H` |  | 156 | The stock XGIMI notifier. |
| `XGIMI_NOTIFY_ICON` |  | 72 | The stock XGIMI notifier icon. |
| `XGIMI_DIALOG_W` |  | 860 | The stock XGIMI dialog. |
| `VIDEO_TIP_W` |  | 640 | The stock video format screen tip on the notifier capsule (top right). |
| `VIDEO_LOGO_W` |  | 246 | The stock video format logo (Dolby Vision, Dolby Audio, Dolby Atmos): one slot's width. |
| `VIDEO_LOGO_H` |  | 64 | The stock video format logo: its height. |
| `PAGE_BUTTON_MIN_W` |  | 260 | The least width of a pill button on a full screen page (interface resolution). |
| `PAGE_BUTTON_H` |  | 88 | The height of a pill button on a full screen page. |
| `SETUP_LEFT_W` |  | 660 | The width of Setup's left column (title and text). |
| `KEYBOARD_KEY` |  | 56 | Lumen Keyboard: a key's height and width. |
| `KEYBOARD_SPACE_W` |  | 376 | Lumen Keyboard: the space bar, 5 key columns. |
| `KEYBOARD_LANGUAGE_W` |  | 136 | Lumen Keyboard: the language key, 2 key columns. |
| `KEYBOARD_SELECTOR` |  | 48 | Lumen Keyboard: the key selector. |
| `KEYBOARD_ENTER_H` |  | 64 | Lumen Keyboard: the enter key's height. |
| `KEYBOARD_SUGGESTION_H` |  | 56 | Lumen Keyboard: a suggestion's height. |
| `KEYBOARD_VOICE` |  | 192 | Lumen Keyboard: the voice input view. |
| `KEYBOARD_VOICE_BUTTON` |  | 128 | Lumen Keyboard: the microphone button. |
| `INFO_NAV_W` |  | 520 | Lumen Info: the section column on the left. |
| `INFO_LABEL_W` |  | 600 | Lumen Info: the label column of a value row. |
| `UPDATE_NOTICE_W` |  | 1240 | The updater's statistics notice card (never wider than the screen). |
| `DREAM_CAPTION_W` |  | 1000 | The widest caption line of a photo screensaver (the Gallery's place and credit); longer ends in an ellipsis. |
| `DREAM_TEXT_W` |  | 1200 | The widest line of a screensaver's own text (the Photos screensaver without photos); longer wraps. |
| `PKG_BUTTON_H` |  | 68 | A package installer button with its focus room: a 56 px pill and 6 px for the ring on each side. |
| `PKG_BUTTON_MIN_W` |  | 200 | The least width of a package installer button. |
| `FIELD_H` |  | 84 | A text field's least height (Setup). |
| `PAGE_ICON` |  | 88 | The icon next to a page's title (the in-Live install). |
| `QR` |  | 300 | A QR code's side on a full screen page (the updater). |
| `BUTTON_MIN_W_LIVE_PILL` | `BUTTON_MIN_W` | 144 | Look:108 |
| `PAGE_BUTTON_H_COVER` | `PAGE_BUTTON_H` | 96 | TvFocus:63,64 |
| `PAGE_BUTTON_H_LIVE` | `PAGE_BUTTON_H` | 112 | AboutActivity:63, InstallActivity:557,558 |
| `PAGE_BUTTON_MIN_W_LIVE` | `PAGE_BUTTON_MIN_W` | 300 | AboutActivity:62, InstallActivity:555,556 |
| `PAGE_BUTTON_MIN_W_UPDATER` | `PAGE_BUTTON_MIN_W` | 300 | Ui:93 |
| `QR_SIDE` | `QR` | 192 | UpdaterActivity:619 |

### Theme.Motion (durations, ms)

| role | ms | use |
|---|---|---|
| `FOCUS_IN` | 160 | A focus arriving (2.0). |
| `FOCUS_OUT` | 120 | A focus leaving (2.0). |
| `ROW_SCROLL` | 200 | A row scroll. |
| `KEY_REPEAT` | 90 | The held key's repeat step. |
| `PAGE_SCROLL` | 280 | A page scroll. |
| `BACKDROP_DWELL` | 250 | How long focus rests before the backdrop changes. |
| `PANEL` | 280 | A 2.0 panel sliding in. |
| `SETUP_STEP` | 320 | A Setup step change. |
| `THEME` | 350 | The theme cross fade (ThemeFade). |
| `REDUCED` | 120 | Every move and scale when animations are off: a fade. |
| `SHOWCASE` | 260 | Home A Витрина: focus, lift and colour changes. |
| `HERO_PAGE` | 8000 | A hero page stays this long (Baymard 5 to 7 s for a titled picture, NN/g 3 words a second). |
| `HERO_FADE` | 800 | The hero page change: one cross fade of the picture (owner pick, ~800 ms ease in out). |
| `PHOTO_SLOT` | 10000 | How long one photo of the Gallery and Photos screensavers stays on screen, drifting slowly (Ken Burns). |
| `PHOTO_FADE` | 800 | The Gallery and Photos screensavers changing photo: one plain cross fade, as the hero (owner pick). |
| `HERO_TEXT_OUT` | 220 | The shelf text going out within the hero fade. |
| `HERO_TEXT_IN` | 480 | The shelf text coming in within the hero fade. |
| `XGIMI_PANEL_ENTER` | 360 | The stock XGIMI panel coming in (VERIFIED newsettings). |
| `XGIMI_PANEL_FADE` | 250 | The stock XGIMI panel's alpha. |
| `XGIMI_PANEL_EXIT` | 260 | The stock XGIMI panel going out. |
| `XGIMI_ROW_STAGGER` | 16 | The stock XGIMI row delay step. |
| `TILE_STAGGER` | 14 | The delay step between the tiles of a projector tile grid coming in. |
| `XGIMI_NOTIFY_SLIDE` | 500 | The stock XGIMI notifier sliding in. |
| `XGIMI_NOTIFY_HOLD` | 5500 | The stock XGIMI notifier's time on screen. |
| `XGIMI_PAGE_SWITCH` | 140 | A stock XGIMI page switch. |

Steps `MS<value>`: 14, 16, 40, 60, 90, 110, 120, 140, 150, 160, 180, 200, 220, 240, 250, 260, 280, 300, 320, 350, 360, 400, 420, 450, 480, 500, 600, 700, 800, 900, 1000, 1100, 1400, 1600, 5500, 8000, 10000.

### Curves (interpolators, one shared instance each)

| curve | cubic-bezier | use |
|---|---|---|
| `EMPHASIZED` | 0.2, 0, 0, 1 | cubic-bezier(0.2, 0, 0, 1): focus, row and page scroll, panels, setup steps. |
| `ENTER` | 0, 0, 0, 1 | cubic-bezier(0, 0, 0, 1): the hero coming in; the stock XGIMI panel. |
| `EASE_OUT` | 0, 0, 0.58, 1 | Ease-out cubic (0, 0, .58, 1): the stock focus curve, Home A, the quick menu. |
| `STANDARD` | 0.4, 0, 0.2, 1 | cubic-bezier(0.4, 0, 0.2, 1), ease in and out: the theme cross fade. |
| `SPRING` | 0.3, 1.45, 0.55, 1 | Icon spring of the quick menu: a small overshoot. |
| `EXIT` | 0.4, 0, 1, 1 | Ease-in: something leaving. |
| `DECEL` | 0, 0, 0.2, 1 | A strong deceleration. |
| `POP` | 0.34, 1.56, 0.64, 1 | A pop with overshoot. |
| `SWAY` | 0.45, 0, 0.85, 0.55 | A slow ease-in for a fade under a moving picture. |
| `ACCEL` | 0.3, 0, 1, 1 | An acceleration out. |
| `OUT_CUBIC` | 0.33, 1, 0.68, 1 | Ease-out cubic, 1 - (1 - t)^3 (Android DecelerateInterpolator(1.5)): the stock notifier sliding in, the keystone done ring drawing itself, Lumen Keyboard's focus moving between keys. |

### Theme.Focus (focus scales)

| role | scale | use |
|---|---|---|
| `CARD` | 1.06 | Focus scale of a landscape card. |
| `BANNER` | 1.06 | Focus scale of an app banner. |
| `TILE` | 1.06 | Focus scale of a tile. |
| `BUTTON` | 1.05 | Focus scale of a button. |
| `HERO_BUTTON` | 1.06 | Focus scale of a hero button (Home A: Продолжить, Подробнее, the film card). |
| `LIFT` | 1.12 | A Home showcase tile lifting its face: the dock tile, the Up next card. |
| `PICKED` | 1.03 | A list row picked up to move (Customize Home). |
| `ROW` | 1.02 | Focus scale of a list row. |
| `PANE_ROW` | 1.03 | Focus scale of a two-pane page row. |
| `PHOTO_ZOOM` | 1.08 | How far a photo of the Gallery and Photos screensavers drifts in (or out) over its time: a slow, calm Ken Burns. |
| `TV_BUTTON` | 1.04 | Focus scale of a TvFocus button (dialogs, installers). |
| `INFO_BUTTON` | 1.08 | Focus scale of the round About button of the installers (the in-Live install). |
| `MENU_LIST` | 1.04 | Focus scale of a quick menu list row. |
| `POPUP_FROM` | 0.96 | Where a popup's scale starts. |
| `PRESS` | 0.94 | A pressed tile. |
| `MENU_NATIVE` | 0.8 | A shared row drawn inside a quick menu popup. |
| `COMPACT` | 0.85 | The compact quick menu density. |
| `PANEL_FROM` | 1.04 | Where a full screen card's scale starts as it settles in (the power menu, the sleep timer card). |
| `RECENT_CARD` | 1.08 | Focus scale of a recent app card (Recents). |
| `RECENT_CLOSE` | 0.9 | Where a recent app card shrinks to as it closes (Recents). |
