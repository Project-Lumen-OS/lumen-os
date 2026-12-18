#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# details_tests.sh: the quick tests of the in-trial installer, alone: CheckTextTest (every engine report line shows as
# a string of the app, never as the engine text), strings_check.py (the texts of both installer apps, the details,
# every language folder complete, no engine text in details(...)) and AddonImageTest (the Google services add-on image
# as the stock kernels read its superblock, and the heads of release/ota/test/gapps_heads the boot reader's repair goes
# by). test/run.sh runs them as part of the full suite; details_mutate.py (a CI mutator) runs this file.
#   sh apps/live-installer/test/details_tests.sh [GSI_DIR]
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
GSI=${1:-$(cd "$HERE/../../.." && pwd)}
APP=$GSI/apps/live-installer
JH=${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || /usr/libexec/java_home -v 21 2>/dev/null || true)}
W=$(mktemp -d "${TMPDIR:-/tmp}/dsu_details.XXXXXX")
trap 'rm -rf "$W"' EXIT
"$JH/bin/javac" -Xlint:all,-serial -Werror -d "$W" "$APP/src/org/lumen/dsuinstall/CheckText.java" \
  "$GSI/apps/core/lumen-icons/src/org/lumen/icons/IconStatus.java" "$APP/test/CheckTextTest.java"
"$JH/bin/java" -Dgsi="$GSI" -cp "$W" org.lumen.dsuinstall.CheckTextTest
python3 -B "$APP/test/strings_check.py" "$GSI"
mkdir "$W/img"
"$JH/bin/javac" -Xlint:all,-serial -Werror -d "$W/img" "$APP/src/org/lumen/dsuinstall/Erofs.java" \
  "$APP/src/org/lumen/dsuinstall/Bin.java" "$APP/src/org/lumen/dsuinstall/Blk.java" "$APP/test/AddonImageTest.java"
"$JH/bin/java" -Djava.io.tmpdir="$W" -cp "$W/img" org.lumen.dsuinstall.AddonImageTest "$GSI/release/ota/test/gapps_heads"
