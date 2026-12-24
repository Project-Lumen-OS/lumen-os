#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# run_module.sh MODULE [GRADLE ARGS]: the test/run.sh of a module that moved to the Gradle test build
#. Runs ./gradlew :MODULE:check (JUnit 5 tests, Robolectric tests, the module's script checks)
# from any checkout: dependencies from the local Maven mirror (~/lumen-maven, or LUMEN_MAVEN) when the host has one,
# else from Maven Central, every file checked against gradle/verification-metadata.xml.
#   a checkout: outputs in its build/gradle and .gradle (git ignores both, no gate reads them), so a second run of an
#     unchanged module is up to date in seconds;
#   a scratch tree under TMPDIR (the old mutators copy the tree there for each mutant): outputs in a temp folder
#     removed at the end, as the old javac runs did; the build cache (~/.gradle/caches/build-cache-1) still serves
#     what the mutant did not change.
# The Gradle daemon goes after 10 idle minutes. Last line "ok   MODULE: all green" or "FAIL MODULE"
# (the runner of the suites reads it), exit 0 green, 1 red.
set -eu
G=$(cd "$(dirname "$0")/../.." && pwd -P)
M=${1:?usage: run_module.sh MODULE [gradle args]}
shift
. "$(dirname "$0")/env.sh"   # JAVA_HOME, GRADLE_USER_HOME, TMPDIR, OFF
TMP=$(cd "${TMPDIR:-/tmp}" && pwd -P)
SCRATCH=()
case "$G/" in
  "$TMP"/*|/tmp/*|/private/tmp/*|/private/var/folders/*)
    OUT=$(mktemp -d "$TMP/gradle_$M.XXXXXX") && [ -d "$OUT" ] || { echo "FAIL $M: no temp dir"; exit 2; }
    trap 'rm -rf "$OUT"' EXIT
    SCRATCH=(--no-configuration-cache --project-cache-dir "$OUT/project" -Plumen.out="$OUT/build")
    # The copy may have image-plan as a link. The program of the checkout reads its recipes (tools/apps/app class-path).
    if [ -n "${LUMEN_APPS:-}" ]; then SCRATCH+=(-Plumen.apps="$LUMEN_APPS"); fi ;;
esac
bad=0
"$G/gradlew" -p "$G" --console=plain -q $OFF ${SCRATCH[@]+"${SCRATCH[@]}"} ":$M:check" "$@" || bad=1
if [ $bad = 0 ]; then echo "ok   $M: all green"; else echo "FAIL $M"; fi
exit $bad
