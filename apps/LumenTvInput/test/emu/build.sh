#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Builds the emulator check of the automatic switch tip (never shipped): sh apps/LumenTvInput/test/emu/build.sh OUT
# OUT/plugtipcheck.apk = the real PlugTip, PlugTipWindow, Safe and texts of LumenTvInput + lumen-ui + lumen-icons, the
# stub HdmiInputs and the check's receiver / activity, signed with the repo's platform test key (apps/build_apk.sh).
set -eu
G=$(cd "$(dirname "$0")/../../../.." && pwd)
O=${1:?out}; mkdir -p "$O"; O=$(cd "$O" && pwd)
T=$O/tree; rm -rf "$T" "$O/build"; mkdir -p "$T/src/org/lumen/tvinput" "$T/src/org/lumen/plugtipcheck" "$T/res"
E=$G/apps/LumenTvInput/test/emu; S=$G/apps/LumenTvInput/src/org/lumen/tvinput
cp "$E/AndroidManifest.xml" "$T/"
cp "$E/Ctl.java" "$E/Below.java" "$T/src/org/lumen/plugtipcheck/"
cp "$E/PlugTipCheckBridge.java" "$E/HdmiInputs.java" "$S/PlugTip.java" "$S/PlugTipWindow.java" "$S/Safe.java" "$T/src/org/lumen/tvinput/"
cp -R "$G/apps/core/lumen-ui/src/org/lumen/ui" "$T/src/org/lumen/"
cp -R "$G/apps/core/lumen-icons/src/org/lumen/icons" "$T/src/org/lumen/"
cp -R "$G/apps/core/lumen-icons/res/." "$T/res/"
for d in "$G"/apps/LumenTvInput/res/values*; do
  mkdir -p "$T/res/$(basename "$d")"; cp "$d/strings.xml" "$T/res/$(basename "$d")/"
done
printf 'org.lumen.tvinput\norg.lumen.icons\n' > "$T/R_EXTRA_PACKAGES"
( cd "$G" && BUILD_DIR=$O/build sh apps/build_apk.sh "$T" "$O/plugtipcheck.apk" )
