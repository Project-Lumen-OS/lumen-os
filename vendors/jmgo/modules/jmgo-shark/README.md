# jmgo-shark

The one path from a Lumen app to JMGO's vendor HAL `vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager/default` (the
"shark" service of the stock vendor, root, HIDL over hwbinder), and the stock call sequences built on it. JMGO only:
no XGIMI code calls it, no XGIMI code is called from it. Facts and the plan of every JMGO feature:
`devices/kd11cn/README.md` (section "Features of stock").

- `shark/SharkCall`: the allow list, one row per stock call by its client and method name (hippo's `SharkClient`),
  with the function id and wire of `vendors/jmgo/hal-tables/shark/functions.tsv`; module 0 as stock.
- `shark/SharkWire`: the HIDL transaction codes Lumen sends (`vendors/jmgo/hal-tables/shark/transactions.tsv`, read
  from the stock proxy library).
- `shark/Shark`: the interface (`put`, `get`, `getArray`), a call only on its own wire; `shark/SharkHidl` the Android transport
  (two-way, never on the main thread, one INFO line per write under `LumenJmgoShark`, and one per read that says something new, but none for the reads of a quiet one). A call that meets the dead process of a service
  that has started again goes once more, to the new one.
- `power/DlpPower`: the DLP light at Android sleep and wake, call for call as stock 1.1.52.6 (services.jar
  `JmgoPowerManager`, hippo `PowerPolicy` and `DlpDisplayPolicy`): before Android sleeps the kernel wake flag 0, the
  light off (205 = 0, checked by reading 205, at most three tries), the actuator off (208 = 0); after a real wake (flag
  not 0) and 1000 ms the actuator on (208 = 1) and the light on (205 = 1). Nothing at boot. And
  the stock's "Turn off screen": light, then actuator, while Android goes on. One call is ours: a 205 = 0 before the light of a wake, which starts the
  light engine in the dark (why: `devices/kd21cn/README.md`, "The light and a sleep").
- `power/DlpLight`: when each of them is sent. While the display is off it keeps the lasers off (215), which every resume of the kernel lights. At a
  wake it waits until the light engine answers (204), and it reads light and lasers after each light: one that is not on is sent again every second, for a minute at most or
  until the next word about it. A light engine that does not answer gets its light once, and its lasers never stay on without a picture. A wake that the kernel does not know goes back to sleep. An app that starts again beside an unfinished sleep or wake finishes it.
- `light/DlpBrightness`: the light level over the table of the model (`LightTable`, `devices/<code>/hal/light.tsv`). It
  goes above the light of the first look of the boot only where the guard over the heat has opened it, and never above what the guard holds. A light with more than the
  brightest level, which the stock's performance mode leaves behind, is brought down to that level.
- `heat/HeatGuard`: the guard over the heat, which hippo is in the stock: more fan, less light, the end (`power/DlpPower.end`: off, and nothing lights it again). What comes behind it, the warning and the power off, is the part `heat-end` of the projector app. Its numbers are `hal/heat_guard.tsv` of the line
  (`GuardTable`), each with its source, and what it does and why is in [the README of the KD11CN](../../../../devices/kd11cn/README.md#the-guard-over-the-heat).
- `heat/DlpHeat`, `heat/DmdHeat`: the temperatures of the lasers, of the lens and of the DMD over the tables of the model (`hal/heat.tsv`, `hal/dmd.tsv`): the
  voltage of a thermistor and the stock's formula for it, or what a newer light engine says of its DMD.
- `picture/DlpFlip`: the projection mode, with the picture frozen while it turns.

Not a source of values of its own: every id, value, delay and retry count is the stock one, named with its stock
class. No DLP firmware, calibration or factory call is in the allow list.

Host tests: `./gradlew :jmgo-shark:check`, mutants `./gradlew :jmgo-shark:pitest`.

Where it runs: in the projector app of the KD11CN. Its adapter `vendors/jmgo/hal/jmgo-hidl` starts `DlpLight` and the guard (`JmgoGuard`) with the process and
tells them when the screen goes off and on (`JmgoModules`), and its menu (`JmgoFeatures`) runs on the thread of `DlpLight`, the only
one that calls the HAL.
