# xgimi-audio

What the audio HAL and the chip of an XGIMI projector have to be told about the sound output: the stock's audio server and AudioService do it there, those of AOSP do not. Which output plays
is decided in [lumen-audio](../../../../apps/core/lumen-audio/README.md), and this module follows the media route.

- `MediaPath` (plain Java): the vendor's number for each output, the one that a media route plays on (`heard`, by `OutputRules.HEARD` of lumen-audio), and
  when a change takes the stock's switch start and how long it waits. The digital output format goes to the HAL again on every switch, as stock.
- `SinkOrder` (plain Java) and `HalSink` (Android): the one writer of the vendor HAL sink (`xgimi_audiopath_switch_end`).
  A sink gets a ticket where it is decided, with the media route it is for; it reaches the HAL only when no newer ticket did and the route is still that one, so a late speaker end never lands
  after a newer A2DP end (a Z9X HB had the HAL sink "speaker" with the route on Bluetooth, and A2DP never played).
- The volume that the chip keeps for each output is [lumen-chip-volume](../../../../apps/core/lumen-chip-volume/README.md), the same for every maker: `StockVolume` with the table of the model. It is
  applied once, after the Dolby chain, for Android PCM, offload and the HDMI input alike. The stock of XGIMI does it in its AudioService (VolumeStreamState.setDspVolumes / setDspVolumesToHal, the
  same code on the Z9X, HB, MT9681 projectors and, in its Android 11 form, the Play 6).
- The model data: `audio/chip_volume.tsv` of the model or of its family. One row per output: AudioDeviceInfo type, chip key (`spk_volume`, `headphone_volume`,
  `bluetooth_volume` with `;device=` on the Android 14 stocks, `usb_volume`, `xgimi_pcm_volume`), and its vendor path;
  `fixed` rows (stock fixed volume devices), `levels after-end` (the Play 6 HAL keeps no level per sink). HDMI ARC /
  eARC keep AOSP's full volume behaviour: the sound is the stock one (mixer at 0 dB, no chip key, the soundbar's own
  volume); the volume keys go to a CEC soundbar from AudioService.adjustStreamVolume (a TV with System Audio on and an
  output that is not absolute), and no image lets HDMI-CEC turn ARC into absolute volume (as stock:
  `platform/image/lumen_device_config.rc`, `lineage/patches/hdmi/README.md`).
- `PathSwitch` (Android) with the per-model `VendorAudio` adapter (`VendorOutput`, `VendorCall`): the one vendor audio
  path switch (stock libxgimiaudiopolicy threadInit): on a change `switch_start=P`, 59(100) and the digital format at
  once, 59(P) after `MediaPath.switchDelayMs`, then `switch_end=P` for every path with that path's levels stored first
  (`StockVolume.store`), through `HalSink`; confirmation by `vender.xgimi.audio.ready` and 60, retries, a check again
  on screen on and HAL reconnect, the sink again after an audio server restart or an A2DP sink coming back. Adapters:
  gmpf `GmpfAudioPath` (IGmpf 59 / 60), MT9681 `Mt9681AudioPath` (AUDIO 2 / 3), Play 6 `Play6AudioPath` (IGmpf 59 / 60
  and its A2DP force-use fix).
- `VendorAudioRelay` (Android) with `VendorAudioEvents` (plain Java): the vendor's audio events for the audio HAL, as the stock system service passes them on.

A projector app installs `PathSwitch` with its adapter, which installs `StockVolume`, and then `SoundOutput` of lumen-audio. Tests: `./gradlew :xgimi-audio:check`, with every chip volume table of the tree against
its stock rows.
