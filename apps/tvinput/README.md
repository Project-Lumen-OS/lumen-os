# apps/tvinput: the HDMI input app of every model

`org.lumen.tvinput`: the TV input service of the HDMI ports, the HDMI viewer (`PassthroughActivity`), the source at
power-on, HDMI-CEC switches and the plug tip. One source for every model; a model differs only by data.

## The package

One APK for every model, put together by `app.layers` ([README-apps.md](../../image-plan/README-apps.md)); its number is the
`version` line there. The APK name and the package are fixed: units update the same file in place.

## What an image may say

`ro.lumen.tvinput.back_hint=true`: the one-time "BACK controls the device, HOME leaves" hint (stock xhplayer shows it only
where `ro.vendor.xgimi.system.isatv` is true). The property files of the Z9X HB line set it (tested live 2026-11-03); without
the property there is no hint. A new model needs no code and no recipe here.

## Tests

- `./gradlew :tvinput:check`: tests of the boot source, BACK key, exit select, plug switch and tip,
  HDMI focus, port rule and route.
- `test/emu/`: the plug tip on the Android TV emulator (`tvinput-emu` in `tools/suites.tsv`).
- `./gradlew app -Papp=LumenTvInput`: the package.
