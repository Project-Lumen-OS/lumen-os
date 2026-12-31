# lumen-aipq

The AI picture mode as stock XGIMI runs it (XRMService `AIPQ.java`, the same logic on every model): the menu writes
picture mode AI (10) only, and this module turns it into the AI scene the model file names (`ro.xgimi.default.aipq`,
film = 16) whenever the vendor reports a picture mode change, at start and at every screen on.

- `AiPq`: the stock logic, plain Java (tested by `AiPqTest`).
- `AiPqVendor`: the HAL calls, one implementation per projector family (gmpf apps: `AiScenePolicy`, MT9681 projectors: `AiScenes`).
- `AiPqDriver`: the Android side (video type broadcasts, the 1.5 s video monitor, one lock over every call).

The user's option Same contrast and DBLE everywhere (`picture.keep_contrast`, off = stock) lives here too:

- `PictureHold`: one engine for every family. The vendor keeps AI contrast, dynamic black, local contrast and dynamic
  contrast per picture mode, video type and input (MT9681 xgimipq.db, `vendors/xgimi/stock-settings/pq_hold.tsv`), so a mode
  change, a new signal, the wake or the boot loads another value. With the option on, the user's last choice of each
  setting (switch and level) is the one value for all of them; the same triggers as `AiPq` (picture mode event, stable
  signal, screen on, boot) run a check: read, write only what differs, read back. Each family gives a data table of
  fields over its own calls (MT9681 projectors: `PictureHoldTable`, `PictureHolds`); a value its stock row never writes and
  the formats and picture modes where stock refuses a setting are left to the vendor. The contrast is held in SDR and HDR10. So is
  the dynamic black, and in Dolby Vision, HDR10+ and HLG too where the vendor of the model takes it there (`dble_every_format` in the
  `hal/stock_rows.tsv` of a line). Tested by `PictureHoldTest`.

The user's option Separate iris for SDR and HDR (`picture.iris_format`, off = stock) is `FormatIris`: one stop of the iris for SDR, one for HDR of
every kind, and the rule when the motor moves: not for a short pause in SDR, and not for each preview of an app. On the MT9681 projectors `UnitIris`
has its calls and `IrisLooks` says when it looks. Tested by `FormatIrisTest`.

Rules of stock rows that more than one family of projectors has: `AutoSwitch` (the automatic change of the picture mode),
`StyleFilter`, `DolbyMode` (the picture modes Dolby Vision Bright and Dark), `DolbyScreen` (the size and the gain of the screen for Dolby Vision) and `DynamicBlack` (its three levels and the level tuning).

And `StyleTable`: what each style of the game picture puts on the screen, read from the unit's own picture database (`xgimiconfig/<model>/pq/xgimipq.db`),
so that the picture settings can show it (`GameStyles` in `apps/LumenProjector/parts/game-items`). Tested by `StyleTableTest` of the projector app.

Tests: `./gradlew :lumen-aipq:check`, mutants: `./gradlew :lumen-aipq:pitCheck`. The light rules over the captured frames (Turn off light on black
frames, Dynamic laser) are in `apps/core/lumen-light-rules`: `./gradlew :lumen-light-rules:check`.
