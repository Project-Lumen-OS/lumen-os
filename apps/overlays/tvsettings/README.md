# apps/overlays/tvsettings: the TvSettings RRO

One static resource overlay on TvSettings (`com.android.tv.settings`) for every model that ships one, built from this
folder plus the model's data:

| file | what |
|---|---|
| `res/values/switch.xml`, `res/layout/z9x_preference_widget_switch_compat.xml` | the fix for SwitchPreferenceCompat rows whose switch never moved (Install unknown apps, accessibility services, some developer options) |
| `stub/` | the link-time stub of TvSettings' style, id and strings the fix points at (`stub/ids.txt` = TvSettings' real ids, `tools/kt/kt stub-ids` checks them against the TvSettings of a base); ./gradlew app links against it, it never ships |

Each recipe takes `apps/overlays/tvsettings.layers` and gives the manifest (package, version, priority) and the values
as its top layer: a model's own `devices/<code>/overlays/tvsettings`, else its family's or vendor's folder. A model
ships the RRO when its `apps=` list names the APK:

| models | APK | package | recipe and data |
|---|---|---|---|
| G0082 (Z9X); X50 Ultra, Ultra Max, the three TITANs, the RS 20 line | `LumenTvSettingsOverlay` | `org.lumen.overlay.tvsettings.hdr` | `vendors/<vendor>/app/LumenTvSettingsOverlay.layers`, `vendors/<vendor>/overlays/tvsettings`: `config_deviceSupportedHdrFormats` = HDR10, HLG, HDR10+ (no Dolby Vision). The images ship this tree's build on the model's key, with the values they had from their Z9X 1.0.9 image base |
| G0058 (Play 6) | `LumenTvSettingsOverlay` | `org.lumen.overlay.tvsettings.play6` | `devices/g0058/app/LumenTvSettingsOverlay.layers`, `devices/g0058/overlays/tvsettings`: the switch fix, and no row "Match content frame rate", because the screen has one mode |
