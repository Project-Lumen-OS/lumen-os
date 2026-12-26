// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// xgimi-serial host tests (docs/TESTING.md): ./gradlew :xgimi-serial:check
//   test   SerialCommandTest (test/java): the commands as the vendor hands them on, and the address of a projector on a line of several
// The page and what a command writes need the menu of an app: SerialPageTest and SerialConsoleTest of :mt9681-aidl, HidlSerialTest of :hidl-gmpf.
plugins { id("lumen.host-test") }

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/xgimi/serial/SerialCommand.java", "org/lumen/xgimi/serial/SerialId.java")
