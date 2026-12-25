# apps/eyeguard: the eye-protection fail-safe (generic half of LumenEyeGuard)

The app `org.lumen.x50.eyeguard` (APK LumenEyeGuard, installed as `/system/app/LumenEyeGuard/LumenEyeGuard.apk` on the MT9681
family: X50 Ultra and Ultra Max, TITAN, RS30) covers the picture when the projector's human detection is not running,
so nobody looks into the light unprotected. This folder holds the part that does not depend on how a vendor reports
its detection:

- `AndroidManifest.xml`, `res/` (texts in every locale): the app, its windows, the boot receiver;
- `Cover`, `CoverState`: the one owner of what is held over the picture: nothing, the window for a person near the lens
  (PERSON) or the blank (BLANK, which wins);
- `CoverWindow` with `CoverActivity` (the blank, opaque: Android stops the app below) and `PersonActivity` (translucent, so
  the app below keeps running and an HDMI input keeps its signal): both show the eye protection window of Lumen OS
  (`apps/core/lumen-eye`), and each closes itself when `Cover` does not want it, however late Android starts it;
- `Notice`, `NoticeActivity`, `GuardNotice`: what the user is told, and the dialog when the cover itself fails;
- `Guard`, `ArmState`, `Enforce`, `EnforceResult`: the blank episode (cover on, put back, ended after two good checks)
  and the fail-safe action;
- `Fit`, `ForeignBlank`: an image of the family on another model keeps the cover up;
- `LogPace`, `BootReceiver`.

The XGIMI half (boot handshake, detector service, the user's switch read from the vendor, the HAL transport and its
code table, the app entry and watch loop) is `vendors/xgimi/apps/eyeguard` (README there, with the full behaviour and
the stock evidence). The recipe `vendors/xgimi/platforms/mt9681/app/LumenEyeGuard.layers` layers both halves and the shared
modules lumen-ui, lumen-eye and lumen-hal; both keep the package path `org/lumen/x50/eyeguard`. Tests:
`./gradlew :eyeguard:check` for both halves: the rules in plain Java, the windows, the notices in every language, and the whole app
with a vendor service on an X50 Ultra and on an RS30. `./gradlew :eyeguard:pitCheck` breaks the rules on purpose.
