#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host tests of the neutral updater target (apps/updater/target.spec), by
# hand: sh apps/updater/test/neutral/run.sh (the tree is assembled first, into a temp dir, from the first model copy
# of apps/updater/LumenUpdater.layers).
#   1. recipe copies: every devices/*/app/LumenUpdater.layers and vendors/*/*/*/app/LumenUpdater.layers is a byte
#      copy of apps/updater/LumenUpdater.layers, but for a model with its own target data
#      (devices/<code>/apps/updater/target.spec: the Z9X and the Play 6, tested by test/fixed and test/recovery)
#   2. the Target's compressed-snapshot wire ids equal devices/*/ota.conf vabc=yes of the models with the neutral
#      target that build the app with this recipe (its registry apps; a model of a line folder without updates sees
#      the recipe but never builds it: MIRA and AURA under the RS30 line) (NeutralTargetTest compares);
#   3. ChannelTest, PreflightHbTest, PreflightGateTest and BetaTest on the assembled neutral updater (Ota and
#      Preflight with the SystemProperties stand-in of apps/core/lumen-updater/test/stubs; the gate probe with a fake
#      gate; the Beta updates switch and no downgrade). The shared code (strings, Outcome, worker, parity) has its
#      own checks: apps/core/lumen-updater/test/run.sh
# only on the signing computer, no device, no network. Writes only a temp dir.
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
G=${LUMEN_GSI:-$(cd "$HERE/../.." && pwd)}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
AJ=${ANDROID_SDK:-$HOME/Library/Android/sdk}/platforms/android-34/android.jar
HJ=${HEADERS_JAR:-$G/apps/sdk/framework-full-headers.jar}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_updater_test.XXXXXX")
trap 'rm -rf "$OUT"' EXIT

n=0
for r in "$G"/devices/*/app/LumenUpdater.layers "$G"/vendors/*/*/*/app/LumenUpdater.layers; do
  [ -f "$r" ] || continue
  own=${r%/app/LumenUpdater.layers}/apps/updater/target.spec
  [ -f "$own" ] && continue
  if ! cmp -s "$G/apps/updater/LumenUpdater.layers" "$r"; then
    echo "FAIL ${r#"$G"/} is not a byte copy of apps/updater/LumenUpdater.layers"
    exit 1
  fi
  n=$((n + 1))
  [ -n "${RCP:-}" ] || RCP=$r
done
[ $n -gt 0 ] || { echo "FAIL no model copy devices/*/app/LumenUpdater.layers"; exit 1; }
echo "recipe copies: $n identical to apps/updater/LumenUpdater.layers"
# the Target's compressed-snapshot table = the wire ids of devices/*/ota.conf vabc=yes among the models with this recipe
VABC=$(python3 -B -c 'import glob, os, sys
sys.path.insert(0, os.path.join(sys.argv[1], "release/ota"))
sys.path.insert(0, os.path.join(sys.argv[1], "tools/devices"))
sys.path.insert(0, os.path.join(sys.argv[1], "tools/apps"))
import ota_conf, lumen_apps, devices
reg = devices.load(sys.argv[1])
ids = []
for d, app, r in lumen_apps.all_recipes(sys.argv[1]):
    if app != "LumenUpdater" or app not in reg[d].get("apps", ()) \
            or os.path.isfile(os.path.join(sys.argv[1], "devices", d, "apps/updater/target.spec")):
        continue
    c = ota_conf.parse(os.path.join(sys.argv[1], "devices", d, "ota.conf"))
    if c["vabc"] == "yes":
        ids.append(c["wire_id"])
print(",".join(sorted(ids)))' "$G")
echo "ota.conf vabc=yes: ${VABC:-none}"

T=$OUT/tree
sh "$G/tools/apps/app" --root "$G" tree - "$RCP" "$T"

STUB=$G/apps/core/lumen-updater/test/stubs/android/os/SystemProperties.java
mkdir -p "$OUT/j"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/j" -cp "$HJ:$AJ" -sourcepath "$T/src" "$STUB" \
  "$HERE/test/neutral/org/lumen/updater/ChannelTest.java" "$HERE/test/neutral/org/lumen/updater/PreflightHbTest.java" \
  "$HERE/test/neutral/org/lumen/updater/PreflightGateTest.java" "$HERE/test/neutral/org/lumen/updater/BetaTest.java" \
  "$HERE/test/neutral/org/lumen/updater/NeutralTargetTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/j:$AJ:$HJ" org.lumen.updater.ChannelTest
"$JAVA_HOME/bin/java" -cp "$OUT/j:$AJ:$HJ" org.lumen.updater.PreflightHbTest
"$JAVA_HOME/bin/java" -cp "$OUT/j:$AJ:$HJ" org.lumen.updater.PreflightGateTest
"$JAVA_HOME/bin/java" -cp "$OUT/j:$AJ:$HJ" org.lumen.updater.BetaTest
"$JAVA_HOME/bin/java" -cp "$OUT/j:$AJ:$HJ" org.lumen.updater.NeutralTargetTest "$VABC"
echo "LumenUpdater host tests: green"
