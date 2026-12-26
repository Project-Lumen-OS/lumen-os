// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-wallcolor host tests (docs/TESTING.md): ./gradlew :lumen-wallcolor:check
//   test             JUnit 5 + Truth (test/java): the vendor's messages, the flow of the stock, the pattern, the data of a model, the log
//   robolectricTest  WallColorTextsTest: a text for every message
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

// its windows are windows of the projector app
lumen.app("LumenProjector", "g0082")
