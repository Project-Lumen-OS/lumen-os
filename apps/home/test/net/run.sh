#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Home's own requests under "No contact with Lumen servers" (plain JDK, no android.jar): the Gallery's photos
# (UrlHttp) and the art of every card (ArtDownload) go over the one request of apps/core/lumen-download, so a redirect
# is followed by hand and the switch is asked before EVERY connection, the first address and each hop. The test double
# is the shared one of lumen-download (a local origin and a proxy that every other host goes through: the connections
# that reach it are the connections a client made to a host it was refused). sh apps/home/test/net/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
G=$(cd "$HERE/../.." && pwd)
if [ -z "${JAVA_HOME:-}" ]; then JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17); fi
OUT=$(mktemp -d "${TMPDIR:-/tmp}/home_net.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
S=$HERE/src/org/lumen/home
T=$HERE/test/net/org/lumen/home
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$S/photos/UrlHttp.java" "$S/photos/Http.java" "$S/img/ArtDownload.java" \
  "$G"/apps/core/lumen-download/src/org/lumen/download/*.java "$G/apps/core/lumen-download/test/support/org/lumen/download/RedirectMock.java" \
  "$G/apps/core/lumen-privacy/src/org/lumen/privacy/LumenServers.java" \
  "$T/photos/UrlHttpGateTest.java" "$T/img/ArtDownloadGateTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.home.photos.UrlHttpGateTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.home.img.ArtDownloadGateTest
echo "Home net gate tests: OK"
