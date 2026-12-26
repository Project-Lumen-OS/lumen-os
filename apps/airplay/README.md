# Lumen AirPlay (org.lumen.airplay)

The AirPlay receiver, an app of Lumen Store under the GPL-3.0 (`NOTICE`, `LICENSE`). Its page Screen casting shows every receiver of the
projector: AirPlay, screen mirroring and DLNA.

| class | what |
|---|---|
| `AirPlayService` | holds the state of the receiver and of its session, on the main thread. What it holds has a class each, see below |
| `NativeServer`, `NativeBridge` | the server that speaks AirPlay, decodes picture and sound: UxPlay with our glue in `jni/` |
| `NsdPublisher`, `NetworkWatch`, `NetworkAddresses` | the name in the network, and when it has to be told again |
| `ScreenRoute`, `MirrorActivity` | who draws, and the screen that is drawn on |
| `HlsPlayer`, `PlayerSession`, `Dacp`, `AudioProgress` | a video that comes as an address, and the media keys of the remote |
| `SessionFocus`, `ReceiverLocks`, `MirroringPause` | what a session takes from the projector and gives back: the sound, the sleep, the search of screen mirroring |
| `CastActivity`, `cast/*` | the page Screen casting. Its rules are plain Java in `cast/CastRules` |
| `Prefs` | the settings, the name and the number under which phones know the projector |

The library is called `libz9xairplay.so`, and what is ours in `jni/` begins with `z9x`: the Z9X was the first projector that had it. It is the
same for every projector. The patches of `jni/patches` are applied in the order of their names, so a new name changes the order.

`./gradlew :airplay:check` has the service over a made-up server and the page. The clocks of the server itself are played by `NativeServerTest`, and it is built by
`./gradlew app -Papp=LumenAirPlay`, which needs the submodules and the NDK (`docs/BUILD.md`).
