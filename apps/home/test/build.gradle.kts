// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Home host tests on Gradle (docs/TESTING.md):
//   ./gradlew :home:check     test: the rules in plain Java (rows, focus, layouts, the hero, what to watch, the weather, the
//                                  sky, the photo screensavers, the requests under "No contact with Lumen servers");
//                                  robolectricTest: what needs Android (the input chips, also over the HDMI app that the menu asks, the pictures of a program, the labels
//                                  in every language, Google Play without an account, the keys while Lumen OS is installed);
//                                  HomeWalkTest: walks with the remote through every page, recorded/ has what each key does
//   ./gradlew :home:pitest    the mutation score of org.lumen.home.photos
// The key walk on an emulator: test/ui/run.sh.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val download = lumen.core("lumen-download")
fun home(folder: String, vararg classes: String) = classes.map { "org/lumen/home/$folder/$it.java" }.toTypedArray()

// the plain classes the tests run against (no Android SDK)
lumen.classes("main", listOf(src, download.resolve("src")) + listOf("lumen-ui", "lumen-privacy").map { lumen.core(it).resolve("src") },
    "org/lumen/home/model/*.java",
    *home("photos", "PhotoIndex", "PhotoMix", "PhotoStore", "KenBurns", "PhotoSize", "UsbPick", "PhotoView", "Http", "UrlHttp", "GalleryArt",
        "Unsplash", "Commons", "GalleryConfig", "GalleryRefresh"),
    *home("watch", "WatchApps", "WatchPick", "Showcase", "Region"),
    *home("weather", "CitySearch", "WeatherDue"),
    *home("search", "Relevance"),
    *home("sky", "SkyLook", "SkyMotion"),
    *home("img", "ArtDownload"),
    "org/lumen/ui/FocusRing.java", "org/lumen/privacy/LumenServers.java", "org/lumen/ui/theme/Theme*.java")

// the server of the shared download that leads a request astray
sourceSets.test { java.srcDir(download.resolve("test/support")) }

tasks.test {
    lumen.readsTree(this, "apps/home/res", "apps/home/assets", "apps/home/AndroidManifest.xml")
}

pitest {
    targetClasses = setOf("org.lumen.home.photos.*")
    excludedClasses = setOf("org.lumen.home.photos.UrlHttp*")     // connections and their time limits: UrlHttpGateTest has what can be seen
}

// what the app is put together from (app.layers)
val modules = listOf("lumen-common-strings", "lumen-icons", "lumen-ui", "lumen-system", "lumen-hdmiports", "lumen-parental", "lumen-privacy", "lumen-download",
    "lumen-voice").map(lumen::core)
val res = (modules + lumen.moduleDir).map { it.resolve("res") }.filter { it.isDirectory }.toTypedArray()
lumen.androidClasses((modules + lumen.moduleDir).map { it.resolve("src") }, "org/lumen/home/**/*.java")
file("../R_EXTRA_PACKAGES").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.plus("org.lumen.home").forEach { lumen.resourceNames(it, *res) }

sourceSets["robolectricTest"].java.srcDir(lumen.core("lumen-testkit").resolve("src"))
tasks.named<Test>("robolectricTest") {
    lumen.readsTree(this, "apps/core/lumen-common-strings/res", "vendors/xgimi/apps/live-installer/res", "apps/core/lumen-ui/assets/fonts/InterVariable.ttf", "apps/home/assets", "apps/home/res", "apps/home/test/recorded")
    systemProperty("lumen.recorded", layout.buildDirectory.dir("recorded").get().asFile.relativeTo(rootDir).path)
}
