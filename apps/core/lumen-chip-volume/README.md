# lumen-chip-volume

The volume of a projector is set in the audio HAL of its chip, and Android does not know that. The HAL of MediaTek keeps a level from 0 to 100 for each output and takes it with a key of its own:
`spk_volume`, `headphone_volume`, `bluetooth_volume` with `;device=`, `usb_volume`. The audio server of Android puts the HAL to full at its start (`setMasterVolume`) and never sends such a key. The volume
bar moves all the same, because the index is Android's.

Each stock has something in its system partition that sends the keys, and a Lumen OS has neither:

| stock | who sends the level | who keeps Android at 0 dB |
|---|---|---|
| XGIMI, and Dangbei on its system | `AudioService`, `setDspVolumesToHal` | the same, `setDspVolumes`: every stream at the maximum |
| JMGO | MediaTek's policy manager `libaudiopolicymanagercustom.so`, `MAudioPolicyManager::checkAndSetMasterVolume`, for the stream music | the same, `computeVolume`: 0 dB for music and system |

So without this module nothing lowers what Android's mixer does not lower: the sound of an HDMI input, and on JMGO the sounds of the interface, whose curve is flat in the vendor's `audio_policy_engine_stream_volumes.xml`.

- `StockVolume` (Android), once for every maker: each output's own music index goes to its key at process start, at boot, after a restart of the audio server and on every change of the volume
  or the mute. An unchanged value is skipped. The levels go before Android is told to stay at full scale, because a HAL that starts at full would play loud in between.
- `DspOwned` (Android): every output with a key gets AudioService's absolute volume behaviour. The mixer and an offload stream stay at 0 dB for every stream, and the index still moves with the keys.
- `ChipTable`, `ChipKey`, `ChipLevels` (plain Java): the table of the model and what is due.
- The data: `audio/chip_volume.tsv` of the model or of its family, shipped as the app asset `lumen_audio/chip_volume.tsv` by `apps/LumenProjector/app.modules`, for every maker. **A projector app without that
  file is not built.** One row per output: the type of `AudioDeviceInfo`, the key, and the number of the vendor's path if the maker has a switch of the path
  ([xgimi-audio](../../../vendors/xgimi/modules/xgimi-audio/README.md)). HDMI ARC and eARC have no key: the soundbar keeps its own volume. A maker whose HAL has no levels ships a table without rows, which says so.

A projector app calls `StockVolume.install` when it starts and `StockVolume.onBootCompleted`; on XGIMI `PathSwitch` does both. In the log it is `LumenChipVol` and `LumenDspVol`, and the HAL of MediaTek answers each
level with `mi_device_set: set volume: device speaker, volume index 16`. Tests: `./gradlew :lumen-chip-volume:check`. Each table is held against its stock in the tests of its maker.
