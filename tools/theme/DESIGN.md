# The Lumen theme

Кратко. Весь внешний вид Lumen OS задаётся в одном файле `tools/theme/tokens.json`: цвета, прозрачность,
размеры и насыщенность шрифта, радиусы углов, отступы, тени, длительности и кривые анимаций, масштаб фокуса, окна
поверх видео. Из него генератор пишет Java-классы `Theme`, `Curves`, `Palette` и цвета для XML. Код приложений берёт
только имена из темы (`Theme.Radius.CARD`, `Theme.Text.TITLE`), а не числа: `./gradlew guardTheme` не пускает ни одного
«сырого» значения. Карточки поверх видео (сигнал, источник, уведомления) всегда в полном цвете, система их не приглушает.
Одна тема на всех моделях: размеры считаются от экрана 1920x1080 и одинаково масштабируются на 1080p и 4K.

## Where things are

| what | file |
|---|---|
| the one source of every value | `tools/theme/tokens.json` |
| what `./gradlew generateTheme` writes out of it, never edited by hand | `Theme.java` (every constant, plain Java, so tests use them too), `Curves.java` (the interpolators), `Palette.java` (the light and the dark set), all in `apps/core/lumen-ui`, and the resource files of `xml.outputs` |
| applying tokens: design px, Inter at a role, text views, paints, reduced motion | `org.lumen.ui.theme.Ui` |
| overlay windows (never dimmed) | `org.lumen.ui.theme.Overlays`, `OverlayRule`; projector apps: `OverlayHost` |
| a text role | `org.lumen.ui.theme.TextStyle` |
| annotations for token-only fields and parameters | `@ThemeColor`, `@ThemeDimen`, `@ThemeAlpha`, `@ThemeWeight`, `@ThemeMs`, `@ThemeScale` |
| the program that writes and the guard, with their tests | `tools/generate`, package `org.lumen.generate.theme` |
| what holds for the look itself: contrast, readable sizes | `./gradlew :lumen-ui:check` (ThemeTest, ThemeApiTest) |

`./gradlew guards` refuses a written file that is not what tokens.json gives (`guardGenerated`) and a value in a screen that is not of the theme (`guardTheme`).

## Units

Every size is a design px of the 1920x1080 interface: 1 real px on the 1080p UI, 2 at the 4K default, 1 dp = 2 design
px. `Ui.px(context, design)` (int, rounded) and `Ui.pxf(context, design)` (float) turn a token into real pixels; a
screen never keeps a scale or a dp helper of its own. Text sizes are design px too and go through `Ui.text` /
`Ui.paint` (`Ui.textSp` / `Ui.sp` for text that follows the user's text size, see rule 4). Durations are ms, alphas are 0..1 floats (two decimals), colours are ARGB ints.

## Rules

1. Take a ROLE (`Theme.Radius.CARD`, `Theme.Space.ROW_GAP`, `Theme.Motion.PANEL`), never a number. A role names where
   a value is used. Two screens that mean the same thing use the same role, so changing the role changes both. Text,
   spacing, radius and opacity have only roles (white or black at a role's opacity: `Theme.Color.WHITE_<ROLE>`); their
   scales stand in tokens.json. A place whose value differs from its role by more than 2 px (0.03 for an opacity) is a
   variant of it (`Space.ROW_GAP_SETUP_A`, `ROLE_PLACE`); the stock copies `STOCK`, `EYE_MASK`, `FIT_GUIDE`, `NOTIFY` and
   `KEYBOARD` are kept exact. A variant goes with its place. Fewer variants come from fewer parts drawn by
   hand: a button is a `PillButton`, a row a `PaneRow`, a question an `Ask` (lumen-ui).
   Stroke, elevation and motion still take a step where no role fits.
2. Colours that follow light / dark come from the palette (`LumenTheme.palette(c).panel`); colours that are the same in
   both themes from `Theme.Color`; white or black at an opacity by its alpha role (`Theme.Color.WHITE_MUTED`); a palette
   colour at an opacity with `Palette.alpha(color, Theme.Alpha.X)`. Never `Color.rgb`, `parseColor` or a hex literal.
3. Opacity: a surface is `Theme.Alpha.OPAQUE` unless it is a card over video (`CARD_OVER_VIDEO`, `MENU_CARD`). A greyed
   item is an opaque grey (`Theme.Color.DISABLED_DARK` / `DISABLED_LIGHT`), never an alpha copy of the enabled colour.
4. Text: a role (`Theme.Text.X`, a `TextStyle`) is size, Inter weight, line height and letter spacing in one value;
   one call applies it with a colour: `Ui.text(view, Theme.Text.TITLE, p.text1)`, drawn text
   `Ui.paint(c, Theme.Text.CAPTION, p.text2)` (an existing paint: `Ui.style`), a face alone `Ui.font(c, role)`, a size
   alone `Ui.size(c, role)`, a new text view `Ui.label(c, text, role, colour)`. The face is always Inter
   (`Theme.Type.FAMILY`) through `Inter.of`: no screen builds its own face (`ThemeApiTest`); its optical size is
   the text size. `Inter.of` reports the weight, so a glyph Inter lacks (Arabic,
   Chinese) falls back at the role's weight. Every place takes its role's value (one value
   per text role). A text variant (`ROLE_PLACE`, its place and reason in tokens.json) exists only for a stock copy
   or a step the role cannot be: a shrink-to-fit floor or start size (`Text.MENU_LABEL_GAME_FIT_MIN`), Home's small shelf hero; or a place whose
   role is 30 % or more from its size today and no role of its purpose is closer (it keeps today's size until the owner
   picks a value); a text that does not
   fit gets room from its layout (wrap, a growing row), never a smaller variant. **One font scale rule**: menus, cards and panels over the picture (fixed boxes) take
   `Ui.text` / `Ui.paint` in real px and never follow the user's text size; a full screen page of reading text
   (Home, Setup, the parental and safe mode pages, the installers, the X50 1.x screens, casting) takes
   `Ui.textSp` / `Ui.label` / `Ui.sp` / `Ui.sizeSp`, which hand the role's size to Android in sp: the same px at font
   scale 1, scaled by Android above and below it (linear at the Android TV text sizes 0.85..1.3; Android 14 bends
   sp only above 1.3). No screen keeps a clamp or a scale of its own. `ThemeApiTest` lists the sp screens.
5. Motion: a duration is a `Theme.Motion` role or `MSxx` step, a curve is a `Curves` constant (one shared instance;
   never `new PathInterpolator`). When the user turned animations off (`Ui.reducedMotion(c)`), moves and scales become a
   `Theme.Motion.REDUCED` fade. The maintainer's taste is calm: a plain cross-fade before any effect.
6. Focus: a focused element grows by a `Theme.Focus` scale (`CARD` 1.06, `ROW` 1.02); popups start from
   `Theme.Focus.POPUP_FROM`.
7. Windows: an overlay that never takes keys (notice card, signal and source cards, the menu's own overlays) is
   `Overlays.passive(...)` (projector apps: `OverlayHost.passive(c, w, h, gravity)` / `fullscreenPassive(c)`). It is
   never focusable and keeps full colour: trusted when the app holds INTERNAL_SYSTEM_WINDOW, otherwise it takes the
   touches on its own area (`OverlayRule`), because Android draws an untrusted see-through overlay at 0.8 at most. A
   window that takes keys is `Overlays.panel(...)` / `OverlayHost.params(w, h, gravity)`. A window that must cover
   the whole system, status bar and volume UI included (the power curtain), is `Overlays.system(w, h, extra)`
   (TYPE_SYSTEM_OVERLAY, never a key or a touch). No screen builds `WindowManager.LayoutParams` with its own flags.
8. XML reads the colours listed in the `apps/core/lumen-ui/res/values/lumen_tokens.xml` output of tokens.json (`lumen_light_*`,
   `lumen_night_*`, each a token; a layout that needs another one adds its row); a dimension in XML is a raw value, so
   layouts that need theme sizes are built in code or read the size from the theme in code. An app whose XML must
   keep its own names (an AOSP keyboard's key sizes) gets a generated values file: an entry of `xml.outputs` in
   tokens.json with `"values": [[kind, name, token, doc]]` (`dimen` writes design px / 2 as dp, a `Type` size as
   sp; `color` an ARGB token or `light.<field>` / `dark.<field>`), and the layouts read `@dimen/<name>`. `"curve"` in place of
   `"values"` gives an interpolator for the animations that are XML. Such a file may name every step of a scale, which the code cannot: `Space.S24`,
   `Type.T30`, `Color.WHITE_A40`.
9. Shared APIs annotate what must be a token: a parameter marked `@ThemeColor`, `@ThemeDimen`, `@ThemeAlpha`,
   `@ThemeWeight`, `@ThemeMs` or `@ThemeScale` counts every literal passed to it as a raw value, the theme package's
   own API (`Ui.text`, `Ui.paint`, `Ui.sp`) included. On a field the annotation documents the kind; nothing checks it.
   `Ui.px` / `Ui.pxf` carry none: they also take the geometry of a drawing.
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

Values that look the same on the wall are a cluster. A migration folds each cluster into ONE token:

- colours: alpha within 10/255 and every rgb channel within 8 of the most used value of the cluster;
- sizes, radii, strokes, spacing, shadows, durations: within 7 % or 1 unit (whichever is larger) of the most used value;
  alphas, scales and curve points: within 0.02 + 7 %;
- the most used value of the cluster wins; when a role already exists for that use, the role's value wins.

Kept exact (never folded): the stock parity values (`STOCK_*` roles, `BOOST_*`), colours whose contrast a test checks
(text on the light field, the focus fills, the disabled greys), and the brand blue. A fold changes pixels, so the
branch that folds lists every fold (file, old value, new token, new value) in its parity report next to the before and
after renders, and a visible change the owner did not ask for is undone. A value with no token within the tolerance
gets a new scale step (or role), never a raw number.

## Why Theme.java is one long file

Nobody reads it to find a value: tokens.json is the source, and the name of a role is enough in the code. It stays one generated file of constants because
pure Java classes and the tests on a computer use the same values, which resources of Android could not give them, and because a constant that the code
names is checked by the compiler and costs nothing at run time. In several files every place that names a token would change and nothing would be shorter.
What keeps it short is a token less: a variant goes with its last place.

## Adding a token

1. Prefer an existing role. Add a role when a new kind of use appears (name the use: `OVERLAY_TITLE`, not `SIZE_26`), a value
   to a scale when only that is missing.
2. Edit `tools/theme/tokens.json`: a role is `[NAME, value, "where it is used"]` (text roles `[NAME, size, weight,
   doc, {line, track}]` in `text.roles`; a place that differs from its role is a `text.variants` row
   `[ROLE_PLACE, ROLE, size, weight, where, {..}]`, in `space` / `radius` / `alpha` / `size` a `variants` row
   `[ROLE_PLACE, ROLE, value, where]`; an alpha role or variant with `{"ladder": ["WHITE", "BLACK"]}` also gives
   `Theme.Color.WHITE_<NAME>`), names in UPPER_SNAKE. The program refuses a text size, a weight, a line height or a duration that is not of its scale, an
   opacity with three decimals, a falling scale, a curve without four points, a variant that nobody can tell from its role, and an `expr` that
   names anything but a `Grid` constant.
3. `./gradlew generateTheme`. Two branches that both add tokens resolve only tokens.json and run it again.
4. Use it, then `./gradlew guards :lumen-ui:check`.

## What guardTheme refuses

It reads every Java file that draws and every resource file under `apps/` and `vendors/`, without tests, translations, assets and libraries of others. A number, a
colour or a flag is a raw value where a call, an attribute or the name of a constant says what it is: a colour, an opacity, the size or the weight of a text, a radius, a
stroke, a gap, a shadow, a duration, a curve, a scale, a flag of an overlay window. A size through `px()` or `dp()` that no such call takes is the geometry of a drawing, and the
colours and keyframes of a vector are its own. `0`, `1` and halving are no values. A weight alone (`Weight.MEDIUM`) is refused too: a text role has its weight. A constant named `*_MS` is a time and no
gap, and the time that waits for a key, a sound or an answer is no motion.
