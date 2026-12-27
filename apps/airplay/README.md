# Lumen AirPlay (org.lumen.airplay)

The AirPlay receiver, an app of Lumen Store under the GPL-3.0 (`NOTICE`, `LICENSE`). Its page Screen casting shows every receiver of the
projector: AirPlay, screen mirroring and DLNA.

| class | what |
|---|---|
| `AirPlayService` | the receiver: its server runs, is found in the network, and is started again when it is not |
| `ReceiverSession` | what a phone plays here now, the code that it has to give, and all that the session holds of the projector |
| `NativeServer`, `NativeBridge` | the server that speaks AirPlay, decodes picture and sound: UxPlay with our glue in `jni/` |
| `NsdPublisher`, `NetworkWatch`, `NetworkAddresses` | the name in the network, and when it has to be told again |
| `ScreenRoute`, `MirrorActivity` | who draws, and the screen that is drawn on |
| `HlsPlayer`, `PlayerSession`, `Dacp`, `AudioProgress` | a video that comes as an address, and the media keys of the remote |
| `SessionFocus`, `ReceiverLocks`, `MirroringPause` | what a session takes from the projector and gives back: the sound, the sleep, the search of screen mirroring |
| `CastActivity`, `CastViews`, `OtherReceivers`, `cast/*` | the page Screen casting: its rows and cards, how they look, what screen mirroring and DLNA say. Its rules are plain Java in `cast/CastRules` |
| `Prefs` | the settings, the name and the number under which phones know the projector |

The library is called `libz9xairplay.so`, and what is ours in `jni/` begins with `z9x`: the Z9X was the first projector that had it. It is the
same for every projector. The patches of `jni/patches` are applied in the order of their names, so a new name changes the order.

`./gradlew app -Papp=LumenAirPlay` makes the package on any computer that can build the other apps ([docs/BUILD.md](../../docs/BUILD.md#lumenairplay)). It fetches the four
projects of others (`airplay-*` in `inputs.lock`) and the NDK r29 by itself, each by its SHA-256, and starts `jni/build_native.sh`. The same sources give the same bytes everywhere.

`./gradlew :airplay:check` has the service over a made-up server, the page, and the server itself, compiled for this computer with our patches: its clocks
(`NativeServerTest`), and in `test/native` who may pair, what a sender may ask before that, and what it does with broken or late packets.
