// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :gmsprops, the tests of the Google sign-in helper: ./gradlew :gmsprops:check
plugins { id("lumen.shell-test") }

scripts.reads("lineage/gmsprops", "devices/_image/gmsprops")
