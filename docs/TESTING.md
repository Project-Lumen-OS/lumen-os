# Tests

Everything here runs on a computer, without a projector and without an emulator.

| command | what it runs |
|---|---|
| `./gradlew check` | the guards of the tree, the JUnit and Robolectric tests of the modules, and the fast checks of [image-plan](../image-plan/README.md). It needs JDK 21, Git and, for the first run, the network. The tests of the scripts and of our C programs take a C compiler, bison and erofs-utils too, where they are there |
| `./gradlew checkAll` | all of it, with the mutation tests, the planted faults of the scripts and the checks of image-plan that need inputs |

The modules of Lumen Store have their tests in lumen-modules. `./gradlew storeModules` builds and tests the modules with this tree, and asks the menus and the Store rules, when something that they read has changed. It is no part of `check` and needs an Android SDK. It takes `main` of lumen-modules from GitHub, `-PmodulesBranch=<branch>` a branch if there is one, and `-PlumenModules=<checkout>` the last commit of your own checkout.

On 12 cores `check` takes up to ten minutes the first time, `mutants` twenty, and `plantedFaults` longer. After that each of them does again only what a change touches:
half a minute for a word in a document, a few minutes for a class that many apps have.

What this computer lacks for a test is named in a line that begins with `SKIP`, and that test is left out. The container has
everything ([ENVIRONMENT.md](ENVIRONMENT.md)). Outputs go to `build/gradle`, never into a source folder.

How fast a projector starts, what it needs at rest and how smooth it is cannot be tested on a computer. [PERFORMANCE.md](PERFORMANCE.md) has the tool that measures it and compares two images.

## What the tests are for

A test is there for a fault that somebody would meet. These eight are asked on every interface to the hardware, over a vendor that the test plays and by the calls that the stock sends. `LiveMenu` is one set
of questions to the real menu of every model. `HidlLiveMenusTest` (Z9X, RS 20, T10), `AidlLiveMenusTest` (Z9X HB), `Play6LiveMenuTest` and `Mt9681LiveMenusTest` put them.

| fault | on every adapter | beside it |
|---|---|---|
| a setting is lost after an update | `LegacyPrefsTest` and `MigrateTest` for the names of older images, `FormerIdsTest` for the menu | `GamePrefsTest` (both gmpf adapters), `HidlEqualizerTest`, `Play6UpdateTest`, `Mt9681UpdateTest` |
| the vendor refuses a call, loses it or does half of it | `LiveMenu.aWriteThatTheVendorDoesNotTakeIsNotDone` | `HidlCornersTest`, `AidlZoomTest`, `Play6CornersTest`, `GeometryOwedTest`: what was opened is closed, later if not now |
| card, menu and hardware say different things | `LiveMenu.thePictureModeHasOneName`, `LiveMenu.anOpenMenuFollowsTheVendor` | `EyeRowTest`, `PictureTrace` |
| the source changes while something is open | `LiveMenu.anOpenMenuFollowsTheVendor`, `LiveMenu.aChoiceForAnotherInputIsNotDoneOnThisOne`, `GameSessionTest` | `RelinkSession` (gmpf and MT9681; the Play 6 has no relink) |
| a service or the app starts again | `LiveMenu.afterARestartOfTheVendorTheNewValueStandsEverywhere` | `HidlSessionTest`, `AidlSessionTest`, `Play6HandshakeTest`, `VendorEventsTest`, `OwedStoreTest`; `ModuleRestartTest` for a module of the Store |
| an update does not fit what is installed | `ManifestTest` for the names that older images and other apps use, `matrixCheck` for the version codes, `CoreUpdateTest`, `UpdaterTargetsTest` | `:ota-image`, the start of an update and the way back, `:live-installer`, whole installations |
| an image has the wrong contents | `modelRules`, `matrixCheck` and the other checks of image-plan, for every model | `PartsTest`, `StockTablesTest`, `ChipTableTest` |
| a protection does not work | the light: `HidlGuardTest`, `AidlGuardTest`, `Play6GuardTest`, `VendorGuardTest`, `LightGovernorTest`. The eyes: `HidlEyeTest`, `AidlEyeTest`, `Play6EyeTest`, the tests of `eyeguard` | `FinalInstallTest`, `InstallGuardTest`, `CatalogSigTest`, `ImagePolicyTest` for adb |

The JMGO adapter is not in `LiveMenu`, whose vendor is the one of XGIMI. `JmgoLiveMenuTest` asks its finished menu the first questions over its own two services, `DlpPowerTest` and `TvPictureTest` have their calls, with lost and refused ones, and the last three rows hold for its image too.

A new adapter begins with `LiveMenu`: it gives the test a vendor (`LiveMenu.World`), and the questions are there.

A test runs the code. It reads a text only where nothing else can say it: a manifest, an init file, a licence, a call that must never appear. Its head then names the fault. No test asks for the name or the form of a
class, repeats a table, or holds a number that goes up with every model or app.

## Modules with JUnit

| what | where |
|---|---|
| JUnit 5 and Truth, for plain classes | `<module>/test/java` |
| Robolectric, for classes of Android (Android 14, no device) | `<module>/test/robolectric` |
| survivors of the mutation test that no test can kill, each with its proof in one sentence. Without this file none may be left | `<module>/test/pit-equivalents.tsv` |

```sh
./gradlew :lumen-signal:check          # the tests of one module
./gradlew :lumen-signal:test --tests '*SignalTest'     # one class of them, from test/java
./gradlew :hidl-gmpf:robolectricTest --tests '*LentLightTest'     # one class from test/robolectric
./gradlew :lumen-signal:pitest         # its mutation test, the report is in build/gradle/lumen-signal/reports/pitest
./gradlew :lumen-signal:pitCheck       # every survivor is killed or has its proof
./gradlew moduleTests                  # the tests of every module
./gradlew mutants                      # the mutation tests of every module. -Pshard=1/3 is a third of the modules, here and for moduleTests
./gradlew hostTests                    # both
./gradlew affected -Psince=origin/main # which modules a change touches. With the same word moduleTests asks only those
```

The folder of a test says its task: `java` is `test`, `robolectric` is `robolectricTest`, and a [set with stand-ins](#threads-and-time) such as `wire` has a task of its name. With the wrong one Gradle answers
`No tests found for given includes`. What several adapters share, such as `gmpf`, has no project: its tests run in the projects of the adapters, `:hidl-gmpf` and `:aidl-gmpf`.

A module joins by having `test/build.gradle.kts` (`apps/core/<module>/test`, `apps/<app>/test`,
`vendors/<vendor>/modules/<module>/test`, `vendors/<vendor>/hal/<adapter>/test`, `vendors/<vendor>/apps/<app>/test`) with the plugins `lumen.host-test`,
`lumen.pitest` and, for classes of Android, `lumen.robolectric`. Its project is named after the folder of the module.

## Android classes without an Android SDK

The tests of a module are compiled with the whole module and everything that it is made of, against Robolectric's `android-all` jar. What that is stands in the `module.conf` of the module or in the recipe of the
app ([image-plan/README-apps.md](../image-plan/README-apps.md)), and the reader is the one that makes the packages. So most build scripts of tests say nothing about sources. The words of the `lumen` block for the others:

- `lumen.app("LumenProjector", "g0082")`: the module is only a part of this app, and is compiled with all of it, as this model gets it.
- `lumen.with("lumen-report")`: one more module with what it depends on, or a folder such as an optional part.
- `lumen.file("apps/core/lumen-core/src/org/lumen/core/FrameFeed.java")`: a single source, also for another set (`set = "robolectricTest"`).
- `lumen.androidAtRuntime()`: Android 14 for the tests in `test/java` too, whose rules read `org.json`. Without it a rule that calls Android is red there. Stand-ins for a few classes of Android lie in `test/stubs`.

The class `R` is made of the names in the `res` folders of all that, for each package whose `R` somebody names. No resource stands behind an id, because that takes `aapt2` of the SDK: `NamedResources`
(`apps/core/lumen-testkit/robolectric`) answers with the name of the text and with an empty picture. A test names it in `@Config(shadows = NamedResources.class)` and calls `NamedResources.use(R.class)` before
each test. A test that opens a window adds `NoVirtualDevices.class`.

The mutation test leaves out every class that calls Android. What else belongs to another project stands in `excludedClasses` with its reason.

A test class runs on Android 14 without saying so (`robolectric.properties` of the testkit). A class that ran no test at all is an error.

### Threads and time

A test must give the same answer on a computer that is slow or busy.

- The threads of an app with a looper (every `HandlerThread`) stand still in a Robolectric test, from their first message on.
  They work one after the other, in the order in which they were made, when the test says so: `AppProcess.settle()` does what is
  due now, `AppProcess.run(ms, step)` lets time go by, and while the main thread waits for one of them they work too. So after
  `post` nothing has happened yet, and after `settle` everything has. Nothing is needed for that: `HeldThreads` of the testkit
  is in every Robolectric test. `shadowOf(looper).idle()` lets one of them work alone. Do not call Robolectric's `pause()` for them.
- A test over real downloads or sockets calls `AppProcess.threadsRun()` first, and its threads run by themselves.
- A thread without a looper (`new Thread`, an executor) always runs by itself. Wait for its end, or for a task of your own
  behind its last one, never for some milliseconds.
- A class that asks something and gets the answer later is wrong in one order of ten, and a test that answers at once never meets that
  one. `Orders` of the testkit plays a scene once for every order in which its threads can go on, and names the one that breaks
  the rule. The class takes its threads from outside for that (`FeatureStore.Threads`, `FeatureStoreOrdersTest`).
- Real time is only a limit that ends a hang: a minute, not a second. Ask whether something has happened, not how fast. A budget
  counts the work of the thread (`ThreadMXBean.getCurrentThreadCpuTime`), not the time on the clock.
- A test that hangs ends after five minutes. JUnit 5 ends it alone. For Robolectric `Hangs` of the testkit ends the JVM, and its
  `FAIL a test hangs` names the test and the place where each thread waits. The task fails, with `--continue` the others go on.

A test stands in only for what is outside of the app: the device, a server, Android's answer to an install. It never holds
a copy of the app's code.

Tests that need hand-made stand-ins for classes of Android, because they play a whole world on virtual time or draw into a picture, get a set of
their own: `lumen.stubs("pairing", "pairing", files…)` takes the stand-ins out of `test/pairing/stubs`, the JUnit 5 tests out of
`test/pairing/java`, and makes the task `pairingTest`, a part of `check`. The other tests of the module do not see them
(`apps/core/lumen-remote/test/build.gradle.kts`).

A test that asks something of every model reads what `lumen.models()` makes: the finished menu of each and `recipes.tsv`, its recipes, from the
program that makes the packages.

## Scripts of a projector, and our C programs

A script that init starts on a projector stays a script. Its tests are JUnit 5 in Kotlin, in the folder `test` beside it, which is a project of its own with the plugin `lumen.shell-test`:
`platform/image/test` is `:platform-image`, `vendors/xgimi/image/test` is `:xgimi-image`. Its build script names the files that the tests open.

`:shell-testkit` (`tools/shell-testkit`) gives them a `Projector`: a folder as its root with the files that the test writes, the properties, and a function of the test for each program that a
computer does not have or must not run, such as `insmod`, `mount` or `pm`. It has every call in its order. Time stands still but for the sleeps of the script, which take none. A script that goes on for ever
sleeps until the test lets time go by. `Rc` reads an .rc file and `Init` does what it says, so a test can ask what a projector does at a start, or whether a request is lost that comes while its service
ends. The scripts run with `mksh`, the shell of Android, if this computer has it, and else with `sh`.

```sh
./gradlew :platform-image:check        # the tests of one folder
./gradlew plantedFaults                # breaks the scripts and the C programs on purpose, and asks whether their tests see it
./gradlew plantedFaults -Ponly=lumen_kmod
```

`tools/shell-testkit/faults.txt` has the planted faults, each with the text that goes and the one that comes in its place. A rule that must not get lost has its fault there.

The AirPlay server is C and C++ of others with our patches. `NativeServerTest` of `:airplay` compiles it for this computer out of the sources that the app is made of, which the build brings by itself, and
the programs in `apps/airplay/test/native` talk to it as a sender in the network does. The address sanitizer is on, so a read behind the end of a request is a failure.

## Scripts

Lumen OS is built, checked and released with Gradle and Kotlin. A script is only where nothing else can be: what runs on the projector (the folders `image`), what runs before Gradle does (`image-plan/ci`, `tools/container`), and what calls
make, clang or the build of Android. `./gradlew :kt:guardScripts`, a part of `guards`, refuses any other one and names its places. A tool for a developer is a command of [tools/kt](../tools/kt/kt), a step of the build is a task.

## Files that a program makes

The theme, the tables of the remotes, the codes of the vendor HALs, the keyboard layouts and the HDMI-CEC settings are made by programs and committed. `./gradlew guardGenerated`, a part of
`guards`, compares each of them and names the task that writes it anew, such as `./gradlew generateRemotes`. The programs are in `tools/generate`, one package and one task for each subject.
The texts of the apps are asked by `./gradlew :kt:guardTexts`, see [lumen-common-strings](../apps/core/lumen-common-strings/README.md). It also asks whether every file, folder, link and Gradle
task that a document or a comment of the tree names is there (`Documents.kt` in `tools/kt`). A path that a document only invents gets a row `example` in `tools/i18n/rules.tsv`.

## The checks of image-plan

They ask the tables of all models, the rules of an image and the programs that build it, with small neutral files. `check`
has all of them that need nothing from outside. Lines that begin with `FAILED`, `REFUSED` or `BLOCKED` in a green build are planted
faults: the suite asks whether each of them is found.

```sh
./gradlew :image-plan:check                            # all of these
./gradlew :image-plan:matrixCheck                      # the tables of every model and stock, some seconds
./gradlew :image-plan:layerPlanTest                    # one suite
./gradlew :image-plan:matrixTest -PmatrixCase=<case>   # one case of a suite
```

`:image-plan:checkAll` runs the ones that need an input too, and ends with a line for each that it could not run, with
the property that would give it the input. One of them is `-PtestLibraries=<directory>` with `junit-4.13.2.jar` and
`hamcrest-core-1.3.jar` from Maven Central.

### Adding a suite of image-plan

A suite says once, where it is registered, what it is: `packagingCheck` and `adapterCheck` do it by themselves, any other script with
`suites.add(name, KIND, start classes)` before `image-plan/gradle/source-checks.gradle.kts` is applied. What `checkAll` asks follows from that, and `suiteBook`, a part of `check`,
holds the book to the tasks. What a suite reads is declared as inputs of its task and nowhere else: Gradle decides by them when it runs again, and a `SuiteRun` does not even
see any other file of the module. A suite about packaging is given `teachingRegistry`, or `teachingDirectory` if it goes through the packages of the apps, and reads [the teaching tables](../image-plan/src/test/fixtures/registry/README.md).
`projectDir` stands for the real tables and belongs to a suite about the models alone. A check that is no suite says why with `suites.apart`. A task counts as a check by its type, by its name or by its main class, if that lies
among the test sources.

An input from outside gets its line in `IsolatedInputs.kt`, with the form of its value, and is read with `isolated("name")` while the task
is configured. A task that goes on without it says there what it leaves out then, `isolated("name", without = "...")`, and `checkAll` repeats it. `isolatedReaders` prints who reads which one, and refuses an input that no task of a complete run asks for.

## Libraries

They come from Maven Central, androidx.test from the Maven repository of Google, and one plugin from the plugin portal of
Gradle. Every file is checked against `gradle/verification-metadata.xml`, and the Gradle distribution against
`gradle/wrapper/gradle-wrapper.properties`. Versions are in `gradle/libs.versions.toml`. After a change renew the digests with
`./gradlew --write-verification-metadata sha256 check pitest` and look at the difference. Without network see
[ENVIRONMENT.md](ENVIRONMENT.md#without-network).

## On GitHub

[CI.md](CI.md#what-a-pull-request-runs) says what a pull request and `main` are asked. There a test that lacks a program of the computer is an error (`-PtestsComplete=true`). The reports of the tests are attached to the run.
