# jmgo-shark

The one path from a Lumen app to JMGO's vendor HAL `vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager/default` (the
"shark" service of the stock vendor, root, HIDL over hwbinder), and the stock call sequences built on it. JMGO only:
no XGIMI code calls it, no XGIMI code is called from it. Facts and the plan of every JMGO feature:
`devices/kd11cn/README.md` (section "Features of stock").

- `shark/SharkCall`: the allow list, one row per stock call by its client and method name (hippo's `SharkClient`),
  with the function id and wire of `vendors/jmgo/hal-tables/shark/functions.tsv`; module 0 and an empty key as stock.
- `shark/SharkWire`: the HIDL transaction codes Lumen sends (`vendors/jmgo/hal-tables/shark/transactions.tsv`, read
  from the stock proxy library).
- `shark/Shark`: the interface (`put`, `get`), a call only on its own wire; `shark/SharkHidl` the Android transport
  (two-way, never on the main thread, one INFO line per call under `LumenJmgoShark`).
- `power/DlpPower`: the DLP light at Android sleep and wake, call for call as stock 1.1.52.6 (services.jar
  `JmgoPowerManager`, hippo `PowerPolicy` and `DlpDisplayPolicy`): before Android sleeps the kernel wake flag 0, the
  light off (205 = 0, checked by reading 205, at most three tries), the actuator off (470 = 0); after a real wake (flag
  not 0) and 1000 ms the actuator on (470 = 1) and the light on (205 = 1, stock's reference count). Nothing at boot.

Not a source of values of its own: every id, value, delay and retry count is the stock one, named with its stock
class. No DLP firmware, calibration or factory call is in the allow list.

Host tests: `bash vendors/jmgo/modules/jmgo-shark/test/run.sh` (= `./gradlew :jmgo-shark:check`), mutants
`./gradlew :jmgo-shark:pitest`.

Where it runs: the KD11CN image has no projector app of Lumen yet (`devices/kd11cn/model.toml` `apps`); the host that
calls `DlpPower` before Android sleeps and after it wakes comes with the JMGO family adapter of the one projector app
(`docs/architecture/ADD_A_PROJECTOR.md` B, C).
