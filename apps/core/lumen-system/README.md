# lumen-system

The Android settings screens every Lumen app opens, in one place:

- `SettingsPage`: the screens (`BLUETOOTH` = Remotes & Accessories, `NETWORK` = Wi-Fi);
- `SystemIntent.chain(page)`: the ways to open a page, best first, the settings root last. LineageOS 21 TvSettings
  has no `android.settings.BLUETOOTH_SETTINGS` activity, so Bluetooth first opens the Remotes & Accessories slice of
  TvSettings (`android.settings.SLICE_SETTINGS` with `slice_uri`);
- `SystemPages.open(context, page)`: starts the first way some app handles, goes on when a way is missing or
  refuses, false when none starts (the caller shows its note).
- `KeyTone`: Android's key sounds (Settings.System `sound_effects_enabled`), the stock sound page's key tone switch;
- `ColourVision`: Android's colour correction (Settings.Secure `accessibility_display_daltonizer_enabled` and
  `accessibility_display_daltonizer`), the stock General page's colour vision row: off or one of the stock filters
  gray (0), red/green (11), green/red (12), blue/yellow (13). The stock strength slider writes
  `accessibility_display_daltonizer_saturation_level`, which the Android 14 ColorDisplayService never reads: no row.
- `AnimationSpeed`: the General row Animation speed, Android's three animation scales of the developer options
  (Settings.Global `window_animation_scale`, `transition_animation_scale`, `animator_duration_scale`) as one choice:
  normal 1x (Android's default), fast 0.5x, off 0; scales set apart elsewhere read as no choice.

- `Hotspot` + `HotspotRules` + `HotspotProblem`: the stock Wireless Hotspot (newsettings wifiap) on Android's own
  hotspot (TetheringManager start / stop WIFI, WifiManager SoftAp configuration, WPA2 as stock). `supported(c, iface)`
  is true only where Android tethers the model's vendor AP interface (menu.json `network.hotspot` `iface`, ap0), so an
  image that kept the emulator tether overlay or a chip without a hotspot shows no hotspot rows. Name 1..32 UTF-8
  bytes, password 8..63 printable ASCII, the first configuration is kept as the reset target (Android's made-up
  `AndroidAP_nnnn` becomes `Lumen <model>` with a new 8 character password), a running hotspot stops and starts again
  after a new name or password (stock setWifiApConfig). Every Android call catches what Android throws.

- `GeoIp`: the place and the time zone of the network address, asked of three public services one after the other
  (docs/privacy/endpoints.tsv). Home's weather and the time zone step of the first start use it.
- `FirstSetup.done(context)`: the first setup is over (both flags of Android that Lumen Setup writes at its end; a missing one
  says no). The only place that reads them: keys, tiles, rows, HDMI switches, the sleep, statistics and reports all ask it, never an
  adapter of a projector. `SetupWizard` is the other side: is the wizard still on, the one way to end the setup (written and read back) and to turn it off.
- `HomeApp`: the two home screens, Lumen Home and Android TV's, which of them are installed and which one the user chose. The projector
  app switches them (`LauncherSwitcher`).
- `FinalInstall.writes(props)`: the installer of Lumen OS Live writes right now, so Lumen Home and the projector app take no key. The
  installer says it with the same names.
- `Reboot.now(context, reason)`: every restart with a reason, because the boot loader of some models takes only reasons that begin with a word of its own
  (`ro.lumen.restart_word`). `Reboot.requested()` is the reason of the shutdown that goes on, without that word.
- `ServingApps.packages(context)`: the keyboards, accessibility services, notification listeners, screensavers, speech services and the assistant that are set now.
  "Free up memory" of Home and "Close all" of the recent apps never close them.
- `ServiceDump.read(service, args)`: what a service of Android prints for `dumpsys`, for the few things that stand nowhere else: the history of HDMI-CEC, and the sizes of the apps
  for the capability `system` of Lumen Core. Off the main thread, two seconds at the most.
- `RemovableVolumes.roots(context)`: the USB sticks and memory cards that can be read now. The updater and the Store look there for their files.
- `ProjectorApp`: the requests of the other Lumen apps to the projector app: `show(context, place)` opens the menu at a
  place, `source(context)` is the Source key, `send(context, intent)` any other request, `answers(context, action)` whether
  there is somebody to ask. Android says which app of the image has a receiver for the action, so no app lists models or
  packages. An app that asks holds the permission of the request and names `org.lumen.projector.action.SHOW_PANEL` in the
  `<queries>` of its manifest. Tests: `./gradlew :lumen-system:check`; the manifests of all sides are held together by
  `ManifestTest` of apps/LumenProjector/test.

A source module ([README-apps.md](../../../image-plan/README-apps.md)): an app names it in its recipe with `module lumen-system`. Users: the shared
projector menu (`apps/core/lumen-menu`, its tiles; every recipe with `module lumen-menu` names this module too), the first
start, Home, the Store, the updater and the HDMI app. Tests: `./gradlew :lumen-system:check`.
