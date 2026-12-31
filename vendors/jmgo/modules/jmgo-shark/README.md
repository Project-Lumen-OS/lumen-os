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
  (two-way, never on the main thread, one INFO line per call under `LumenJmgoShark`, but for the reads of a quiet one). A call that meets the dead process of a service
  that has started again goes once more, to the new one.
- `power/DlpPower`: the DLP light at Android sleep and wake, call for call as stock 1.1.52.6 (services.jar
  `JmgoPowerManager`, hippo `PowerPolicy` and `DlpDisplayPolicy`): before Android sleeps the kernel wake flag 0, the
  light off (205 = 0, checked by reading 205, at most three tries), the actuator off (208 = 0); after a real wake (flag
  not 0) and 1000 ms the actuator on (208 = 1) and the light on (205 = 1, stock's reference count). Nothing at boot. And
  the stock's "Turn off screen": light, then actuator, while Android goes on. A light that the vendor did not take is asked for again
  every second (`power/DlpLight`), until the next word about it.
- `light/DlpBrightness`: the light level over the table of the model (`LightTable`, `devices/<code>/hal/light.tsv`). It
  goes above the light of the first look of the boot only where the guard over the heat has opened it, and never above what the guard holds. A light with more than the
  brightest level, which the stock's performance mode leaves behind, is brought down to that level.
- `heat/HeatGuard`: the guard over the heat, which hippo is in the stock: more fan, less light, the end (`power/DlpPower.end`: off, and nothing lights it again). Its numbers are `hal/heat_guard.tsv` of the line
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
