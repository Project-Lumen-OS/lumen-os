# lumen-audio

The sound of every Lumen projector: where it goes, how loud the vendor's chip plays it, what the vendor's audio path is told.

- `SoundOutput` (Android) owns the sound output: the user's choice and the audio format, the preferred media device, and what
  the menus show (`state()`, an `OutputState`: chosen, where media plays now, the row to mark, the outputs to offer, the
  format). `choose` and `chooseFormat` are the only ways to change it. Framework calls only. A projector differs in the small
  `SoundOutput.Adapter`: how device callbacks are registered, whether its 3.5 mm jack senses a plug (`Jack`, from the menu
  profile through lumen-menu `ProfileSound`), whether the HAL takes the format, whether the eARC link is up. The optical jack
  comes from the chip table. The menu's words for it are lumen-menu `OutputRows`.
- `OutputRules` (plain Java): which rows there are, which one is marked (the choice while it plays or is on its way, else
  Auto), when the format row shows, both spellings of the stored format (older gmpf versions wrote PCM, PASSTHROUGH, AUTO).
- `OutputRoles` (Android): the outputs media must not take by itself, as AOSP non-default devices. SPDIF, which the vendor
  policies list as attached on every model. And a 3.5 mm jack that senses no plug (HB): connected once and never removed, so no
  ACTION_HEADSET_PLUG 0 and no AUDIO_BECOMING_NOISY pause players when the user leaves Headphones.
- `SoundbarLink` (Android) with the rule `SoundbarMode` (plain Java): HDMI-CEC follows the choice. The soundbar and Auto ask
  for System Audio, every other choice (Speaker too, as stock) leaves it and ARC alone, and an output of the projector itself
  turns CEC volume control off. Choosing the soundbar asks also while System Audio is on: that flag only says what the soundbar
  broadcast last, not which input it listens to (HB rig 2026-11-14, LG SK8 left on its Bluetooth input: silent until a
  reboot). Volume control is checked on a choice, 10 s after the start and when anybody changes it, never at SCREEN_ON or
  when ARC comes up: there the framework is bringing ARC back.
- `MediaPath` (plain Java): the vendor audio path a media route plays on (`heard`: Bluetooth, the 3.5 mm jack, USB,
  then HDMI ARC / eARC, then the speaker, never the list order) and when the digital output format goes to the HAL
  again (`formatAgain`: on every switch to another path, as stock).
- `AutoPick` (plain Java) and `AutoOutput` (Android): the output of the choice Auto, the stock rule (libxgimiaudiopolicy
  Egn_setDeviceConnectionState / Egn_getDeviceForMedia): the device connected last while Auto is on plays (Bluetooth,
  the 3.5 mm jack, USB, HDMI ARC); when it goes, the output of the last manual choice while it is connected, else
  Bluetooth, the jack, USB, ARC, the speaker. A jack the kernel does not sense (HB) is never a candidate, as on stock.
- `SinkOrder` (plain Java) and `HalSink` (Android): the one writer of the vendor HAL sink (`xgimi_audiopath_switch_end`,
  and the speaker pair switch_start + end). A sink gets a ticket where it is decided, with the media route it is for;
  it reaches the HAL only when no newer ticket did and the route is still that one, so a late speaker end never lands
  after a newer A2DP end (HB rig 2026-11-14: HAL sink "speaker" with the route on Bluetooth, A2DP never played).
- `A2dpPick` (plain Java) and `BtA2dp` (Android): the device of a Bluetooth output choice, the stored one while it is
  connected, else the connected one, made the active A2DP device when the stack dropped it (a wired output does that
  in AOSP), so choosing Bluetooth always routes to the connected device.
- `OutputDevice` (plain Java) and `OutputScan` (Android, framework reads only): the outputs of the shared sound output
  page (lumen-menu `OutputPages`): connected ones with their real names (CEC OSD name of the audio system, Bluetooth
  alias, USB product name), paired Bluetooth audio sinks that are not connected, and where media plays now (the media
  route by `MediaPath.heard`). `BtA2dp.connect` is the page's Connect: a normal connect of a paired device.
- `StockVolume` (Android) with `ChipTable`, `ChipKey`, `ChipLevels` (plain Java) and `DspOwned`: the stock volume split,
  one implementation for every model. Stock XGIMI AudioService (VolumeStreamState.setDspVolumes / setDspVolumesToHal,
  the same code on the Z9X, HB, X50 family and, in its Android 11 form, the Play 6) keeps Android's index of every
  stream on every device at the maximum and sends each device's music index to the vendor DSP with that device's key.
  Here every output with a key in the model's table gets AudioService's absolute volume behaviour (`DspOwned`: mixer
  and offload gain at 0 dB for every stream, the UI clicks included, the index still moving with the keys), and each
  output's OWN music index goes to its key at process start, at boot, after an audio server restart and on every music
  volume or mute change (unchanged values skipped). So the volume is applied once, after the Dolby chain, for Android
  PCM, offload and the HDMI input alike (before, the same index was applied in the mixer for PCM, as an offload stream
  gain and in the DSP for HDMI: PCM apps sounded much louder than offload at one index on the Z9X).
- The model data: `audio/chip_volume.tsv` of the model or of its family, shipped as the app asset `lumen_audio/chip_volume.tsv`
  (`vendors/xgimi/app/LumenProjector.common`). One row per output: AudioDeviceInfo type, chip key (`spk_volume`, `headphone_volume`,
  `bluetooth_volume` with `;device=` on the Android 14 stocks, `usb_volume`, `xgimi_pcm_volume`), and its vendor path;
  `fixed` rows (stock fixed volume devices), `levels after-end` (the Play 6 HAL keeps no level per sink). HDMI ARC /
  eARC keep AOSP's full volume behaviour: the sound is the stock one (mixer at 0 dB, no chip key, the soundbar's own
  volume); the volume keys go to a CEC soundbar from AudioService.adjustStreamVolume (a TV with System Audio on and an
  output that is not absolute), and no image lets HDMI-CEC turn ARC into absolute volume (2026-12-15, as stock:
  `platform/image/lumen_device_config.rc`, `lineage/patches/hdmi/README.md`).
- `PathSwitch` (Android) with the per-model `VendorAudio` adapter (`VendorOutput`, `VendorCall`): the one vendor audio
  path switch (stock libxgimiaudiopolicy threadInit): on a change `switch_start=P`, 59(100) and the digital format at
  once, 59(P) after `MediaPath.switchDelayMs`, then `switch_end=P` for every path with that path's levels stored first
  (`StockVolume.store`), through `HalSink`; confirmation by `vender.xgimi.audio.ready` and 60, retries, a check again
  on screen on and HAL reconnect, the sink again after an audio server restart or an A2DP sink coming back. Adapters:
  Z9X / HB `AudioPathReporter` (IGmpf 59 / 60), X50 family `AudioPath` (AUDIO 2 / 3), Play 6 `BtAudio` (IGmpf 59 / 60
  and its A2DP force-use fix).

- `BootSound` (Android) and `BootSoundRules` (plain Java): Lumen's power-on sound on every model
  (`assets/lumen_audio/poweron.wav`, own work, `tools/brand/boot_sound`). A cold boot plays it from the shared
  `bootanimation.zip` (`part0/audio.wav`, the same bytes) while `persist.sys.bootanim.play_sound` is not 0: the app
  writes the gate `persist.lumen.boot_sound.play` (switch on and the music audible) and `image/lumen_boot_sound.rc`
  copies it. A wake from standby plays it from the persistent projector process 3.5 s after SCREEN_ON (after the
  vendor path check) on the music stream, never while muted, at 0 or over a playing app. The switch is the lumen-menu
  module row `power.on_music` (All settings, General, Power; `persist.lumen.boot_sound`, unset = on as the stock
  default). Off silences both: no boot animation sound and no wake sound. The Z9X, RS 20, HB and Play 6 adapters read
  the unit's stock switch (IGmpf 420, SystemManager 6) as the first value and write every change the user makes to it
  (IGmpf 419, SystemManager 5), never at start, so the stock system obeys the same choice. Under Lumen the stock switch
  plays nothing: its player is XGIMI's /system boot animation.

Why: AOSP 14 adds an available HDMI ARC to every media route and returns the route in heap order, so with a soundbar
on ARC the path of connected Bluetooth headphones could be ARC, by heap order (headphones connected and silent), and
the stream volume followed ARC instead of the headphones.

Every projector app installs `PathSwitch` with its vendor adapter (which installs `StockVolume`), then `SoundOutput`. Tests:
`./gradlew :lumen-audio:check`, with every chip volume table of the tree against its stock rows.
