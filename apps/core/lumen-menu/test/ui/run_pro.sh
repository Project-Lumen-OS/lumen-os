#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The professional settings and iris places on an EMULATOR (never a user's projector), test/ui/pro_walk.py:
#   TITAN H0063 (X50 family): the Professional settings action and tile open the picture.settings page, the iris
#   action focuses the iris row; Z9X G0082: the action opens the picture page on the picture.pro row, no iris.
# A model with an iris (TITAN H0063, X50 Ultra G0111) also runs test/ui/iris_tile_walk.py: the iris in every look of
# the quick menu (circle, tile, wide tile) opens its row beside the card as the brightness opens its panel, the slider
# look steps in place.
# A model with 3D (TITAN H0063, X50 Ultra G0111, Z9X G0082) also runs test/ui/shortcut_3d_walk.py: the remote's 3D
# action opens the 3D window drawn and working from every menu state (the Professional settings page included).
#   sh apps/core/lumen-menu/test/ui/run_pro.sh SERIAL [OUT [SHOTS]]
set -eu
SERIAL=${1:?serial}
OUT=${2:-$(mktemp -d)}
SHOTS=${3:-$OUT/shots}
ADB=${ADB:-adb}
export ADB
HERE=$(cd "$(dirname "$0")" && pwd)
"$ADB" -s "$SERIAL" shell settings put global verifier_verify_adb_installs 0 >/dev/null
"$ADB" -s "$SERIAL" shell settings put global package_verifier_enable 0 >/dev/null
bad=0
walk() { # name device app walk-arguments...
  n=$1 d=$2 a=$3; shift 3
  WALK=QuickWalkActivity bash "$HERE/build.sh" "$OUT/$n" "$d" "$a" >/dev/null
  pkg=$(cat "$OUT/$n/package")
  "$ADB" -s "$SERIAL" install -r -g "$OUT/$n/walk.apk" >/dev/null
  "$ADB" -s "$SERIAL" shell cmd locale set-app-locales "$pkg" --locales en-US
  mkdir -p "$SHOTS/$n"
  echo "== $n ($d $a, $pkg)"
  python3 "$HERE/pro_walk.py" "$SERIAL" "$pkg" "$@" --shots "$SHOTS/$n" || bad=1
  case " $* " in *" --iris "*) python3 "$HERE/iris_tile_walk.py" "$SERIAL" "$pkg" --shots "$SHOTS/$n" || bad=1 ;; esac
  case " $* " in *" --3d "*) python3 "$HERE/shortcut_3d_walk.py" "$SERIAL" "$pkg" --shots "$SHOTS/$n" || bad=1 ;; esac
}
walk titan h0063 LumenProjector picture.settings --page --iris --3d
walk x50 g0111 LumenProjector picture.settings --page --iris --3d
walk z9x g0082 LumenProjector picture.pro --3d
exit $bad
