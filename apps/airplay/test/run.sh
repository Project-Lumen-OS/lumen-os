#!/bin/sh
# Lumen AirPlay host checks (plain Java, no android.jar): the casting screen's rules and its model table (the generated
# assets/cast/models.tsv must be current: tools/devices/cast_models.py check), then the wiring of the casting screen
# (manifest entry, the menu's action, the Miracast control permission). sh test/run.sh ; exit 0 = all passed.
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
M="$HERE/AndroidManifest.xml"
bad=0
grep -q '<action android:name="org.lumen.cast.SCREEN" />' "$M" || { echo "FAIL manifest: no org.lumen.cast.SCREEN"; bad=1; }
grep -A12 'android:name=".CastActivity"' "$M" | grep -q 'android.intent.category.LEANBACK_LAUNCHER' \
  || { echo "FAIL manifest: the casting screen has no Home tile (LEANBACK_LAUNCHER)"; bad=1; }
grep -q 'uses-permission android:name="org.lumen.miracast.permission.CONTROL"' "$M" \
  || { echo "FAIL manifest: no Miracast control permission"; bad=1; }
# screen mirroring on a cable: the open casting screen turns Wi-Fi on once per opening (CastRules.wifiForMirroring)
CA="$HERE/src/org/lumen/airplay/CastActivity.java"
grep -q 'uses-permission android:name="android.permission.CHANGE_WIFI_STATE"' "$M" \
  || { echo "FAIL manifest: the casting screen cannot turn Wi-Fi on (CHANGE_WIFI_STATE)"; bad=1; }
grep -A4 '            Player p = readPlayer();' "$CA" | grep -q '            mirroringWifi(k);' \
  || { echo "FAIL casting screen: the screen mirroring Wi-Fi rule is not asked on each read"; bad=1; }
grep -q 'if (!CastRules.wifiForMirroring(card, wm.isWifiEnabled(), wifiAsked)) return;' "$CA" \
  && grep -A2 'if (!CastRules.wifiForMirroring(card, wm.isWifiEnabled(), wifiAsked)) return;' "$CA" | grep -q 'wifiAsked = true;' \
  && grep -q 'boolean ok = wm.setWifiEnabled(true);' "$CA" \
  || { echo "FAIL casting screen: Wi-Fi for screen mirroring not by the rule, not once, or never turned on"; bad=1; }
grep -A3 'AirPlayService.addListener(this);' "$CA" | grep -q 'wifiAsked = false;' \
  || { echo "FAIL casting screen: the once-per-opening mark is never reset"; bad=1; }
grep -q 'CASTING_ACTION = "org.lumen.cast.SCREEN"' "$G/apps/core/lumen-menu/src/org/lumen/projector/panel/ModuleScreens.java" \
  || { echo "FAIL menu: the casting row opens another action"; bad=1; }
grep -q '"org.lumen.airplay"' "$G/apps/home/src/org/lumen/home/model/AppOrder.java" \
  && { echo "FAIL home: org.lumen.airplay hidden by default, no tile"; bad=1; }
# the receiver screen is read across the room: the code, the status and the now playing lines keep their size
MA="$HERE/src/org/lumen/airplay/MirrorActivity.java"
for v in STATUS:BODY_AIRPLAY_STATUS PIN_CODE:DISPLAY_AIRPLAY_PIN ARTIST:TITLE_AIRPLAY_ARTIST ALBUM:BODY_AIRPLAY_ALBUM TIME:CAPTION_AIRPLAY_TIME; do
  grep -qE "${v%%:*} = Theme\.Text\.${v#*:}[,;]" "$MA" || { echo "FAIL receiver screen: ${v%%:*} is not Text.${v#*:}"; bad=1; }
done
# digits keep their order in a right to left language (an Arabic UI showed the code 4829 as 9 2 8 4), the now
# playing lines stand at the column's start next to the cover
grep -q 'pinCode.setTextDirection(View.TEXT_DIRECTION_LTR);' "$MA" || { echo "FAIL receiver screen: the code follows the UI direction"; bad=1; }
grep -q 'time.setTextDirection(View.TEXT_DIRECTION_LTR);' "$MA" || { echo "FAIL receiver screen: the time follows the UI direction"; bad=1; }
[ "$(grep -c 'setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);' "$MA")" = 4 ] || { echo "FAIL receiver screen: now playing lines not at the column start"; bad=1; }
# the gap between the cover and the now playing lines is on the cover's side (in Arabic a left padding put the
# lines and the progress bar against the cover)
grep -q 'col.setPaddingRelative(px(Theme.Space.PAGE_PAD_H), 0, 0, 0);' "$MA" || { echo "FAIL receiver screen: the now playing column's gap is not on the cover's side"; bad=1; }
# screen mirroring's peer discovery is held off while a session plays (1.0.14, RS30 report 2026-12-07: its scans
# take the radio off the access point's channel every second): the method the receiver knows, held at the session
# start and renewed well within the lease, ended with the session
AS="$HERE/src/org/lumen/airplay/AirPlayService.java"
grep -q 'static final String HOLD_DISCOVERY = "hold_discovery";' "$AS" \
  && grep -q 'HOLD_DISCOVERY = "hold_discovery";' "$G/apps/miracast/src/org/lumen/miracast/core/Control.java" \
  || { echo "FAIL discovery hold: AirPlay and the receiver name the call differently"; bad=1; }
grep -A5 '            if (active) {' "$AS" | grep -q 'discoveryHold.run();' || { echo "FAIL discovery hold: not held when a session starts"; bad=1; }
grep -A10 '            if (active) {' "$AS" | grep -q 'holdMiracastDiscovery(0);' || { echo "FAIL discovery hold: not ended with the session"; bad=1; }
grep -A3 'public void run() {' "$AS" | grep -q 'main.postDelayed(this, DISCOVERY_RENEW_MS);' || { echo "FAIL discovery hold: never renewed"; bad=1; }
hold=$(sed -n 's/.*static final long DISCOVERY_HOLD_MS = \([0-9_]*\);.*/\1/p' "$AS" | tr -d _)
renew=$(sed -n 's/.*static final long DISCOVERY_RENEW_MS = \([0-9_]*\);.*/\1/p' "$AS" | tr -d _)
[ -n "$hold" ] && [ -n "$renew" ] && [ $((renew * 2)) -le "$hold" ] && [ "$hold" -le 120000 ] \
  || { echo "FAIL discovery hold: lease $hold ms, renewal every $renew ms (renew at most half the lease, lease <= 120 s)"; bad=1; }
[ "$bad" = 0 ] || exit 1
# the native audio timeline (C++ host simulation of jni/glue/pcm_timeline.h)
sh "$HERE/test/native/run.sh"
echo "airplay run.sh: ALL PASSED"
