// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Home host tests on Gradle (docs/TESTING.md):
//   ./gradlew :home:check     test: the rules in plain Java (rows, focus, layouts, the hero, what to watch, the weather, the
//                                  sky, the photo screensavers, the requests under "No contact with Lumen servers");
//                                  robolectricTest: what needs Android (the input chips, also over the HDMI app that the menu asks, the pictures of a program, the labels
//                                  in every language, Google Play without an account, the keys while Lumen OS is installed, an input right after the start);
//                                  ChildLockTest: the child lock and every way to an app or an input;
//                                  HomeWalkTest: walks with the remote through every page, recorded/ has what each key does
//   ./gradlew :home:pitest    the mutation score of org.lumen.home.photos
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

// the server of the shared download that leads a request astray
sourceSets.test { java.srcDir(lumen.core("lumen-download").resolve("test/support")) }

tasks.test {
    lumen.readsTree(this, "apps/home/res", "apps/home/assets", "apps/home/AndroidManifest.xml")
}

sourceSets["robolectricTest"].java.srcDir(lumen.core("lumen-testkit").resolve("src"))

tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "apps/core/lumen-common-strings/res", "vendors/xgimi/apps/live-installer/res", "apps/core/lumen-ui/assets/fonts/InterVariable.ttf", "apps/home/assets", "apps/home/res", "apps/home/test/recorded")
    systemProperty("lumen.recorded", layout.buildDirectory.dir("recorded").get().asFile.relativeTo(rootDir).path)
}

pitest {
    targetClasses = setOf("org.lumen.home.photos.*")
    // connections and their time limits: UrlHttpGateTest has what can be seen. And the two screensavers, which are Android's
    excludedClasses = setOf("org.lumen.home.photos.UrlHttp*", "org.lumen.home.photos.*DreamService*")
}
