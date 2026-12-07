#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# jmgo-shark host tests: bash vendors/jmgo/modules/jmgo-shark/test/run.sh  (= ./gradlew :jmgo-shark:check,
# test/build.gradle.kts): DlpPowerTest (the stock JMGO sleep / wake light sequence, call by call), SharkCallTest (the
# allow list and the HIDL codes against vendors/jmgo/hal-tables/shark), SharkHidl compiled against Android 14.
# Mutation score: ./gradlew :jmgo-shark:pitest.
set -eu
exec bash "$(cd "$(dirname "$0")/../../../../.." && pwd)/tools/gradle/run_module.sh" jmgo-shark "$@"
