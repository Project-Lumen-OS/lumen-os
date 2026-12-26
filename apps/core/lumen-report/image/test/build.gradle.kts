// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :lumen-report-image, the tests of the script that collects the logs of a problem report and keeps those of the last starts: ./gradlew :lumen-report-image:check
plugins { id("lumen.shell-test") }

scripts.reads("apps/core/lumen-report/image")
