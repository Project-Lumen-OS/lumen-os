# Auto colour space

Store module `auto-colorspace` (`org.lumen.module.autocolorspace`), on Lumen Core's `colorspace` capability (Core API
level 12). Off by default (a Lumen option ships off, off = stock). The idea and the measurements are from an AVS forum
user, tested on a TITAN Noir Max with madVR (SDR BT.2020 and BT.709, HDR10), a Fire TV (SDR, HDR10, HDR10+, Dolby Vision
TV-led and low latency, HLG) and a Chromecast.

## What it does

The colour space of an HDMI input follows the label the source puts in its AVI InfoFrame, for SDR and HDR alike. The
label is what the vendor reads (`GmTvManager 204 getHdmiColorSpaceInfo`, the signal panel's colour space line), in the
menu's numbering. One decision, `AutoColorSpace.pick`:

| Label read | HDR type | Auto picks |
|---|---|---|
| 1 BT.2020 | any | BT.2020 |
| 3 BT.709 | any but Dolby Vision | BT.709 (HLG or HDR10 in a BT.709 container is legal) |
| 3 BT.709 | Dolby Vision (2) | BT.2020 (TV-led Dolby Vision is tunnelled, labelled BT.709, RGB) |
| -1 (no label, xvYCC, opRGB, the brief transitional read) | SDR | BT.709 |
| -1 | any HDR type (HDR10, HDR10+, HLG, Dolby Vision, HDR Vivid) | BT.2020 |
| 2 DCI-P3 | any | DCI-P3, only when the vendor really reports it and the row has it (never guessed) |
| any other code (native, Adobe RGB) | any | no change |

DCI-P3 is never the answer of "no label" or "BT.709". Adobe RGB and Native are never chosen by Auto. The write goes
through the menu's own colour space row (`picture.gamut`), so every stock refusal holds (office mode, Boost, game
locks, `PictureSettingsRule`, the sticky gate and read-back of the X50 game path) and the row's stock list decides what
exists (Adobe RGB only where the stock row has it).

## When it acts

Core publishes the vendor's signal events as `EV_SIGNAL` (`SignalPanel.addEventListener`, the one callback the app
already holds; no new vendor call). The module:

- takes **event 13** (HDR type, sent about 0.04 to 0.35 s after the vendor's `reloadPictureMode`) only as the **trigger**
  of a check; the number in its text is never used (during low latency Dolby Vision it said `Hdrtype:0` while
  `getHdrType()` said 2), the module reads the HDR type itself;
- plans checks **5 s, 10 s and 20 s after any other signal event** (event 0, input change, picture mode change); the
  vendor's reload takes 0.8 to 3.1 s and Dolby Vision has no reload at all, so the timers cover it; event 0 `status:3`
  comes before the reload and is no trigger;
- **any new event cancels the pending checks** and starts over;
- a check needs an HDMI input on screen with a signal, no game picture, and **two reads 500 ms apart that agree** (HDR
  type, label, size): the label flickered once mid-switch;
- **writes only when the colour space on screen differs** (every switch is a saved write plus a CCA reload), at most
  **once per event** (the 5, 10 and 20 s checks of one event share one write), and reads it back;
- a write that was refused or did not take is not tried again with the same value for 30 s, so the vendor putting the
  old value back on a later reload cannot make it flap;
- never touches the internal player or the home screen (Core reports port 0 there, nothing is read or written).

## Whose value it is

The vendor stores the colour space per input, picture mode and HDR type (a slot). Auto remembers, per slot, the value
the user had before its first write and the value it wrote.

- A colour space picked **by hand** in the menu (an `EV_FEATURE` of `picture.gamut` that is not the echo of Auto's own
  write) turns Auto **off for that picture mode**. It never overrides the user on the next check.
- Turning the switch off gives the slot on screen its value back at once, the other slots when they are next active.
- A power-on after the switch was off starts Auto again for every picture mode.
- A sleep with the switch on gives nothing back (it would flash the old colour at the wake).

### Per input

A row beside the colour space row, per HDMI input, kept for the next start:

| Choice | Meaning |
|---|---|
| Auto (default) | follow the label as above |
| Native (external 3D LUT) | Auto writes Native and never changes it, for madVR or a video processor with a 3D LUT that already maps to the native gamut |
| BT.2020, DCI-P3, BT.709 | a fixed colour space whatever the label says (a source that mislabels, or one that sends no flag for BT.2020 content such as madVR without "Report BT.2020 to display") |

The menu shows what Auto stands for as a line under the switch ("Auto (BT.2020)").

## Families

Both calls must exist on the stock firmware: the label (`getHdmiColorSpaceInfo`, GmTvManager 204) and the switch
(`switchDispColorSpace`, DisplayManager 102 / GMPF 112) with its menu row. Core offers the capability only where the
signal reader has the colour space item and the menu has the row with BT.2020 and BT.709 on it, so an unsupported unit
shows nothing. No new HAL call: the reads are the signal panel's, the write is the menu's.

| Family | Status | Why |
|---|---|---|
| X50 Ultra G0111, X50 Ultra Max G0100 | on, XGIMI v1.3.38 only | label call in the v1.3.38 table (`devices/g0111/research/aidl_codes_v1338.tsv`), the signal reader offers it only on that firmware (`GmpfFirmware.HDMI_COLOR_SPACE`); row `native bt2020 p3 bt709` (no Adobe RGB) |
| TITAN H0061, H0062, H0063 | on, v1.3.38 and v1.3.44 | same table (v1.3.44 = v1.3.38 plus appended methods); same row list |
| X50 / TITAN on older firmware (v1.2.x) | off | the stock table has no label call |
| RS30 Ultra Max G0155, G0169, G0171 (the RS30 Flagship line, one gmpf hash `3a8aa5e6`, firmware v1.1.42, v1.1.66, v1.1.78, v1.2.11) | on | the stock reads the label itself: xhplayer `InputActivity.showSignalInfoDialog` → `PictureUtils.getCurrentColorSpaceName` → `GmDeviceManager.getHdmiColorSpaceInfo(source)` (GmTvManager 204, once when the signal information dialog shows and every 4 s while it shows; the xhplayer of v1.1.66 and v1.1.78 is one file, sha256 `223ad11f`, and the v1.2.11 one has the same call); the table has 204 on every one of these firmwares (`devices/g0155/research/aidl_codes.tsv`, the design notes). The signal reader offers it through `GmpfFirmware.HDMI_COLOR_SPACE` (hash `RS30` only) and the allowed-list row of 204 names the RS30. Row has Adobe RGB (`native bt2020 adobe p3 bt709`); the RS30 menu does not refuse the write under Boost (`support_colorspace_boost` true), the module reads no Boost there |
| other RS30 (G0114, G0115, G0124, G0125, G0168, G0170), RS 20 | off | no label call in the tables, or an older table (G0170 v1.2.5 has its own hash, no stock reader was read for it) |
| MIRA 4K G0109, MIRA 4K Pro G0110, AURA 3 Max G0104 | off | v1.3.1 table has no 204 |
| Z9X G0082 | on where the signal rows have the receiver bridge | no label call in the gmpf table, so the label is the receiver's own report of the AVI InfoFrame (`HdmiRxInfo.colorSpaceLabel`, MDB HDMIRX bridge, real Z9X capture of the signal tests, about 0.3 s per read). The write is the professional picture page's own control (GMPF 112, `panel.FamilyColorSpace`, `Family.proColorSpace` rules: Office mode and Boost refuse); the read-back is GMPF 111 |
| HB G0130 / G0118 / G0148 | on where the signal rows have the receiver bridge | same, bridge capture of the signal tests (BT.2020 HDR10, MStar port 1 = HDMI 2). One read holds the receiver lock for about 0.4 s and the dump takes about 1.7 s (a picture stall was never observed, UNVERIFIED), so Core reads the receiver at most every 2 s. Refusals as stock: Boost (`LensDispSupportColorSpace {1, 0}`) and the AI picture modes 10..17; under HDR the vendor may not keep the write, the module sees it in the read-back |
| Play 6 G0058 and the older G00xx | off | no colour space row, no label |
| JMGO KD11CN (N5S Ultra Max) | off | no colour space row, no label call |
| Dangbei S9 Ultra Max G0153 | off | the row exists, the table has no label call |

## Files

- Core: `apps/core/lumen-core/src/org/lumen/core/ColorSpaceCap.java` (plain, host-tested), `.../android/ColorSpaceCaps.java`
  (the menu row and the signal panel reader), `SignalPanel.addEventListener`, `CoreProtocol` (API 12, `colorspace`,
  `EV_SIGNAL` text `TYPE:TEXT`).
- Module: `apps/modules/auto-colorspace/` (`AutoColorSpace` the state machine, `Driver` the checks, `Memory` the slots,
  `CoreReads`, `LumenAutoColorSpaceService`, rows `autocs` and `autocs_input`, 18 locales).
- Tests: `apps/modules/auto-colorspace/test/run.sh` and `mutate.sh`.

## Open items, not tested (from the user's list, plus ours)

- Other HDMI ports (the research used port 1).
- HDR labelled BT.709 (HLG or HDR10) and HDR with no label; P3 and opRGB labels.
- Built-in apps: untouched by design (no HDMI label, the decoder fallback is a guess); internal playback is never read or
  written.
- Whether `switchDispColorSpace` lands on the vendor's game picture: Auto does not write while the game picture is on.
- TV-led Dolby Vision, BT.2020 against Native with a meter (expected a small difference: the Titan's own Dolby target
  primaries are barely wider than BT.2020).
- Lens mode: the vendor switches the colour space only in the 3-segment lens mode and keeps it per lens mode
  (`LensDispSupportColorSpace {1, 0}`). Core tells the module (`colorspace.info` with the value: `switchable`, false in
  Boost, absent when the unit does not tell); the module writes nothing while it is false and takes its mark away. The
  X50 and TITAN menu path reads the light row's Boost, the gmpf families `Gmpf2.isBoost` (GMPF2 51); the RS30 menu row
  has no Boost and refuses nothing there. Not tried on a device.
- The signal panel names the colour space "BT.2020 (Auto)" while the module stands for one (`colorspace.auto`, Core keeps
  the module's mark until it clears it, calls again or goes away); when the source says another one the note reads
  "source: BT.709". Host tested (`HdmiRxTest.autoColorSpaceRow`); not seen on a screen.
- The receiver's label (Z9X, HB) is `HdmiRxInfo.colorSpaceLabel`: BT.2020 (EC 5, 6) 1, DCI-P3 (ACE, with PB14) 2, BT.709 3,
  anything else and "no data" (C = 0, where the 709 shown is only the default) -1. A receiver that did not answer, or
  answered for another input or another picture size, is no label at all (the module changes nothing). Not tried on a
  Z9X or an HB unit; the Z9X and HB tests are host tests over the real captures.
- One calibration for two gamuts: white balance, CMS and 11-point are stored per slot, not per colour space, so switching
  BT.2020 and BT.709 inside one slot uses one calibration for both.
- BT.709 has no per-unit CCA data on the vendor (it logs `No sample data! Use old CCA algorithm`); its accuracy is not measured.
- Every switch is a saved write; a non-saving apply was not looked for.
- Live check on a projector (a separate playback and HDMI focus check) needs the maintainer's go; nothing has been run on a device.
