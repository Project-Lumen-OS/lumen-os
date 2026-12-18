#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-module-web host test: WebAccess (the page's files, path tricks, auth_guard, pairing, headers) on lumen-netapi's
# Http, HttpServer and Pairing, and the Android half compiled against the platform headers when they are at hand.
#   sh apps/core/lumen-module-web/test/run.sh        (GSI=<tree>: the tree of the shared sources; default: this one)
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=${GSI:-$(cd "$HERE/../../.." && pwd)}
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/moduleweb.XXXXXX") || exit 2
trap 'rm -rf "$OUT"' EXIT
N=$GSI/apps/core/lumen-netapi/src/org/lumen/netapi
C=$GSI/apps/core/lumen-control/src/org/lumen/control
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/c" "$N/Http.java" "$N/HttpServer.java" "$N/Pairing.java" \
  "$C/vcontrol/Json.java" "$C/utils/LanAddress.java" "$GSI/apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java" \
  "$HERE/src/org/lumen/moduleweb/WebAccess.java" "$HERE/test/WebAccessTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/c" org.lumen.moduleweb.WebAccessTest
# the Android half against the platform headers (the build's own classpath, tools/arch: android.jar of the SDK)
AJ=${ANDROID_JAR:-${ANDROID_HOME:-${ANDROID_SDK:-}}/platforms/android-34/android.jar}
if [ -f "$AJ" ]; then
  M=$GSI/apps/core/lumen-module-api/src/org/lumen/moduleapi
  "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/a" -cp "$AJ:$OUT/c" \
    -sourcepath "$GSI/apps/core/lumen-ui/src:$GSI/apps/core/lumen-qr/src" "$M"/*.java \
    "$HERE/src/org/lumen/moduleweb/android/WebService.java" "$HERE/src/org/lumen/moduleweb/android/WebScreen.java"
  echo "lumen-module-web Android half: compiles against $(basename "$(dirname "$AJ")")"
else
  echo "lumen-module-web Android half: no android.jar (ANDROID_JAR), compile left to the app build"
fi
# the page's half of the pairing sends the token in the header only, never in an address
grep -q "headers.set('Authorization', 'Bearer ' + token())" "$HERE/share/lumen-pair.js"
if grep -n "token=" "$HERE/share/lumen-pair.js"; then echo "FAIL the token in an address"; exit 1; fi
echo "lumen-pair.js: header only"
