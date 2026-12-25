# LumenProjector (org.lumen.x50.projector)

Since step 4 of the one projector app the app is two layers of
apps/LumenProjector: this folder, the activity host (the app, its screens, menu pages, product value types, the model
tables), and the MT9681 HAL adapter `vendors/xgimi/hal/mt9681-aidl` (the AIDL clients, call tables, codes, stock call
sequences, the ProjectorFeatures implementation and its rows). Both are one Java package; the family recipe
`vendors/xgimi/platforms/mt9681/app/LumenProjector.layers` takes the adapter as a base and this folder on top. Core classes the
host uses as they are come from `apps/LumenProjector/core` through the list `LumenProjector.core` next to the recipe
(step 4b: a folded fork leaves this folder and its class is added there). What Android itself can do comes from there too:
the recent apps on the long press of Home, the memory, the choice of the home screen, Google's Cast receiver
(`sys.AndroidBoot`). The voice assistant is the module `apps/core/lumen-voice`; `X50VoiceHost` is this family's part of it.
Neither opens over LumenEyeGuard's cover (`X50Menu.eyeCovered`). `test/run.sh` runs
on the two layered at `apps/LumenProjector` of a linked copy of the tree.

**What only some models have is a part of its own** (`ModelPart`): colour uniformity, RS-232, the dynamic black page, the light level
at F5.5 and F7, Boost, high altitude, lens memory, pan and tilt, zoom, corners, rotation. The files of a part, its vendor calls, texts and
manifest entries are one feature of the recipe (`../activity.features`, `vendors/xgimi/hal/mt9681-aidl.features`), so an app without the part
has nothing of it. A family names its parts twice, side by side: `<family>/app/LumenProjector.parts` for the recipe and
`<family>/app/parts/.../Parts.java` for the code (`PartsTest` compares them). Shared code asks `ModelParts` and never a part by its name.
A menu that shows the row of a part that the app does not have, or the other way round, is refused when the app is put together
([README-apps.md](../../../../image-plan/README-apps.md)). A new part: its class `XPart`, its client `XGmpf extends Gmpf` for calls of its own,
`manifest/<part>.xml`, a line in both tables, and its name in the families that have it.

The text below predates the move: a class it
names is in one of the two folders.

The gear-key menu of Lumen OS on the XGIMI X50 Ultra (G0111), with the stock focus and keystone functions, plus the
remote pairing of t10 (package `org.lumen.x50.remote`, merged from the former X50Remote app; `RemoteBridge` is its
API). X50 image only (`ro.lumen.device=g0111`, model G0111). Design as apps/LumenProjector and apps/eyeguard: one HAL
transport (`Gmpf`), an allow list by interface + method name with the X50 codes, host tests that refuse anything not
listed, a mutation check.

**t12 (supersedes the table below where they differ; host-tested, not yet seen working live):** the X50 framework is
re-signed with the g0111 keys, so this app runs as `android.uid.system` (platform). Added to the menu, each by stock
method name (`devices/g0111/research/allowed_lumenprojector.tsv`, 43 rows on 7 interfaces): eye-protection switch and
mode as stock newsettings does it (61 then `persist.sys.humandetect.enable`, mode 126, re-read 62 / 127; LumenEyeGuard still blanks until
62 + hd_server2 confirm), projection mode (2 / 3 + MotionDetection 8, SystemManager 140), four-corner keystone
(15 / 16 / 64, `CornerActivity`), picture brightness / contrast / saturation /
sharpness (GmTvManager 5-12), sound effect (GmAudioManager 6 / 7), sleep timer (`SleepTimer`: the stock power-key press at expiry,
only while the projector is on; standby by any path cancels a pending timer), the
Setup bridge provider (`SetupBridgeProvider`), a launcher entry, the gear toggling the menu, values re-read on reopen,
the auto-keystone result checked, 17 locales. Lumen Home's SHOW_PANEL / SHOW_SOURCE / standby-state contract is served
here on the X50 (`PanelReceiver`, `SourceReceiver`, `StandbyStateProvider`). t20 adds the stock zoom and lens shift
screen, the light source level and the whole keystone reset (decision 2026-11-10). Still not ported: Dolby / DTS UI, the performance / IMAX / HDR Vivid / Dolby picture modes. `KeyReceiver` takes every projector key (voice, focus, manual
focus, focus left / right, keystone, lens, Ambient, app keys, sound mode, remote low battery). t14: the manual focus
key opens the stock-like manual focus overlay `FocusActivity` (never the menu); all focus motor calls go through
`Focuser` (one thread; the core's `HeldMotor` sends the stock key sequence, with a 700 ms watchdog and a stop retry). The
lens shift (`LensHold`) and the head of the RS30 (`PanTiltMove`) are the same `HeldMotor`; its stop and every closing call
of a geometry page are written down first (`GeometryOwed`), so the next process sends what a dead one left. The pages are
`GeometryActivity`: they have the motors (core `GeometryOwner`) until their closing calls went out, and none opens while an
auto keystone or a lens move without a page has them.

**t14 (host-tested, not yet seen working live):** two stock pieces of the keystone page.
- Corner reset key: stock newsettings `KeyStoneWind.onKey` resets the four corners on `KEYCODE_MENU` released
  (`support_laser_device` false = X50) with `setCorrectKeystoneReset` = `setIChipReset` (38(0), 84, 85(0, 0) if 6; the
  same calls as the Reset keystone row, nothing else). The X50 remote (`persist.xgimi.rc.version` B970C, `isNewRc`) has
  no menu key; stock shows the gear-with-menu icon and "hold to restore the default picture" there, and the remote's
  MENU is scancode 127 of `Vendor_000d_Product_3840.kl` (IR and keypad: 139). The base layouts map every stock MENU
  scancode to `TV_MEDIA_CONTEXT_MENU` (the gear hold; `LayerEditKeys.kt of image-plan` GEAR_HOLD checks it), a
  global key of `KeyReceiver` that runs the long gear press: the game menu while game mode runs on HDMI (stock xhplayer:
  MENU = game menu), the corner reset while `CornerActivity` is in front, Android settings anywhere else. The gear held
  as SETTINGS (>= 800 ms) does the same (one hold fires once), and `CornerActivity` itself takes a
  released MENU from any keyboard. The focused corner stays and its arrows are probed again (stock `onKeyEnter(false)`).
- Level angles: two read-only rows after Reset keystone (stock settings tree of the X50, `Product_dianapro`, node
  `angle_monitor` = `AngleMonitorDialog`): horizontal angle (roll) and vertical angle (pitch, 俯仰角度) from
  MotionDetectionManager 25 `getMotionAttitude`, a value above 180 shown minus 360, one decimal, re-read every 500 ms
  while the menu is in front. With approved the stock dialog's own calls run while the two rows are on screen
  (`Sequences.AngleWatch`): `getAccTriggerAK` (7) and, when on, `temporarySwitchTrigger(2, false)` (15, the move AK
  paused), `setMotionACalEnable(true)` (24) at once and every 5 s; when the rows leave the screen or the menu closes
  `setMotionACalEnable(false)` and `temporarySwitchTrigger(2, true)` if it was paused (vendor false = "Not available").

**t15 (fixes from the t14 live test, the design notes; host-tested, not yet seen live).**
- Row layout: the title takes the room the value leaves (two lines at most), the value is one line of at most 160 dp
  ending in an ellipsis; the HDMI-only rows say "HDMI only" (LumenProjector `panel_tile_hdmi_only` texts) and the remote
  row "Looking for the remote…" (LumenProjector `remote_pair_searching`). t14: a long value squeezed the HDMI titles into
  a one-letter column and made the remote row half the screen tall. The pages no longer clip the focused row's scale.
- Manual focus from the menu: the menu stays open under the overlay (stock consumer X50: newsettings closes its menu
  only on commercial units, `FocusViewModel` MANUAL_FOCUS + `isCommercial`), and the pill sits centred in the picture
  left of the 400 dp panel (stock SystemUI `FocusAdjust.showFocusAdjust` from newsettings moves its arrows 600 px in).
- Corner keystone from the menu: BACK (its UP, stock `KeyStoneWind.onKey` -> `hideKstWind`) reopens the menu on the
  corner row; stock's KeyStoneWind is a window over the still open menu. From elsewhere BACK returns to what was below.
- `TvFocus.button` lets the focused 1.04 scale draw past the parent's padding (parent and grandparent: no clip to
  padding / children, scroll containers keep theirs); same code in LumenEyeGuard and LumenDsuInstall (t14 live: the eye
  cover button's left edge was cut).

**t14 picture page (host-tested, not yet seen working live; the design notes).** Rows in the X50 stock
order (settings tree `res raw/settings_tree_product_dianapro`: `image_mode_4_state`, then `image_mode_setting`):
- Picture mode: the modes the X50 stock lists for SDR / HDR / HDR10 pictures (Home, apps, HDMI), with the tree's own
  ids: AI 10 (the factory default), sport 9, soft 24, Filmmaker 27, ISF day 38, ISF night 39, colour accuracy 29,
  office 25. t15: OK (or RIGHT) on the row opens the list as the stock sub-page (the list in the panel, the current mode
  marked and focused; a current mode outside the list, e.g. performance, is listed last; BACK returns without a change);
  t14's blind LEFT / RIGHT walk is gone. A pick = stock `PictureRepository.setImageMode`: 34(0) read, nothing sent if
  equal, `GmTvManager.setPictureMode(0, id)` (33), then 34 read back until it reports the new mode (up to 8 reads 150 ms
  apart: t14 live showed the old mode once right after a change, "29 twice"). Performance (stock overheating warning +
  brightness boost), IMAX, HDR Vivid and the Dolby modes are not offered.
- Dynamic black enhancement (stock 动态黑位增强, DLBE): `setDynamicBlackType(1 | 0)` (DisplayManager 172), 174 read back
  (on only for 1). The vendor keeps it per input source and picture mode and restores it itself on a mode change
  (t14 live: 10 -> 9 read m_bEnable:0; libxgimi "check and %s dynamicblack state"); stock newsettings only re-reads 174
  after a mode change (PictureRepository.refreshBlackEnhance), never stores or re-sends the user's choice, and neither
  does this menu. Greyed with nothing sent in the PC 6 / office 25 / HDR Vivid 26 picture modes, where the vendor refuses
  it. No level (173): the X50 `dynamicBlack.ini` forces level 1.
- Dynamic contrast: `setTvDynamicContrastEnable(0, z)` (GmTvManager 113), 114 read back.
- No contrast enhancement row (t15): the X50 settings tree has no such node, so the stock X50 menu never shows it (t14
  showed it because the unit's 167 read 0); 166 / 167 are out of the allow list (70 rows).
After a mode change the picture page is read again. Every vendor call result is logged at INFO (tag `X50Proj`,
paced by `HalLog`: a change at once, the same text at most once a minute).

**x50-hdmi (host-tested, not yet seen working live):** HDMI and sound as on the HB, with the X50 stock values
(the design notes: stock vs X50 table and evidence; allow list rows marked `x50-hdmi`, 61 rows
in all). Background modules started by `App` (X50 only): `AudioPath` (the vendor sound path report of the stock
libxgimiaudiopolicy.so: GmAudioManager 2 setAudioOutput(100 / P), read 3 + `vender.xgimi.audio.ready`, the HAL
switch_start / switch_end around ARC, Bluetooth sink and level), the sound output and its format (`apps/core/lumen-audio`, `SoundOutput`), `HdmiVolume` (`spk_volume` follows the music volume on the confirmed speaker, never on ARC),
`X50InputWindow` (GmTvManager 3 switchInputSource(1..3 / 0) follows the HDMI port org.lumen.tvinput shows, as stock xhplayer
TV.switchInputSource), `EarcLink` (TV 79 eARC link -> the plain HDMI ARC output, as stock XRMService seteARCStatus). Menu rows: Sound output, Audio format (with a soundbar), eARC (TV 65 / 66), and the HDMI section:
HDMI version 1.4 / 2.0 (TV 39 / 40, values 1 / 2), colour range (TV 63 / 64), game mode Off / On / Auto (DISPLAY 147 /
146 / 76, read 77 + 148), Auto game mode On ALLM signal / On game console (TV 129 / 130, shown only while the
game mode reads Auto, as stock; a step sends the other value), HDMI input options (org.lumen.tvinput settings: source at
power-on, HDMI-CEC, auto switch). The HDMI-only rows act only while TV 4 reads HDMI 1..3; otherwise they say so.
Plain-Java rules `HdmiRules`, `HdmiSequences`, `HdmiHal`; tests `test/org/lumen/x50/projector/HdmiAudioTest.java`. `KeyReceiver` takes every projector key (voice, focus, focus
steps, keystone, lens, Ambient, app keys, sound mode, remote low battery).

Gear key: the remote's gear (BT scan code 66, IR 192) is `KEYCODE_SETTINGS` in the Lumen key layouts
(the design notes 2). the X50 family's framework RRO (`LumenPowerOverlay`) routes it as a global key to `KeyReceiver`, which opens
`MenuActivity`; over the eye-protection cover of LumenEyeGuard (`org.lumen.x50.eyeguard`) it opens on the eye-protection
row (short or long press), so a switched-off protection can always be switched on again (t13 live: the gear was
refused there and the unit was stuck). The menu is a translucent plain activity, never an overlay window: the black
cover stays visible under it and comes on top of it whenever detection is not armed. When the activity in front cannot
be read the menu does not open (fail closed).

Eye switch (t14): the stock confirm dialog first, the call after the answer (`Menu.eyeAfter`). Stock newsettings
`MoreRepository.setHumanDetectOnOff(false)` sends off (61 + `persist.sys.humandetect.enable`) before its dialog, "close"
sends off again after 300 ms, "cancel" / Back / any other dismiss turn it back on. Same end states here, but nothing is
sent before the answer (one call instead of off then on again, no gap while the dialog is up). Off is stock: the
dialog warns that the picture no longer dims when someone is in front of the lens, and after "Turn off" the picture
stays on (LumenEyeGuard covers nothing while 62 reads off; the old "Off. The picture stays dark" card and its "Turn on
eye protection" button are gone, 2026-11-15). At boot `App.followEyeSwitch` reads 62
and makes this system's `persist.sys.humandetect.enable` follow it (it lives in each system's /data and goes stale).
Dialogs, buttons and short notices use `TvFocus` colours (dark card, accent + white outline focus); the system text
toast and the DeviceDefault dialog buttons of this image drew white text on a light fill (t13 live).

## Stock vs LumenProjector

Stock X50 v1.2.64 menu = SystemUI `XGimiSettingAction` -> newsettings `SettingService` (X50_MENU_LIVE.md 4). The calls are those
of the stock apps, the codes are found by method name in
`devices/g0111/research/aidl_codes.tsv` (call sites: the design notes).

| stock feature | LumenProjector | stock X50 call sequence (X50 code) |
|---|---|---|
| Auto focus now | yes | SystemUI FocusUIV2.autoFocus: ProjectorFocusManager sendFocusStatus(44) (8). The settings page uses autoFocus(46) (3, BANNED): not used |
| Manual focus (overlay) | yes, `FocusActivity` (t14) | SystemUI FocusAdjust: opening sends manualFocus(17) (2); LEFT key DOWN manualFocus(1) nearer, RIGHT DOWN manualFocus(0) farther, the key UP manualFocus(2): the lens moves while the key is held, a short press is a short step. Opened by the remote's manual focus key (the focus key held, FOCUS_MAN_NEW: FocusUIV2 AF_AK type 7 -> message 14 -> showFocusAdjust), its focus left / right keys and the menu row (newsettings MANUAL_FOCUS -> type 1 -> showFocusAdjust). BACK (UP) or any other key closes it; stock also closes it 3 s after the last key (HIDE_MENU_DELAY_TIME), Lumen has no idle close on any family (2026-11-28). Up to t13 the row moved the lens 400 ms per press (the newsettings FocusViewModel MANUAL_FOCUS_LEFT / RIGHT pulse) and the key opened the menu: too coarse / wrong (t13 live) |
| Auto keystone now | yes | newsettings KeyStoneManager.autoKeystone: autoKst() (27), nothing else. The vendor's AK runs its own auto focus inside it (stock too: same call; HB RESULTS_hb-t6 2.10 shows the vendor AF events inside the AK). The returned byte is shown as text: 1 (the vendor started it; X50 libxgimi AK3_Process::startAutoKeystone returns 1) = "Correcting the picture…" for 10 s, anything else = "Auto keystone did not start"; never the number |
| Reset keystone | yes (t20) | the whole stock KeyStoneManager.resetKeyStone(false): setIChipReset = correctKeystoneReset(0) (38), getCurrentKeystoneMode (84), switchKeystoneMode(0, 0) (85) if 6, then setLowConfigureKeyStoneValue(50) = correctKeystone((byte) 50) (11), zoomControl(5, 10) (63, the lens home) and setTiltShiftMove(13, 0f) (88, the shift home); 11 and 88 unbanned for this app only (2026-11-10, `devices/g0111/research/unbanned_lumenprojector.tsv`) |
| Auto focus at power on | no (t17) | not in the X50 settings tree (focus_tab has only smart_auto_focus): no row, 4 / 5 out of the allow list; Setup's switch is not offered |
| Smart auto focus | yes | FocusRepository.setSmartAutoFocus: setPowerOnAFUseDistance (85) then setAngTriggerAF (MotionDetection 4); read 86 |
| Auto focus when moved | inside smart AF (t17) | not a node of its own on the X50: setAngTriggerAF (MotionDetection 4) only right after 85 in smart AF; its getter 5 is out of the allow list |
| Auto keystone at power on | yes | KeyStoneManager.setBootAk: savePowerOnAKFlag (GmFactory 45), read 46 (EXCEPTION rows of banned.tsv, as on the HB) |
| Auto keystone when moved | yes | setAccTriggerAK (MotionDetection 6), read 7 |
| Obstacle avoidance | yes | KeyStoneManager.setProjScreenAdp (33), read 34 |
| Fit to screen frame | yes | KeyStoneManager.setProjCurtainAdp (35), read 36 |
| Eye protection on/off + mode | yes (t12 rows, t14 dialog order) | newsettings MoreRepository.setHumandetect: 61 setHumanDetectOnOff then persist.sys.humandetect.enable; mode 126 setHumanDetectMode; read back 62 / 127. Off only after the confirm dialog's "turn off" (see above) |
| Pair the remote | yes | no HAL: RemoteBridge (t10) |
| Manual 4-corner keystone, multi-point | four-point yes (t12), multi-point no | DisplayManager 16 / 15 / 64 with the KstPoint parcel (t12) |
| Corner reset (gear held = MENU) | yes (t14) | KeyStoneWind.onKey MENU up: setIChipReset (38(0), 84, 85(0, 0) if 6) |
| Level angles (horizontal / vertical) | yes (t14) | AngleMonitorDialog: getMotionAttitude (MotionDetection 25), while on screen its setMotionACalEnable heartbeat (24) and move-AK pause temporarySwitchTrigger(2, z) (15) |
| Zoom and lens shift | yes (t20) | the stock zoom_and_optical_shift screen (ZoomMoveWind / ZoomMoveView): `LensActivity` with `Zoom` (ZoomStateView: 93 / 94 session, 97 / 98 / 190 / 63 reads, 95 optical, 96 digital, 189 limit zone, 185 prepare, autoFocus(47) after an optical change) and `LensHold` (TiltShiftLensViewModel: 88 move 1..4 while held, 5 + 105 at the UP, watchdog); the range picture is `LensFollow`: 98 (where) and 97 (whether it moves) until the lens rests; MENU on the screen = the whole keystone reset. Not sent: generateLogoByTrapezoid(0) (56, REVIEW), the data reporter, vendor.mstar.osd.manualkeystone |
| Light source level | yes (t20) | first row of the picture page under Projection Brightness, the iris under it (tree image > brightness_adjustment 1..10): 152 boost read, 7 read, 6 set 200 ms after the last key (stock jobDelay); the ambient light switch (59) and getter stay out |
| Boost step of the light slider | yes (x50-picture-stock) | stock BrightnessCell, support_brightness_boost 2 (X50 and TITAN, not the RS30): two RIGHT presses at 10 = 151(1), 200 ms, 6(11); two LEFT presses on Boost = 151(0), 200 ms, 6(10); 152 read back; refused in 3D (three_d_not_image_mode) and, switching on, during an IMAX video (127, imax_enhanced_dont_support) |
| Projection mode (Auto / desk / ceiling, rear) | yes (t12 desk / ceiling / rear, t18 Auto) | the X50 tree projection_settings radios Auto (autoVerticalTurn_v5), desk, ceiling as a list page, rear switch row. Auto = setAutoVerticalTurnV5(the flipped radio check): MotionDetection 8 (true / false), read 9; desk / ceiling = setProjectorPutModeV5(10 / 11): 3, 8(false), 2; ceiling from 0 / 2 asks first and then 140(false); rear = put mode only |
| Picture mode (SDR list of the X50 tree) | yes (t14), list page (t15) | PictureRepository.setImageMode -> MtkVideo.setPictureMode = GmTvManager 33 (0, id), read 34 until it reports the new mode |
| Dynamic black enhancement, dynamic contrast | yes (t14) | PictureViewModel: DisplayManager 172 / 174, GmTvManager 113 / 114; contrast enhancement (166 / 167) is not in the X50 tree: no row (t15) |
| Dynamic black level tuning | yes (x50-picture-stock) | node image_mode_vibrant_correct under the dynamic black (dianapro, dianamax, dianahy trees, not athena35ultramax), VibrantCorrectDialog: a two-way slider -40..40, each step 193 setVibrantHDRXCoeff(step / 2000), 192 read back; the row is gone while 174 reads 0 |
| Brightness level, turbo light, AI contrast, HDR mapping | no | brightness / turbo go through GmFactory setCommonCmd("Xlab", "ALA_*") (factory channel), the laser stays vendor-controlled; AI contrast / HDR args not traced |
| Sound modes | yes (t17 list) | the X50 tree sound_effect: AI 3, music 2, movie 1, karaoke 4, sports 12, standard 20 (SoundHelper.setSoundMode -> GmAudioManager 6, read 7); the remote's speaker-mode key (64, stock Bluetooth speaker mode NewSounderMode) sends nothing |
| Sleep timer | yes | the page of every projector (lumen-menu `SleepTimerPage` over core `power/SleepTimer`), the stock notices at 5 minutes and from 10 s, then the power key (`X50KeySleep`) |
| Power menu | yes | the menu of every projector (lumen-menu `PowerMenu`), opened by the remote's power key (core `power/PowerKey`) |
| Input source | org.lumen.tvinput | Source key |
| Android settings | link row | the gear opened it before t11 |

Setup's Picture step: `SetupBridgeProvider` (t12) serves auto focus, auto keystone, the corners, the manual focus overlay and the move-AK switch; no power-on AF switch (t17: the stock X50 has none; Setup, shared with Z9X / HB and unchanged, hides a switch the bridge does not report).

t17 (the design notes): sound modes = the X50 tree list in its order (3 labelled AI, the Z9X panel's
translation), no power-on AF / AF-when-moved rows (allow list 67), the speaker-mode key 64 only says "not available",
the focus key over the manual focus overlay only closes it (stock FocusAdjust), the Home picture tile opens on the
picture mode row. The source picker of org.lumen.tvinput got the TvFocus look through an X50 layer of its own (gone
since: every model has the one build of apps/tvinput).

t18 (the design notes B5, approved): the placement row is a list page of the stock projection radios in
the tree order Auto, desk, ceiling. Auto sends MotionDetection 8 setAutoReverse(true) (the only sender of true,
`Sequences.autoTurn`); OK on an already checked Auto sends 8(false), as the stock ChoiceCell flips its check. While Auto
is on the row says "Auto" (stock leaves desk and ceiling unchecked, no orientation is shown). Leaving Auto: the desk or
ceiling radio = stock setProjectorPutModeV5 (8(false), then the put mode), the ceiling confirm by the put mode as before.
The getter MotionDetection 9 getAutoReverse is read when the menu and the list open and after an Auto change (allow list
68).

t19 (X50_MENU_STOCK.md "t19"): the HDMI section gets the stock game mode level as "Game speed" (Standard / Top
speed) after the ALLM choice. Standard from top speed = DisplayManager 76 with the high frame rate half kept (2 -> 1,
3 -> 0); top speed only after the stock confirm dialog, then 76 (1 -> 2, 0 -> 3) and the corner reset (38(0), 84,
85(0, 0) if 6) as stock switchGameModeSpeed; nothing is sent when 77 already reads the chosen level. HDMI only (TV 4).
The texts are the shared ones (strings_speed.xml). No new call (allow list 68).

## Tests

`sh test/run.sh` (ProjectorTest: sequences with a fake HAL, menu, eye priority; HdmiAudioTest: the HDMI / sound port). The allow list
against the code table of every firmware: `./gradlew :image-plan:appRules`, and `dexRules` on the classes,
`sh devices/g0111/test/x50_menu_apk_check_test.sh` (MENU_APP of hal_apps.json against the built APK).

Image: `/system/priv-app/LumenProjector/LumenProjector.apk` (g0111 platform key; from t12 the framework is on the same key,
so the app is platform and android.uid.system; up to t11 it was a plain privileged app),
`/system/product/etc/default-permissions/x50-projector.xml` (BLUETOOTH_SCAN + CONNECT).

Unproven until live: the vendor answers this app for the seven interfaces (LumenEyeGuard proved it for
Display / System / Power only; t12 runs it as system uid), the global gear key reaches the receiver (also during Setup), REAL_GET_TASKS is granted
(else the menu never opens, by design), HidHost setConnectionPolicy(ALLOWED) also connects the remote.
