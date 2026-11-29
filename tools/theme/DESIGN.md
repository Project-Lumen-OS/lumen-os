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
| generated resource colours | `apps/common/tokens.xml` |
| applying tokens: design px, Inter at a role, text views, paints, reduced motion | `org.lumen.ui.theme.Ui` |
| overlay windows (never dimmed) | `org.lumen.ui.theme.Overlays`, `OverlayRule`; projector apps: `OverlayHost` |
| a text role (size + weight) | `org.lumen.ui.theme.TextStyle` |
| annotations for token-only fields and parameters | `@ThemeColor`, `@ThemeDimen`, `@ThemeAlpha`, `@ThemeWeight`, `@ThemeMs`, `@ThemeScale` |
| raw value scanner, ratchet check, its baseline | `tools/theme/scan.py`, `tools/theme/check_theme.py`, `tools/theme/baseline.tsv` |
| inventory of every raw value with near-duplicate clusters | `tools/theme/inventory.py` |
| tests | `tools/theme/test/theme_test.py`, `tools/theme/test/mutate.py`, `apps/core/lumen-ui/test/run.sh` (ThemeTest, ThemeApiTest) |
| gates | `tools/play6/z9x_gate.sh` section 6, `tools/arch/run_full.sh` (gen_theme, check_theme) |

Outputs carry a GENERATED header: edit `tokens.json`, run `python3 tools/theme/gen_theme.py --write`, never edit an
output by hand (`--check` names an edited output and the gate turns red).

## Units

Every size is a design px of the 1920x1080 interface: 1 real px on the 1080p UI, 2 at the 4K default, 1 dp = 2 design
px. `Ui.px(context, design)` (int, rounded) and `Ui.pxf(context, design)` (float) turn a token into real pixels; a
screen never keeps a scale or a dp helper of its own. Text sizes are design px too and go through `Ui.text` /
`Ui.paint`. Durations are ms, alphas are 0..1 floats (two decimals), colours are ARGB ints.

## Rules

1. Take a ROLE when one fits (`Theme.Radius.CARD`, `Theme.Motion.PANEL`), a scale STEP otherwise (`Theme.Radius.R20`,
   `Theme.Space.S24`), never a number. A role names where a value is used, a step names the value itself. Two screens
   that mean the same thing use the same role, so changing the role changes both.
2. Colours that follow light / dark come from the palette (`LumenTheme.palette(c).panel`); colours that are the same in
   both themes from `Theme.Color`; white or black at an opacity from the ladders (`Theme.Color.WHITE_A20`); a palette
   colour at an opacity with `Palette.alpha(color, Theme.Alpha.X)`. Never `Color.rgb`, `parseColor` or a hex literal.
3. Opacity: a surface is `Theme.Alpha.OPAQUE` unless it is a card over video (`CARD_OVER_VIDEO`, `MENU_CARD`). A greyed
   item is an opaque grey (`Theme.Color.DISABLED_DARK` / `DISABLED_LIGHT`), never an alpha copy of the enabled colour.
4. Text: one call sets size, Inter weight and colour: `Ui.text(view, Theme.Text.TITLE, p.text1)`; drawn text takes
   `Ui.paint(c, Theme.Text.CAPTION, p.text2)`. A size with no role uses the steps (`Theme.Type.T17`) with a weight
   (`Theme.Weight.MEDIUM`). The face is always Inter (`Theme.Type.FAMILY`); its optical size follows the text size.
5. Motion: a duration is a `Theme.Motion` role or `MSxx` step, a curve is a `Curves` constant (one shared instance;
   never `new PathInterpolator`). When the user turned animations off (`Ui.reducedMotion(c)`), moves and scales become a
   `Theme.Motion.REDUCED` fade. The owner's taste is calm: a plain cross-fade before any effect.
6. Focus: a focused element grows by a `Theme.Focus` scale (`CARD` 1.06, `ROW` 1.02); popups start from
   `Theme.Focus.POPUP_FROM`.
7. Windows: an overlay that never takes keys (notice card, signal and source cards, the menu's own overlays) is
   `Overlays.passive(...)` (projector apps: `OverlayHost.passive(c, w, h, gravity)` / `fullscreenPassive(c)`). It is
   never focusable and keeps full colour: trusted when the app holds INTERNAL_SYSTEM_WINDOW, otherwise it takes the
   touches on its own area (`OverlayRule`), because Android draws an untrusted see-through overlay at 0.8 at most. A
   window that takes keys is `Overlays.panel(...)` / `OverlayHost.params(w, h, gravity)`. No screen builds
   `WindowManager.LayoutParams` with its own flags.
8. XML uses the generated `@color/lumen_light_*` / `@color/lumen_dark_*`; a dimension in XML is a raw value, so
   layouts that need theme sizes are built in code or read the size from the theme in code.
9. Shared APIs annotate what must be a token: a field or parameter marked `@ThemeColor`, `@ThemeDimen`, `@ThemeAlpha`,
   `@ThemeWeight`, `@ThemeMs` or `@ThemeScale` counts every literal passed to it as a raw value.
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
   doc]`), names in UPPER_SNAKE. The generator refuses a role whose value is off its scale (text sizes, durations), an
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
`0`, `1` and halving are not values; a `// theme:` waiver keeps a line out.

- `python3 tools/theme/check_theme.py`: the ratchet. Every file must hold exactly its count of
  `tools/theme/baseline.tsv`. More is red (a new raw value). Fewer is red too until `--update` locks the progress in,
  so the baseline can only fall.
- `--update`: rewrite the baseline from the tree (only after a migration lowered counts).
- `--file PATH`: every raw value of one file with the token that replaces it, e.g.
  `QpdStyle.java:27 color #731E50BE -> Theme.Color.MENU_SHADOW_ACCENT`, `spacing 12dp -> Theme.Space.S24 (12dp = 24
  design px)`.
- `--strict`: the end state, red while any raw value is left anywhere (the last step of the migration).

The gate runs `gen_theme.py --check` and `check_theme.py` (z9x_gate section 6, `tools/arch/run_full.sh`).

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
| `LUMEN_BLUE_DEEP` | #FF2F62D0 | The deeper Lumen blue: focus ring and fill on the light field (3:1 there). |
| `LUMEN_BLUE_PRESSED` | #FF3062BD | The accent while pressed (0.82 of LUMEN_BLUE per channel). |
| `QR_CARD` | #FFFFFFFF | The card under a QR code stays white in both themes: phone cameras read black on white best. |
| `BOOST_A` | #FFFFE07A | Brightness Boost (stock yellow): bar start. |
| `BOOST_B` | #FFFFB300 | Brightness Boost: bar end. |
| `BOOST_KNOB` | #FFFFD24A | Brightness Boost: the slider knob. |
| `BOOST_TEXT` | #FFFFC93A | Brightness Boost: value and label text; the game menu's performance colour. |
| `BOOST_RING` | #FFFFC21A | Brightness Boost: the frame. |
| `PERF_DARK` | #FF1B1400 | Text on the game menu's performance fill. |
| `MENU_SHADOW_ACCENT` | #731E50BE | The glow under a focused quick menu tile, rgba(30,80,190,.45). |
| `DISABLED_DARK` | #FF616161 | A greyed row on a dark surface: an opaque neutral grey, never a see-through copy. |
| `DISABLED_LIGHT` | #FF828282 | A greyed row on a light surface. |
| `XGIMI_PANEL` | #EB1C1C1C | The stock XGIMI overlay panel (SystemUI quick panel, VERIFIED). |
| `XGIMI_TILE` | #E5545454 | The stock XGIMI quick panel tile. |
| `XGIMI_NOTIFY` | #FA292929 | The stock XGIMI capsule notifier. |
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
| `BANNER_UNDER` | #FF1E232C | Under an app's own banner where it is see-through (the 1.x surface): Home keeps such banners on disk. |
| `NIGHT_BG` | #FF0A0908 | Lumen's warm night page: the screensaver behind its sky, Home's safe mode page (also the ink of its focused button). |
| `PARENTAL_BG` | #FF14110F | The page of the parental PIN and rest screens. |
| `NIGHT_CARD` | #FF221D1A | A card or an idle button on the night page (parental screens, safe mode). |
| `NIGHT_TEXT` | #FFF4EFE6 | Text on the night page and over the screensaver's sky; the name on a banner Home draws; the focused button of the safe mode page. |
| `NIGHT_SUB` | #FFA79E94 | Quiet text of the parental screens. |
| `SAFE_MODE_SUB` | #FFC9C1B4 | The explanation line of Home's safe mode page. |
| `NIGHT_DATE` | #FFEADFCF | The screensaver's date line. |
| `NIGHT_FOCUS` | #FFF3E3C3 | The cream focus of the parental screens. |
| `NIGHT_ON_FOCUS` | #FF1B1613 | Text on NIGHT_FOCUS. |

Ladders: `Theme.Color.WHITE_Axx` and `BLACK_Axx` = white / black at every `Theme.Alpha` step (`WHITE_A20` = white at .20).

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

XML: `@color/lumen_light_<field>` / `@color/lumen_dark_<field>` in `apps/common/tokens.xml` (snake case), plus the `z9x_*` colours of the 1.x screens.

### Theme.Alpha (opacity)

| role | value | use |
|---|---|---|
| `OPAQUE` | 1 | A surface that never shows what is under it. |
| `CARD_OVER_VIDEO` | 0.95 | A card over video (signal card, source card): a little see-through. |
| `MENU_CARD` | 0.94 | The quick menu card over video (layout D). |
| `SCRIM` | 0.55 | A scrim over art or video under a dialog. |
| `HAIRLINE` | 0.08 | A divider or hairline drawn with ink. |
| `MUTED` | 0.68 | Quiet text drawn with ink (4.5:1 on the light menu card). |
| `HINT` | 0.6 | A hint line under a control. |
| `TRANSPARENT` | 0 | Fully see-through (the start or end of a fade). |

Steps `A03` .. `A98`: 0, 0.03, 0.04, 0.05, 0.06, 0.07, 0.08, 0.1, 0.12, 0.13, 0.14, 0.15, 0.16, 0.18, 0.2, 0.22, 0.25, 0.28, 0.3, 0.34, 0.35, 0.4, 0.42, 0.45, 0.5, 0.55, 0.56, 0.6, 0.62, 0.65, 0.66, 0.68, 0.7, 0.72, 0.74, 0.75, 0.78, 0.8, 0.82, 0.84, 0.85, 0.86, 0.88, 0.9, 0.92, 0.94, 0.95, 0.97, 0.98.

### Theme.Type, Theme.Weight, Theme.Text (text)

Family `Theme.Type.FAMILY` = `fonts/InterVariable.ttf`. A role is a size (`Type.X`), a weight (`Weight.X`) and both together (`Text.X`, a `TextStyle`).

| role | size | weight | use |
|---|---|---|---|
| `DISPLAY` | 72 | 700 | Hero title, line height 80, tracking -1.6. |
| `DISPLAY_S` | 56 | 700 | Hero title of the low hero, line 64, one line. |
| `SETUP_TITLE` | 56 | 680 | The title of a Setup step. |
| `CLOCK` | 168 | 200 | The calm screen clock, tabular digits, tracking -6. |
| `CLOCK_S` | 30 | 600 | The header clock, tabular digits. |
| `NAV` | 24 | 600 | Header items, hero buttons. |
| `TITLE_L` | 30 | 600 | Season and episode line. |
| `TITLE` | 28 | 620 | Row titles. |
| `BODY_L` | 26 | 420 | Large body text. |
| `BODY` | 24 | 400 | Descriptions, meta, line height 1.45. |
| `LABEL` | 22 | 600 | Buttons, nav, list titles, tile names. |
| `CAPTION` | 20 | 520 | The smallest text of the 2.0 screens: never smaller than this there. |
| `HERO` | 80 | 700 | The title over the art of Home's Витрина, line 88, tracking -2.2. |
| `HERO_SMALL` | 52 | 700 | The title of the small shelf (a look with rows of apps), line 60, tracking -1.4. |
| `HERO_BUTTON` | 25 | 620 | The hero buttons (Продолжить, Подробнее). |
| `PAGE_TITLE` | 64 | 600 | The title of a two-pane page (report screen). |
| `PAGE_BODY` | 30 | 400 | The guide text of a two-pane page. |
| `PAGE_ROW` | 32 | 500 | A row title of a two-pane page. |
| `OVERLAY_TITLE` | 26 | 600 | The title of a developer overlay card (signal, sensors). |
| `OVERLAY_VALUE` | 18 | 450 | A value line of a developer overlay card. |
| `OVERLAY_LABEL` | 17 | 450 | A label line of a developer overlay card. |
| `OVERLAY_SMALL` | 15 | 450 | A hint or small line of a developer overlay card. |
| `OVERLAY_SECTION` | 14 | 600 | A section header of a developer overlay card. |
| `XGIMI_PANEL_TITLE` | 40 | 700 | The stock XGIMI panel title. |
| `XGIMI_ROW_TITLE` | 30 | 400 | The stock XGIMI panel row title. |
| `XGIMI_ROW_VALUE` | 26 | 400 | The stock XGIMI panel row value. |
| `XGIMI_HEADER` | 24 | 400 | The stock XGIMI panel header. |

Size steps `T<size>`: 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 24, 25, 26, 27, 28, 30, 32, 34, 36, 38, 40, 44, 48, 52, 56, 60, 64, 72, 80, 84, 92, 132, 168.
Weights: `THIN` 200, `LIGHT` 300, `REGULAR` 400, `W420` 420, `W450` 450, `W480` 480, `MEDIUM` 500, `W520` 520, `W540` 540, `W550` 550, `W560` 560, `SEMIBOLD` 600, `W620` 620, `W650` 650, `W660` 660, `W680` 680, `BOLD` 700.

### Theme.Radius (corner radii)

| role | value | use |
|---|---|---|
| `PILL` | 1000 | A pill: half of any height. |
| `CARD` | 20 | Landscape cards (Home). |
| `BANNER` | 16 | App banners. |
| `TILE` | 20 | Tiles on the field. |
| `TILE_SETUP` | 24 | Setup tiles. |
| `BUTTON` | 28 | Buttons. |
| `BUTTON_SETUP` | 32 | Setup buttons. |
| `PANEL` | 28 | Panels and dialogs. |
| `HERO_CARD` | 28 | The light theme's hero card. |
| `ROW` | 20 | A list row. |
| `FIELD` | 16 | A text field. |
| `FRAME` | 16 | A picture frame. |
| `NAV` | 32 | The header pill. |
| `OVERLAY_CARD` | 24 | A developer overlay card (signal, sensors). |
| `XGIMI_PANEL` | 36 | The stock XGIMI panel and notifier. |
| `XGIMI_ROW` | 24 | The stock XGIMI panel row. |

Steps `R<value>` (`R1_5` = 1.5): 1.5, 2, 3, 4, 5, 8, 9, 10, 12, 13, 14, 16, 17, 18, 20, 22, 24, 26, 28, 30, 32, 34, 36, 38, 40, 44, 56, 60, 70, 86.

### Theme.Stroke (line widths)

| role | value | use |
|---|---|---|
| `HAIRLINE` | 1 | A hairline. |
| `FOCUS_RING` | 3 | The focus ring of Home and the quick menu (owner 2026-11-19, both themes). |
| `FOCUS_RING_GAP` | 3 | The clear gap between the element and its focus ring. |
| `RING` | 4 | The 2.0 card ring. |
| `RING_GAP` | 4 | The gap of the 2.0 card ring. |
| `XGIMI` | 3 | The stock XGIMI panel and notifier outline. |

Steps `W<value>` (`W1_5` = 1.5): 1, 1.5, 2, 2.2, 2.5, 3, 3.2, 4, 4.5, 5, 6, 7, 8, 12.

### Theme.Space (gaps, paddings and margins)

| role | value | use |
|---|---|---|
| `MARGIN` | 96 | The 5 % title safe margin Setup lays out on (Home lays out on Grid). |
| `SAFE` | `Grid.SAFE_Y` | The title safe height (Grid.SAFE_Y). |
| `HEADER_Y` | `Grid.HEADER_Y` | The header's top (Grid). |
| `ROW_TITLE_GAP` | `Grid.ROW_TITLE_GAP` | Row title to its cards (Grid). |
| `CARD_GAP` | `Grid.GUTTER` | Between cards (Grid gutter). |
| `BANNER_GAP` | `Grid.GUTTER` | Between banners (Grid gutter). |
| `ROW_GAP` | `Grid.ROW_GAP` | Between rows (Grid). |
| `PANEL_PAD` | 12 | Inside a 2.0 panel. |
| `PANEL_SLIDE` | 24 | How far a 2.0 panel slides in. |
| `STEP_SLIDE` | 24 | How far a Setup step slides in. |
| `XGIMI_PANEL_MARGIN` | 24 | The stock XGIMI panel's margin. |
| `XGIMI_PANEL_PAD_H` | 28 | The stock XGIMI panel's side padding. |
| `XGIMI_PANEL_PAD_TOP` | 40 | The stock XGIMI panel's top padding. |
| `XGIMI_ROW_PAD_H` | 28 | The stock XGIMI row's side padding. |
| `XGIMI_ROW_GAP` | 6 | Between stock XGIMI rows. |
| `XGIMI_NOTIFY_MARGIN` | 48 | The stock XGIMI notifier's margin. |

Steps `S<value>` (`S1_5` = 1.5): 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 14, 16, 18, 20, 22, 24, 26, 28, 30, 32, 34, 36, 40, 44, 46, 48, 52, 56, 60, 64, 72, 76, 80, 84, 88, 92, 96, 100, 104, 110, 120, 124, 150, 180.

### Theme.Elevation (shadows: blur and offset)

| role | value | use |
|---|---|---|
| `E1_Y` | 6 | Resting elevation of tiles in the light theme: offset (colour Palette.elevation). |
| `E1_BLUR` | 16 | Resting elevation of tiles in the light theme: blur. |

Steps `E<value>` (`E1_5` = 1.5): 2, 4, 5, 6, 8, 10, 12, 14, 15, 16, 18, 20, 24, 30, 35, 40.

### Theme.Size (component sizes, roles only)

| role | value | use |
|---|---|---|
| `HEADER_H` | `Grid.HEADER_H` | Header height (Grid). |
| `LIST_ROW_H` | 84 | A list row. |
| `LIST_ROW_H_SHORT` | 62 | A short list row. |
| `SETUP_SPLIT_X` | 880 | Where Setup's two columns split. |
| `CARD_W` | `Grid.CARD_W` | Landscape card (Grid). |
| `CARD_H` | `Grid.CARD_H` | Landscape card (Grid). |
| `BANNER_W` | `Grid.BANNER_W` | App banner (Grid). |
| `BANNER_H` | `Grid.BANNER_H` | App banner (Grid). |
| `INPUT_W` | `Grid.INPUT_W` | Input tile (Grid). |
| `INPUT_H` | `Grid.INPUT_H` | Input tile (Grid). |
| `POSTER_W` | `Grid.POSTER_W` | Poster card (Grid). |
| `POSTER_H` | `Grid.POSTER_H` | Poster card (Grid). |
| `BUTTON_H` | 56 | A button. |
| `BUTTON_H_SETUP` | 64 | A Setup button. |
| `NAV_H` | 52 | A header item. |
| `NAV_PILL_H` | 64 | The header pill. |
| `ICON_BUTTON` | 56 | A round icon button. |
| `PANEL_W` | 540 | A 2.0 side panel. |
| `PANEL_ROW_H` | 80 | A 2.0 side panel row. |
| `XGIMI_ROW_H` | 92 | The stock XGIMI panel row. |
| `XGIMI_ROW_SLIDER_H` | 120 | The stock XGIMI slider row. |
| `XGIMI_HEADER_H` | 64 | The stock XGIMI panel header. |
| `XGIMI_NOTIFY_W` | 468 | The stock XGIMI notifier. |
| `XGIMI_NOTIFY_H` | 156 | The stock XGIMI notifier. |
| `XGIMI_NOTIFY_ICON` | 72 | The stock XGIMI notifier icon. |
| `XGIMI_DIALOG_W` | 860 | The stock XGIMI dialog. |

### Theme.Motion (durations, ms)

| role | ms | use |
|---|---|---|
| `FOCUS_IN` | 160 | A focus arriving (2.0). |
| `FOCUS_OUT` | 120 | A focus leaving (2.0). |
| `ROW_SCROLL` | 200 | A row scroll. |
| `KEY_REPEAT` | 90 | The held key's repeat step. |
| `PAGE_SCROLL` | 280 | A page scroll. |
| `BACKDROP_DWELL` | 250 | How long focus rests before the backdrop changes. |
| `BACKDROP_FADE` | 400 | The backdrop cross fade. |
| `HERO_IN` | 600 | The hero coming in. |
| `HEADER` | 180 | The header fading. |
| `PANEL` | 280 | A 2.0 panel sliding in. |
| `SETUP_STEP` | 320 | A Setup step change. |
| `THEME` | 350 | The theme cross fade (ThemeFade). |
| `REDUCED` | 120 | Every move and scale when animations are off: a fade. |
| `SHOWCASE` | 260 | Home A Витрина: focus, lift and colour changes. |
| `HERO_PAGE` | 8000 | A hero page stays this long (Baymard 5 to 7 s for a titled picture, NN/g 3 words a second). |
| `HERO_FADE` | 800 | The hero page change: one cross fade of the picture (owner pick, ~800 ms ease in out). |
| `HERO_TEXT_OUT` | 220 | The shelf text going out within the hero fade. |
| `HERO_TEXT_IN` | 480 | The shelf text coming in within the hero fade. |
| `MENU_FOCUS` | 300 | The quick menu focus (stock ToolBarCellBuilder: 300 ms ease-out cubic). |
| `XGIMI_PANEL_ENTER` | 360 | The stock XGIMI panel coming in (VERIFIED newsettings). |
| `XGIMI_PANEL_FADE` | 250 | The stock XGIMI panel's alpha. |
| `XGIMI_PANEL_EXIT` | 260 | The stock XGIMI panel going out. |
| `XGIMI_ROW_STAGGER` | 16 | The stock XGIMI row delay step. |
| `XGIMI_NOTIFY_SLIDE` | 500 | The stock XGIMI notifier sliding in. |
| `XGIMI_NOTIFY_HOLD` | 5500 | The stock XGIMI notifier's time on screen. |
| `XGIMI_PAGE_SWITCH` | 140 | A stock XGIMI page switch. |

Steps `MS<value>`: 16, 40, 60, 90, 110, 120, 140, 150, 160, 180, 200, 220, 240, 250, 260, 280, 300, 320, 350, 360, 400, 420, 450, 480, 500, 600, 700, 800, 900, 1000, 1100, 1400, 1600, 5500, 8000.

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
| `ICON` | 1.06 | Focus scale of an icon button. |
| `ROW` | 1.02 | Focus scale of a list row. |
| `PANE_ROW` | 1.03 | Focus scale of a two-pane page row. |
| `TV_BUTTON` | 1.04 | Focus scale of a TvFocus button (dialogs, installers). |
| `MENU_TILE` | 1.08 | Focus scale of a quick menu tile (stock 1.08). |
| `MENU_ROUND` | 1.12 | Focus scale of a round quick menu button. |
| `MENU_SLIDER` | 1.03 | Focus scale of a quick menu slider. |
| `MENU_LIST` | 1.04 | Focus scale of a quick menu list row. |
| `POPUP_FROM` | 0.96 | Where a popup's scale starts. |
| `PRESS` | 0.94 | A pressed tile. |
| `MENU_NATIVE` | 0.8 | A shared row drawn inside a quick menu popup. |
| `COMPACT` | 0.85 | The compact quick menu density. |
