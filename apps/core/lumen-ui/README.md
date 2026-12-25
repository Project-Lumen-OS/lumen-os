# lumen-ui

The TV look of every Lumen app: the theme (`org.lumen.ui.theme`, `Palette`), the parts that are drawn once
(`org.lumen.ui.page`: `PillButton`, `PaneRow`, `Ask`, `TwoPane`) and `org.lumen.ui.TvFocus` (the one notice, and the 1.x button of
the lens memory of the X50 family, the wall colour windows and the HDMI report).

## Button and row

`PillButton` is the button of every page and card. Only the one with the focus is filled, larger and lifted. At rest the main one
(`Role.PRIMARY`) is an outline in the accent colour, any other a quiet pill, so nobody presses a button that only looks chosen.
`PillButton.first` says where the focus of a new screen starts: on the main one, never on one that throws something away
(`Role.DESTRUCTIVE`). `zoom` makes it larger, `PillButton.PAGE` on a page of few and large words. The emergency page of Lumen Home
keeps framework buttons on purpose: it may not share a fault with the screens it stands in for.

`PaneRow` is the row of a page: `Kind.PAGE` on a `TwoPane`, `Kind.LIST` in a list, `Kind.FACT` for a name with its value beside it. At its
end stands a switch (`withSwitch`) or a mark (`withMark`: a chevron, a radio button). The rows of the projector menu are drawn views of
their own, for speed over a video.

Notices (`TvFocus.toast`): the one short notice of every app. The system shows an app's own toast view only while the app
has a screen in front, or for the system uid. The X50 family's app is the system uid and keeps the toast. The gmpf
projector app (org.lumen.projector on Z9X, HB, Play 6) is not, and posts most notices from its overlay panels, so it shows
the same card in an overlay window of its own (`ToastRule`, `ToastCard`: bottom centre, the toast's fade, 2 s or 3.5 s, a
new notice replaces the last, never focusable, a trusted overlay with INTERNAL_SYSTEM_WINDOW so it keeps full colour). An
app without that right gives the notice its activity; from anywhere else the system shows the words in its own look, so
none is lost. Tests `./gradlew :lumen-ui:check` (NoticeTest) and `test/run.sh` (ToastRuleTest), on a running emulator
`test/emu/run.sh SERIAL OUT` (a notice posted from an overlay panel with no activity: the old custom toast is dropped, the
card shows for its time, in ru and ar).

A source module (tools/arch/README.md): an app names it in its recipe with `module lumen-ui` and
A recipe takes `src/` (and `res/`, if any) into the app ([README-apps.md](../../../image-plan/README-apps.md)).
Modules are closed: an app never shadows or drops a module file. Resources of a module are named `lumen_*`.

Users: every Lumen app with a screen. With the module an app gets the Inter font with its licence
(`assets/fonts`, read by `Inter`) and the colours that resource XML reads (`res/values/lumen_tokens.xml`: `lumen_light_*`
and `lumen_night_*`, written by tools/theme/gen_theme.py); no recipe names these files.

## Lumen 2.0 look (FINAL_A.md, 2026-11-18)

One token set for Home, Setup and the menus: `Palette` (two colour sets, `LumenTheme.LIGHT` the default, the warm
Sand set Песок the maintainer picked on 2026-11-19 because a white field is full laser power, and `LumenTheme.DARK`; XML reads the light set as `lumen_light_*`), `Theme`
(type, radii, spacing, focus scales, motion times), `Curves` and `Ui` (design px, the system "remove animations" switch).

The theme switch is ONE mechanism for every app: `LumenTheme` stores the choice in Settings.Secure `lumen_ui_theme`
(`light` default, `dark`, `auto`) and the last known place in `lumen_ui_geo` (`lat,lon`, written by whoever learns it).
Авто is light from sunrise to sunset at that place (`ThemeRule` with `SolarCalc`), 07:00 to 19:00 without one.
`LumenTheme.palette(ctx)` gives the set on screen now, `ThemeWatcher` calls back when it changes (choice, place, clock,
the next sunrise or sunset). Writing needs WRITE_SECURE_SETTINGS (every platform-signed Lumen app holds it).

Live switch (2026-11-19): every screen that follows the theme does it through `ThemeFade` (Home and Setup with
`ThemeFade.activity` + start/stop in onStart/onStop, the quick menu window, the signal panel and the source card with
`ThemeFade.follow(root, ...)`). It observes the setting, freezes what is on screen into the root's overlay (a recorded
Picture turned into a HARDWARE bitmap, so Home's hardware art is captured too), lets the app re-style in place under
it and fades the picture out over `Theme.Motion.THEME` (350 ms) on `Curves.STANDARD`. Hidden or with animations removed
it switches at once. The rules are plain Java in `ThemeFollow`; the app that stores a choice calls `apply()`. Not yet
live: Lumen Installer (own dark look), the remote pairing prompt and the sound output sheet take the theme when opened.

Apps take colours only from here: the light quick menu (lumen-menu QpdStyle.light) is made from the palette, the
signal and source cards read it, and the one static copy (the package installer overlay, an RRO without code) is
checked equal by ThemeTest. The focus ring is `Palette.focusRing` (#2F62D0 light for 3:1 on the field, #3B78E7 dark).

Host tests: `sh apps/core/lumen-ui/test/run.sh` (rule, lumen_tokens.xml equal to Palette, WCAG AA of every text pair, the
ring at 3:1, the Sand values, no light copies in apps,
ThemeFadeTest: the cross fade rules and the wiring of every follower).

## Two-pane page (org.lumen.ui.page)

The settings page shape of Lumen (Android TV settings, pick 2026-11-26 for the problem report): `TwoPane` is the
guide on the left (path, title, explanation, one fact, a privacy line) and the pane on the right with `PaneRow`s
(icon, title, second line, a switch or a mark; focused = the palette's filled pill, 1.03, lifted), list pages
(`section`, `item`), a `PaneProgress` (title, a gliding bar that keeps a slow pulse, step line) and a `code` box.
Sizes are design px of the approved mock in `PaneStyle`, colours only from `Palette`, the font from `Inter`.
A theme change builds the page again in the new palette (ThemeFade). Users: lumen-report ReportActivity, the page of screen mirroring (apps/miracast SettingsActivity); a new page of this shape uses these classes, never a copy.

## Question card (org.lumen.ui.page.Ask)

`Ask` is the one card that asks: a question (`confirm`, `confirmLoss`, `question`), typed fields (`form`), a list
(`choose`), a long text (`read`), facts (`info`), the progress of a job (`progress`), a code to type elsewhere (`code`).
BACK is the safe answer, a loss starts with the focus on it, an error keeps the card and what was typed. A list scrolls and starts on
its current entry (`Choice`), and the arrows stay on the card. Three places: an activity that draws its own page adds the view over it
(Files, Lumen Setup), `AskDialog.show` puts it into a window over any activity
(Lumen AirPlay, the installer, the voice key, the page of screen mirroring), `AskWindow.show` into the corner over any app,
dark and larger, for a service (the screen mirroring receiver). Its buttons are `PillButton`. No app builds an AlertDialog
of its own; the two that are left, on the lens memory page of the X50 family (`TvFocus.dialog`), go with that page.
