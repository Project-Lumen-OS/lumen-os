#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# z9x_gate.sh: check G of the design notes (2.5). Proves that Play 6 work left the Z9X build of
# Lumen OS unchanged: every pinned Z9X APK still rebuilds byte for byte from its sources, the shared
# framework RRO keeps one power menu, and the Z9X language and HAL caller checks pass.
#
#   sh tools/release/z9x_gate.sh [--full] [--record]        (POSIX sh: sh, dash or bash all run it)
#
#   --full     rebuild every pinned APK of devices/g0082/pins (default: only those whose inputs changed since
#              the recorded green run; all of them when nothing is recorded yet)
#   --record   on green, write build/play6/z9x_inputs.ok (sha256 of every Z9X input of this run). Only at
#              setup step 0, or after the maintainer's explicit OK. It never records over a red run: to
#              re-record after the maintainer's OK, keep the old record under a dated name
#              (z9x_inputs.ok.YYYYMMDD-HHMMSS) and run --full --record (the step 0 path).
#
# Nothing expected is written here: pins (devices/g0082/pins/*.apk, PINS.sha256), versions (aapt2 dump badging
# of each pinned APK) and the input list are read at run time. The Z9X tree is only read: every build runs
# in a scratch dir under TMPDIR (BUILD_DIR set, so no apps/Z9x*/build is touched). On red the script exits 1
# with the report and never edits, reverts or re-records anything; the scratch dir is kept for a look.
# Z9X inputs: apps/Z9x*/ and the renamed folders of apps/app_dirs.tsv {AndroidManifest.xml,src,res,assets,lib,stub,jni}, apps/core and vendors (the modules
# and the vendor layer a Z9X recipe devices/g0082/app/*.layers assembles, with tools/devices/assemble_app.py, and the files it ships:
# devices/g0082/menu.json, devices/g0082/audio, the app data of devices/g0082/apps; the one updater's shared recipe
# part, R_EXTRA_PACKAGES and the program that writes its Target.java; the framework RRO's family recipe and data
# vendors/xgimi/lines/z9x/app and overlays, its fragment and feature table apps/overlays/framework.{layers,features}),
# apps/i18n, apps/build_apk.sh and the APK step it launches (build-logic ApkBuilder.kt), apps/check_hal_callers.py,
# apps/check_global_keys.py, apps/sdk, the image files of the old overlay/v1 (tools/dev/proof/maps/arch-5a.tsv: platform/image,
# vendors/<vendor>/image, devices/g0082/image/{v1,z9x_uires,*_prop_v1.txt,z9x_pwm_early.rc}, the HB copy of the CEC wake
# helper devices/g0130/image/z9x_power_*), devices/g0082/pins, vendors/<vendor>/image/diag (Z9X DIAG images; without
# lumen_escape.*, a Play 6 test-build helper), devices/g0082/image/v65 (tools/lumen_v1.sh compares z9x_setup.rc with it),
# tools/lumen_v1.sh, tools/compose_tv.py,
# tools/lumen, tools/sign, release/ota; without __pycache__/, *.pyc and .DS_Store.
# Red without a rebuild, because no APK rebuild can prove them (Z9X work in progress, for the maintainer to pin
# or re-record): a changed image input (those image files, devices/g0082/image/v65, tools/...), a changed
# apps/Z9x*/jni of a pinned app (build_apk.sh packs the prebuilt lib/ and never compiles jni/), and any
# change in devices/g0082/pins (a new pin is the maintainer's to confirm; a changed APK is still rebuilt, so the
# report shows whether it matches its source).
# Next-release builds (devices/g0082/pins/next.tsv, itself a gate input): a pinned app whose sources already hold reviewed
# commits for the next Z9X release no longer rebuilds its pin from HEAD. Its row names the commit that recorded the
# pin and the sha256 HEAD builds now. Such an app is green only when HEAD builds exactly that sha256 AND the pin
# rebuilds byte for byte from the named commit (git archive of apps/ there, the same build), so the released APK
# stays proven and any further change of its sources is red again. A row is added or changed only with the maintainer's
# OK, followed by a re-record.
# Log of the last run: build/play6/z9x_gate.log.
set -u
FULL=0; RECORD=0
for a in "$@"; do
  case $a in
    --full) FULL=1 ;;
    --record) RECORD=1 ;;
    *) echo "usage: z9x_gate.sh [--full] [--record]" >&2; exit 2 ;;
  esac
done
G=$(cd "$(dirname "$0")/../.." && pwd)
cd "$G" || exit 2
OK_FILE=build/play6/z9x_inputs.ok
LOG=build/play6/z9x_gate.log
mkdir -p build/play6
: > "$LOG"
say() { printf '%s\n' "$*" | tee -a "$LOG"; }
RED=0
red() { RED=1; say "RED: $*"; }

ANDROID_SDK=${ANDROID_SDK:-$HOME/Library/Android/sdk}
AAPT2=${BUILD_TOOLS:-$ANDROID_SDK/build-tools/36.0.0}/aapt2
[ -x "$AAPT2" ] || { say "z9x_gate: missing $AAPT2"; exit 2; }
# the pins are built with JDK 21 (apps/sdk/system-modules-android-34-jdk21): another javac compiles other bytecode
if [ -x /usr/libexec/java_home ]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null) || { say "z9x_gate: needs JDK 21 (/usr/libexec/java_home -v 21)"; exit 2; }
else   # a Linux build host: JAVA_HOME must already be a JDK 21 (~/lumen-tools/env.sh)
  "${JAVA_HOME:-/nonexistent}/bin/javac" -version 2>&1 | grep -q '^javac 21\.' || { say "z9x_gate: needs JAVA_HOME = JDK 21"; exit 2; }
fi
export JAVA_HOME
W=$(mktemp -d "${TMPDIR:-/tmp}/z9x_gate.XXXXXX") || exit 2

say "z9x_gate: $(date '+%Y-%m-%d %H:%M:%S') full=$FULL record=$RECORD scratch=$W"

# ---------------------------------------------------------------- 1. inputs
list_inputs() {
  {
    # the Z9X apps: apps/Z9x* and the renamed folders of apps/app_dirs.tsv under apps/ (the one updater apps/updater
    # among them; the developer apps of support/apps are in no Z9X image)
    for a in apps/Z9x*/ $(grep -v '^#' apps/app_dirs.tsv | cut -f2 | grep '^apps/'); do
      a=${a%/}
      [ -f "$a/AndroidManifest.xml" ] && echo "$a/AndroidManifest.xml"
      for s in src res assets lib stub jni; do
        [ -d "$a/$s" ] && find "$a/$s" -type f
      done
    done
    find apps/core apps/LumenProjector vendors apps/i18n apps/sdk platform/image devices/g0082/image/v1 devices/g0082/image/v65 \
      devices/g0082/image/z9x_uires devices/g0082/image/build_prop_v1.txt devices/g0082/image/product_prop_v1.txt \
      devices/g0082/image/z9x_pwm_early.rc devices/g0130/image/z9x_power_cec.rc devices/g0130/image/z9x_power_wake.sh devices/g0082/pins \
      tools/lumen tools/sign release/ota devices/g0082/app devices/g0082/apps devices/g0082/audio devices/g0082/overlays \
      vendors/xgimi/lines/z9x/app vendors/xgimi/lines/z9x/overlays -type f
    for f in apps/build_apk.sh build-logic/src/main/kotlin/org/lumen/gradle/ApkBuilder.kt \
        apps/check_hal_callers.py apps/check_global_keys.py tools/lumen_v1.sh tools/compose_tv.py \
        devices/g0082/pins/next.tsv tools/devices/assemble_app.py tools/devices/devices.py devices/g0082/menu.json \
        apps/app_dirs.tsv apps/updater/R_EXTRA_PACKAGES apps/updater/app.modules apps/updater/tools/UpdaterTarget.java \
        apps/overlays/framework.layers apps/overlays/framework.features; do
      echo "$f"
    done
  } | grep -v -E '(^|/)__pycache__/|\.pyc$|(^|/)\.DS_Store$|^vendors/[^/]+/image/diag/lumen_escape\.|^vendors/[^/]+/remotes/stock/' \
    | grep -v -E '^vendors/[^/]+/image/(xgimi_compat\.rc|audio_policy_configuration\.xml|mtv_core_hardware\.xml)$' | LC_ALL=C sort -u
}
hash_inputs() { # out
  list_inputs > "$W/list"
  while IFS= read -r p; do [ -f "$p" ] || echo "missing  $p"; done < "$W/list" > "$W/missing"
  sed 's/^missing  //' "$W/missing" > "$W/missing.paths"
  grep -v -x -F -f "$W/missing.paths" "$W/list" 2>/dev/null | tr '\n' '\0' \
    | xargs -0 shasum -a 256 | cat - "$W/missing" | LC_ALL=C sort -k2 > "$1"
}
hash_inputs "$W/inputs.now"
say "inputs: $(wc -l < "$W/inputs.now" | tr -d ' ') files"
if [ -s "$W/missing" ]; then
  while IFS= read -r l; do red "input missing: ${l#missing  }"; done < "$W/missing"
fi

APKS=$(cd devices/g0082/pins && ls *.apk 2>/dev/null | sed 's/\.apk$//' | LC_ALL=C sort)
is_pinned() { printf '%s\n' "$APKS" | grep -qx "$1"; }
REBUILD=""
path_as_apk() { # path -> the same path under apps/<APK name> for a renamed folder (apps/app_dirs.tsv), else itself
  case $1 in
    apps/overlays/*/*) f=${1#apps/overlays/}   # a shared RRO folder apps/overlays/<name>
      n=$(awk -F'\t' -v d="apps/overlays/${f%%/*}" '$2 == d { print $1; exit }' apps/app_dirs.tsv 2>/dev/null)
      [ -n "$n" ] && { echo "apps/$n/${f#*/}"; return; } ;;
    apps/*/*) f=${1#apps/}
      n=$(awk -F'\t' -v d="apps/${f%%/*}" '$2 == d { print $1; exit }' apps/app_dirs.tsv 2>/dev/null)   # first row: the Z9X APK name
      [ -n "$n" ] && { echo "apps/$n/${f#*/}"; return; } ;;
  esac
  echo "$1"
}
add() { case " $REBUILD " in *" $1 "*) ;; *) REBUILD="$REBUILD $1" ;; esac; }

if [ -f "$OK_FILE" ]; then
  grep -v '^#' "$OK_FILE" | LC_ALL=C sort -k2 > "$W/inputs.ok"
  # changed: M modified, A added, D removed (path in column 2)
  join -1 2 -2 2 -a 1 -a 2 -e NONE -o 0,1.1,2.1 "$W/inputs.ok" "$W/inputs.now" \
    | awk '$2 != $3 { s = ($2 == "NONE") ? "A" : (($3 == "NONE") ? "D" : "M"); print s, $1 }' > "$W/changed"
  NCH=$(wc -l < "$W/changed" | tr -d ' ')
  say "changed since the recorded green run ($(head -1 "$OK_FILE" | sed 's/^# //')): $NCH"
  ALL=0
  while read -r st p; do
    q=$(path_as_apk "$p")
    case $q in
      apps/i18n/*|apps/sdk/*|apps/build_apk.sh|build-logic/src/main/kotlin/org/lumen/gradle/ApkBuilder.kt|apps/check_hal_callers.py|\
      apps/check_global_keys.py)
        say "  $st $p  (shared build input: every pinned APK is rebuilt)"; ALL=1 ;;
      devices/g0082/pins/*.apk)
        n=${p#devices/g0082/pins/}; n=${n%.apk}
        if [ "$st" = D ]; then say "  $st $p"; red "pinned APK $n.apk removed"
        else say "  $st $p  (rebuild $n, for the report)"; add "$n"
          red "pin changed since the recorded green run: $p (the owner confirms the new pin, then re-record)"; fi ;;
      devices/g0082/pins/*)
        say "  $st $p  (pin list: every pinned APK is rebuilt, for the report)"; ALL=1
        red "pin list changed since the recorded green run: $p (the owner confirms it, then re-record)" ;;
      platform/image/*|vendors/*/image/*|devices/g0082/image/*|devices/g0130/image/z9x_power_*)
        say "  $st $p"; red "image input changed, no rebuild can prove it: $p" ;;
      apps/core/*|apps/LumenProjector/*|vendors/*|devices/g0082/app/*|devices/g0082/apps/*|devices/g0082/audio/*|devices/g0082/overlays/*|devices/g0082/menu.json|tools/devices/assemble_app.py|tools/devices/devices.py|apps/app_dirs.tsv|apps/overlays/framework.*)
        say "  $st $p  (build input of the assembled apps: every pinned APK is rebuilt)"; ALL=1 ;;
      apps/Z9x*/jni/*)
        n=${q#apps/}; n=${n%%/*}
        if is_pinned "$n"; then say "  $st $p"
          red "native source of $n changed, no rebuild can prove it (build_apk.sh never compiles jni/): $p"
        else say "  $st $p  (not a pinned APK, not in the image)"; fi ;;
      apps/Z9x*/*)
        n=${q#apps/}; n=${n%%/*}
        if is_pinned "$n"; then say "  $st $p  (rebuild $n)"; add "$n"
        else say "  $st $p  (not a pinned APK, not in the image)"; fi ;;
      *)
        say "  $st $p"; red "image input changed, no rebuild can prove it: $p" ;;
    esac
  done < "$W/changed"
  [ $ALL = 1 ] && FULL=1
else
  say "no recorded green run ($OK_FILE): every pinned APK is rebuilt"
  [ $RECORD = 1 ] || red "nothing recorded yet: run --full --record (plan step 0, or after the owner's OK)"
  FULL=1
fi
[ $FULL = 1 ] && REBUILD=$APKS

# ---------------------------------------------------------------- 2. pins and rebuilds
pin_of() { # name -> sha256 from PINS.sha256 (empty if not listed)
  grep -v '^#' devices/g0082/pins/PINS.sha256 2>/dev/null | awk -v f="$1.apk" '$2 == f { print $1 }' | tail -1
}
next_of() { # name column -> the field of its devices/g0082/pins/next.tsv row (2 pin commit, 3 accepted HEAD sha256)
  [ -f devices/g0082/pins/next.tsv ] || return 0
  grep -v '^#' devices/g0082/pins/next.tsv | awk -F'\t' -v n="$1" -v c="$2" '$1 == n { print $c }' | tail -1
}
# the source dir build_apk.sh builds for app $2 of the tree $1: its Z9X recipe assembled into $3 (apps/core modules,
# as tools/devices/build_apps.sh builds the image's APK), or apps/<name> itself when it has no recipe there
src_of() { # tree name scratch
  r=$(cd "$1" && [ -f tools/devices/assemble_app.py ] && python3 -B -c 'import sys; sys.path.insert(0, "tools/devices")
import assemble_app as a
import os
c = "g0082" if os.path.isdir("devices/g0082") else "horse_popular"
r = a.find_recipe(".", c, sys.argv[1])
# a family recipe (vendors/<v>/<axis>/<f>/app, devices/_family/<f>/app at older pin commits; the framework RRO) is
# read for the Z9X: {device}/ names its data
fam = r and ("/devices/_family/" in "/" + os.path.relpath(r, ".") or os.path.relpath(r, ".").startswith("vendors/"))
print((("--device %s --app %s" % (c, sys.argv[1])) if fam else r)
      if r and a.parse(".", r, c if fam else None)["identical"] != "allow" else "")' "$2") || return 1
  if [ -z "$r" ]; then echo "$1/$(python3 -B "$G/tools/devices/assemble_app.py" --root "$1" --app-dir "$2")"; return 0; fi
  # shellcheck disable=SC2086
  ( cd "$1" && python3 -B tools/devices/assemble_app.py $r --out "$3" --quiet ) > "$3.log" 2>&1 || return 1
  echo "$3"
}
pin_at_commit() { # name commit version_code version_name tmdb_key -> sha256 of the build of apps/<name> at commit
  d=$W/at_$2
  if [ ! -d "$d" ]; then
    # the Z9X device folder at that commit: devices/g0082, or devices/horse_popular before the model-code rename
    dv=devices/g0082; git cat-file -e "$2:$dv" 2>/dev/null || dv=devices/horse_popular
    # and, since the framework RRO's family recipe (vendors/xgimi/lines/z9x/app), the family and vendor folders of its
    # include chain (devices/_family and devices/_vendor before cleanup step 4c) and the alias table; since cleanup
    # step 4a the vendor layer (vendors/: HAL adapters, modules, since 4c the family layers)
    for f in devices/_family devices/_vendor devices/ALIASES.tsv vendors; do git cat-file -e "$2:$f" 2>/dev/null && dv="$dv $f"; done
    # shellcheck disable=SC2086
    mkdir -p "$d" && git archive "$2" apps tools/devices $dv | tar -x -C "$d" || return 1
    # ignored inputs of a pinned app: the AirPlay native libs of the pin itself (build_apk.sh never compiles jni/,
    # and this checkout's lib/ may already hold a newer library than the released pin, e.g. 1.0.12)
    a=$(python3 -B tools/devices/assemble_app.py --root "$d" --app-dir Z9xAirPlay)   # its folder at that commit
    if [ -d "$d/$a" ] && [ -f "$G/devices/g0082/pins/Z9xAirPlay.apk" ]; then
      ( cd "$d/$a" && unzip -q -o "$G/devices/g0082/pins/Z9xAirPlay.apk" 'lib/*' ) || return 1
    fi
  fi
  src=$(src_of "$d" "$1" "$W/at_tree_$1") || return 1
  ( cd "$d" && BUILD_DIR="$W/at_$1" VERSION_CODE="$3" VERSION_NAME="$4" TMDB_KEY_FILE="$5" \
      sh apps/build_apk.sh "$src" "$W/$1.at.apk" ) > "$W/$1.at.log" 2>&1 || return 1
  shasum -a 256 "$W/$1.at.apk" | cut -d' ' -f1
}
for n in $APKS; do
  want=$(pin_of "$n")
  [ -z "$want" ] && continue
  have=$(shasum -a 256 "devices/g0082/pins/$n.apk" | cut -d' ' -f1)
  [ "$want" = "$have" ] || red "devices/g0082/pins/$n.apk is $have, PINS.sha256 says $want"
done
NB=0
for n in $REBUILD; do
  pin=devices/g0082/pins/$n.apk
  case $n in
    LumenBridge*)   # the 1.0.8 bridges are gone since 1.1.0: a stale ignored file of an old checkout
      red "$n: the 1.0.8 bridges are gone since 1.1.0, delete $pin"; continue ;;
  esac
  D=$(python3 -B tools/devices/assemble_app.py --app-dir "$n")
  # its source: a folder with its own manifest or app.layers, or a Z9X recipe (devices/g0082/app or a family's)
  if [ ! -f "$D/AndroidManifest.xml" ] && [ ! -f "$D/app.layers" ] && \
     ! python3 -B tools/devices/assemble_app.py --recipes g0082 | cut -f1 | grep -qx "$n"; then
    red "$n: no source tree $D"; continue
  fi
  badge=$("$AAPT2" dump badging "$pin" 2>/dev/null | head -1)
  vc=$(printf '%s' "$badge" | sed -n "s/.* versionCode='\([^']*\)'.*/\1/p")
  vn=$(printf '%s' "$badge" | sed -n "s/.* versionName='\([^']*\)'.*/\1/p")
  if [ -z "$vc" ] || [ -z "$vn" ]; then red "$n: cannot read the version of $pin"; continue; fi
  out=$W/$n.apk
  # Lumen Home 1.0.5 carries the TMDB key as an asset (build_apk.sh TMDB_KEY_FILE; the key never enters the
  # tree): a pin with that asset is rebuilt with the same key file, so it can match byte for byte. From 1.0.11 on
  # HEAD builds Home with the key again (hero art for a Continue item that has only a frame grab, the weekly
  # showcase): every pin since 1.0.9 was built without it, so TMDB was off on the Z9X. The pin rebuilds as pinned.
  key= pinkey=
  if [ "$n" = Z9xHome ] && unzip -l "$pin" assets/tmdb_key >/dev/null 2>&1; then
    pinkey=${TMDB_KEY_FILE:-$HOME/.lumen-keys/tmdb.txt}
    [ -r "$pinkey" ] || { red "$n: the pin carries a TMDB key, but $pinkey is not readable"; continue; }
  fi
  if [ "$n" = Z9xHome ]; then
    key=${TMDB_KEY_FILE:-$HOME/.lumen-keys/tmdb.txt}
    [ -r "$key" ] || { red "$n: Lumen Home ships with the TMDB key, but $key is not readable"; continue; }
  fi
  if ! src=$(src_of "$G" "$n" "$W/tree_$n"); then red "$n: its recipe does not assemble ($W/tree_$n.log)"; continue; fi
  if ! BUILD_DIR="$W/$n" VERSION_CODE="$vc" VERSION_NAME="$vn" TMDB_KEY_FILE="$key" sh apps/build_apk.sh "$src" "$out" > "$W/$n.log" 2>&1; then
    red "$n: build failed ($W/$n.log)"; tail -5 "$W/$n.log" | sed 's/^/    /' | tee -a "$LOG"; continue
  fi
  NB=$((NB + 1))
  got=$(shasum -a 256 "$out" | cut -d' ' -f1)
  have=$(shasum -a 256 "$pin" | cut -d' ' -f1)
  want=$(pin_of "$n")
  nxt=$(next_of "$n" 3); ncm=$(next_of "$n" 2)
  if [ "$got" = "$have" ] && { [ -z "$want" ] || [ "$got" = "$want" ]; }; then
    say "  $n $vn/$vc: identical to the pin ($got)${want:+, PINS.sha256 too}"
    [ -n "$nxt" ] && red "$n: HEAD rebuilds the pin again, its devices/g0082/pins/next.tsv row is stale (remove it, re-record)"
  elif [ -n "$nxt" ] && [ "$got" = "$nxt" ]; then
    at=$(pin_at_commit "$n" "$ncm" "$vc" "$vn" "$pinkey")
    if [ -n "$at" ] && [ "$at" = "$have" ] && { [ -z "$want" ] || [ "$at" = "$want" ]; }; then
      say "  $n $vn/$vc: HEAD builds the accepted next-release APK ($got, z9x_next.tsv); the pin rebuilds from $ncm ($at)"
    else
      red "$n $vn/$vc: HEAD builds the accepted next-release APK, but $ncm builds ${at:-nothing ($W/$n.at.log)}, pinned $have"
    fi
  else
    if unzip -l "$pin" classes.dex >/dev/null 2>&1 || unzip -l "$out" classes.dex >/dev/null 2>&1; then
      a=$(unzip -p "$pin" classes.dex 2>/dev/null | shasum -a 256 | cut -d' ' -f1)
      b=$(unzip -p "$out" classes.dex 2>/dev/null | shasum -a 256 | cut -d' ' -f1)
      if [ "$a" = "$b" ]; then what="resources / signature (classes.dex identical)"; else what="code (classes.dex differs)"; fi
    else
      what="resources / signature (no code)"
    fi
    red "$n $vn/$vc: rebuilt $got, pinned $have${want:+, PINS.sha256 $want}${nxt:+, accepted next-release $nxt}: $what"
  fi
done
say "rebuilt: $NB of $(printf '%s\n' $REBUILD | grep -c .) planned ($(printf '%s\n' $APKS | grep -c .) pinned APKs)"

# ---------------------------------------------------------------- 3. shared sources
# no projector app holds shared copies: the Z9X, HB and Play 6 apps are assembled from their recipes, which take
# apps/LumenProjector/core and vendors/xgimi/hal/hidl as bases and refuse a copy of a shared file
for r in g0082:Z9xProjector g0130:HbProjector g0058:Play6Projector; do
  out=$(python3 -B tools/devices/assemble_app.py --device "${r%%:*}" --app "${r#*:}" 2>&1); rc=$?
  if [ $rc = 0 ]; then say "  assemble ${r#*:}: OK"; else red "assemble ${r#*:}: $out"; fi
done
# the Android power menu: one list and one power off / restart screen in the one framework RRO of every model
# (apps/overlays/framework, each model's recipe adds only its data folder)
out=$(python3 -B apps/overlays/framework/test/power_menu_test.py 2>&1); rc=$?
if [ $rc = 0 ]; then say "  $(printf '%s' "$out" | tail -1)"; else red "power_menu_test: $out"; fi

# ---------------------------------------------------------------- 4. languages, 5. Z9X HAL callers
out=$(python3 -B apps/i18n/gen.py --check-only 2>&1); rc=$?
if [ $rc = 0 ]; then say "  gen.py --check-only: $(printf '%s' "$out" | tail -1)"; else red "gen.py --check-only: $out"; fi
out=$(python3 -B tools/devices/assemble_app.py --device g0082 --app Z9xProjector --out "$W/hal_tree" --quiet 2>&1 &&
  python3 -B apps/check_hal_callers.py "$W/hal_tree/src" 2>&1); rc=$?
if [ $rc = 0 ]; then say "  $out"; else red "$out"; fi
# ---------------------------------------------------------------- 6. the theme: the generated
# Theme, Curves, Palette and the resource outputs are what tools/theme/tokens.json gives, no raw UI value is left
# outside the theme (--strict), and the STRICT_EXEMPT apps hold no more than tools/theme/baseline.tsv allows
out=$(python3 -B tools/theme/gen_theme.py --check 2>&1 && python3 -B tools/theme/check_theme.py 2>&1 \
  && python3 -B tools/theme/check_theme.py --strict 2>&1); rc=$?
if [ $rc = 0 ]; then say "  $(printf '%s' "$out" | tail -1)"; else red "theme: $out"; fi

# ---------------------------------------------------------------- inputs unchanged during the run
hash_inputs "$W/inputs.end"
if ! cmp -s "$W/inputs.now" "$W/inputs.end"; then
  red "Z9X inputs changed during the run:"
  diff "$W/inputs.now" "$W/inputs.end" | sed 's/^/    /' | tee -a "$LOG"
fi

if [ $RED = 1 ]; then
  say "z9x_gate: RED (nothing edited, reverted or recorded; scratch kept: $W)"
  exit 1
fi
if [ $RECORD = 1 ]; then
  { echo "# z9x_gate.sh --record $(date '+%Y-%m-%d %H:%M:%S'), full=$FULL, $(wc -l < "$W/inputs.now" | tr -d ' ') inputs"
    cat "$W/inputs.now"; } > "$OK_FILE.tmp" && mv "$OK_FILE.tmp" "$OK_FILE"
  say "recorded: $OK_FILE"
fi
rm -rf "$W"
say "z9x_gate: GREEN"
exit 0
