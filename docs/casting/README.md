# Screen casting on every model

One code path for every model. What differs between models is data.

## The parts

| Part | Where | Models |
|---|---|---|
| AirPlay receiver with the casting screen (org.lumen.airplay, LumenAirPlay) | apps/airplay, recipe app.layers | an app of Lumen Store, in no image |
| Screen mirroring sink (Miracast, org.lumen.miracast) | apps/miracast, priv-app | all |
| Wi-Fi Direct device type TV (static RRO) | apps/overlays/wifip2p | all |
| DLNA renderer | Lumen Play (com.xgimiru.player) | an app of Lumen Store, in no image |
| Quick menu tile `mirroring`, All settings row `settings.casting` | devices/<c>/menu.json, lumen-menu | all |

Model data: the table `[cast]` of the model or its family (`airplay`, `miracast`, `mirror_4k`). `./gradlew :image-plan:modelRules`
asks for them (every model has the sink and its Wi-Fi Direct overlay among its apps, and the two menu entries), and the policy of the images for no
Store app. The task `modelTables` makes `apps/airplay/assets/cast/models.tsv`, which the app reads by the code of the model (`UnitModel` of lumen-system).
Only the Play 6 (1080p) has `mirror_4k=0`: the 4K (HEVC) mirroring option is hidden there.

The DLNA card shows Lumen Play's real state: the casting screen asks its renderer for the device description on
`127.0.0.1:49595` every 3 s (`cast/DlnaProbe`). Ready (with the renderer's own name) when it answers, off when Lumen
Play is disabled or DLNA is switched off in its settings, needs Wi-Fi without a network, hidden without Lumen Play.

The sink is in every image, in the place of the screen mirroring of the stock: it is a priv-app, so the Store cannot bring it. The All settings row
Screen casting shows only once the casting screen resolves (`ModuleScreens`: Lumen AirPlay installed).

So the sink has a page of its own (`org.lumen.miracast.SETTINGS`, `SettingsActivity`): its state and how to connect, the
switch, Ask before connecting, the device name and the picture quality. Lumen Home's tile, the popup of the quick menu
and the notification of the sink open it. The open page turns Wi-Fi on once while the sink is switched on, because Wi-Fi
Direct needs the radio even on a cable. Where Lumen AirPlay is installed the page hands over to the casting screen
(`org.lumen.cast.SCREEN`), which shows the same settings beside its own.

## What Miracast needs

The sink is Java only (WifiP2pManager, no vendor code), so it needs no framework overlay beyond the Wi-Fi Direct TV device type. Every stock that was read
declares `android.hardware.wifi.direct` and starts the wpa_supplicant of the vendor with a file for Wi-Fi Direct. The sink does no HDCP: Android and Windows
mirror without it, and protected content (some streaming apps) stays black on the sender's choice. On a projector without Wi-Fi Direct it hides its tile and
card (`ControlGate` of LumenMiracast).

## AirPlay: version, iOS, decoders

- Native: UxPlay 1.74 at 3dbf7cee (apps/airplay/NOTICE) with our 6 patches. That commit already contains the upstream
  security fixes of 2026-08 and 2026-09 (NAL length bound, AES-CTR re-key reset, memcpy/strstr fixes) and the
  TEARDOWN 110 fix for iOS 27 beta. Upstream master has 36 newer commits (to 48f5ce47, 2026-11-17): memory leak fixes,
  SRP6a PIN pairing leak and a pairing fix for a dropped leading zero, NTP fixes, FairPlay v2 (macOS Music). Worth a
  native rebuild (jni/build_native.sh, NDK r29) after the live checks below.
- iOS 17, 18 and 26: mirroring, video URL (YouTube, Safari) and audio go through the same UxPlay protocol code the Z9X
  1.0.10 release ships, live-checked only on the Z9X so far. Each model needs the live list below with one device per
  iOS line the testers have. Code on screen (PIN) uses the SRP6a pairing path: test it explicitly.
- Decoders: the app uses MediaCodec by MIME type, so the vendor Codec2 decoders serve it. Stock media_codecs.xml of
  every MT9952/MT9681/MT9660 dump lists `c2.mtk.avc.decoder` and `c2.mtk.hevc.decoder` up to 4096x2304 with
  `low-latency`, `adaptive-playback` and `tunneled-playback`. The Play 6 (MT5889) is 1080p, so no 4K option there.
  Check on each unit with `dumpsys media.player` / logcat which codec instance the receiver opened (READ-ONLY list).
- Latency plan: (1) glass to glass: a phone stopwatch at 1/100 s mirrored, film the phone and the wall in one shot,
  10 samples, median. (2) logcat timestamps of the receiver (first frame, frame render) for jitter. Same Wi-Fi AP, 5 GHz,
  one meter, mirror quality 1080p then 4K where offered. Record per model in the test report.

## GPL-3.0 obligations (AirPlay)

The receiver is GPL-3.0 (UxPlay). Its Corresponding Source is this repository at the version of the app: `apps/airplay` with `jni`, its patches and its
build, the shared modules that the recipe names, the build of the package, and the sources of others as submodules at the commits of `apps/airplay/NOTICE`.
So a version of the app goes into the Store only from a commit that is public. The offer stands in the app (Screen casting, Licences: SOURCE.txt,
GPL-3.0.txt, NOTICE.txt) and on the page Licences of the menu (`LicencesPage`).

## Tests

- `./gradlew :airplay:check` (what the cards say, the model table), `sh apps/airplay/test/native/run.sh` (the sound and picture timing of the
  receiver)
- `./gradlew :miracast:check` (the protocol of the sink, its page, its question over a picture, its control provider)
- `sh apps/airplay/test/notice_test.sh` (NOTICE has the commits of the submodules), `sh apps/airplay/test/native/ntp.sh` (the clock of UxPlay with our patches, needs the submodules)
