#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# CEC tools module host test (apps/modules/cec-tools): its /api/ through Lumen Core's capability cec (CecApi), its rows
# and manifest, the page (HDMI-CEC Inspector) wired to the projector, the credits.
#   sh apps/modules/cec-tools/test/run.sh        (GSI=<tree>: the tree of the shared sources; default: this one)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=${GSI:-$(cd "$HERE/../../.." && pwd)}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/cectools.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
N=$GSI/apps/core/lumen-netapi/src/org/lumen/netapi
C=$GSI/apps/core/lumen-control/src/org/lumen/control
M=$GSI/apps/core/lumen-module-api/src/org/lumen/moduleapi
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$N/Http.java" "$N/HttpServer.java" "$N/Pairing.java" \
  "$C/vcontrol/Json.java" "$C/utils/LanAddress.java" "$M/CoreProtocol.java" "$M/CorePort.java" \
  "$GSI/apps/core/lumen-module-web/src/org/lumen/moduleweb/WebAccess.java" \
  "$HERE/src/org/lumen/module/cectools/CecApi.java" "$HERE/test/CecApiTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.cectools.CecApiTest
fail() { echo "FAIL $*"; exit 1; }
R=$HERE/assets/lumen_module/rows.tsv
grep -qx "$(printf 'row\tgeneral\tcec_tools\tscreen\tcec_tools_name\t.CecScreen')" "$R" || fail "the General row opens CecScreen"
grep -qx "$(printf 'default\tcec_tools_web\toff')" "$R" || fail "Web access is off by default"
grep -qx "$(printf 'run\tcec_tools_web')" "$R" || fail "the page runs only while Web access is on"
[ "$(grep -c 'android:permission="org.lumen.permission.MODULE_HOST"' "$HERE/AndroidManifest.xml")" = 3 ] \
  || fail "the screen, the report screen and the run service are guarded by MODULE_HOST"
grep -q 'org.lumen.permission.CORE' "$HERE/AndroidManifest.xml" || fail "the module asks Core"
# "Send EDID and CEC logs for analysis" (lumen-hdmi-report): its row, its screen in this package, the page's paths
# before the inspector's own, the page's button after the pairing
grep -qx "$(printf 'row\tgeneral\tcec_tools_report\tscreen\tlumen_hdmi_report_title\t.CecReportScreen')" "$R" || fail "the report row"
grep -q 'class CecReportScreen extends ReportScreen' "$HERE/src/org/lumen/module/cectools/CecReportScreen.java" || fail "the report screen"
grep -q 'return ReportApi.chain(HdmiReports.api(this, link), new CecApi(link));' "$HERE/src/org/lumen/module/cectools/CecToolsService.java" \
  || fail "the page's report paths"
for m in lumen-privacy lumen-hdmi-report; do grep -qx "module    $m" "$HERE/app.layers" || fail "the recipe takes $m"; done
grep -q "file      apps/core/lumen-hdmi-report/share/lumen-report.js assets/web/js/lumen-report.js" "$HERE/app.layers" || fail "the recipe takes lumen-report.js"
[ "$(grep -n 'lumen-pair.js\|lumen-report.js' "$HERE/assets/web/index.html" | cut -d: -f2 | tr -d ' \n')" = '<scriptsrc="js/lumen-pair.js"></script><scriptsrc="js/lumen-report.js"></script>' ] \
  || fail "the page's report button after the pairing"
# the page: the pairing and the projector before the inspector, the inspector's own scripts, no other host
I=$HERE/assets/web/index.html
grep -q '<script src="js/lumen-pair.js"></script>' "$I" || fail "the page pairs"
[ "$(grep -n 'lumen-pair.js\|lumen-cec.js\|js/app.js' "$I" | cut -d: -f1 | tr '\n' ' ')" = "$(grep -n 'lumen-pair.js\|lumen-cec.js\|js/app.js' "$I" | cut -d: -f1 | sort -n | tr '\n' ' ')" ] || fail "script order"
if grep -n '<script[^>]*src="http\|<script>' "$I"; then fail "a script from elsewhere or inline (the page's CSP refuses it)"; fi
grep -q "localStorage.setItem('cec-endpoint', 'api/cec/send')" "$HERE/assets/web/js/lumen-cec.js" || fail "Send goes to the projector"
grep -q 'Avalones' "$I" "$HERE/res/values/strings.xml" || fail "the credits"
grep -q 'Avalones' "$HERE/res/values-ru/strings.xml" || fail "the Russian credits"
grep -q "file      apps/core/lumen-module-web/share/lumen-pair.js assets/web/js/lumen-pair.js" "$HERE/app.layers" || fail "the recipe takes lumen-pair.js"
# no PC bridge or Python helper in the module
[ ! -e "$HERE/assets/web/tools" ] || fail "the PC bridge is not part of the module"
echo "cec-tools rows, manifest and page: ok"
