# apps/tvinput: the HDMI input app of every model

`org.lumen.tvinput`: the TV input service of the HDMI ports, the HDMI viewer (`PassthroughActivity`), the source at
power-on, HDMI-CEC switches and the plug tip. One source for every model; a model differs only by data.

## Builds

| APK name (on the units) | models | recipe | model data |
|---|---|---|---|
| `LumenTvInput` | every model without its own build (the Z9X image ships its pin) | `apps/tvinput/app.layers` | none |
| `LumenTvInput` | Z9X HB (G0130, G0148, G0118) | `vendors/xgimi/lines/hb/app/LumenTvInput.layers` | `vendors/xgimi/lines/hb/apps/tvinput/` (`res/values/bools.xml`: the one-time BACK hint on, a row in `devices/g0130/forks.tsv`), version `111 1.0.8` |
| `LumenTvInput` | X50 family, TITAN, RS30 (MT9681) | `vendors/xgimi/platforms/mt9681/app/LumenTvInput.layers` | none, version `109 1.0.8` |

Every recipe takes the shared modules from `app.modules` (`include apps/tvinput/app.modules`: lumen-ui, lumen-icons and
the Inter font of the shared menu). A model build is this folder as a base plus the model's data layer on top; its
build version is the `version CODE NAME` line of its recipe (`tools/devices/assemble_app.py`, read by
`tools/devices/build_apps.sh` and `tools/gradle/build_app.py`). The APK names and the package are fixed: units update
the same file in place.

A new model needs no code here: a recipe in its `devices/<code>/app/` (or its family's) and, only for a value that
differs, a resource file under `devices/<code>/apps/tvinput/res/` with its fork row.

## Per-model switches

`res/values/bools.xml` holds the defaults (stock Z9X); a model overrides a value in its data layer:

- `tvinput_back_hint`: the one-time "BACK controls the device, HOME leaves" hint (stock xhplayer shows it only where
  `ro.vendor.xgimi.system.isatv` is true). On for the HB (tested live 2026-11-03), off elsewhere.

## Tests

- `test/run.sh` (suite `lumen_tvinput`): host tests of the boot source, BACK key, exit select, plug switch and tip,
  HDMI focus, port rule and route; `test/mutate.py` its mutants (CI mutant row `tvinput`).
- `test/emu/`: the plug tip on the Android TV emulator.
- `tools/arch/suites.sh` `x50tvinput_assemble`: the X50 recipe assembles in release mode.
- `tools/devices/test/assemble_app_test.sh`: the version lines of the three builds.

`CHANGES.md` is the change log; `README_ru.md` holds the 6.x-era build notes (superseded, not exported).
