#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The shared tool key rule (org.lumen.menu.KeyTools): sh apps/core/lumen-menu/test/keytools/run.sh
#  1. KeyToolsTest: the rule alone, then the REAL window hosts (OverlayHost and Panel of apps/LumenProjector/core,
#     ActivityPanelHost, PanelActivity and ToolActivity of lumen-menu) on host stubs of android.* over a fake screen that
#     gives the key focus as WindowManager does. Owner bugs 2026-11-13: quick menu open, focus key held, LEFT moved the
#     menu instead of the lens; the gear on the fine corner adjustment opened the quick menu.
#     Key sounds (owner report 2026-11-28, clicks only on the sound output page): an OK of the panel clicks once, a key
#     that moved the focus in our code plays its direction, a key left to Android's focus search adds nothing.
#     a user report: the manual focus of the overlay host apps is a ToolWindow (an overlay window of the host): opening
#     it starts no activity, so the player in front is never paused; the menu steps aside and comes back as before.
#  2. wiring.py: every projector app sends the gear through the rule and every tool screen and tool panel joins it.
set -eu
T=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$T/../../../../.." && pwd)
M=$G/apps/core/lumen-menu/src
C=$G/apps/LumenProjector/core/src
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/keytools.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
find "$T/stubs" -name '*.java' | sed 's/.*/"&"/' > "$OUT/stubs.txt"   # paths with spaces
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" @"$OUT/stubs.txt" \
  "$M/org/lumen/menu/KeyTools.java" "$M/org/lumen/menu/Rehost.java" "$C/org/lumen/projector/ui/OverlayHost.java" "$C/org/lumen/projector/ui/Panel.java" \
  "$C/org/lumen/projector/ui/ToolWindow.java" \
  "$M/org/lumen/projector/ui/PanelHost.java" "$M/org/lumen/projector/ui/ActivityPanelHost.java" \
  "$M/org/lumen/projector/ui/PanelKeys.java" "$G/apps/core/lumen-ui/src/org/lumen/ui/KeySound.java" \
  "$G/apps/core/lumen-ui/src/org/lumen/ui/theme/Overlays.java" "$G/apps/core/lumen-ui/src/org/lumen/ui/theme/OverlayRule.java" \
  "$M/org/lumen/projector/ui/PanelActivity.java" "$M/org/lumen/projector/ui/ToolActivity.java" \
  "$G/apps/core/lumen-remote/src/org/lumen/remote/keys/KeyHook.java" "$T/KeyToolsTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.ui.KeyToolsTest
python3 -B "$T/wiring.py" "$G"
