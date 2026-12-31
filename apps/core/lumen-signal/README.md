# lumen-signal

What is known of the signal on screen, kept in one place for the whole projector (`SignalState`), and the signal panel of
every Lumen projector (Z9X, RS 20, T10, Z9X HB, Play 6, X50 Ultra, Ultra Max, RS30, MIRA, AURA, TITAN), built once.

## The one signal state

`SignalState` is the only owner of the signal's values and the only caller of the family's `SignalReader` and of the HDMI
receiver bridge. The panel, Lumen Core's capabilities `signal`, `colorspace`, `stereo` and the transfer of `frames.feed`,
and through them every Store module and the network API, look at its `Signal`. Nobody keeps a copy.

- **Who wants what.** A client names the items it wants and how old each may be (`Need`): the panel while it is open, a
  module for 5 s after each question. The state reads the union, each item once. With no client nothing is read and
  nothing is known. An item that nobody wants any more is forgotten.
- **Two calls a second for everybody.** `SignalBudget` counts the real vendor calls (`SignalReader.calls`: the MT9681 projectors'
  timing is three). A client that has to wait for its first answer gets everything it lacks in one task at once, and the
  periodic reads wait until that is paid for.
- **One signal, one generation.** Another input, the vendor's event 0 (`status:3` stable, `status:1` gone), another size
  or scan and the screen going off begin a new signal: what the old one told is gone at that moment, its size, rate and
  HDR kind are read first and at once, and an answer to an older question is dropped. After the event the old picture stays
  published until the new one is read, 1 s at the most, so the card does not blink. The vendor's event 13 reads the HDR
  kind again.
- **Units.** Over HDMI the vendors tell the timing in 1/100 Hz, over the apps the same call tells a film's rate in mHz. An
  HDMI item is never read over the apps and a film's rate never over HDMI (`Need.every`), whoever asks. A `Rate` is one
  value in mHz with the step of its read. The input's, the film's, the panel's, the chip's and Android's rate are five
  fields, and none stands in for another.
- **Unknown is a value.** A call that failed, a vendor that does not answer (5 s) and a HAL that is gone make their items
  unknown. "No signal" is only what the vendor said.
- **The receiver** (`ReceiverReport`): one question at a time, one report for the panel and for Core. The bridge's "busy" is
  no report: what is known stays and the question goes out again. A model whose receiver stalls the picture during a
  report says `costly` in the call column of its `hdmi_format` row (Z9X HB): there only the open panel reads it on a timer,
  Core once per signal. Elsewhere Core checks an open report again every minute.
- **A source that sends nothing.** `SignalPanel.onNoSignal` (lumen-hdmi `HdmiRelink`: once in a session, and again after a plug and after another
  EDID version) has the receiver look by a request of its own, whose token ends in `-look<port>`. The bridge adds what it saw to
  `/dev/lumen_hdmirx/ports.txt` for the problem report, the last 20 looks: for each port of the receiver its 5 V, its clock and the EDID a source reads
  there (HDMI 1.4 or 2.0, size, md5 to compare with the vendor's files), then the eARC state. The rows of the EDID are in the kernel log behind
  `lumen_hdmirx <token>`. The first line names the port that nothing came on. The others count only where the port map has them: on the Z9X two ports that
  are no input read 5 V.

Threads: the state lives on the main thread, `now()`, `read`, `follow`, `lease` and `readReceiver` are for the others.

## Behaviour

- One button, three states (`PanelToggle`): first press the small card in the top right corner (keys stay with the
  film or the console), second press the full panel on the right side (keys are the panel's: BACK closes, OK switches
  the option row), third press hides it.
- Hold OK on the small card (`OkHold`, `CardHold`): held for 600 ms it opens the full panel, which
  grows out of the card (`PanelMotion`, 280 ms, none when Android's animations are removed); OK held again or BACK
  folds it back into the card it came from (a popup card gets its 5 s again). Hold BACK on the small card:
  held for 600 ms the card's window takes the keys (the app gets that press cancelled, so it never acts
  on the release) and the card goes on the release (`CardKeys`, at the latest after 1.5 s); a card the pin keeps on
  screen stays away until no HDMI input was on screen for a moment, the option stays on (`PanelToggle.dismiss`).
  Only while a card is on screen does the key filter run (lumen-remote `KeyHook` over KeyFilterService, the
  accessibility key filter of the Remote buttons); with no card nothing sits between the remote and the app. A short
  OK or BACK goes on at once and unchanged: its DOWN is not held back until the release, its UP follows, each exactly
  once (the filter answers "not mine" at once, Android passes the same event on). A held press's DOWN has reached the
  app too (nothing can know at DOWN that the press will be long). In the full panel OK is the panel's (short = its own
  OK, held = fold back), but only while the panel's own window has the input focus.
- BACK over the home screen: it
  has nothing to go back to, so there the whole BACK press is the card's, short or held (the filter takes
  its DOWN, repeats and UP, Home sees none of it) and the small card goes on the release (`OkHold.Shown.HOME_CARD`,
  `Act.CLOSE`). Home = the default home activity is the activity in front (`HomeScreen`, the task list, read only at a
  BACK press's first DOWN); a Lumen panel in front still keeps every key its own. Over any other app or input a short
  BACK stays the app's and a held BACK hides the card, as above.
- Who has the keys (`OkHold.shown`): the gear key's quick menu can open over the full panel, and its OK
  must not switch the panel's option. So the full panel acts only with
  its own window focus, and the small card acts on no key while any window of this app has the focus (every panel of
  the shared `OverlayHost` and every activity of the app report their focus to `KeyFocus.window`): over the quick
  menu, a keystone page or the Remote buttons screen OK and BACK are theirs, held or not. The long press timer never
  runs before the filter saw the press (`OkHold.timerAt`): a busy main loop cannot turn a short press into a held one.
- The small card always shows one quiet hint line with the remote's keys as icons: "Hold: (OK) details (Back) hide"
  (no counter); the full panel shows its own close or fold hint. A pinned card shows a pin mark in
  its top line, so switching the pin is never silent. Host tests `OkHoldTest`.
- A developer feature: opened by the remote action "signal" of "Remote buttons"
  (`vendors/xgimi/remotes/key_actions.tsv`, any key the user gives it) and by its one row on the For developers page,
  the last page of All settings (lumen-menu `FeatureId.SIGNAL_PANEL`, a module screen). No round button on the quick menu.
- "Show when the signal changes": off by default, switched in the full panel. When on, a stable new HDMI signal
  (vendor event 0 `status:3`) shows the card for 5 s, only while an HDMI input is on screen (never over Home or apps).
- "Keep the signal card on screen" (All settings, For developers, off by default, for people
  who film the screen): the small card stays over every HDMI input, through signal changes and input switches (no HDMI
  input for 3 s takes it away, the next one brings it back); the panel's key or the option closes it (`PanelToggle.pin`).
- Values change in place: the card window stays, only the changed line is redrawn.
- Sizes and rates read `3840×2160 @ 23.976 Hz` everywhere (card, input row, chip row), one text, never two glued views.
- The 1000/1001 rates print in full (`23.976`, `59.94`), whole rates stay whole.
- The small card reads VRR too (every 10 s and at every new signal): under VRR the reads move, and only who knows that can
  say "VRR" instead of the first rate it saw.
- Over the projector's apps the card has the film, the screen and the panel, each on its own labelled row: **Video** (the film's size and frame rate, `3840×2160 @ 23.976 fps`), **Android screen** (the display
  mode, `1920×1080 @ 60 Hz`) and **Panel timing** (the panel's own timing, 119 or 120 Hz). The card has no big mode line there: the
  Android mode is the interface, never the content. Testers took its 1920×1080 for the size of their 4K files, so where a model has no Video row
  the card leaves Android screen out too, and only the full panel names it. Such a card has the line Projector apps, the picture mode and the hint that opens the details.
  Video is a row of every MT9681 projector (`vendors/xgimi/platforms/mt9681/signal.tsv`). Panel timing exists only where a unit was
  measured: today `devices/g0171/signal.model.tsv`. Where a model lists them, a value that
  is not trustworthy reads "unknown", never zero, never the last value, never Android's rate. Over HDMI nothing
  changes: the input rate stays GmTvManager 122 in 1/100 Hz; over the apps the same call answers in mHz (24000,
  23976), so the unit is the source's, set by the read (`SignalItem.VIDEO` is read over the apps only, never with an
  input on screen). The size in that answer is the decoder's buffer, 3840×2176 for a film in 3840×2160: `FilmSize` takes it back to
  the film's. `LocalVideo` decides what is shown: fresh playback evidence (`PlaybackEvidence`: a media session
  PLAYING or a started media player, asked every 500 ms; the FD boost read 161 of the MEMC row says nothing about a
  film), the answer ok, for the rate one of the measured ones (24000, 23976; the idle answer 60000 never counts, so a film at
  another rate shows its size alone), two reads in a row agreeing, nothing older than 5 s, no answer to a question asked before the evidence began or before a newer
  answer was taken. A pause, Home, an invalid or failed read, a new file (unknown until confirmed), a source switch
  and a closed panel drop both at once. The panel timing reads DisplayManager 57 `verticalFreq` in whole Hz as the vendor
  tells it.
- The judder line compares ranges, not printed numbers: each reader gives its input rate and chip rate with the
  step of the read (`Rate`). Every family today reads the input in 0.1 Hz steps (MI_EXTIN timing,
  59.94 Hz reads 5990 live on the Z9X and the Z9X HB) and the chip in whole Hz cut down (getDispOutputFps = chip mHz /
  1000 in libxgimi), so 23.976 against 24 can never be told apart there and never warns, while 24 on 60 or 50 on 60 do.
- The input rate where the input read is rounded (`Rate.narrowed`): the MT9681 projectors' getVideoInfo rounds to
  0.1 Hz, so a 23.976 or 29.97 Hz source reads 24.0 or 30.0 like a true 24 or 30 Hz one (both the 122 and the 38 read,
  measured on an X50 Ultra with a PGenerator+). Its 179 getDispOutputFps is the receiver's mHz cut to whole Hz
  (vendor log for 23.976: "get VRR freq:23977", "FinalFps: 23 Hz"), so the X50 reader reads it with the input and the
  card shows the table rate a whole multiple of which fits that chip read, only where the input read leaves two
  (24.0: 23.976 or 24, 30.0: 29.97 or 30, 48.0: 47.952 or 48). A read of 59.9 or 60.0 leaves one and stays as read.
  No finer input read reaches the app: the receiver dump prints the pixel clock in whole MHz (74 for both 74.25 and
  74.176). A true 24 or 30 Hz source whose clock runs slower than the projector's reads 23 or 29 on the chip and would
  show 23.976 or 29.97 (the vendor's own chip row says 23 Hz then too); the generator's 24 and 30 read 24 and 30.
- Place (`SignalPlace`): the card 440 px wide at the right edge of the title safe area, below an app's header (top
  136 px, the Lumen Home header ends at 112); the full panel 560 px wide over the title safe height, its list scrolls
  with up and down. Small, calm type (a 100 inch picture reads it well).
- Colours: the shared Lumen 2.0 palette (lumen-ui `Palette`, the one theme switch `LumenTheme`), `SignalLook`.

## What it shows (a row only where the model reads it, `signal.tsv`)

| row | Z9X | HB | X50, Max, RS30, Titan | Play 6 |
|---|---|---|---|---|
| input size @ rate, scan, HDMI or DVI | 662 | TV 38 | TV 122 | 662 |
| HDR kind: SDR, HDR10, HDR10+, HLG, Dolby Vision, HDR Vivid (with the bridge: the HDR packet where the vendor says SDR) | 620 | TV 78 | TV 78 | 620 |
| IMAX Enhanced, Filmmaker Mode | no (stock: none) | no (stock: none) | TV 163 | no |
| colour range setting, input mode (EDID) | 634, 661 | TV 64, 39 | TV 64, 39 | 634, 661 |
| port: CEC, ARC, physical address | no getter | TV 153 | TV 153 | no |
| ALLM, VRR, FreeSync | IGmpf2 310, 300, 271 | TV 131, 146, 173 | TV 131, 146, 173 | IGmpf2 212 |
| the film of an app: size @ frame rate | no | no | TV 122 | no |
| picture on the chip size @ rate, judder line | 157 | no (its client refuses DM 57) | DM 179 (rate) | no |
| game mode, HGiG, HDR tone mapping | IGmpf2 55, no, 269 | DM 148, TV 192, 175 | DM 148, TV 192, 175 | no |
| Dolby Vision mode (with Dolby Vision only) | no (no Dolby Vision) | no (no Dolby Vision) | TV 75 | no |
| picture mode (on the small card too, last line), motion smoothing (MEMC), the menu's own reads and words | 666, 668 | TV 34, 32 | TV 34, 32 (MEMC with FD boost 161 for Original, where the menu has MEMC) | 666, 668 (MEMC only in Movie, TV, Custom) |
| light source temperature, temperature inside | 439 sensor 5, 438 | no, TEMPERATURE 6 | TEMPERATURE 7 sensor 5, 6 | no, 438 |
| sound output, sound format | Android | Android | Android | Android |
| colour format and chroma, colour depth, colorimetry, range in use with Auto | HDMI receiver bridge | HDMI receiver bridge | HDMI receiver bridge | no |
| HDR mastering display and MaxCLL / MaxFALL (HDR10, HDR10+) | HDMI receiver bridge | HDMI receiver bridge | HDMI receiver bridge | no |
| source device name and kind (SPD InfoFrame), HDMI link rate (FRL or TMDS) | HDMI receiver bridge | HDMI receiver bridge | HDMI receiver bridge | no |

### The HDMI receiver report (Z9X, Z9X HB and the MT9681 projectors, item `hdmi_format`)

- Source: the MStar receiver's debug node `/proc/utopia_mdb/HDMIRX` (0600 root) prints its info dump into the kernel
  log. The image's root oneshot `image/lumen_hdmirx.rc` + `.sh` (every XGIMI recipe but that of the Play 6; it works on the
  models with `hdmi_receiver = 'yes'` in their `[capabilities]`: the MT9681 projectors run the Z9X's MT5877 platform and their vendor `utpa2k.ko` prints the same dump) asks it on request
  (`sys.lumen.hdmirx.req` = token): first the stock XGIMI log collector's plain read, only if no dump follows the exact
  bytes `help` (proven live), never any other command (`ReceiverScriptTest`). It keeps only the info lines
  (`/dev/lumen_hdmirx/info.txt`, no EDID, no HDCP) and answers in `sys.lumen.hdmirx.done`. Floor 0.9 s between dumps.
- `HdmiRxInfo` decodes the active receiver block: "Color space", "Color depth", AVI InfoFrame bytes (dump Byte k = PB(k+1))
  per CTA-861: Y, C / EC (BT.601, BT.709, BT.2020, DCI-P3 only when PB14 is printed), Q / YQ with the format's default,
  VIC, picture aspect M. "No data" colorimetry shows the default with a small "by default". Size: the last
  "HDE: w  VDE: h" line of the active port's section, the IP block's only without one (the HB's IP block printed
  1919 x 9 for a 3840x2160 4:2:0 signal). Depth: the GC packet's deep colour field when it names one ("Color depth
  12bit"), else the receiver's `u8Colordepth` (the HB GC said "not indicated or default as 8bit", `u8Colordepth` 10 bit,
  and its TMDS clock 92 MHz x 4 / 297 MHz pixel = 1.25 proves 10). Both captures are host fixtures.
- `ReceiverReport` for the open panel: at once when it opens, 1 s after the signal changed and stayed, and every 5 s
  (Normal) or 1 s (Fast, a developer choice), because a colour format, depth or range change at the same timing raises no
  event and the dump has no change flag. A new signal, a failed read, an answer for another port (`signal.tsv`
  `ports=1:2,2:0`: HDMI 1 is MStar port 2 by its EDID address 1.0.0.0) or of another size hides the rows at once. A dump
  holds the receiver's lock 7-11 ms on the Z9X (may cost a frame now and then) and 359 + 393 ms on the HB (the picture can
  stall about 0.4 s per read). The panel's refresh is the same on both models, the HB map is `ports=1:0,2:1`
  (HDMI 1 = MStar port 0, EDID 1.0.0.0, eARC port). No cheaper read exists: the node's help lists only write commands and
  every read prints all ports and receivers.

- More of the same dump (`InfoFrames`, `PacketLayout`): the HDR packet (CTA-861.3 static metadata: EOTF, mastering
  primaries, peak and black, MaxCLL, MaxFALL), the SPD packet (the source's vendor and product name and its kind) and the
  receiver's link state (`u8FRLRate .. is FRL_8G_4L`, `LEGACY_20` = TMDS above 3.4 Gbit/s). The receivers print packets
  in different byte layouts (the HB its HDR packet as byte-swapped words from header byte 1, the Z9X its SPD packet from
  PB1 and its VS packet with the header in front). A packet counts only in a layout its header bytes, checksum (when
  every byte is printed) and field ranges prove. Mastering and light rows show only beside an HDR kind and a PQ packet.
  The HB capture proves BT.2020, 1000 and 0.005 cd/m2, the Z9X capture "SCEI PS5", a game console, the X50 captures
  (`test/fixtures/x50_hdmirx_*`, an X50 Ultra with a PGenerator+ on HDMI 3) DCI-P3, 1000 and 0.005 cd/m2, MaxCLL
  1000, MaxFALL 400, its HDR packet printed from header byte 1.
- The HDR kind (`SignalFormat.hdrType`): the vendor's read (getHdrType), except where it says SDR and the receiver's
  report of the signal on screen holds an HDR packet with the PQ (HDR10) or HLG transfer: then the packet's kind, and
  the full panel adds the vendor's word ("HDR10, projector: SDR"). On the X50 the vendor's read is its display layer's
  HDR type (libporting `PlatformPicture::getHdrType` = `MI_DISP_GetAttr` 0x303, the same value the 1 s
  `getVideoInfo` log prints as `eHdrType`); with the generator it read SDR for 10-bit RGB and YUV 4:4:4 HDR10 every
  time and for 8-bit RGB or 4:2:2 now and then (the same signal read either way on two tries), while the packet came in
  and the picture took the PQ curve. A kind the vendor names stays (Dolby Vision, HDR10+, HDR Vivid, HLG): the packet
  cannot tell those apart. The dump prints a packet only while the receiver gets it (`Packet receive status` bits, all
  three captures; on the X50 an SDR signal sent right after HDR10 has no HDR packet), so an old packet never names an
  SDR signal.
- Port maps (`ports=` in the row `hdmi_format`): the stock `tbl_Hdmi_Hardware_Mapping` of each model (xgimiconfig `tv/tvconfig.sql`,
  HDMI index to MStar port): Z9X `1:2,2:0` (the same table gives the map proven live), HB `1:0,2:1`, X50 Ultra, Ultra
  Max, Titan `1:2,2:1,3:0`, RS30 `1:2,2:0,3:1`, MIRA and AURA `1:0,2:1,3:2`.
- HDMI mode (the card's chip and the row of the same name, `SignalFormat.hdmiMode`): the port's stock setting as the
  stock menu names it (Compatible = HDMI 1.4, Enhanced = HDMI 2.0, getEdidVersion), except that an FRL link reads
  HDMI 2.1 (FRL exists only in HDMI 2.1). In game mode the vendor puts its own 2.1 EDID on the port and a console
  links on FRL while getEdidVersion still reads Enhanced: a TITAN Noir Max user saw FRL 10 Gbit/s × 4 next to
  "HDMI 2.0", the Z9X capture (PS5, FRL 8 Gbit/s × 4) shows the same. One rule in the shared sheet, so
  every model with the receiver report gets it; TMDS links and models without the report keep the setting. The stock
  signal panel (RS30 xhplayer SignalInfoDialog) and the stock game menu's HDMI cell name no HDMI version at all.
  Host tests `SignalTest.hdmiMode`, `HdmiRxTest` (both captures).

## Pieces

| file | role |
|---|---|
| `SignalState`, `Signal` | the one owner of the values and what everybody sees of them, see above |
| `Need` | what a client wants and how fresh; the panel's: card items every 2 s, the rest every 10 s or once per signal (`ReadSpeed`) |
| `ReceiverReport`, `HdmiRxBridge` | when the HDMI receiver is asked and which answer counts; the one caller of the image's bridge |
| `SignalBudget` | at most 2 vendor calls per second for all clients together (the sensor card has one of its own) |
| `Rate` | one rate in mHz with the step of its read, whatever unit the vendor speaks: the nominal rate, its text |
| `SignalItem` | the reads: HAL items and Android items (display mode, media output), which source each belongs to |
| `SignalReader`, `SignalValues` | the only per-model part: the projector app's adapter over its own HAL client, and what one read told |
| `SignalHost` | the Android side of the state: main thread, clock, display mode, sound output |
| `SignalPlace` | where the card and the full panel sit (title safe, below the header) |
| `Judder` | the judder line: chip rate a whole multiple of the source rate or not |
| `SteadyRate` | the input rate that may be shown: the nominal timing table rate once two reads agree (three outside the table), "VRR" while VRR reads move, the size alone while a new mode settles (133 Hz was read once in game mode on the HB) |
| `FilmSize` | the size of a film out of the buffer of its decoder: 3840×2176 is 3840×2160, 1920×1088 is 1920×1080 |
| `LocalVideo`, `PlaybackEvidence` | the size and the frame rate of the film an app plays (apps only, mHz): what may show and the evidence it needs: the app in front's own PLAYING media session, and a video (content type MOVIE, video category or fast forward/rewind; music never), named by app and session so another playback starts a new run; other apps' sessions and started players (background music) are no evidence, an unreadable source is "unknown" |
| `SignalSheet`, `SignalFormat`, `SignalText` | what to draw, numbers and texts, a row this model cannot read is not there |
| `SignalItems` | the model's rows as data: `signal.tsv` of the model or its family, in the app as `assets/lumen_signal/items.tsv`. The MT9681 projectors share one (`vendors/xgimi/platforms/mt9681`), and `signal.model.tsv` of the line or the model says what it has otherwise (`model.tsv` in the app): `-item` takes a row away, a row of the same item takes its place, another one comes on top |
| `SignalPanel`, `SignalWindow`, `SignalReceiver` | the panel: controller (a client of the state), overlay window, the intent `SIGNAL_PANEL` |
| `OkHold`, `CardHold`, `PanelMotion` | holding OK on a card (pure rules, the key filter hook, the grow and fold motion), shared with lumen-sensors |

Readers (no new HAL client, the apps' own getters): `GmpfSignalReader` of `vendors/xgimi/hal/gmpf` (Z9X, RS 20 and HB), `Mt9681SignalReader` of `vendors/xgimi/hal/mt9681-aidl` (MT9681 projectors) and `Play6SignalReader` of `vendors/xgimi/hal/play6-hidl`.
The projector apps' clients are the shared ones (lumen-gmpf).

Never read: IGmpf 194, IGmpf 275, IGmpf2 252 on the Z9X (`vendors/xgimi/hal-tables/gmpf-hidl/banned.tsv` forbids the calls).

## Tests

`./gradlew :lumen-signal:check` (on a builder): `SignalStateTest` runs the state against a simulated projector (`Sim`: the
vendor, the bridge and the clock), `ReceiverReportTest`, `RateTest`, `HdmiRxTest` with the real captures of three receivers,
the panel's sheet and keys, the rows of every model (`ModelRowsTest`), the bridge script on a fake root (`ReceiverScriptTest`),
the texts (`SignalTextsTest`), and the card and the full panel in every
language (`SignalLanguagesTest`: nothing cut, no word broken, from right to left in Arabic). That the table of a model names only rows
of the panel, and that its image has the bridge: `./gradlew :image-plan:appRules`. What modules hear is `SignalInfoTest` of lumen-core.
