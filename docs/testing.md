# Host tests

Lumen OS tests its Java code on a computer, without a projector or an emulator. Gradle builds and runs these tests;
no release gate reads anything Gradle writes.

| what | where |
|---|---|
| JUnit 5 + Truth tests of a module's plain classes | `<module>/test/java` |
| Robolectric tests of its Android classes (Android 14, no device) | `<module>/test/robolectric` |
| checks that read files (Python, shell) | `<module>/test/*.py`, `*.sh`, run by the module's `check` task |
| mutation testing (PIT) | `./gradlew :<module>:pitest` |
| surviving mutants no test can kill, each with its proof | `<module>/test/pit-equivalents.tsv` |

A module joins the build by having `test/build.gradle.kts` (`apps/core/<module>/test`, `apps/<App>/test`); the Gradle
project is named after the module folder (`:lumen-signal`). Modules not converted yet keep their `test/run.sh`.

## Run

Needs JDK 17 or newer (`JAVA_HOME`), Python 3 and network on the first run. No Android SDK.

```sh
./gradlew :lumen-signal:check          # unit tests, Robolectric tests, script checks
./gradlew :lumen-signal:pitest         # PIT; report in build/gradle/lumen-signal/reports/pitest/
./gradlew :lumen-signal:pitCheck       # every surviving mutant killed or proven equivalent (test/pit-equivalents.tsv)
./gradlew --continue hostTests         # what CI runs: check + pitest + pitCheck of every module
```

Outputs go to `build/gradle/<module>/`, never into a source folder. A failed test prints
`FAIL Class.method: message`.

## Dependencies

Every library comes from Maven Central (androidx.test from Google's Maven, gradle-pitest-plugin from the Gradle
plugin portal) and every downloaded file is checked
against `gradle/verification-metadata.xml` (sha256): a file with another checksum stops the build. Android classes
compile against Robolectric's `android-all` jar of Android 14, also a verified Maven artifact, so no Android SDK and no
framework build is needed. The Gradle wrapper's distribution is pinned by sha256 in
`gradle/wrapper/gradle-wrapper.properties`. Versions live in `gradle/libs.versions.toml`; after a change, refresh the
checksums with `./gradlew --write-verification-metadata sha256 check pitest` and review the diff.

A host may keep a local Maven mirror of exactly the verified files (`tools/gradle/mirror.py`, `~/lumen-maven` or
`LUMEN_MAVEN`): the build reads it first and runs offline. It is a cache only; the build never needs it.

## CI

`.github/workflows/host-tests.yml` runs `./gradlew --continue hostTests` on a GitHub-hosted Ubuntu runner for every
push and pull request: `check` and `pitest` of every module on Gradle, then `pitCheck` (`pit_report.py --check`) for
each module with a `pit-equivalents.tsv` (red on a surviving mutant that is neither killed nor proven equivalent, or on
a stale row).
The JUnit, Robolectric and PIT reports are attached to the run. The job uses no secret and reads nothing outside the
repository.

## Converting a module

1. `test/build.gradle.kts` with the plugins `lumen.host-test` (JUnit 5 + Truth), `lumen.pitest` and, for Android
   classes, `lumen.robolectric`; the module's classes picked by `sourceSets.main { java { srcDirs(...); include(...) } }`.
2. `python3 tools/gradle/legacy2junit.py` turns a `main()` test harness into a JUnit 5 class;
   `python3 tools/gradle/assert_parity.py` proves that no assertion was dropped, changed or run fewer times.
3. `test/run.sh` becomes a thin wrapper of `tools/gradle/run_module.sh <module>` (it runs `./gradlew :<module>:check`
   and keeps the old last line `ok   <module>: all green` / `FAIL <module>`).
4. PIT: every surviving mutant gets a JUnit test that kills it or a row with its proof in `test/pit-equivalents.tsv`.
