# lumen-audio

The sound of every Lumen projector: which output plays, what the menus say about it, Bluetooth, the soundbar, the power-on sound. Android's own calls only: what the
audio firmware of a maker has to be told is a module of that maker ([xgimi-audio](../../../vendors/xgimi/modules/xgimi-audio/README.md)), and the volume that the chip keeps for each output is
[lumen-chip-volume](../lumen-chip-volume/README.md).

- `SoundOutput` (Android) owns the sound output: the user's choice and the audio format, the preferred media device, and what
  the menus show (`state()`, an `OutputState`: chosen, where media plays now, the row to mark, the outputs to offer, the
  format). `choose` and `chooseFormat` are the only ways to change it. Framework calls only. A projector differs in the small
  `SoundOutput.Adapter`: how device callbacks are registered, whether its 3.5 mm jack senses a plug (`Jack`, from the menu
  profile through lumen-menu `ProfileSound`), whether it has an optical jack, whether the format goes out
  when ARC comes, whether the eARC link is up. The menu's words for it are lumen-menu `OutputRows`.
- `OutputRules` (plain Java): which rows there are, which one is marked (the choice while it plays or is on its way, else
  Auto), when the format row shows, both spellings of the stored format (older versions wrote PCM, PASSTHROUGH, AUTO). `HEARD`:
  which output the listener hears when the media route names several: Bluetooth, the 3.5 mm jack, USB, then HDMI ARC / eARC, then the
  speaker, never the order of the list.
- `OutputRoles` (Android): the outputs media must not take by itself, as AOSP non-default devices. SPDIF, which the vendor
  policies list as attached on every model. And a 3.5 mm jack that senses no plug (HB): connected once and never removed, so no
  ACTION_HEADSET_PLUG 0 and no AUDIO_BECOMING_NOISY pause players when the user leaves Headphones.
- `SoundbarLink` (Android) with the rule `SoundbarMode` (plain Java): HDMI-CEC follows the choice. The soundbar and Auto ask
  for System Audio, every other choice (Speaker too, as stock) leaves it and ARC alone, and an output of the projector itself
  turns CEC volume control off. Choosing the soundbar asks also while System Audio is on: that flag only says what the soundbar
  broadcast last, not which input it listens to (an LG SK8 left on its Bluetooth input: silent until a
  reboot). Volume control is checked on a choice, 10 s after the start and when anybody changes it, never at SCREEN_ON or
  when ARC comes up: there the framework is bringing ARC back.
- `AutoPick` (plain Java) and `AutoOutput` (Android): the output of the choice Auto: the device connected last while Auto is on plays (Bluetooth,
  the 3.5 mm jack, USB, HDMI ARC); when it goes, the output of the last manual choice while it is connected, else
  Bluetooth, the jack, USB, ARC, the speaker. A jack the kernel does not sense (HB) is never a candidate.
- `A2dpPick` (plain Java) and `BtA2dp` (Android): the device of a Bluetooth output choice, the stored one while it is
  connected, else the connected one, made the active A2DP device when the stack dropped it (a wired output does that
  in AOSP), so choosing Bluetooth always routes to the connected device.
- `OutputDevice` (plain Java) and `OutputScan` (Android, framework reads only): the outputs of the shared sound output
  page (lumen-menu `OutputPages`): connected ones with their real names (CEC OSD name of the audio system, Bluetooth
  alias, USB product name), paired Bluetooth audio sinks that are not connected, and where media plays now (the media
  route by `OutputRules.HEARD`). `BtA2dp.connect` is the page's Connect: a normal connect of a paired device.
- `BootSound` (Android) and `BootSoundRules` (plain Java): Lumen's power-on sound on every model
  (`assets/lumen_audio/poweron.wav`). A cold boot plays the chord of the
  shared `bootanimation.zip` (`part0/audio.wav`) while `persist.sys.bootanim.play_sound` is not 0: the app
  writes the gate `persist.lumen.boot_sound.play` (switch on and the music audible) and `image/lumen_boot_sound.rc`
  copies it. A wake from standby plays the file from the persistent projector process 3.5 s after SCREEN_ON (after an adapter
  has checked the vendor's path) on the music stream, never while muted, at 0 or over a playing app. The switch is the lumen-menu
  module row `power.on_music` (All settings, General, Power; `persist.lumen.boot_sound`, unset = on as the stock
  default). Off silences both: no boot animation sound and no wake sound. The Z9X, RS 20, HB and Play 6 adapters read
  the unit's stock switch (IGmpf 420, SystemManager 6) as the first value and write every change the user makes to it
  (IGmpf 419, SystemManager 5), never at start, so the stock system obeys the same choice. Under Lumen the stock switch
  plays nothing: its player is XGIMI's /system boot animation.

`poweron.wav` and `platform/image/bootanimation.zip`, its pictures and its chord, are own work of the project: drawn from the geometry of the mark and synthesised, without samples or work of
others. Both sounds are 3 s of PCM with 16 bit and 48 kHz, the rate of the vendors' sound hardware, in stereo. The file of the wake has -18 LUFS with a true peak of -6.9 dBTP, the chord
-20 LUFS. `BootSoundTest` and `BootAnimationTest` say what a new file has to keep.

Why `HEARD`: AOSP 14 adds an available HDMI ARC to every media route and returns the route in heap order, so with a soundbar on ARC connected
Bluetooth headphones could lose the sound to ARC (headphones connected and silent), and the stream volume followed ARC instead of the headphones.

A projector app installs `SoundOutput` with its adapter, after what tells the vendor about the path, and `BootSound` (`CommonSteps.bootSound`). Tests: `./gradlew :lumen-audio:check`.
