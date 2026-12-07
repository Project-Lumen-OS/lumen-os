// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Home host tests on Gradle (docs/repo/TESTING.md), so far the photo screensavers (org.lumen.home.photos):
//   ./gradlew :LumenHome:check     JUnit 5 + Truth: PhotosTest (Photos: index, store, Ken Burns, USB pick, setup
//                                  screen), GalleryTest (Gallery: Unsplash, Wikimedia Commons, the daily refresh)
//   ./gradlew :LumenHome:pitest    the mutation score of org.lumen.home.photos
// Home's other suites still run from tools/run_tests.sh (their own run.sh scripts), which also runs this module.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

val src = lumen.moduleDir.resolve("src")
val ui = lumen.core("lumen-ui").resolve("src")

// the plain classes the tests run against (no Android SDK): the photo screensavers' models and the JSON reader
sourceSets.main {
    java {
        srcDirs(src, ui)
        include(listOf("PhotoIndex", "PhotoMix", "PhotoStore", "KenBurns", "PhotoSize", "UsbPick", "PhotoView", "Http", "GalleryArt",
            "Unsplash", "Commons", "GalleryConfig", "GalleryRefresh").map { "org/lumen/home/photos/$it.java" })
        include("org/lumen/home/model/Json.java")
        include("org/lumen/ui/Grid.java", "org/lumen/ui/theme/Theme*.java", "org/lumen/ui/theme/TextStyle.java")
    }
}

pitest {
    targetClasses = setOf("org.lumen.home.photos.*")
}
