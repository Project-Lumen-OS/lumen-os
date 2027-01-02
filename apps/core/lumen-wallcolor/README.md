# lumen-wallcolor

The stock wall colour adaptation ("Адаптация к цвету стены", stock node `wall_color_calibration`) on every projector
whose stock has it: Z9X G0082, the nine RS 20, Z9X HB G0130 / G0148, X50 Ultra G0111, X50 Ultra Max G0100, RS30 Ultra Max G0155,
TITAN H0062 / H0063 (all with `support_wall_color_adjust=true`; the Play 6 has no such row).

## How the stock does it

| step | stock | Lumen |
|---|---|---|
| menu | newsettings `brightnessWallColorCalibration`: a card with title, picture, text (`support_ambient_light` picks the variant), Start and Restore default | `WallColorWindows.showIntro`, the text variant from `model.conf` |
| start | `GmDisplayManager.setAEOnOff(false)`, then `startAutoColor()` | `WallColorFlow.start`: AE_OFF, then START (the AE answer is not judged, as stock) |
| measure | the vendor HAL (libxgimi `AC_Process` / `AC_FusionMode`) opens the camera itself through V4L2 (`camera/camera.ini` node, `xlab/AutoColor.ini` exposure and gains), starts `/vendor/bin/ac_server` (OpenCV + ncnn, shared memory `/data/vendor/xlab/ac.fifo`), captures the projected pattern, computes the wall's XYZ and the target colour point | nothing: all inside the vendor service the image already runs |
| pattern | focus event 11001 `{"cmd":"show",...,"trans":N}`: SystemUI `WallColorCore` shows a black full screen dialog, a disc growing from the centre (500 ms), then the loop (six swatches, four blinking white corner marks of the sampled area, the running pill); `trans` is its opacity; `close` fades it (500 ms) | `PatternView` draws the same geometry and timing (`WallColorPattern`), no XGIMI file shipped |
| result | `{"cmd":"result","status":true,"code":0}`: OverWindowV2, a bar with Use Matched Color / Use Original Color; focusing one applies it (`setAutoColorCalibration` = select the effect after AC, `setAutoColorDefault` = before AC), OK closes, BACK asks to save, HOME and screen on/off keep the matched colour | `WallColorFlow` + `WallColorWindows.showResult` / `showSaveAsk` |
| failure | `status:false` codes 1 camera, 2 init, 3 distance or angle, 4 ambient light changed, 5 custom colour mode, 6 performance mode, 7 brightness auto adjustment on, 8 3D, 12 giant screen, other = out of range; 100 closes everything | `WallColorMessage` + 18 locales |
| after Start | the card is a dialog over the settings, which stand there again. Codes 100 (false), 1 and 100 (true) and a vendor that says nothing are not shown | the menu is closed before the card comes, so nothing would stand there. A note stands there until the pattern. The vendor drops a start without a word while it focuses, corrects the keystone or zooms (`on_ac_notify` in libxgimi), and else shows the pattern within milliseconds. So after 3 s without it the start is sent again, five in all, and then the user reads `NO_ANSWER`; the silent codes say `NOT_STARTED` while the note is up. BACK, Reset and such a start lead back to the row |
| storage | the vendor keeps the matched colour point itself (libxgimi `ac_current_coordinate`) and re-applies it; Lumen writes nothing | |
| reset | Restore default on the card = `setAutoColorDefault()` | the card's second button |

The apply path is the vendor's own: the matched colour point goes to the display module (DLP light colour balance).
Lumen sends only the four calls of `WallColorStep`; the factory calibration (`startAutoColorCalibration`, its check,
its data) is never wired: the build of every projector app refuses it (`banned` in the code tables, `./gradlew :image-plan:appRules`).

## Per model

| model | HAL calls (codes.tsv) | events | camera (vendor) | pattern |
|---|---|---|---|---|
| Z9X G0082 | IGmpf2 53, IGmpf 106, 99, 100 | IGmpf 306 focus listener (the app's) | CameraType 8, icSpring 32e6:9005 640x480, usb 1-3 | type 3 |
| RS 20 (nine models) | the same by name, IGmpf2 numbered by each firmware (vendors/xgimi/hal-tables/gmpf-hidl/codes.tsv) | the same | CameraType 6, on G0067 and G0078 5, 1280x720, usb 1-1 or 1-3 | type 3 |
| HB G0130 / G0148 | DisplayManager 150, 108, 115, 114 | ProjectorFocusManager 1 (the app's) | CameraType 8, usb 1-2.1 | type 3 |
| X50, X50 Max, TITAN | DisplayManager 150, 108, 115, 114 | ProjectorFocusManager 1 setFocusCallback, sent before the first start | CameraType 5, 1280x720, usb 1-3 | type 3 |
| RS30 G0155 | same | same | CameraType 6, 1280x720, usb 1-3 | type 5 (stock falls back to the type 1 picture: white disc) |

Data: the table `[wallcolor]` of `devices/<code>/model.toml`, in the app as `assets/lumen_wallcolor/model.conf`.

## Use from an app

    WallColor.install(app, hal);              // App.onCreate, hal = the app's WallColorHal
    WallColor.onFocusEvent(type, value);      // from the app's focus event dispatch (true for 11001)
    WallColor.open(context, back);            // the menu row (lumen-menu FeatureId.KEYSTONE_WALL_COLOR, a module screen), and the way back to it

Z9X, RS 20 and HB: `org.lumen.projector.GmpfWallColor` (vendors/xgimi/hal/gmpf). MT9681 projectors: `Mt9681WallColor`.

## Log

Every line of the feature has the tag `LumenWallColor` (`WallColorLog`): each vendor call and its answer (`call START`,
`startAutoColor() = true`, `START ok=true`, a skipped or failed call with its reason), each vendor message read and as it
came (`event result status=false code=3 raw={...}`, cut to 200 characters), and what the user was shown (`shown card`, `shown waiting`,
`shown pattern`, `shown result bar`, `shown message DISTANCE (code 3)`). A notice itself logs its way under `LumenToast`
(lumen-ui: `card long` or `toast long`). Problem reports keep both tags whole: the log keeper of the image never caps a
`Lumen*` tag and the report takes every line of the org.lumen apps.
`adb logcat -s LumenWallColor LumenToast NotificationService` reads one run.

How to read a run that came to nothing: `startAutoColor() = true` with no `XLAB_AUTO_COLOR_SWITCH_POINT: prepareAutoColor` of the vendor behind it was dropped, for another process of the vendor ran;
`this project is not support AC` is switched off in the vendor's configuration; with `event show` the vendor did begin, and the fault is in the windows here.

## Tests

`./gradlew :lumen-wallcolor:check`: the vendor's messages in their printf formats, the flow and its HAL order, the pattern
maths, the data of a model, a text for every message, the log lines. There are no recorded camera frames: the measurement maths runs in the vendor (`ac_server`), so the
first real check is live on a unit.
