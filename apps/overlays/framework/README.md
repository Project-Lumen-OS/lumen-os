# apps/overlays/framework: the one framework RRO of every model

A static runtime resource overlay on framework-res (`android`). One source for every model; a model differs only by
its data folder. What every model gets from here (shared resources, once):

| file | what |
|---|---|
| `res/values/lumen_power_menu.xml` | the entries of Android's power menu: `power` and `restart` |
| `res/layout/shutdown_dialog.xml` | the power off / restart screen TvSystemUI's ShutdownUi inflates (the Lumen wordmark) |
| `res/values/lumen_shutdown.xml` | that screen's theme values, which `./gradlew generateTheme` writes out of `tools/theme/tokens.json` |
| `res/values/lumen_screensaver.xml` | the Gallery of Lumen Home as default screensaver |
| `res/xml/global_keys.xml` | the remote's global keys to `org.lumen.projector/.KeyReceiver` and Lumen TV input: optional part `projector-keys` (`apps/overlays/framework.features`) |

What each model gives (its data folder, `devices/<model>/overlays/framework/`, else its family's
`vendors/<v>/<axis>/<family>/overlays/framework/`):

| file | what |
|---|---|
| `AndroidManifest.xml` | the overlay's package, version and priority, and the model's notes. The APK name and package stay what the units have (`LumenFrameworkOverlay` / `org.lumen.overlay.framework`, `LumenFrameworkOverlay` / `org.lumen.overlay.hb`, `LumenFrameworkOverlay` / `org.lumen.overlay.play6`, `LumenPowerOverlay` / `org.lumen.x50.overlay.power`) |
| `res/values/config.xml` | the model's framework values (power key presses, vendor apps to hide) |
| `res/xml/global_keys.xml` | only a family whose projector app has another package (the MT9681 family: `org.lumen.x50.projector`) |

What the projectors of XGIMI have in common lies between the two, in `vendors/xgimi/overlays/framework`, which their recipes take as a `base`. A
recipe names the parts of `framework.features` beside it that its models have:

| file in `res/values` | what | part | who |
|---|---|---|---|
| `lumen_cec.xml` | the stock HDMI-CEC defaults, written by `./gradlew generateCec` from `devices/_image/cec_defaults.tsv` | | every projector of XGIMI |
| `lumen_assistant.xml` | the projector app in the place of the Google Assistant | `assistant` | the Z9X, the RS 20 line, the Play 6 |
| `lumen_panel_4k.xml` | 10 cached processes, the width cap of 3840 | `panel-4k` | the Z9X, the RS 20 line, the X50 and TITAN lines |

The manifest is model data, not a shared template: aapt2 keeps the line number of every element in the binary
manifest, so one shared manifest with one comment would change the APK of every model. A template with
`package`/`priority` from the model data comes with the next round that changes these APKs anyway.

## Recipes

Each model's recipe is five lines (the APK name is the model's):

    app       LumenPowerOverlay
    include   apps/overlays/framework.layers
    base      vendors/xgimi/overlays/framework      # a projector of XGIMI
    feature   projector-keys          # not for a family with its own key routing
    top       {device}/overlays/framework

`apps/overlays/framework.layers` holds the shared lines (this folder as the base, `test/` and notes skipped). The
recipes: `vendors/<vendor>/lines/z9x/app/LumenFrameworkOverlay.layers` (G0082 and the RS 20 line),
`vendors/<vendor>/platforms/mt9681/app/LumenPowerOverlay.layers` (RS30, MIRA and AURA lines),
`vendors/<vendor>/lines/x50/app/LumenPowerOverlay.layers` (X50 Ultra, Ultra Max, TITAN: the same with
`panel-4k` of `vendors/xgimi/overlays/framework.features`),
the HB line's `app/LumenFrameworkOverlay.layers`, `devices/g0058/app/LumenFrameworkOverlay.layers`. A model's data folder
never gives one of the shared files (the build refuses a file in front of another one, and
`./gradlew :image-plan:appRules` refuses a copy).

A new model of a known family needs nothing here. A new family adds its data folder and a recipe of these lines.

## Tests

- `./gradlew :image-plan:appRules` (`PowerMenu`): every model has exactly one package with the list of the power menu, power and
  restart, and its three files come from this folder. `GlobalKeys` and `RemoteKeys` there: the key routing.
- `./gradlew guardGenerated`: `lumen_cec.xml` equals the stock table. `CecDefaults` in `./gradlew :image-plan:appRules`: every
  projector of XGIMI has it, and no other file says something about HDMI-CEC.
- `./gradlew :image-plan:modelRules` (`KeyRules`): the gear and the power buttons of every remote in every image, with the power key values of each family.
