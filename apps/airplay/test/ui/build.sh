#!/bin/bash
# Builds the TEST APKs of the casting page key walk (test/ui/cast_walk.py, never shipped): Lumen AirPlay (LumenAirPlay,
# assembled from apps/airplay/app.layers, one APK for every model) and the Miracast sink of this tree, both
# signed with the public test platform key of apps/sdk, so the sink's CONTROL permission holds between them. An
# emulator cannot carry them as system apps, so the test copy of the casting page takes a sink that is not one: the
# FLAG_SYSTEM condition of CastActivity.query is the one line changed (the build fails when it is gone). No native
# AirPlay libraries: the AirPlay card shows its error state, the rows work. Needs the Android SDK and a JDK 17+.
#   bash apps/airplay/test/ui/build.sh OUT        -> OUT/airplay.apk OUT/miracast.apk
set -eu
OUT=$1
G=${TREE:-$(cd "$(dirname "$0")/../../../.." && pwd)}   # TREE: another tree (the before screenshots of the base)
rm -rf "$OUT/tree" "$OUT/b"; mkdir -p "$OUT/b"
sh "$G/tools/apps/app" --root "$G" tree g0082 LumenAirPlay "$OUT/tree/airplay"
python3 - "$OUT/tree/airplay/src/org/lumen/airplay/CastActivity.java" <<'EOP'
import sys
p = sys.argv[1]
t = open(p, encoding="utf-8").read()
old = "\n                    && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;"
assert t.count(old) == 1, "the sink check of CastActivity.query changed: update the walk build"
open(p, "w", encoding="utf-8").write(t.replace(old, ";"))
EOP
cp -R "$G/apps/miracast" "$OUT/tree/miracast"
for a in airplay miracast; do
  sh "$G/tools/apps/test_package.sh" "$OUT/tree/$a" "$OUT/$a.apk" > "$OUT/b/$a.log" 2>&1 || { tail -30 "$OUT/b/$a.log"; exit 1; }
done
echo "built $OUT/airplay.apk $OUT/miracast.apk"
