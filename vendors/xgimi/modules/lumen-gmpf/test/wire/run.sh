#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Wire golden of the gmpf clients (GmpfClient, Gmpf2Client and their shared base): the HAL sources of the assembled
# app are compiled against recording stubs of android.os and driven by WireTrace (every public member with fixed
# arguments and reply patterns, then scripted sessions). The trace (every transaction: interface, code, flags, each
# argument word; every result or exception) must equal golden/<codename>.txt, the trace of the clients before they
# shared one body: same transactions, same results, same exception classes (compare.py; exception messages may differ).
# Then ContrastTrace: the option Same contrast and DBLE everywhere on the same clients (picture/ContrastFields, the
# family's picture/ContrastModes, org.lumen.aipq.PictureHold) against a vendor that keeps each setting per key; its
# trace must equal golden/<codename>.contrast.txt byte for byte, and every write the vendor answers with DB_OFF hands
# the dynamic black on screen to the option (contrast_sites.py).
#
#   sh vendors/xgimi/modules/lumen-gmpf/test/wire/run.sh [g0082|g0130|g0058 ...]   compare (default: all)
#   RECORD=1 sh .../run.sh ...       write the golden instead
#   TREE=DIR sh .../run.sh ...       trace another checkout (e.g. a git archive of the base) into OUT=FILE
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../../../../.." && pwd)
TREE=${TREE:-$G}
JH=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
W=$(mktemp -d "${TMPDIR:-/tmp}/gmpf_wire.XXXXXX")
trap 'rm -rf "$W"' EXIT
[ $# -gt 0 ] || set -- g0082 g0130 g0058
RC=0
# the writes the vendor answers with DB_OFF hand the screen's dynamic black to the option (contrast_sites.py)
if [ -f "$TREE/vendors/xgimi/hal/gmpf/src/org/lumen/projector/picture/ContrastHold.java" ]; then
  python3 -B "$HERE/contrast_sites.py" "$TREE" || RC=1
fi
for D in "$@"; do
  case $D in
    g0082) APP=LumenProjector; DEV=z9x; MAIN=WireTrace ;;
    g0130) APP=LumenProjector; DEV=hb; MAIN=WireTrace ;;
    g0058) APP=LumenProjector; DEV=p6; MAIN=P6WireTrace ;;
    *) echo "wire: unknown codename $D" >&2; exit 2 ;;
  esac
  T=$W/$D
  python3 -B "$TREE/tools/devices/assemble_app.py" --root "$TREE" --device "$D" --app "$APP" --out "$T/tree" --quiet
  H=$T/tree/src/org/lumen/projector/hal
  mkdir -p "$T/stub/org/lumen/projector/hal"
  find "$H" -name '*.java' ! -name AidlFeatures.java > "$T/srcs"
  # the shared gmpf call layer, and the lumen-hal transport where the recipe takes it (the HB: AidlWire)
  [ -d "$T/tree/src/org/lumen/hal" ] && find "$T/tree/src/org/lumen/hal" -name '*.java' >> "$T/srcs"
  # a core value type a family's hal type extends (the Play 6 Play6KstPoint: panel/Corners)
  [ -f "$T/tree/src/org/lumen/projector/panel/Corners.java" ] && echo "$T/tree/src/org/lumen/projector/panel/Corners.java" >> "$T/srcs"
  if [ -f "$H/AidlFeatures.java" ]; then
    # the real feature names, every one ON (allOn) or OFF; require() refuses as the real one does
    NAMES=$(awk '/public enum F \{/{f=1;next} f&&/^    \}/{exit} f' "$H/AidlFeatures.java" \
      | grep -oE '^        [A-Z][A-Z0-9_]*\(' | tr -d ' (' | paste -sd, -)
    cat > "$T/stub/org/lumen/projector/hal/AidlFeatures.java" <<EOF
package org.lumen.projector.hal;
public final class AidlFeatures {
    public enum State { ON, OFF, PENDING }
    public enum F { $NAMES }
    static boolean allOn = true;
    public static State state(F f) { return allOn ? State.ON : State.OFF; }
    public static boolean on(F f) { return allOn; }
    static void require(F f, String what) throws NotOnHbException {
        android.os.Wire.log("GATE " + f + " " + what);
        if (!allOn) throw new NotOnHbException(what + " (" + f + " is " + state(f) + ")");
    }
}
EOF
    echo "$T/stub/org/lumen/projector/hal/AidlFeatures.java" >> "$T/srcs"
  fi
  find "$HERE/stubs" -name '*.java' >> "$T/srcs"
  echo "$HERE/$MAIN.java" >> "$T/srcs"
  # the option Same contrast and DBLE everywhere: its table, the family's rule with the plain rules it reads, the engine
  # (a checkout without it, TREE=..., traces the clients only)
  S=$T/tree/src/org/lumen
  CT=0
  if [ -f "$S/projector/picture/ContrastFields.java" ]; then
    CT=1
    printf '%s\n' "$S/projector/picture/ContrastFields.java" "$S/projector/picture/ContrastModes.java" \
      "$G/apps/core/lumen-light-rules/src/org/lumen/aipq/OptionStore.java" "$S/aipq/PictureHold.java" "$S/aipq/ThreeDBlack.java" "$S/aipq/ThreeDOriginalFrame.java" "$HERE/ContrastTrace.java" \
      >> "$T/srcs"
    case $DEV in
      z9x) for c in PanelRules RefusalReason KstGameLock Lamp3d; do echo "$S/projector/panel/$c.java"; done \
             >> "$T/srcs"; echo "$S/menu/ThreeDMode.java" >> "$T/srcs" ;;
      hb) echo "$S/menu/ThreeDMode.java" >> "$T/srcs" ;;
      p6) { echo "$S/projector/panel/Play6MenuGates.java"; find "$S/menu" -maxdepth 1 -name '*.java'; } >> "$T/srcs" ;;
    esac
  fi
  [ "$MAIN" = P6WireTrace ] && echo "$HERE/P6Api.java" >> "$T/srcs"
  mkdir -p "$T/classes"
  sed 's/.*/"&"/' "$T/srcs" > "$T/srcs.q"
  "$JH/bin/javac" -encoding UTF-8 -nowarn -proc:none -source 17 -target 17 -d "$T/classes" @"$T/srcs.q" 2> "$T/javac.log" \
    || { cat "$T/javac.log" >&2; echo "wire: $D does not compile" >&2; exit 1; }
  "$JH/bin/java" -cp "$T/classes" org.lumen.projector.hal.$MAIN "$DEV" > "$T/trace.txt"
  CG=$HERE/golden/$D.contrast.txt
  [ $CT = 1 ] && "$JH/bin/java" -cp "$T/classes" org.lumen.projector.hal.ContrastTrace "$DEV" > "$T/contrast.txt"
  if [ $CT = 0 ]; then
    :
  elif [ -n "${OUT:-}" ]; then
    cp "$T/contrast.txt" "$OUT.$D.contrast.txt"
  elif [ "${RECORD:-0}" = 1 ]; then
    mkdir -p "$HERE/golden"; cp "$T/contrast.txt" "$CG"
    echo "wire: $D contrast golden recorded ($(grep -c '^C ' "$CG") blocks)"
  elif cmp -s "$T/contrast.txt" "$CG"; then
    echo "wire: $D contrast OK, identical to the golden ($(grep -c '^C ' "$CG") blocks," \
      "$(grep -c '^  TX ' "$CG") transactions)"
  else
    echo "wire: $D contrast differs from the golden:"; diff "$CG" "$T/contrast.txt" | head -40; RC=1
  fi
  GOLD=$HERE/golden/$D.txt
  if [ -n "${OUT:-}" ]; then
    cp "$T/trace.txt" "$OUT.$D.txt"; echo "wire: $D trace -> $OUT.$D.txt ($(grep -c '^C ' "$T/trace.txt") calls)"
  elif [ "${RECORD:-0}" = 1 ]; then
    mkdir -p "$HERE/golden"; cp "$T/trace.txt" "$GOLD"; echo "wire: $D golden recorded ($(grep -c '^C ' "$GOLD") calls)"
  elif cmp -s "$T/trace.txt" "$GOLD"; then
    echo "wire: $D OK, identical to the golden ($(grep -c '^C ' "$GOLD") calls, $(grep -c '^  TX ' "$GOLD") transactions)"
  elif python3 -B "$HERE/compare.py" "$GOLD" "$T/trace.txt" > "$T/compare.txt"; then
    echo "wire: $D OK, $(tail -1 "$T/compare.txt" | sed 's/^compare: //')"
  else
    echo "wire: $D differs from the golden:"; cat "$T/compare.txt"; RC=1
  fi
done
exit $RC
