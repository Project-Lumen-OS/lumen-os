# apps/eyeguard: the eye-protection fail-safe (generic half of LumenEyeGuard)

The app `org.lumen.x50.eyeguard` (APK LumenEyeGuard, installed as `/system/app/LumenEyeGuard/LumenEyeGuard.apk` on the MT9681
family: X50 Ultra and Ultra Max, TITAN, RS30) covers the picture when the projector's human detection is not running,
so nobody looks into the light unprotected. This folder holds the part that does not depend on how a vendor reports
its detection:

- `AndroidManifest.xml`, `res/` (texts in every locale): the app, its cover and notice windows, the boot receiver;
- `Cover`, `CoverActivity`, `CoverCard`: the blank, the app's own black full-screen window and its one card;
- `Notice`, `NoticeActivity`, `GuardNotice`: what the user is told, and the dialog when the cover itself fails;
- `Guard`, `ArmState`, `Enforce`, `EnforceResult`: the blank episode (cover on, put back, ended after two good checks)
  and the fail-safe action;
- `Fit`, `ForeignBlank`: an image of the family on another model keeps the cover up;
- `LogPace`, `BootReceiver`.

The XGIMI half (boot handshake, detector service, the user's switch read from the vendor, the HAL transport and its
code table, the app entry and watch loop) is `vendors/xgimi/apps/eyeguard` (README there, with the full behaviour and
the stock evidence). The recipe `vendors/xgimi/platforms/mt9681/app/LumenEyeGuard.layers` layers both halves and the shared
modules lumen-ui and lumen-hal; both keep the package path `org/lumen/x50/eyeguard`, so the APK is byte for byte the
one built from the single folder before (arch-cleanup 4e). Tests: `./gradlew :eyeguard:check` (the cover's window,
Robolectric) and `sh vendors/xgimi/apps/eyeguard/test/run.sh [APK]` with its `mutate.sh`.
