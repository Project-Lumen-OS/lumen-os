# lumen-testkit

Host-test helpers that several modules share. `src` has `Recorded` for plain Java: it compares a text with the one that lies beside the tests
(the menu of every model, a walk with the remote through Lumen Home and through Files). `Orders` plays a scene with several threads once for
every order in which they can go on, for a class whose answers come later (docs/TESTING.md, "Threads and time"). A module has both with
`sourceSets["test"].java.srcDir(lumen.core("lumen-testkit").resolve("src"))`.

`robolectric/` holds the shadows that Robolectric tests share (docs/TESTING.md): `NamedResources` answers for the ids of the
generated `R` classes with their names, and with a picture that the test gives (`NamedResources.picture`), `AppTexts` reads the
real texts of a `res` folder for it, in the language of the test and with its aliases, `Legible` finds a text that is cut or a word that is broken in a window that is laid out, `NoVirtualDevices`
lets a window open on Android 14, `RealFocus` lets an activity say which view has the focus, `AndroidCalls` writes down what an app asks of Android's power and sound, `Disk` is
the disk under its preferences, which can be full, answer late or lose its power, `AppProcess` lets an
app that keeps its state in static fields end and start again in virtual time, `HeldThreads`, which every Robolectric test has, holds the threads of
the app until the test lets them work (docs/TESTING.md, "Threads and time"), `Hangs` ends the JVM of a test that hangs and says where, `FakeCore` is Lumen Core as a Store module reaches it, `FakeAudio` the sound system of Android 14, `FakeCec` the HDMI-CEC service, `FakeInputs` Android's list of TV inputs over the devices of a vendor, `LateTvProvider` the TV provider while its process is not there yet, and `FakePorts` the HDMI app with its ports as every app reaches
them, `PrefsDisk` the disk under the preferences of an app, which can refuse and of which a power cut leaves what lies on it, `FakeKeystore` an
AndroidKeyStore that can refuse too, `FakeLock` the door of the child lock with an answer that the test gives, `WordParcel` a parcel whose floats and texts can be read as the 32-bit words of a call. A module has them with
the plugin `lumen.robolectric`.

Test code only: no recipe may name it (`module lumen-testkit` would put test code into an APK).
