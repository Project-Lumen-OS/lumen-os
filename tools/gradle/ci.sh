#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# ci.sh [OUT [GRADLE ARGS]]: the Gradle lane of CI (the design notes "CI"). For every module on the Gradle test
# build (settings.gradle.kts: apps/core/*/test/build.gradle.kts, apps/*/test/build.gradle.kts):
#   1. ./gradlew check pitest: JUnit 5 + Truth, the Robolectric tests, the module's script checks, then PIT; from
#      Maven Central with dependency verification (the local Maven mirror first when the host has one);
#   2. tools/gradle/pit_report.py on the module's mutations.xml; a module with test/pit-equivalents.tsv must keep every
#      surviving mutant proven there (--check: an open survivor or a stale row turns the lane red);
#   3. the reports to OUT (default build/gradle/ci): OUT/<module>/tests, robolectric, pitest, pit.txt.
# Needs bash, python3, JDK 17+ (JAVA_HOME) and nothing else of the host: the same script runs on a GitHub-hosted
# runner of the public repository and on the build hosts. Last line "ok   gradle lane: N module(s)" or
# "FAIL gradle lane".
set -eu
G=$(cd "$(dirname "$0")/../.." && pwd -P)
OUT=${1:-$G/build/gradle/ci}
[ $# -gt 0 ] && shift
. "$G/tools/gradle/env.sh"   # JAVA_HOME, GRADLE_USER_HOME, TMPDIR, OFF
mods=()
for f in "$G"/apps/core/*/test/build.gradle.kts "$G"/apps/*/test/build.gradle.kts; do
  [ -f "$f" ] && mods+=("$(dirname "$f")")
done
if [ ${#mods[@]} = 0 ]; then
  echo "ok   gradle lane: no module on the Gradle test build"
  exit 0
fi
mkdir -p "$OUT"
bad=0
echo "gradle lane: ${#mods[@]} module(s), JAVA_HOME=$JAVA_HOME GRADLE_USER_HOME=${GRADLE_USER_HOME:-~/.gradle} ${OFF:-online}"
"$G/gradlew" -p "$G" --console=plain $OFF --continue "$@" check pitest || bad=1
for t in "${mods[@]}"; do
  m=$(basename "$(dirname "$t")")
  r=$G/build/gradle/$m/reports
  rm -rf "${OUT:?}/$m"
  mkdir -p "$OUT/$m"
  [ -d "$r/tests/test" ] && cp -R "$r/tests/test" "$OUT/$m/tests"
  [ -d "$r/tests/robolectricTest" ] && cp -R "$r/tests/robolectricTest" "$OUT/$m/robolectric"
  if [ ! -f "$r/pitest/mutations.xml" ]; then
    echo "FAIL $m: no PIT report"
    bad=1
    continue
  fi
  cp -R "$r/pitest" "$OUT/$m/pitest"
  eq=()
  [ -f "$t/pit-equivalents.tsv" ] && eq=(--equivalents "$t/pit-equivalents.tsv" --check)
  rc=0
  python3 -B "$G/tools/gradle/pit_report.py" "$r/pitest/mutations.xml" --survivors ${eq[@]+"${eq[@]}"} \
    > "$OUT/$m/pit.txt" || rc=$?
  grep -E "^(total|left|OPEN|STALE)" "$OUT/$m/pit.txt" | sed "s/^/$m: /" || true
  if [ $rc != 0 ]; then
    echo "FAIL $m: a PIT survivor is not killed and not proven equivalent ($OUT/$m/pit.txt)"
    bad=1
  fi
done
if [ $bad = 0 ]; then echo "ok   gradle lane: ${#mods[@]} module(s)"; else echo "FAIL gradle lane"; fi
exit $bad
