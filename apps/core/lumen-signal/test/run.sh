#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-signal host tests: bash apps/core/lumen-signal/test/run.sh  (= ./gradlew :lumen-signal:check, test/build.gradle.kts)
#  1. JUnit 5 + Truth (test/java): SignalTest: formatting (3840×2160 @ 60 Hz), judder line, the button's states, the HAL
#     budget, row hiding, items, the place (title safe, below the header, smaller than before), light and dark from the
#     Lumen 2.0 palette; OkHoldTest: holding OK on a card (a short press passes once and unchanged, a held one opens
#     the panel, timing edges, the full panel's own OK, nothing taken without a card), PanelToggle open and fold;
#  2. Robolectric (test/robolectric): PanelMotion's grow and fold on a real View tree, HomeScreen's task list rule;
#  3. check_signal.py: texts in English and Russian, per-model data (signal.tsv), recipes, readers without banned calls;
#  4. hdmirx_bridge_test.sh + HdmiRxTest + check_hdmirx.py: the HDMI receiver bridge on a fake root with the real Z9X
#     and Z9X HB captures, the parser, the refresh and stale rules, the pinned card, and that the bridge only ever reads
#     the node or writes "help".
# Mutation score: ./gradlew :lumen-signal:pitest. The hand-written mutants (mutate_keys.py, mutate_sheet.py) still run
# this script on their scratch trees.
set -eu
exec bash "$(cd "$(dirname "$0")/../../../.." && pwd)/tools/gradle/run_module.sh" lumen-signal "$@"
