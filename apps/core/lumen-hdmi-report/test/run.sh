#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-hdmi-report host test: ReportTest (the body holds exactly the listed keys, nothing of Core's other answers, the
# EDID and CEC caps, the last 10 minutes, the screen lists every value, No contact with Lumen servers stops the send
# before any connection, the server's answer checked, the page sends exactly its preview once), the texts in every
# language, the page's script, and the Android half against the platform headers when they are at hand.
#   sh apps/core/lumen-hdmi-report/test/run.sh        (GSI=<tree>: the tree of the shared sources; default: this one)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=${GSI:-$(cd "$HERE/../../.." && pwd)}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/hdmireport.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
N=$GSI/apps/core/lumen-netapi/src/org/lumen/netapi
C=$GSI/apps/core/lumen-control/src/org/lumen/control
M=$GSI/apps/core/lumen-module-api/src/org/lumen/moduleapi
S=$HERE/src/org/lumen/hdmireport
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/c" "$N/Http.java" "$N/HttpServer.java" "$N/Pairing.java" \
  "$C/vcontrol/Json.java" "$C/utils/LanAddress.java" "$M/CoreProtocol.java" "$M/CorePort.java" \
  "$GSI/apps/core/lumen-module-web/src/org/lumen/moduleweb/WebAccess.java" \
  "$GSI/apps/core/lumen-privacy/src/org/lumen/privacy/LumenServers.java" \
  "$S/HdmiReport.java" "$S/Texts.java" "$S/Upload.java" "$S/ReportApi.java" "$HERE/test/ReportTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/c" org.lumen.hdmireport.ReportTest
fail() { echo "FAIL $*"; exit 1; }
# every key of Texts has an English text (the other languages: ./gradlew :kt:guardTexts)
for k in $(grep -o '"lumen_hdmi_report_[a-z_]*"' "$S/Texts.java" | tr -d '"' | sort -u); do
  grep -q "name=\"$k\"" "$HERE/res/values/lumen_hdmi_report_strings.xml" || fail "English text $k"
done
# the page's script: only the module's own report paths, Send only by the user's click, nothing to another host
J=$HERE/share/lumen-report.js
grep -q "fetch('api/hdmi-report/text')" "$J" || fail "the page asks the texts"
grep -q "fetch('api/hdmi-report/preview')" "$J" || fail "the page previews"
[ "$(grep -c "fetch('api/hdmi-report/send'" "$J")" = 1 ] || fail "one send in the page"
grep -B3 "fetch('api/hdmi-report/send'" "$J" | grep -q "send.addEventListener('click'" || fail "the send only on the Send click"
if grep -n "https\?://" "$J"; then fail "the page's script names another host"; fi
echo "lumen-report.js: its own paths, Send only on the click"
# the Android half against the platform headers (the build's own classpath, tools/arch: android.jar of the SDK; the
# screen also needs the framework header jar the APK step uses, apps/sdk/framework-full-headers.jar: lumen-ui's
# overlays call hidden window flags)
AJ=${ANDROID_JAR:-${ANDROID_HOME:-${ANDROID_SDK:-}}/platforms/android-34/android.jar}
HJ=${HEADERS_JAR:-$GSI/apps/sdk/framework-full-headers.jar}
if [ -f "$AJ" ]; then
  SP="$GSI/apps/core/lumen-ui/src:$GSI/apps/core/lumen-qr/src:$GSI/apps/core/lumen-module-web/src:$GSI/apps/core/lumen-privacy/src"
  "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/a" -cp "$AJ:$OUT/c" -sourcepath "$SP" \
    "$M"/*.java "$HERE/src/org/lumen/hdmireport/android/HdmiReports.java"
  if [ -f "$HJ" ]; then
    "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/s" -cp "$HJ:$AJ:$OUT/c:$OUT/a" -sourcepath "$SP" \
      "$HERE/src/org/lumen/hdmireport/android/ReportScreen.java"
    echo "lumen-hdmi-report Android half: compiles against $(basename "$(dirname "$AJ")") and the framework headers"
  else
    echo "lumen-hdmi-report Android half: HdmiReports compiles against $(basename "$(dirname "$AJ")"); ReportScreen left to the app build (no framework headers)"
  fi
else
  echo "lumen-hdmi-report Android half: no android.jar (ANDROID_JAR), compile left to the app build"
fi
