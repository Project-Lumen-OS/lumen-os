# lumen-cec

The HDMI-CEC page of every Lumen projector, one implementation with one small driver per projector.

- `org.lumen.projector.cec.CecPage`: the page inside the shared menu (`settings.cec`). Rows in a fixed order: HDMI-CEC
  on, turn on with an HDMI device, switch to a device when it turns on, turn devices off
  with the projector, soundbar, soundbar on with the projector, remote control of devices, tell the device when leaving
  HDMI, connected devices and the name on HDMI, HDMI input options. Every value is read back after each change.
- `org.lumen.projector.cec.CecSettings`: the single owners of the values (framework `HdmiControlManager`, the HDMI
  app's provider `content://org.lumen.tvinput.hdmistate`, the app's own prefs). `CecDevices`: the connected devices.
- `org.lumen.cec.CecDriver`: what differs per projector, data first: which rows its stock has (`CecRow`), the worker
  thread, how its two power switches are read and written (HDMI-CEC on, turn on with an HDMI device). No model check
  anywhere in the page.

Drivers:

| projector | driver | rows | power switches |
|---|---|---|---|
| Z9X, Z9X HB | `apps/LumenProjector/core/.../cec/CecPolicyDriver` (the HB gets it through its base) | all | framework only, the power policy `CecPolicy` behind them (the vendor wake flag, the `<Standby>` of the lamp-only standby, the soundbar) |
| X50 Ultra, X50 Ultra Max, RS30 Ultra Max | `vendors/xgimi/hal/mt9681-aidl/.../X50Cec` | stock `signal_setting_control_cec`: HDMI-CEC on, turn on with an HDMI device, switch to a device, a note under each of the first two (stock tips), none greyed while HDMI-CEC is off | the stock calls of newsettings `SignalRepository.setCEC` / `setDeviceAutoStart` (framework settings and GmTvManager 52 setCecWakeUp, read 53) |

The projector vendor's own wake flag (`org.lumen.cec.CecWakeFlag`, stock `setCecWakeUp` / `getCecWakeUpState`): the
vendor HDMI-CEC HAL drops a received `<Standby>` while it is off ("Alice, turn off" did nothing on HB, Z9X, RS 20, Play
6) and it arms the PM CEC wake source. `CecSettings` writes it after every write of either power switch (on = HDMI-CEC
on and turn on with an HDMI device on, as the stock setters) and at every start of the projector app
(`startVendorWake`, as the stock TV service writes its stored value at its start), off at a real power off
(`holdVendorWakeOff`: no CEC cold start, PLAN Q13) and back at the next start (`CecWakeFlag.release`). It is the only
CEC wake switch: Lumen writes no PM wake source itself (the vendor's `setCecWakeUp` and
`/sys/mtk_pm/wakeup_source/cec0` both end in mtk-pm.ko `pm_set_wakeup_config("cec0")` on G0082, the RS 20 line and
G0130). `Vendor.wakeSource` is stock `getWakeUpSource` (the PM wake reason id, cec0 = 4): CecPolicy marks a wake from
STR by it as an HDMI device's (no remote prompt). The family gives the HAL calls through `Family.cecVendorWake()` (hidl-gmpf and aidl-gmpf:
`GmpfCecWake`, IGmpf 645 / 646, HB GmTvManager 53 / 52; play6-hidl: `Play6CecWake`). Apps without CecPolicy run the
same steps through `CecVendorWake` on its own thread (ACTION_SHUTDOWN hold, start release retried until the vendor
service answers): the Play 6 (`Writer.FRAMEWORK`: no Lumen HDMI-CEC page, so the flag follows the framework's two
switches at every start and at every HDMI-CEC switch change; the framework has no listener for the wake switch, which
reaches the flag at the next start) and the X50 line (`Writer.PAGE`, TV 53 / 52 through `CecSequences.vendor`: its page
writes the flag with the stock sequences, so only the power off holds it, keeping its value for the next start:
`CecWakeFlag.holdOffKeeping` / `releaseKept`). Tests: `sh test/wakeflag/run.sh` (rule, rows, every start, hold, the X50 hold,
the LR-ETTRBV replay, wiring), mutants `sh test/wakeflag/mutate.sh`; the X50 adapter in the X50 host suite
(CecRowsTest).

A projector app uses it with `module lumen-cec` in its recipe (after `module lumen-menu`) and returns
`CecPage.build(app, host, driver)` for `settings.cec` from its menu pages.

Defaults (stock on every model, owner 2026-11-15): one table for all images, `devices/_image/cec_defaults.tsv`, with
the stock evidence per model dump in `devices/_image/cec_stock.tsv`. No XGIMI stock sends `<Standby>` to the HDMI
devices when the projector sleeps, none wakes on `<Image View On>` (Play 6, an Android 11 stock, does), CEC is on.

- `tools/devices/cec_defaults.py write` puts the table into the framework RRO of every image
  (`res/values/lumen_cec.xml` of LumenFrameworkOverlay, LumenFrameworkOverlay, LumenFrameworkOverlay, LumenPowerOverlay)
  and `check` holds the RROs, the stock dumps and the recipes against it (`tools/devices/test/cec_defaults_test.sh`).
  A unit that never stored a value gets the stock value from the RRO, also after an update.
- Every recipe with this module ships the table as the asset `lumen_cec/defaults.tsv`. `CecStockDefaults.applyOnce`
  (Z9X / HB: CecPolicy's start, X50 family: the app start) runs the device's `reset` lines once per unit
  (`CecDefaults.VERSION`): such a switch goes back to stock unless the user switched its row in the Lumen menu
  (`CecPage` marks every row the user changes, since this version). Today only the HB wake switch: its old image had no
  CEC values (LineageOS: wake on) and its power policy stores that value itself, so a stored "on" is not known to be
  the user's. A stored "Turn off HDMI devices with the projector" is always the user's (nothing else writes it) and
  is kept.

Tests: `sh test/parity/run.sh` drives the page of every assembled projector app through fixed scenarios and compares
the transcript (rows, labels in every locale, values, every call with its thread) with `test/parity/golden/`. The Z9X
and HB goldens were recorded before the page moved here from the Z9X app. `sh test/defaults/run.sh`: the table, the
one-time step and its wiring. Mutants: `python3 test/parity/mutate.py`.
