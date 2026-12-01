#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Emulator check of lumen-ui notices from an app with no activity (the gmpf projector app's case), on a running Android
# TV emulator (never a projector):
#   bash apps/core/lumen-ui/test/emu/run.sh SERIAL OUT [LOCALES]        (default LOCALES "ru-RU ar-EG")
# Builds org.lumen.toastcheck (test/emu: Post.java + lumen-ui + the wall colour texts, the repo's platform test key),
# installs it with the overlay right, then per locale: the old custom toast posted from an overlay panel (the system
# drops it), the new notice (the card window), its time, a replacing notice, the card window's flags. Screens in
# OUT/<locale>/*.png, verdicts in OUT/RESULT.txt (card pixels of exactly the card colour = full opacity). An image
# whose platform key is the repo's test key grants INTERNAL_SYSTEM_WINDOW: the trusted card, as on the projectors;
# any other image gives the touchable card. Env: ADB, PY (a python with PIL), ANDROID_SDK, JAVA_HOME.
set -u
G=$(cd "$(dirname "$0")/../../../../.." && pwd)
# an emulator suite: without a serial it is skipped (exit 77, tools/arch/suites.sh reports SKIP), never red
[ -n "${1:-}" ] || { echo "SKIP: an emulator check, give the serial of an emulator: bash $0 SERIAL OUT [LOCALES]"; exit 77; }
S=$1; O=${2:?out}; LOCALES=${3:-"ru-RU ar-EG"}
mkdir -p "$O"; O=$(cd "$O" && pwd)
A="${ADB:-adb} -s $S"; PY=${PY:-python3}
R=$O/RESULT.txt; : > "$R"
say() { echo "$*" | tee -a "$R"; }

T=$O/tree; rm -rf "$T" "$O/build"; mkdir -p "$T/src/org/lumen/toastcheck" "$T/res"
cp "$G/apps/core/lumen-ui/test/emu/AndroidManifest.xml" "$T/"
cp "$G/apps/core/lumen-ui/test/emu/Post.java" "$T/src/org/lumen/toastcheck/"
cp -R "$G/apps/core/lumen-ui/src/org" "$T/src/"
for d in "$G"/apps/core/lumen-wallcolor/res/values*; do
  mkdir -p "$T/res/$(basename "$d")"; cp "$d/lumen_strings_wallcolor.xml" "$T/res/$(basename "$d")/"
done
( cd "$G" && BUILD_DIR=$O/build sh apps/build_apk.sh "$T" "$O/toastcheck.apk" ) > "$O/build.log" 2>&1 \
  || { say "FAIL build (build.log)"; tail -20 "$O/build.log"; exit 1; }
say "ok   built toastcheck.apk from $(git -C "$G" rev-parse --short HEAD 2>/dev/null)"
[ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || { say "FAIL $S has not booted"; exit 1; }
$A shell settings put global hidden_api_policy 1
$A shell settings put global verifier_verify_adb_installs 0
$A shell settings put global package_verifier_enable 0
$A uninstall org.lumen.toastcheck > /dev/null 2>&1
$A install -r "$O/toastcheck.apk" > "$O/install.log" 2>&1 || { say "FAIL install"; cat "$O/install.log"; exit 1; }
$A shell appops set org.lumen.toastcheck SYSTEM_ALERT_WINDOW allow
$A shell appops set org.lumen.toastcheck WRITE_SETTINGS allow
# notifications allowed as for the projector app: without them the system drops any toast first ("Suppressing toast")
$A shell pm grant org.lumen.toastcheck android.permission.POST_NOTIFICATIONS
$A shell pm grant org.lumen.toastcheck android.permission.CHANGE_CONFIGURATION
ISW=$($A shell dumpsys package org.lumen.toastcheck | grep -c "android.permission.INTERNAL_SYSTEM_WINDOW: granted=true")
say "info $($A shell dumpsys package org.lumen.toastcheck | grep -m1 -o 'appId=[0-9]*'), INTERNAL_SYSTEM_WINDOW granted: $ISW (1 = trusted overlay path, 0 = touchable path)"

post() { $A shell am broadcast -n org.lumen.toastcheck/.Post --es how "$@" > /dev/null; }
shot() { $A exec-out screencap -p > "$1"; }
cards() { $A shell dumpsys window windows | grep -c 'Window{[0-9a-f]* u0 LumenToast}'; }
el() { echo $(( ($(date +%s%N) - T) / 1000000 )); }
at() { local w=$(( $1 - $(el) )); [ $w -gt 0 ] && sleep "$(awk "BEGIN{print $w/1000}")"; return 0; }
since() { $A shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r'; }
pix() { "$PY" - "$1" <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB"); w, h = im.size
n = 0
for y in range(h - h // 4, h):
    for x in range(w // 6, w - w // 6):
        r, g, b = im.getpixel((x, y))
        if abs(r - 0x16) <= 2 and abs(g - 0x1A) <= 2 and abs(b - 0x21) <= 2: n += 1
print(n)
PY
}
bad=0
for L in $LOCALES; do
  D=$O/$L; mkdir -p "$D"
  post locale --es l "$L"; sleep 6
  $A shell input keyevent HOME; sleep 4
  say "== $L (persist.sys.locale $($A shell getprop persist.sys.locale | tr -d '\r'))"
  # the old way: the custom toast from the panel, no activity of the app in front
  t0=$(since); post old; sleep 0.8; shot "$D/1_old.png"; sleep 4.5
  blocked=$($A shell "logcat -d -T '$t0'" | grep -c 'Blocking custom toast from package org.lumen.toastcheck')
  po=$(pix "$D/1_old.png")
  say "     old custom toast: blocked by the system $blocked x, card pixels $po"
  [ "$blocked" -ge 1 ] && [ "$po" -lt 500 ] || { say "FAIL $L: the old way was expected to be dropped"; bad=1; }
  # the new way: the card window, long (3.5 s); times are read from the post (at() sleeps until ms after it)
  t0=$(since); post new; T=$(date +%s%N)
  at 800; shot "$D/2_new.png"; c1=$(cards); m1=$(el)
  at 2800; shot "$D/3_new_2800ms.png"; c2=$(cards); m2=$(el)
  at 5000; c3=$(cards); shot "$D/4_gone_5000ms.png"; m3=$(el)
  pn=$(pix "$D/3_new_2800ms.png"); pg=$(pix "$D/4_gone_5000ms.png")      # 0.8 s may still be in the fade
  blocked=$($A shell "logcat -d -T '$t0'" | grep -c 'Blocking custom toast')
  clamp=$($A shell "logcat -d -T '$t0'" | grep -c 'with FLAG_NOT_TOUCHABLE and LayoutParams.alpha')
  say "     new notice: card windows $c1 at ${m1} ms, $c2 at ${m2} ms, $c3 at ${m3} ms, card pixels at 2.8 s $pn (gone: $pg), blocked $blocked, alpha clamp $clamp"
  [ "$c1" = 1 ] && [ "$c2" = 1 ] && [ "$c3" = 0 ] && [ "$m2" -lt 3400 ] && [ "$pn" -ge 5000 ] && [ "$pg" -lt 500 ] \
    && [ "$blocked" = 0 ] && [ "$clamp" = 0 ] || { say "FAIL $L: the new notice"; bad=1; }
  # short: gone after 2 s; a second notice replaces the first (its window read while it is up)
  post new --ez long false --ez panel false; T=$(date +%s%N); at 2900; c4=$(cards)
  post new; sleep 0.5; post new --ez panel false; sleep 0.8; c5=$(cards); shot "$D/5_replaced.png"
  $A shell dumpsys window windows | grep -A40 'Window{[0-9a-f]* u0 LumenToast}' > "$D/5_window.txt"
  if [ "$ISW" = 1 ]; then grep -q 'pfl=.*TRUSTED_OVERLAY' "$D/5_window.txt" && grep -q 'fl=NOT_FOCUSABLE NOT_TOUCHABLE' "$D/5_window.txt"
  else grep -q 'fl=NOT_FOCUSABLE NOT_TOUCH_MODAL' "$D/5_window.txt"; fi && fl=ok || { fl=wrong; bad=1; }
  say "     card window flags for this path: $fl ($(grep -m1 -o 'fl=[A-Z_ ]*' "$D/5_window.txt"), $(grep -m1 -o 'pfl=[A-Z_ ]*' "$D/5_window.txt"))"
  say "     short notice gone at 2.9 s: $([ "$c4" = 0 ] && echo yes || echo no), cards after a replacing notice $c5"
  [ "$c4" = 0 ] && [ "$c5" = 1 ] || { say "FAIL $L: short time or replace"; bad=1; }
  post close; sleep 4
done
$A logcat -d -s LumenToast ToastCheck > "$O/logcat_toast.txt"
[ $bad = 0 ] && say "PASS lumen-ui notices on the emulator ($LOCALES)" || say "FAIL lumen-ui notices on the emulator"
exit $bad
