# apps/overlays/tvsettings: the TvSettings RRO

One static resource overlay on TvSettings (`com.android.tv.settings`) for every model that ships one, built from this
folder plus the model's data:

| file | what |
|---|---|
| `res/values/switch.xml`, `res/layout/z9x_preference_widget_switch_compat.xml` | the fix for SwitchPreferenceCompat rows whose switch never moved (Install unknown apps, accessibility services, some developer options) |
| `stub/` | the link-time stub of TvSettings' style, id and strings the fix points at (`stub/ids.txt` = TvSettings' real ids, `tools/lumen/check_tvsettings_stub.sh` checks them against an image's TvSettings); `apps/build_apk.sh` links against it, it never ships |

Each model gives its manifest (package, version, priority) and its own values in `devices/<code>/overlays/tvsettings`,
and its recipe `devices/<code>/app/<APK>.layers` takes `apps/overlays/tvsettings.layers`:

| model | APK | package | data |
|---|---|---|---|
| G0082 (Z9X) | `Z9xTvSettingsHdrOverlay` | `org.lumen.overlay.tvsettings.hdr` | `config_deviceSupportedHdrFormats` = HDR10, HLG, HDR10+ (no Dolby Vision on the Z9X); the image ships the pin `overlay/apps_v1/Z9xTvSettingsHdrOverlay.apk`, `tools/play6/z9x_gate.sh` rebuilds it from the recipe |
| G0058 (Play 6) | `Play6TvSettingsOverlay` | `org.lumen.overlay.tvsettings.play6` | the switch fix only |
