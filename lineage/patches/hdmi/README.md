# HDMI framework patches

`0001-hdmi-vendor-earc-link.patch`: the stock XGIMI ARC/eARC linkage in the LineageOS 21 `frameworks/base` HDMI
service (all families: Z9X, HB, RS 20, X50 line). See the patch header for the rules.

`0002-hdmi-standby-stock.patch`: which `<Standby>` from an HDMI device puts the projector to sleep, as the stock XGIMI
framework of each model decides it (LineageOS 21 obeys only the current active source, so a voice speaker's "turn off"
on Home or on another input was dropped). Every family: any device's `<Standby>`; the Z9X image sets
`ro.lumen.cec.standby_rule=active_seen` (devices/g0082/image/build_prop_v1.txt) for the Z9X 6.15.62 rule: any device until another
device sent `<Active Source>` since the last standby, then only the active source. Evidence in the patch header; built
into services.jar with 0001 (`services.py` applies every `0*.patch` in name order).

`0003-hdmi-no-set-audio-volume-level.patch`: the projector never sends `<Set Audio Volume Level>` (0x73), as no stock
XGIMI framework does (their AudioService has no full volume devices, so absolute volume never starts on ARC or eARC).
The TV counts the System Audio device as not supporting the message (no 0x7F probe, a `<Report Features>` saying
otherwise is overruled), so Android's absolute volume on ARC is adjust-only: volume keys still go to the bar as
`<User Control Pressed>`, the bar's `<Report Audio Status>` still moves the index, a set volume call (voice, the sleep
timer giving the volume back, `cmd media_session`) no longer sends a level the bar ignores or takes stale. Every family.
Whether absolute volume stays at all (stock: none, choice A1) or only loses its volume panel at the start (A2) was
open when this patch went in; this patch is needed by both. Harness proof: scenarios 70 (a bar that ignores 0x73, a tester's LG WOWCAST) and 71
(a CEC 2.0 bar naming the feature in `<Report Features>`), red on 0001+0002, green with 0003.
The choice (2026-12-15) is no absolute volume at all, as stock: every image also stores the AOSP flag
`hdmi_control/enable_numeric_soundbar_volume_ui_on_tv` = false (`platform/image/lumen_device_config.rc`), the only gate
of the adjust-only kind once 0003 counts every soundbar as not supporting the message. So the TV never adopts absolute
volume: ARC and eARC stay on LineageOS's full volume behaviour, the volume keys go to the bar as `<User Control Pressed>`
from `AudioService.adjustStreamVolume` (a TV with System Audio on and an output that is not absolute), the bar's
`<Report Audio Status>` only reaches `displayOsd`, no volume panel shows at a wake. Stock gets the same by an empty
`AudioService.mFullVolumeDevices` (code, no resource or setting does it); the flag is the data that gives that result on
the LineageOS framework without a base rebuild. 0003 stays the half that makes the flag enough
(`platform/image/test/device_config_test.sh` and its mutants guard both, every base, every recipe).

- Status: built into every image as the services.jar fix `services_hdmi` of `tools/base_patch` (README "services.jar":
  the patched classes swapped into each base's services.jar, odex, vdex, app image and profiles made with the base
  build's own soong dexpreopt command, pinned per base in `tools/base_patch/framework.tsv`). A soong rebuild of
  services.jar is not reproducible (protologtool names a ProtoLogImpl_<random> class every build), so the base jar
  keeps every other class byte for byte. Proven on the HDMI-CEC harness of build-host before it went into the images.
- `RequestArcInitiationAction.ANSWER_TIMEOUT_MS` = `HdmiConfig.TIMEOUT_MS`, 2000 ms started before the request is
  sent: the stock XGIMI value (dexdump of the stock services.jar of G0082, G0148 6.17.12 and X50 v1.3.38). Harness
  scenario `21_slow_bar_arc_timeout` shows what 6000 would change (a soundbar answering after 5.4 s keeps ARC).
- The app side reads `sys.lumen.vendor_earc_glue`: with it set the framework owns the HDMI ARC output.
