# Screen casting on every model

Decision 2026-11-21: screen casting is one shared, free feature on every model (Z9X, Z9X HB, Play 6, X50 Ultra,
X50 Ultra Max, RS30 Ultra Max, TITAN H0061 to H0063). One code path, model differences only as data.

## What ships

| Part | Where | Models |
|---|---|---|
| AirPlay receiver with the casting screen (org.lumen.airplay, APK LumenAirPlay 1.0.11) | apps/airplay, recipe app.layers | Lumen Store app (no image since an earlier change), built on each model's own key |
| Screen mirroring sink (Miracast, org.lumen.miracast) | apps/miracast, priv-app | all (new on HB, X50, X50 Max, TITAN) |
| Wi-Fi Direct device type TV (static RRO) | apps/overlays/wifip2p | all |
| DLNA renderer | Lumen Play (com.xgimiru.player) | Lumen Store app (no image since an earlier change) |
| Quick menu tile `mirroring`, All settings row `settings.casting` | devices/<c>/menu.json, lumen-menu | all |

Model data: the table `[cast]` of the model or its family (`airplay`, `miracast`, `mirror_4k`). `./gradlew :image-plan:modelRules`
asks for them (every model has the sink and its Wi-Fi Direct overlay among its apps, and the two menu entries), and the policy of the images for no
Store app. The task `modelTables` makes `apps/airplay/assets/cast/models.tsv`, which the app reads by `ro.boot.xgimi.modelname`.
Only the Play 6 (1080p) has `mirror_4k=0`: the 4K (HEVC) mirroring option is hidden there.

The DLNA card shows Lumen Play's real state: the casting screen asks its renderer for the device description on
`127.0.0.1:49595` every 3 s (`cast/DlnaProbe`). Ready (with the renderer's own name) when it answers, off when Lumen
Play is disabled or DLNA is switched off in its settings, needs Wi-Fi without a network, hidden without Lumen Play.

2026-12-16: the image is bare like stock. The sink stays in every image (the stock screen mirroring's
place; a priv-app, so no Store APK); Lumen AirPlay and Lumen Play come from Lumen Store (Apps). The All settings row
Screen casting shows only once the casting screen resolves (`ModuleScreens`: Lumen AirPlay installed).

So the sink has a page of its own (`org.lumen.miracast.SETTINGS`, `SettingsActivity`): its state and how to connect, the
switch, Ask before connecting, the device name and the picture quality. Lumen Home's tile, the popup of the quick menu
and the notification of the sink open it. The open page turns Wi-Fi on once while the sink is switched on, because Wi-Fi
Direct needs the radio even on a cable. Where Lumen AirPlay is installed the page hands over to the casting screen
(`org.lumen.cast.SCREEN`), which shows the same settings beside its own.

## Why the HB and the X50 family had no Miracast

Not the hardware. Every stock dump probed (G0082, G0111 v1.2.64 and v1.3.38, G0130, G0148, G0155, H0062 v1.2.99)
declares `android.hardware.wifi.direct` (vendor/etc/permissions/mtv_core_hardware.xml), starts the vendor
wpa_supplicant with `p2p_supplicant.conf` (`driver_param=shared_interface=p2p0`, `p2p_go_intent=14`) and the stock
receiver auto-accepts P2P invitations (`persist.xgimi.auto_accept_p2p_invite=true`). Probe:
the working notes, output `stock_probe.txt`.

The reason was the recipes: the HB recipe never listed the sink, and the X50 family image is the Z9X 1.0.9 base whose
system predates it (it carries only the old AirPlay 1.0.9 copy). The sink is Java only (WifiP2pManager, no vendor
code), so it needs no framework overlay beyond the Wi-Fi Direct TV device type. HDCP: the sink does not do HDCP. Android
and Windows senders mirror without it, protected content (some streaming apps) stays black on the sender's choice.
The sink hides its tile and card on a unit without Wi-Fi Direct (LumenMiracast ControlGate), so a unit that breaks
the probe's evidence still shows a clean screen.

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

The receiver is GPL-3.0 (UxPlay). Every image that ships it must offer the Corresponding Source:
- the source zip `lumen-os-<version>-airplay-source.zip` on every release that carries the app, made by
  `tools/devices/airplay_source.py OUT.zip` (reproducible, the app, jni with patches and build script, the shared
  modules, the recipe and the APK build script, no binaries),
- the written offer in the app (Screen casting, Licences: SOURCE.txt, GPL-3.0.txt, NOTICE.txt) and in the menu's
  Licences dialog (LicencesPage.AIRPLAY_SOURCE).
- Release checklist item: attach the zip next to the image for every model release, keep it 3 years.

## Tests

- `./gradlew :airplay:check` (what the cards say, the model table), `sh apps/airplay/test/native/run.sh` (the sound and picture timing of the
  receiver)
- `./gradlew :miracast:check` (the protocol of the sink, its page, its question over a picture, its control provider)
- `python3 tools/devices/test/airplay_source_test.py` (the source zip)
- lumen-menu, HB menu, LumenProjector, RS30 image tests (snapshots carry the new tile and row)
- Renders (headless emulator, demo states): the working notes
