// SPDX-License-Identifier: GPL-2.0
// :xgimi-lumen-port, the test of the picture binding of the Lumen kernel hub for the MT9681: ./gradlew :xgimi-lumen-port:check
plugins { id("lumen.shell-test") }

scripts.reads("platform/kernel/lumen_port", "vendors/xgimi/kernel/lumen_port")
