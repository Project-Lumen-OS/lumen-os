#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# EDID info module host test (apps/modules/edid-info): its /api/ through Lumen Core's capability edid, read only
# (EdidApi, edid_guard), its rows and manifest, the page (HDMI Edid Center) wired to the projector, the credits, and
# what of the tool the module does not carry (the EDID collection, the reference files, the PC server).
#   sh apps/modules/edid-info/test/run.sh        (GSI=<tree>: the tree of the shared sources; default: this one)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=${GSI:-$(cd "$HERE/../../.." && pwd)}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/edidinfo.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
N=$GSI/apps/core/lumen-netapi/src/org/lumen/netapi
C=$GSI/apps/core/lumen-control/src/org/lumen/control
M=$GSI/apps/core/lumen-module-api/src/org/lumen/moduleapi
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" "$N/Http.java" "$N/HttpServer.java" "$N/Pairing.java" \
  "$C/vcontrol/Json.java" "$C/utils/LanAddress.java" "$M/CoreProtocol.java" "$M/CorePort.java" \
  "$GSI/apps/core/lumen-module-web/src/org/lumen/moduleweb/WebAccess.java" \
  "$HERE/src/org/lumen/module/edidinfo/EdidApi.java" "$HERE/test/EdidApiTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.module.edidinfo.EdidApiTest
fail() { echo "FAIL $*"; exit 1; }
R=$HERE/assets/lumen_module/rows.tsv
grep -qx "$(printf 'row\tgeneral\tedid_info\tscreen\tedid_info_name\t.EdidScreen')" "$R" || fail "the General row opens EdidScreen"
grep -qx "$(printf 'default\tedid_info_web\toff')" "$R" || fail "Web access is off by default"
grep -qx "$(printf 'run\tedid_info_web')" "$R" || fail "the page runs only while Web access is on"
[ "$(grep -c 'android:permission="org.lumen.permission.MODULE_HOST"' "$HERE/AndroidManifest.xml")" = 3 ] \
  || fail "the screen, the report screen and the run service are guarded by MODULE_HOST"
# "Send EDID and CEC logs for analysis" (lumen-hdmi-report): its row, its screen in this package, the page's paths
# before EdidApi (which stays GET only for every other path), the page's button after the pairing
grep -qx "$(printf 'row\tgeneral\tedid_info_report\tscreen\tlumen_hdmi_report_title\t.EdidReportScreen')" "$R" || fail "the report row"
grep -q 'class EdidReportScreen extends ReportScreen' "$HERE/src/org/lumen/module/edidinfo/EdidReportScreen.java" || fail "the report screen"
grep -q 'return ReportApi.chain(HdmiReports.api(this, link), new EdidApi(link));' "$HERE/src/org/lumen/module/edidinfo/EdidInfoService.java" \
  || fail "the page's report paths"
for m in lumen-privacy lumen-hdmi-report; do grep -qx "module    $m" "$HERE/app.layers" || fail "the recipe takes $m"; done
grep -q "file      apps/core/lumen-hdmi-report/share/lumen-report.js assets/web/js/lumen-report.js" "$HERE/app.layers" || fail "the recipe takes lumen-report.js"
[ "$(grep -n 'lumen-pair.js\|lumen-report.js' "$HERE/assets/web/index.html" | cut -d: -f2 | tr -d ' \n')" = '<scriptsrc="js/lumen-pair.js"></script><scriptsrc="js/lumen-report.js"></script>' ] \
  || fail "the page's report button after the pairing"
I=$HERE/assets/web/index.html
grep -q '<script src="js/lumen-pair.js"></script>' "$I" || fail "the page pairs"
grep -q '<script src="js/lumen-edid.js"></script>' "$I" || fail "the page reads the projector's EDID"
if grep -n '<script[^>]*src="http\|<script>' "$I"; then fail "a script from elsewhere or inline (the page's CSP refuses it)"; fi
grep -q "if (method !== 'GET')" "$HERE/assets/web/js/lumen-edid.js" || fail "the page answers a save itself (read only)"
grep -q 'Avalones' "$I" "$HERE/res/values/strings.xml" || fail "the credits"
grep -q 'Avalones' "$HERE/res/values-ru/strings.xml" || fail "the Russian credits"
grep -q "file      apps/core/lumen-module-web/share/lumen-pair.js assets/web/js/lumen-pair.js" "$HERE/app.layers" || fail "the recipe takes lumen-pair.js"
# what the module does not carry: third-party EDID files (the collection, samples of other makers' displays), the
# reference sources and the HDFury page of the tool's _ref, its PC server
for x in collection samples _ref server.py tools; do
  [ ! -e "$HERE/assets/web/$x" ] || fail "assets/web/$x is not part of the module"
done
if find "$HERE" -name '*.bin' -o -name '*.BIN' -o -name '*.inf' | grep .; then fail "an EDID file in the module"; fi
# the files ported from edid-decode keep its MIT licence and notice, the module carries the licence text
for f in edid.js edid-text.js data-tables.js edid-tables-gen.js; do
  head -3 "$HERE/assets/web/js/$f" | grep -q 'SPDX-License-Identifier[:] MIT' || fail "js/$f: edid-decode's MIT header"
  head -3 "$HERE/assets/web/js/$f" | grep -q 'Red Hat' || fail "js/$f: edid-decode's copyright"
done
grep -q 'Permission is hereby granted, free of charge' "$HERE/assets/licenses/edid-decode.txt" || fail "edid-decode's licence text"
if grep -rn -i 'deep[s]eek\|C:\\\|_Edid/decode' "$HERE/assets"; then fail "a path or tool of the author's PC"; fi
echo "edid-info rows, manifest and page: ok"
