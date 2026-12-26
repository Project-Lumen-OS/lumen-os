# jmgo-tv

The one path from a Lumen app to the TV service of the chip on a JMGO projector, `vendor.mediatek.api.mtktvapi` `IMtkTvApi/default` (stable AIDL), and
what the stock does with a picture setting. The service keeps each setting for the picture mode and the input on screen, and after a restart of the
projector its stock finds what Lumen has set: both systems have the same vendor under them.

- `TvKey`: the allow list. One row for each setting with every value it may be sent, held to `vendors/jmgo/hal-tables/tvapi/keys.tsv`, which says where
  the numbers come from. No white balance, no EDID, nothing that the factory measured, and neither of the two bright picture modes, with which the stock
  raises the currents of the lasers and the fans.
- `TvWire`: the transactions (`vendors/jmgo/hal-tables/tvapi/transactions.tsv`).
- `TvConfig`: the interface (`get`, `set`). `TvBinder` is the Android transport: never on the main thread, one INFO line for each write under
  `LumenJmgoTv`, no call to another version of the interface than the one that was read.
- `TvPicture`: the order of the stock for a picture mode, a reset and the screen of Dolby Vision. A write counts when the service has the value afterwards.

What Lumen does not repeat of the stock's order (hippo `JmGOTvSettingService.setPictureMode`), and why:

| step of the stock | here |
|---|---|
| light, look and fans of the modes `performance` and vivid-bright | these modes are not offered |
| the table of colours for a picture mode (calls 321 and 322 of module 3 of the vendor's HAL) | the only file of it in this firmware is for vivid-bright |
| the gains of the white balance that the factory measured, written at every start and after some changes | not written, they are a calibration |
| the colour temperature of the new mode written once more | it is there for those gains |
| the dark enhancement after a change of the mode or the gamma | nothing while it is at its middle, and Lumen has no row for it |
| the colours of the stock's own windows | they are Android's |

Host tests: `./gradlew :jmgo-tv:check`, mutants `./gradlew :jmgo-tv:pitCheck`. The adapter `vendors/jmgo/hal/jmgo-hidl` has the rows
(`JmgoPicture`), and its thread for these calls is another one than that of the light engine.
