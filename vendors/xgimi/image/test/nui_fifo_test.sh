#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the native-UI fifo reader (vendors/xgimi/image/nui_fifo.sh) on a made-up projector, with real fifos: the
# vendor gets "ok" only where Lumen draws the eye card (ro.lumen.cap.eye_card=lumen) and only on a projector that the
# image is for (ro.lumen.models). Everywhere else each command is answered at once with a refusal, and nobody is told
# that a card is up.   bash vendors/xgimi/image/test/nui_fifo_test.sh
set -u
SCRIPT="$(cd "$(dirname "$0")/.." && pwd)/nui_fifo.sh"
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_nui.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
PID=
stop() { [ -z "$PID" ] || { kill "$PID"; wait "$PID"; } 2>/dev/null; PID=; }
trap 'stop; rm -rf "$W"' EXIT
fails=0 oks=0 n=0
check() { if eval "$2"; then oks=$((oks + 1)); else fails=$((fails + 1)); echo "FAIL $1"; fi; }
mkdir "$W/bin"
printf '#!/bin/sh\ncat "$PROPS/$1" 2>/dev/null\n' > "$W/bin/getprop"
printf '#!/bin/sh\nprintf %%s "$2" > "$PROPS/$1"\n' > "$W/bin/setprop"
printf '#!/bin/sh\n' > "$W/bin/log"
chmod +x "$W/bin/"*
# a builtin of the shell on the projector: print -nr -- TEXT
echo 'print() { shift 2; printf %s "$*"; }' > "$W/env"

start() {   # start MODELS MODEL WORD: the reader on the projector MODEL, in an image for MODELS with the capability WORD
  stop
  n=$((n + 1)) R=$W/$n
  mkdir -p "$R/props" "$R/tmp"
  printf %s "$1" > "$R/props/ro.lumen.models"
  printf %s "$2" > "$R/props/ro.boot.xgimi.modelname"
  printf %s "$3" > "$R/props/ro.lumen.cap.eye_card"
  PROPS=$R/props Z9X_NUI_DIR=$R/tmp BASH_ENV=$W/env PATH="$W/bin:$PATH" bash "$SCRIPT" > "$R/out" 2>&1 &
  PID=$!
  for _ in $(seq 50); do [ -s "$R/props/sys.lumen.nui_fifo" ] && return; sleep 0.1; done
}
prop() { cat "$R/props/$1" 2>/dev/null; }
# the vendor writes without a line end and the shell of the projector returns at once; the one here waits for the end
ask() { printf '%s\n' "$1" > "$R/tmp/nuififo"; timeout 5 dd bs=200 count=1 2>/dev/null < "$R/tmp/retnuififo"; }
card() { for _ in $(seq 20); do [ "$(prop sys.lumen.eyecard)" = "$1" ] && return 0; sleep 0.1; done; return 1; }
UP='1;generalGraphics;{"page":"HDNativeUI_MultTof"}'

start "G0130 G0148 G0118" G0148 lumen
check "Lumen draws the card: ready" '[ "$(prop sys.lumen.nui_fifo)" = ready ]'
check "the vendor puts its card up: ok, and the app is told" '[ "$(ask "$UP")" = "1;generalGraphics;ok;0" ] && card 1'
check "the vendor takes it down: ok, and the app is told" '[ "$(ask "3;generalGraphics;{}")" = "3;generalGraphics;ok;0" ] && card 0'
check "another command: ok, no card" '[ "$(ask "1;otherGraphics;{}")" = "1;otherGraphics;ok;0" ] && card 0'

refuses() {   # refuses WHAT MODELS MODEL WORD
  start "$2" "$3" "$4"
  check "$1: refused, never ready" '[ "$(prop sys.lumen.nui_fifo)" = refused ]'
  check "$1: a command is answered with a refusal" '[ "$(ask "$UP")" = "1;none;refused;1" ]'
  check "$1: the second one too, and no card is up" '[ "$(ask "$UP")" = "1;none;refused;1" ] && [ -z "$(prop sys.lumen.eyecard)" ]'
}
refuses "the program of the vendor draws the card" G0111 G0111 vendor
refuses "nobody draws the card" G0063 G0063 none
refuses "an image that does not say it" G0082 G0082 ""
refuses "the image of another model" G0130 G0082 lumen
refuses "a code that is only a part of one" G0130 G013 lumen
refuses "a projector that does not say its model" "" "" lumen
stop

echo "$([ $fails = 0 ] && echo 'ok  ' || echo FAIL) nui_fifo_test: $oks ok, $fails failed"
[ $fails = 0 ]
