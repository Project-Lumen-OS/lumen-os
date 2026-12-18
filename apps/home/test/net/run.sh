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
  "$G"/apps/core/lumen-download/src/org/lumen/download/*.java "$G/apps/core/lumen-download/test/org/lumen/download/RedirectMock.java" \
  "$G/apps/core/lumen-privacy/src/org/lumen/privacy/LumenServers.java" \
  "$T/photos/UrlHttpGateTest.java" "$T/img/ArtDownloadGateTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.home.photos.UrlHttpGateTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.home.img.ArtDownloadGateTest
# the wiring no host test runs: the Android side hands the switch over, and the recipe names the one request
has() { grep -q -F -- "$2" "$HERE/$1" || { echo "FAIL home net wiring: $3"; exit 1; }; }
lacks() { if grep -q -F -- "$2" "$HERE/$1"; then echo "FAIL home net wiring: $3"; exit 1; fi; }
has src/org/lumen/home/img/ImageLoader.java 'ArtDownload.get(url, u -> NoContact.allows(mApp, u), TMDB,' "ImageLoader hands NoContact.allows to ArtDownload"
lacks src/org/lumen/home/img/ImageLoader.java 'openConnection' "ImageLoader opens a connection of its own"
has src/org/lumen/home/photos/GalleryJob.java 'new UrlHttp(u -> org.lumen.privacy.NoContact.allows(c, u))' "GalleryJob hands NoContact.allows to UrlHttp"
has src/org/lumen/home/photos/UrlHttp.java 'ParallelDownload.request(opener, url, c -> { }, c -> {' "UrlHttp goes over ParallelDownload.request, the key as the first-address header"
lacks src/org/lumen/home/photos/UrlHttp.java 'setInstanceFollowRedirects(true)' "UrlHttp leaves a redirect to the JDK"
grep -q '^module[[:space:]]*lumen-download' "$HERE/app.layers" || { echo "FAIL home net wiring: app.layers names lumen-download"; exit 1; }
echo "Home net gate tests: OK"
