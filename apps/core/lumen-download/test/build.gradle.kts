// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-download host tests (docs/TESTING.md): ./gradlew :lumen-download:check
//   test    JUnit 5 + Truth (test/java): the parallel download against a server that behaves as the releases of GitHub do
// test/support has that server and the one that redirects, for the tests of every app that downloads. The real GitHub: test/bench/run.sh.
plugins { id("lumen.host-test") }

// the module needs no Android at all
lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/download/*.java")
sourceSets.test { java.srcDir("support") }
