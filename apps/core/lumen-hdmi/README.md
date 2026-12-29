# lumen-hdmi

HDMI of every projector app, written once (Z9X, RS 20 line, Z9X HB, Play 6, all MT9681 projectors).

## The input on the video window (InputWindow)

The vendor's TV input HAL only hands out a sideband handle. On stock the HDMI player connects its port to the video window
itself and gives the window back when it leaves. The HDMI app of Lumen makes no vendor calls, so `InputWindow` follows the
ports it shows. It is the only class that switches the window, and the only one that knows what is on it:

- `port()`: the HDMI port on the window, by the vendor's source. `session()`: the port that the HDMI app shows, also while a
  standby holds the switch. `onHdmi(...)` and `port(source)`: the check right before a write that the vendor keeps for the input
  on the window.
- `addListener`: hears the port after every decision, and with `beforeLeave` of the last moment for such a write. The relink,
  `SourceFollow`, `SleepSource` and the Play 6 use it.
- `Host` and `Vendor`: what a projector supplies, its HAL thread, its ports and calls, its steps around a switch.
  `GmpfInputWindow` (IGmpf 696 / 698, HB GmTvManager 4 / 3: Z9X, RS 20, HB, Play 6), `Mt9681InputWindow` (GmTvManager 4 / 3).

The rules (settle time, latest of two ports, unknown ports, standby, connect, repair at the screen on) are in the class
comment and in `InputWindowTest`. How the news arrives: Z9X, HB, RS 20 and Play 6 get the HDMI app's HDMI_EVENT broadcast
(`onSession`). The MT9681 projectors watch its provider (`HdmiPorts.watchShown`, `onShown`), which announces a session at once.
An HDMI app of an older image does not announce and is asked every second while the screen is on.

## The vendor's TV events (TvEvents)

The vendor keeps one callback per client. The app registers `TvEvents.dispatch` once (`GmpfTvEvents` after every connect, and again while the vendor does not take it,
`VendorEvents` once per vendor binder), and each part adds its sink at the start. A sink that fails does not keep an event
from the others.

## The HDMI link

- `HdmiLink` (plain Java): getSignalStatus 3 = a stable picture, the no-picture clock, the gate of the automatic game mode, the
  relink decision and the EDID flip to another stock version and back.
- `HdmiRelink` (Android): the cable replug made by the projector. While an HDMI port is shown, the vendor signal
  status is read every 2 s; after 10 s without a picture while a CEC source behind the port has reported power on
  for 10 s too, one EDID flip (the other stock version, the user's again 2 s later), one per session, three per boot.
  The same reads tell the HDMI app when nothing comes from the source (status 1 for 8 s, `HdmiPorts.tellSignal`): its session then has
  no video although the stream is open, and the viewer shows "No signal" (`HdmiSession`). Status 2 or 3, a read that failed and a sleep take it back at
  once, and the HDMI app forgets it after 7 s without a new word. The first of these words in a session also has the receiver look at its ports once
  (`onNoSignal`, lumen-signal `SignalPanel.onNoSignal`), for the problem report. So does the first one 8 s after the cable came in (`TvEvents.HOT_PLUG`) and
  8 s after the EDID version of the input changed (read with the status while nothing comes): what was seen before says nothing about either.
- `EdidFlip` (plain Java): the flip and the way back. The vendor keeps the version of each input for good, and the original
  system of the projector reads the same one. Its two calls name no input, they mean the one on the window, and with an app
  there they answer all the same (a constant, or a slot that belongs to no input). So the user's version is saved with
  its port, and it is written back only while the vendor has this port on the window: after the 2 s, before the input is
  left or Android goes down, else when it is on screen again. An input that kept the flipped Compatible gives a source no HDR10
  but still Dolby Vision. `test/relink` has these evenings, and every family with the relink runs them over its own calls.
- `EdidModes` (plain Java): the stock HDMI mode row of every model, Compatible (HDMI 1.4) and Enhanced (HDMI 2.0), and
  the vendor value of each: newsettings SignalEnum 1 / 2 minus the step gmuiapi GmTvManager takes, so 0 / 1 (3 for
  Enhanced on a model whose feature edid_2_version_val is 3, none so far). Enhanced shows only for its own value. Model
  data: that feature value. The vendor picks the game files (edid21, edid20 with 120 Hz, FreeSync) itself from the
  game mode, its speed, VRR and FreeSync: no row writes them.
- `RelinkHost`: what a model supplies, data and plumbing only: its HAL thread, getSignalStatus / get / setEdidVersion
  with its stock values. Z9X and HB: `source/GmpfRelinkHost` (IGmpf 592 / TV 106, EDID values 0 / 1), MT9681 projectors: `Mt9681RelinkHost` (TV 106, TV 39 / 40 with HdmiGmpf.EDID, 0 / 1).
- `HdmiAudioKeys` (plain Java): the audio HAL keys stock XRMService sends for the HDMI input from the GmTvManager
  events. Signal status 3 sends `xgimi_source_hdmi=1`, any other status `xgimi_source_hdmi=0` and 500 ms later
  `xgimi_source_hdmi_delay=0`, event 4 and a cable out of the current source send `xgimi_source_hdmi=0`.
- `HdmiAudio` (Android): sends those keys with AudioManager.setParameters at the vendor event, as stock does inside its
  GmTvManager listener, on its own thread "lumen-hdmi-audio" in the vendor's order, never behind the model's HAL thread
  (a user report). An app installs it with a reader of getCurrentInputSource that works off its HAL thread (Z9X and
  HB: `Hal.readNow`, MT9681 projectors: `Mt9681RelinkHost.audioSource`) and hands it the vendor events. Every family: the stock
  XRMService of the Z9X, HB, X50, RS30 and Titan sends the same keys.

The Play 6 installs neither the relink nor the audio keys: nobody has checked its signal status call. There a source
that sends nothing is still a black picture. The Z9X / HB
GmpfGameHal.link asks `HdmiLink.gameReady` before the game mode starts by itself.

Tests: `./gradlew :lumen-hdmi:check` (docs/TESTING.md), the recorded sessions and CEC traces are in `test/fixtures`.

## The projector follows the watched device (SourceOff, SourceFollow)

While the HDMI app shows a port, `SourceFollow` reads the framework's CEC
power status cache every 5 s and `SourceOff` decides: a source behind that port (recorder, tuner, playback; never the
TV, an audio system or a switch) that was on or turning on during this viewing and then reports standby on two reads
in a row puts the projector to sleep with `GO_TO_SLEEP_REASON_HDMI`, the call an incoming `<Standby>` makes, so the
sleep path is the same. Only while `tv_send_standby_on_sleep` is on: XGIMI's "HDMI devices control the projector"
switch writes it together with the wake on every stock family, Lumen's "Turn off HDMI devices with the projector" row
writes the same setting. Why the cache and not the message: a PS5 sends `<Inactive Source>` (0x9D), never
`<Standby>`, in rest mode and at power off; Android 14's TV does nothing with that message while the source's port is
the previous port, and apps never see it, while `<Active Source>` and `<Report Power Status>` (the TV asks every
source once a minute) land in the cache. Delay: 23 s (power off) and 43 s (rest mode) after its `<Inactive Source>`
in the live traces, i.e. the next minute poll plus two reads. Replays:
`test/fixtures/source_off_traces.tsv` (PS5 rest, PS5 power off, Yandex Station `<Standby>` and `<Inactive Source>`, a soundbar
and a console behind one port, a source asleep when opened, another port).

## Before the sleep: the TV is the active source again (SleepCec, SleepSource)

Stock goes Home on every sleep (XgimiWindowManagerDomestic.reallyGoToSleep: launchHome, then goToSleep), so the HDMI
picture leaves first and the bus shows `<Active Source>` 0F:82:00:00 274 ms before the framework's ARC termination
and `<Standby>` (a bus sniffer, `test/fixtures/cec_stock_x50_sleep.txt`). Lumen slept with the picture up and that frame was
missing (`test/fixtures/cec_x50_live_sleep.txt`). `SleepSource.goToSleep` is the one Android sleep of every Lumen path
(standby, power key, idle, CEC veto, the watched device turning off): with CEC on and an HDMI port on screen (or on
screen when the standby began, `standbyBegins`), `HdmiTvClient.selectDevice(ADDR_INTERNAL)` first (the framework
sends the frame only while a device is the active source), then goToSleep at once; the framework's standby frames
follow when the display is off. The MT9681 projectors press the system power key for their standby: `tvTakesSource` before
the key. A sleep the framework starts itself (the remote's KEYCODE_POWER on the MT9681 projectors) is covered by the HDMI input app (apps/tvinput)
(ExitSelect: the internal source at once when the session ends while Android is not interactive). Independent of the
standby switch, as stock. The Play 6 sleeps with the lamp-only standby unless its STR switch is on, so its watched device
puts it to sleep the way its power key does (`SourceFollow.install(ctx, sleep)`). Tests: `SleepCecTest` (both traces, the AOSP standby model checked on the live trace).
