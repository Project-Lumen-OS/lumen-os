# lumen-scopes

The picture scopes of three free Lumen Store modules: **Waveform** (`apps/modules/waveform`), **Vectorscope**
(`apps/modules/vectorscope`) and **Brightness meter** (`apps/modules/picture-brightness`). Each module reads Lumen
Core's one analysis feed and hands Core's one overlay host a declarative card (Core API level 9,
`docs/architecture/LUMEN_CORE_API.md` "Level 9"). Core owns the capture, the window, the pace, the hide rule and the
kill switch; a module never opens a capture or a window and never writes a picture, light or DBLE setting.

## What is measured

- **The source.** Core's frame capture (MT9681 `FrameHub`), reduced by Core to a 160 x 90 Y' plane, 80 x 45 Cb / Cr
  planes and the 256-bin Y' histogram of the whole frame (`FrameFeed`). The stock VSS service maps its capture point 9
  (what FrameHub takes for Dynamic laser and Turn off light on black frames) to the vendor's MI source 7 "VOP2 after
  OSD blend" with the OSD, and point 8 to the same source without it (`vendor/bin/Cap`, the VSS service's
  `_MappingCapturePointVss2Mi`): the end of the display path, after the scaler and the picture processing, very likely
  after the HDR tone mapping too (not proven on a unit). So the codes are the projector's OUTPUT picture, full range
  R'G'B', not the HDMI signal: a limited range source is already expanded (a source whose black was not expanded shows
  at code 16, as a scope should show it). At point 9 the UI is in the frame, the scope's own card included: the feed
  should take point 8 (a Core fix, asked with the level 9 work); menus hide the card anyway.
- **Y'** is BT.709 luma of the captured R'G'B' (Core: `(54 R + 183 G + 19 B) >> 8`); **Cb, Cr** are BT.709 of the 2 x 2
  block's mean. The Vectorscope's Rec. 2020 view decodes each sample with BT.709 and the Y' of its block and encodes it
  again with BT.2020, so the 75 % bar targets of either encoding are where that encoding's own Cb, Cr put them.
- **Nits** are an estimate and the card always names its scale (`Scale`):
  - signal scale: a PQ transfer (HDR10, Dolby Vision) by SMPTE ST 2084 of code / 255 (absolute 0 to 10000 nits); HLG
    by BT.2100 (inverse OETF and the OOTF of the user's peak, system gamma 1.2 at 1000 nits); SDR by gamma 2.4
    (BT.1886, zero black) to the user's peak (Screen peak, default 100 nits);
  - light on screen: gamma 2.2 to the user's peak, whatever the signal. Because the capture point is after the tone
    mapping, this is the closer reading of what the screen shows; the signal scale reads the output codes as if they
    were the signal (labelled "an estimate" for PQ). A live read-only check of the capture point would make the signal
    scale exact.
- **The DBLE clip point** is Core's `peak`: the brightest channel of the brightest 0.05 % of the frame, the level the
  projector's dynamic black dims the laser to (FenceMan's measurement for ClipGuard). Shown only while the menu's
  dynamic black switch reads on; what is brighter than it may clip.

## What each family can read (hidden when not readable)

| field | source | where |
|---|---|---|
| plots, histogram, frame max, APL, DBLE clip | `frames.feed` (Core API level 9) | where `caps` lists `frames` with `feed`: the MT9681 line (X50 Ultra, Ultra Max, TITAN, RS30, MIRA, AURA); the HB, Z9X, RS 20 and the other families have no frame source in Core yet, so the modules show nothing there |
| input size, rate, HDR kind; picture on the chip | `signal.info` | every family with a signal reader (the signal panel's) |
| input format, bit depth, quantization, colorimetry, MaxCLL / MaxFALL | `signal.info` keys `format`, `depth`, `quant`, `colorimetry`, `max_cll`, `max_fall` | not given by Core yet (the receiver report of lumen-signal `HdmiRxInfo` decodes them on the Z9X, HB and X50 images): hidden until Core adds them |
| laser level | `light.user` (per mille, the user's light Core reads for its light governor) | where Core has the `light` capability |
| DBLE switch | menu read of `picture.db_page.switch` (X50 / TITAN v1.3.38 page), else `picture.dynamic_black` | where the menu has one of the rows |
| DBLE strength | feed `dble_level` (`high` / `low`) | MT9681 with a strength row |

## Cost

One card per feed frame at most, never faster than the host takes cards (`rate_ms`, at least 250 ms: 4 a second).
A card costs about 0.4 ms (waveform), 0.2 ms (vectorscope), 0.1 ms (brightness) on the build host (`LoopTest.cardCost`);
reads of the signal and the light every 2 s, of the DBLE switch every 5 s. While a menu is up the card is hidden: the
module closes its feed lease (no frames) and asks the host once a second.

## Tests

`./gradlew :lumen-scopes:check :lumen-scopes:pitCheck` (test/build.gradle.kts): synthetic frames through Core's own
`FrameFeed` reduction (RGB and Y'CbCr sources of both ranges, PQ, colour bars), the transfers, the cards and their
limits, the loop's gate, pace and hide rules against a scripted Core, the English texts read from the resource files;
every PIT mutant killed or proven equivalent (`test/pit-equivalents.tsv`).
