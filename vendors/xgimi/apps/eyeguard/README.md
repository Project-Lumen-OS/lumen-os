# LumenEyeGuard: the eye-follow fail-safe of the MT9681 family

The app `org.lumen.x50.eyeguard` (`/system/app/LumenEyeGuard/LumenEyeGuard.apk`) covers the picture when the projector's human detection is not
running, so that nobody looks into the light unprotected.

| what | classes |
| --- | --- |
| the app and its look at everything, once a second | `App`, `Watch` |
| the boot handshake that the detection of the vendor waits for | `Handshake`, `BootEnv` |
| whether somebody looks for people | `Armed`, `ArmState`, `Detector`, `StockSwitch`, `BlankCause` |
| whether the mask can be drawn | `NuiState`, `NuiKind`, `PersonCard` |
| what follows from it: the blank, put back and ended after two good checks | `Guard`, `Enforce`, `EnforceResult` |
| the one owner of what is held over the picture: nothing, the window for a person near the lens, or the blank, which wins | `Cover`, `CoverState` |
| the windows, both with the look of `apps/core/lumen-eye`. The blank is opaque, so Android stops the app below; under the other one an HDMI input keeps its signal. Each closes itself when `Cover` does not want it, however late Android starts it | `CoverWindow`, `CoverActivity`, `PersonActivity` |
| what the user is told, and the dialog when the cover itself fails | `Notice`, `NoticeActivity`, `GuardNotice` |
| an image of the family on another model keeps the cover up | `Device`, `Fit`, `ForeignBlank` |
| the calls to the vendor and their generated codes | `Gmpf`, `GmpfCall`, `GmpfIface`, `HalCodes` |

It runs on every projector with the MT9681 chip (X50, TITAN, RS30, MIRA, AURA, Dangbei S9 Ultra Max). On stock, eye follow (eye-protection mode 0, "eye follow") keeps the picture running and the stock program
`/system/bin/nativeui` draws a black silhouette over a person in front of the lens. On Lumen that program comes from
the user's own projector (the need=eye lines of `vendors/xgimi/lines/x50/image/x50_blobs_allow.txt`) and the image reports its state in
`sys.lumen.nui`. The vendor never checks that the mask was drawn, so
without the drawer eye follow masks nothing. This app is the fail-safe for that case.

## Eye-protection settings: only the projector menu writes them

This app sends no setter of the eye-protection settings; the switch and the mode are rows of the projector menu
(`apps/LumenProjector`: 61 `setHumanDetectOnOff` + `persist.sys.humandetect.enable` + 127 / 62 read back, 126 for the
mode, exactly as stock newsettings MoreRepository / MoreViewModel). The vendor keeps the stock eye-protection settings outside `/data`, in its Env store (xgimicri partition), which the
stock system, a DSU trial and Lumen share:
61 `setHumanDetectOnOff` / 101 `setHumanDetectOnOffEx` write `HumanDetect_OnOff` (the stock switch "smart eye
protection", 智能防射眼; off = the vendor never starts the detector `hd_server2`), 126 `setHumanDetectMode` writes
`hd_cutout_mask_mod` (follow / safe mode). 66 `setHumanDetectScreenOnOff` is not stored, but it drives the vendor's
own eye-protection cover (light flag 0x400, events 503 / 603). None of them is sent by this app; it only reads 127
(mode) and 62 (switch). The blank is the app's own black full-screen window.

## What it does

- The window for a person near the lens on every RS30 (the vendor's multi-point ToF, HumanDetect.ini SOURCE_MODE 4). The RS30 recipe runs the Z9X / HB native-UI fifo
  stub (`vendors/xgimi/image/nui_fifo.rc` / `.sh`) in place of the stock drawer: the stub answers the vendor and reports
  its card command in `sys.lumen.eyecard` (1: `1;generalGraphics;...HDNativeUI_MultTof.bmp`, 0: `3;generalGraphics;`; `mask` and `clear`
  for a detector that wants a silhouette, on no model of this family today).
  `NuiState` reads `sys.lumen.nui_fifo=ready` as `NuiKind.CARD` (no drawer needed, no follow). `PersonCard` says whether
  the window is wanted: while the vendor holds its light down, not after 0, a switch-off or when the stub goes down. `Watch`
  asks it four times a second and tells `Cover`. The window is `PersonActivity` with the look of every other model
  (`apps/core/lumen-eye`), without a key hint: only the vendor gives the light back here. It comes back within 3 s when Home
  or an app hid it, and it does not stop the app below. The vendor's picture switch-off stays its own safety function;
  nothing is sent to the vendor. On the Z9X, HB and Play 6 the projector app shows the same window on focusEvent 500 / 601.
  Here this app does: it runs before the first unlock and without the projector app, which the Store updates on its own.
- Sends the stock boot handshake that every vendor human-detection path waits for (`Handshake`): SystemManager 32 `setBootAnimState(1)` while the
  boot animation runs, 36 `setSystemUIState(1)`, PowerManager 2 `goToBootCompleted(0)`, after the animation 32 `(2)`,
  after unlock 2 `(1)`; once per boot (boot_id), direct boot aware like stock SystemUI / XRMService.
- Checks that human detection is armed (`Armed`): the handshake (`(2)` delivered at most 270 s after `xgimi_middle`
  started, the same `xgimi_middle` pid since, 33 `getBootAnimState` reading 2, an unreadable read retried 5 times
  3 s apart), the detector itself where the model has a detector service (`Detector`, service from
  `GmpfModel.detector`: X50 Ultra and Ultra Max `init.svc.hd_server2=running` with one pid for 12 s, started at most
  30 s after `xgimi_middle`; RS30 and the Dangbei S9 Ultra Max none, their vendor detects people with the multi-point ToF inside `xgimi_middle`
  (HumanDetect.ini SOURCE_MODE 4, MULTTOFDETECT_START 1) and never starts `hd_server2`, so the handshake's pid check
  covers it), and the user's switch (`StockSwitch`, `Armed.withSwitch`): 62 `getHumanDetectOnOff`
  (the vendor's Env store, shared by stock, DSU and Lumen; thread `lumen-switch`, once the service answers, then every
  60 s, every 2 s for 30 s after a poke). `persist.sys.humandetect.enable` decides nothing: each
  system keeps its own copy in its own `/data`, so it goes stale when somebody uses the switch in another system. A
  change of the property only pokes the 62 reader; LumenProjector makes it follow 62 at boot. Before a value: PENDING
  inside the 270 s window.
- Switch off = nothing to guard (`ArmState.OFF`), exactly as stock: newsettings `MoreRepository.setHumanDetectOnOff`
  asks first ("brightness is no longer lowered when someone is in front of the lens, avoid looking into the light",
  Turn off / Cancel with Cancel focused; in Lumen the LumenProjector menu dialog), then the vendor runs no detection and
  the picture stays on. No cover, no card, not even for a missing drawer; a blank running for another reason ends.
  Switched on again (`StockSwitch.Edge`), the vendor starts `hd_server2` from that moment: PENDING (picture on) for
  30 s to start plus 12 s to run steadily, then the normal rules (not running = blank, fail closed).
- Not armed = a blank episode (`Guard`): the cover goes on (`Cover`, `CoverActivity`: black, opaque, full screen,
  Back swallowed, read back), every 60 s again, and a hidden cover (Home, another app) is put back within 2 s. A screensaver, which
  Android keeps over every window, ends for the cover, and none starts while the cover or the window for a person is there. The notice
  stands on the cover in the same eye window, the text once (no dialog over it): BLANKED "human detection is not
  running: <reason> ... the picture was turned off" (the reason of the latest NOT_ARMED check in plain words,
  `BlankCause` -> `Notice.causeRes`: the projector did not answer (a firmware whose vendor interface this Lumen OS does not
  know has a card of its own, `eye_firmware`: a restart into Lumen OS would not help there), took too long to start, its control program
  restarted, did not confirm its start-up, the detection program did not start or keeps stopping) or BLANKED_MASK.
  A detection program that is coming back (`hd_server2` lost its pid after a steady run and init starts it again, or it
  ran already when this app was started) is not "keeps stopping": its own card says the program restarted and the
  picture comes back by itself in a few seconds, no restart of the projector. It does not matter how often that has
  happened. The restart card comes when the program has not run steadily for 42 s (30 s start + 12 s steady), counted from the end of
  its last steady run or from the first look of this app, and not from its last stop, which in a fast loop is always a moment ago. It
  comes at once for one that has never run steadily since the boot. A calm card already shown is told again with the new reason
  (`Detector.Track.notSteady`, `Guard`). Only the words depend on this, never the cover.
  The cover has no button. The gear key over it opens the eye card of LumenProjector (`EyeCardActivity`:
  the switch with the stock question, on the X50 and TITAN the modes too); its rule `EyeCover` keeps everything else shut.
- The blank ends when detection is ARMED with the drawer OK, or protection is switched off, on 2 consecutive checks
  (1 s polls): the cover goes, a blank notice still on screen is closed. A later NOT_ARMED blanks again and tells again.
- Watches `sys.lumen.nui`, `init.svc.nativeui` and `sys.boot_completed` every second (`Watch`). The drawer is usable
  only with `sys.lumen.nui=ok` and `init.svc.nativeui=running` (`NuiState`). While it is not (`Guard`): reads the mode
  (127). The full-screen mode (1) is the user's choice and needs no drawer: nothing happens but a recheck every 60 s.
  Any other value, or no answer, is eye follow without a mask: the picture is covered (BLANKED_MASK notice) until the
  drawer runs again with detection armed. The mode itself is never written.
- A cover that fails 3 times or sticks for 15 s: "the picture could not be turned off, do not look into the lens"
  (FAILED). A dialog (`NoticeActivity`, dark card, TvFocus OK button) when it runs as a persistent system app, a long
  toast otherwise.
- The complete call list is `vendors/xgimi/apps/eyeguard/calls.tsv` (8 calls), enforced by
  the rules of the packages on the sources (`appRules`) and the dex (`dexRules`). None of 61, 66, 101 and 126 is one of them, and every test of
  the whole app looks at what its vendor got. Interface guard: version 1 and a hash that the rule of the model takes on the firmware that
  runs (`org.lumen.hal.GmpfModel`), or nothing is sent. Every table behind these hashes has the calls of this app with the same codes.
- Works on every model of `org.lumen.hal.GmpfModel` (`Device`: `ro.lumen.device` and `ro.boot.xgimi.modelname` name the
  same row). An image of the family on another model keeps the cover up (`ForeignBlank`); on any other image the app is idle.

The switch and mode are written only by the user's own explicit choice in LumenProjector's menu rows (stock confirm
dialogs) and the eye card over the cover, never as a side effect of a safety action.

## Build and test

    ./gradlew :eyeguard:check              # the rules in plain Java; the windows, the notices and the whole app on Android 14 (Robolectric)
    ./gradlew :eyeguard:pitCheck           # each rule broken on purpose: a test has to see it
    ./gradlew app -Papp=LumenEyeGuard      # the package of the recipe, not signed

It is not signed. A release signs it with the platform key of the model (`tools/sign/README.md`) and installs it as
`/system/app/LumenEyeGuard/LumenEyeGuard.apk` (persistent needs the system partition), allowed in
`vendors/xgimi/lines/x50/image/hal_apps.json` (HAL_APP: that path, the staged bytes, the g0111 signer, exactly the eight
calls).

## Unproven (needs the projector)

- That the cover activity starts from the background and stays on top on the X50 (persistent system app; Home and
  other apps hide it until the watch puts it back, at most about 2 s later).
- That 62 reads the same value as the stock toggle on Lumen (it reads the vendor's Env key; checked by disassembly
  and the xgimicri dumps only).
- That mode 1 on Lumen covers a person without the stock UI.
- That a normally signed app reaches the gmpf service and reads `init.svc.*` (the X50 boots SELinux permissive).
