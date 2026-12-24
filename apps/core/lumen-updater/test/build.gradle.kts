// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-updater host tests on Gradle (docs/TESTING.md): ./gradlew :lumen-updater:check
//   test   JUnit 5 + Truth: UpdaterTextsTest, the translations of its texts (res/)
// Its rules and jobs still run from test/run.sh.
plugins {
    id("lumen.host-test")
}

tasks.test {
    lumen.readsTree(this, "apps/core/lumen-updater/res", "apps/core/lumen-common-strings/res")
}
