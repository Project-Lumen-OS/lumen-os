# lumen-testkit

Host-test helpers shared by the app suites (plain Java, no android.jar), so each suite stops carrying its own copy of
the same assert helpers: `Check` counts passes and failures, prints `FAIL <what>` for each failure and
`<Suite>: N passed, M failed` at the end, and exits 1 on a failure and also when nothing ran (a suite that runs no
check is red, the lesson of the rc=127 loops). `Check.read`, `Check.count` and `Check.countCode` are the file and
text helpers the static checks use.

`robolectric/` holds the shadows that Robolectric tests share (docs/TESTING.md): `NamedResources` answers for the ids of the
generated `R` classes with their names, `AppTexts` reads the real texts of a `res` folder for it, in the language of the test and
with its aliases, `Legible` finds a text that is cut or a word that is broken in a window that is laid out, `NoVirtualDevices`
lets a window open on Android 14, `AndroidCalls` writes down what an app asks of Android's power and sound, `AppProcess` lets an
app that keeps its state in static fields end and start again in virtual time. A module gets them with
`lumen.resourceNames(...)` in its `test/build.gradle.kts`.

Test code only: no recipe may name it (`module lumen-testkit` would put test code into an APK). A suite's `test/run.sh`
compiles `apps/core/lumen-testkit/src/org/lumen/testkit/Check.java` with its tests.

Users (2026-11-10): LumenEyeGuard (EyeGuardTest), LumenProjector (ProjectorTest, HdmiAudioTest).
