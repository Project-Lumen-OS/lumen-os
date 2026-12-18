#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# hooks_tests.sh: the Setup / Updater hooks of the DSU install stay gated (static checks on the sources).
#   every hook reads ro.gsid.image_running and the kill switch ro.lumen.dsu_install, every call site goes through
#   that gate, and the hooks live in the shared Setup (apps/setup InstallOffer, every model since 2026-11-18, the
#   HB layer apps/LumenSetup is gone) and in the shared updater behind the data switch UpdateTarget.dsuHandover (on only
#   in the neutral Target of the HB and the X50 family), never in the Z9X updater.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
GSI=$(cd "$HERE/../../.." && pwd)
S=$GSI/apps/setup/src/org/lumen/setup
U=$GSI/apps/core/lumen-updater/src/org/lumen/updater
PASS=0; FAIL=0
t() { if eval "$2"; then PASS=$((PASS + 1)); echo "ok   $1"; else FAIL=$((FAIL + 1)); echo "FAIL $1"; fi; }
t "no hook in the Z9X updater" "! grep -rlq 'dsuinstall\\|Dsu\\.running' '$GSI/devices/g0082/apps/updater'"
t "no HB layer of Setup left (apps/LumenSetup, its forks.tsv rows)" \
  "[ ! -e '$GSI/apps/LumenSetup' ] && ! grep -q '^apps/LumenSetup/' '$GSI/devices/g0130/forks.tsv'"
O=$GSI/apps/live-installer
t "home offer (X50): OfferReceiver reads ro.gsid.image_running" "grep -q 'SystemProperties.get(\"ro.gsid.image_running\", \"\")' '$O/src/org/lumen/dsuinstall/OfferReceiver.java'"
t "home offer (X50): OfferReceiver reads the kill switch ro.lumen.dsu_install" "grep -q '\"0\".equals(SystemProperties.get(\"ro.lumen.dsu_install\", \"\"))' '$O/src/org/lumen/dsuinstall/OfferReceiver.java'"
t "home offer (X50): the launcher alias is off in the manifest" \
  "awk '/<activity-alias/,/<\/activity-alias>/' '$O/AndroidManifest.xml' | grep -q 'android:enabled=\"false\"'"
t "home offer (X50): the only launcher entry is the alias .Offer" \
  "[ \"\$(grep -c 'category.LEANBACK_LAUNCHER' '$O/AndroidManifest.xml')\" = 1 ] && awk '/android:name=\".Offer\"/,/<\/activity-alias>/' '$O/AndroidManifest.xml' | grep -q LEANBACK_LAUNCHER"
no_way_back() {  # 2026-11-13: an installed Lumen OS offers no way back, the XGIMI recovery USB stick is the way back
  [ ! -e "$O/src/org/lumen/dsuinstall/ReturnActivity.java" ] || return 1
  ! grep -rqE 'ReturnActivity|tostock|"\.Return"' "$O/AndroidManifest.xml" "$O/src" "$O"/image/*.rc "$O"/image/*.sh || return 1
  ! grep -rqE 'sys\.lumen\.tostock|lumen_tostock|tostock (check|go)' "$GSI/release/ota/image"
}
t "no way back to the stock system from inside Lumen OS: no return screen or entry, no request trigger in the image" no_way_back
t "home offer (X50): the receiver switches the alias off on every other boot" "grep -q 'COMPONENT_ENABLED_STATE_DISABLED' '$O/src/org/lumen/dsuinstall/OfferReceiver.java'"
t "setup gate reads ro.gsid.image_running and the kill switch ro.lumen.dsu_install" \
  "grep -qF 'gate(SystemProperties.get(\"ro.gsid.image_running\", \"\"), SystemProperties.get(\"ro.lumen.dsu_install\", \"\"))' '$S/InstallOffer.java'"
t "setup gate: a try runs and the kill switch is not 0" \
  "grep -qF 'return \"1\".equals(imageRunning) && !\"0\".equals(killSwitch);' '$S/InstallOffer.java'"
t "setup: the only call site is behind InstallOffer.available" \
  "[ \"\$(grep -rl 'InstallOffer\\.' '$S' | grep -v InstallOffer.java)\" = '$S/steps/WelcomeStep.java' ] && grep -q 'if (InstallOffer.available(host))' '$S/steps/WelcomeStep.java'"
t "setup: the row only starts the installer activity" "[ \"\$(grep -c 'InstallOffer.intent()' '$S/steps/WelcomeStep.java')\" = 1 ]"
t "setup: nothing held back, the public tree publishes InstallOffer itself" \
  "[ ! -e '$GSI/docs/repo/hold/apps/setup/src/org/lumen/setup/InstallOffer.java' ]"
t "updater gate reads ro.gsid.image_running" "grep -q 'SystemProperties.get(\"ro.gsid.image_running\", \"\")' '$U/Dsu.java'"
t "updater hand-over reads the kill switch ro.lumen.dsu_install" "grep -q '\"0\".equals(SystemProperties.get(\"ro.lumen.dsu_install\", \"\"))' '$U/Dsu.java'"
t "updater: UpdateService.start refuses under DSU before any work" \
  "awk '/public static void start\\(Context c, String action, boolean thenInstall\\)/ { getline; print }' '$U/UpdateService.java' | grep -qF 'if (Ota.T.dsuHandover && Dsu.running())'"
t "updater: the screen knows Lumen OS Live only under DSU" "grep -qF 'live = Ota.T.dsuHandover && Dsu.running();' '$U/UpdaterActivity.java'"
t "updater: Install permanently only in the Lumen OS Live screen, through the gate" \
  "[ \"\$(grep -c 'Dsu.openInstaller(this)' '$U/UpdaterActivity.java')\" = 1 ] && grep -qF 'if (Dsu.installer(this))' '$U/UpdaterActivity.java' && grep -qF 'if (!installer(c)) return false;' '$U/Dsu.java'"
t "updater: the hand-over is on for the neutral Target only (HB, X50 family), off for the Z9X and the Play 6" \
  "grep -qx 'dsu_handover true' '$GSI/apps/updater/target.spec' && grep -qx 'dsu_handover false' '$GSI/devices/g0082/apps/updater/target.spec' && grep -qx 'dsu_handover false' '$GSI/devices/g0058/apps/updater/target.spec'"
t "updater: no other Dsu call sites" "[ \"\$(grep -rho 'Dsu\\.[a-zA-Z]*(' '$U' --include=*.java | grep -v '^Dsu.java' | sort -u | tr '\\n' ' ')\" = 'Dsu.installer( Dsu.openInstaller( Dsu.running( ' ]"
RECIPES=$(dirname "$(python3 -B "$GSI/tools/devices/layered.py" --find "$GSI/devices/g0130/device.conf" app/LumenSetup.layers)")   # the line's app/
t "the HB recipes build the hooks: LumenSetup is the shared apps/setup, LumenUpdater with the neutral target of apps/updater" \
  "grep -qx 'top       apps/setup' '$RECIPES/LumenSetup.layers' && ! grep -q '^top *apps/LumenSetup' '$RECIPES/LumenSetup.layers' && grep -qx 'gen       apps/updater/tools/UpdaterTarget.java apps/updater/target.spec src/org/lumen/updater/Target.java' '$RECIPES/LumenUpdater.layers'"
echo "hooks: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
