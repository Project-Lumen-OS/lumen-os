# Screen mirroring (org.lumen.miracast)

The receiver for the screen of an Android phone or a Windows computer (Miracast, Wi-Fi Display). It is a part of every image and has no tile of
its own: Lumen Home, the quick menu and Lumen AirPlay show it.

| class | what |
|---|---|
| `MiracastService` | runs from the start of Android on, holds the state and one session at a time |
| `P2pController` | the only one that talks to Wi-Fi Direct: visible, asked, connected. Its rules are in `core/P2pRules`, `core/P2pHealth`, `core/P2pCapability` |
| `SinkSession` | one connection: where the sender is (`SourceFinder`), the control channel, picture and sound |
| `core/*` | the protocol and every rule, plain Java: `WfdSession` and `Rtsp*` the control channel, `Rtp*`, `TsDemuxer`, `MediaPipeline` the media, `Diag` where an attempt got to |
| `VideoRenderer`, `AudioRenderer` | the decoders of the projector |
| `MirrorActivity`, `PromptOverlay`, `SettingsActivity` | the picture, the question before it, the page with the settings |
| `Prefs`, `StateProvider` | the settings, and how the other apps of Lumen read and change them |

While AirPlay plays it holds the search for other devices back (`core/DiscoveryHold`), because the search takes the Wi-Fi away for moments.
It does not search while the screen is off either, nor in the first 15 seconds after it is on again: the radio finds the network first.
Nor does it while an app plays a film or music and the projector has its network over Wi-Fi: from 5 seconds of sound on until 15 seconds after it. The status line says it.
What a projector and its Wi-Fi must have for it is in `docs/casting/README.md`.

`./gradlew :miracast:check` has the protocol against a scripted sender, and the service, its pages and its provider.
