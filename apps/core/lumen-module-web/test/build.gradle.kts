// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-module-web host tests (docs/TESTING.md): ./gradlew :lumen-module-web:check
//   test    JUnit 5 + Truth (test/java): the files of a module's page, tricks with a path, the token, pairing, the headers, also
//           through a real socket of lumen-netapi's server
//   robolectricTest  WebPageTest (test/robolectric): the service and the screen of a module over a Core that the test plays. No app
//           of this repository has them, the modules of lumen-modules take their sources
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

val src = listOf("lumen-module-web", "lumen-netapi", "lumen-control", "lumen-json", "lumen-module-api", "lumen-qr", "lumen-ui").map { lumen.core(it).resolve("src") }
lumen.classes("main", src,
    "org/lumen/moduleweb/WebAccess.java", "org/lumen/netapi/HttpServer.java", "org/lumen/netapi/Pairing.java")

lumen.androidClasses(src, "org/lumen/moduleweb/android/*.java")
lumen.resourceNames("org.lumen.ui", lumen.core("lumen-ui").resolve("res"), lumen.moduleDir.resolve("res"))
tasks.named<Test>("robolectricTest") { lumen.fileProperty(this, "web.res", lumen.moduleDir.resolve("res")) }
