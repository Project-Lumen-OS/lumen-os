// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-module-web host tests (docs/TESTING.md): ./gradlew :lumen-module-web:check
//   test    JUnit 5 + Truth (test/java): the files of a module's page, tricks with a path, the token, pairing, the headers, also
//           through a real socket of lumen-netapi's server
plugins { id("lumen.host-test") }

lumen.classes("main", listOf("lumen-module-web", "lumen-netapi", "lumen-control", "lumen-module-api").map { lumen.core(it).resolve("src") },
    "org/lumen/moduleweb/WebAccess.java", "org/lumen/netapi/HttpServer.java", "org/lumen/netapi/Pairing.java")
