# lumen-eye

What Lumen OS shows while eye protection hides the picture, the same on every model where Lumen draws it: a black screen, a
disc with an eye, a title, one text and, where keys do something, a hint at the bottom (`org.lumen.eye.EyeMaskView`). The
layout is the stock card of the multi-point sensor, in the design px of a 1920 wide screen, so it is the same on 1080p and 4K.

The view only shows. It takes no key, knows no vendor call and no model. Who puts it on the screen, and when it goes, is:

| app | models | window | hint |
|---|---|---|---|
| LumenProjector `eye/EyeGuard` | Z9X, HB, Play 6, RS 20, T10 | overlay, as long as `eye/EyeRequest` says that the vendor asks for it | Back or OK, gear (`eye/EyeKeys`: on the HB one press of it also turns protection off) |
| LumenEyeGuard `PersonActivity` | RS30 line | translucent activity, while `sys.lumen.eyecard` is `1` or `mask` | none: only the vendor gives the light back |
| LumenEyeGuard `CoverActivity` | X50, TITAN, RS30 line, MIRA, AURA | opaque activity, while protection should run and does not | none |

The vendor asks in one of two ways, and one reader hears both (`vendors/xgimi/image/nui_fifo.sh`). Most detectors turn the light
down by themselves and want a card. The RS 20 leaves its light on and wants a silhouette of the person: there this window is the
protection, so it hides the whole picture, and it also comes while the reader is dead. The T10 has a camera besides the sensor. In the
dark that camera cannot see whether somebody is still there, so its window is grey, as the second card of the stock.

`res/values*/lumen_eye_strings.xml` has the text for somebody in front of the lens. The other texts belong to the apps. A text
is never cut: the reasons of LumenEyeGuard are longer than that one.

Use: `module lumen-eye` in the recipe. Tests: `./gradlew :lumen-eye:check` (the window in every language on both screens).
