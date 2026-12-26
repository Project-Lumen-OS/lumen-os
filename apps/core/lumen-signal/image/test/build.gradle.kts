// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :lumen-signal-image, the test of the script that asks the HDMI receiver: ./gradlew :lumen-signal-image:check
plugins { id("lumen.shell-test") }

// what the app makes of the answer
dependencies { testImplementation(project(":lumen-signal")) }

scripts.reads("apps/core/lumen-signal/image", "apps/core/lumen-signal/test/fixtures")
