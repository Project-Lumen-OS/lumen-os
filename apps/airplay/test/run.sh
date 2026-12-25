#!/bin/sh
# Lumen AirPlay host checks (plain Java, no android.jar): the casting screen's rules and its model table (the generated
# assets/cast/models.tsv must be current: tools/devices/cast_models.py check). sh test/run.sh ; exit 0 = all passed.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -Xlint:all -Werror -proc:none -d "$OUT" \
  "$HERE"/src/org/lumen/airplay/cast/*.java "$HERE"/test/org/lumen/airplay/cast/*.java
# the shipping models with casting data: every model code (device.conf models=) of a device with an image recipe and a
# cast.conf, from the registry (tools/devices/cast_models.py devices); a model without casting data (KD11CN) runs the
# receivers on the defaults and has no row
SHIPPING=$(python3 -B - "$HERE/../.." <<'PY'
import os, sys
sys.path.insert(0, os.path.join(sys.argv[1], "tools", "devices"))
import devices, cast_models
out = []
for c in cast_models.devices(sys.argv[1]):
    m = devices.get(sys.argv[1], c).get("models", "")
    out += m.split() if isinstance(m, str) else list(m)
print(" ".join(sorted(set(out))))
PY
)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.airplay.cast.CastTest "$HERE/assets/cast/models.tsv" "$SHIPPING"
python3 -B "$G/tools/devices/cast_models.py" --root "$G" check
# the native audio timeline (C++ host simulation of jni/glue/pcm_timeline.h)
sh "$HERE/test/native/run.sh"
echo "airplay run.sh: ALL PASSED"
