// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Host tests of lumen-panel on Gradle (docs/TESTING.md): ./gradlew :lumen-panel:check
//   KeyToolsTest: who gets the menu key while a tool is in front; ListStepTest: one step through the options of a row
plugins { id("lumen.host-test") }

// its windows are those of the projector app
lumen.app("LumenProjector", "g0082")
