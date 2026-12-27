# lumen-cec

HDMI-CEC of every Lumen projector: the page of the menu, the vendor's own wake flag, and what the HDMI devices hear of a standby.
Everything runs on one thread, `lumen-cec` (`CecVendorWake.worker`), but for the calls of the MT9681 page, which run on the thread of
its menu.

| class | what it owns |
|---|---|
| `CecSettings` | the values: the settings of Android (`HdmiControlManager`), the switches of the HDMI app (its provider `content://org.lumen.tvinput.hdmistate`), the app's own. Every value is read from its owner |
| `CecVendorWake` | the vendor's wake flag and its marks on disk: start, retry, power off |
| `HdmiWake` | whether an HDMI device turned the projector on. The remote prompt asks it on every model |
| `StandbyToDevices` | what the devices hear of a standby with Android awake |
| `CecPage`, `CecDevices` | the page `settings.cec` inside the shared menu, and the connected devices |
| `CecStockDefaults` | the steps that a unit runs once after an update |
| `org.lumen.cec` | the plain rules: `CecWakeFlag`, `WakeRules`, `CecDefaults` |

The standby itself is not here: `CecPolicy` of the projector app joins these parts to the standby of the gmpf projectors and of the
Play 6, and answers org.lumen.tvinput when a device wants to end it.

## The page

`CecDriver` says what differs: which rows (`CecRow`) the projector has, and how its two power switches (HDMI-CEC on, turn on with an
HDMI device) are read and written. The page has no model check.

| projector | driver | rows | power switches |
|---|---|---|---|
| Z9X, RS 20 line, Z9X HB, Play 6 | `CecSwitches` | all | the settings of Android |
| MT9681 (X50, TITAN, RS30, MIRA, AURA, S9 Ultra Max) | `Mt9681Cec` of the adapter | stock `signal_setting_control_cec`: HDMI-CEC on, turn on with an HDMI device, switch to a device, a note under each of the first two, none grey while HDMI-CEC is off | the stock calls of newsettings `SignalRepository.setCEC` / `setDeviceAutoStart` (settings of Android and GmTvManager 52, read 53) |

A projector app uses the module with `module lumen-cec` in its recipe (after `module lumen-menu`) and gives
`CecPage.of(app, menu, driver)` for `settings.cec` from its menu pages.

## The vendor's wake flag

Stock `setCecWakeUp` / `getCecWakeUpState`. While it is off the vendor's HDMI-CEC HAL drops a received `<Standby>` ("Alice, turn off"
did nothing), and it arms the wake of the PM. Lumen writes no wake source of the PM itself: `setCecWakeUp` and
`/sys/mtk_pm/wakeup_source/cec0` both end in `pm_set_wakeup_config("cec0")` (mtk-pm.ko of G0082, the RS 20 line and G0130).

The adapter gives the calls (`CecWakeFlag.Vendor`): `GmpfCecWake` (IGmpf 645 / 646, on the HB GmTvManager 53 / 52), `Play6CecWake`,
`CecSequences.vendor` (MT9681). `CecVendorWake.install` runs once at the start of the app, and all of them get the same steps:

- **Start**: what a power off switched off comes back, then the flag gets its value, as the stock TV service writes its stored one.
  Tried again until the vendor and HdmiControlService are up.
- **While it runs**: `Writer.SWITCHES`, the flag is on exactly while both switches of Android are, whoever changes them. Android 14
  has a listener for HDMI-CEC only, so "turn on with an HDMI device" changed in the settings of Android TV reaches it at the next
  start. `Writer.PAGE` (MT9681), the page writes it with the stock calls and nothing else does.
- **A real power off** (ACTION_SHUTDOWN): no HDMI-CEC cold start. The switch of Android goes off, then the flag.

`Vendor.wakeSource` is stock `getWakeUpSource`, the reason of the last wake of the PM, HDMI-CEC = 4. The Play 6 has no such call.

## Defaults

One table for all images, `vendors/xgimi/cec_defaults.tsv`, with the stock evidence of every dump in `vendors/xgimi/stock-settings/cec.tsv`.
No XGIMI stock sends `<Standby>` to the HDMI devices when the projector sleeps, none wakes on `<Image View On>` (the Play 6, an
Android 11 stock, does), and HDMI-CEC is on.

- `./gradlew generateCec` puts the table into the framework RRO of every image
  (`vendors/xgimi/overlays/framework/res/values/lumen_cec.xml`, one file for all recipes). `./gradlew guardGenerated` holds the file and the stock dumps against it, and `./gradlew :image-plan:appRules` the packages. A unit that never stored a
  value gets it from there, also after an update.
- Every recipe with this module ships the table as the asset `lumen_cec/defaults.tsv`. `CecStockDefaults.applyOnce` runs before the
  first step of `CecVendorWake` on the gmpf and the MT9681 projectors: the `reset` lines of the device (only the HB has one, its old
  image stored that switch by itself), every switch on, `stock_again`. Each runs once per unit, and after that a switch is the user's.
  Not on the Play 6: it had no page before, so whatever is stored there the user chose in the settings of Android.

Tests: `./gradlew :lumen-cec:check`.
