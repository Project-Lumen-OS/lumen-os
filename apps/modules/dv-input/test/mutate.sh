#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Dolby Vision on this input, mutation check: every rule of the module (DvInputs, DvBlackRow) and the Core lines it
# relies on (HdmiAudioCap: the Dolby Vision layer composed into the copies, its kill switch; DvBlackCap: the corrected
# floor, its kill switch) is broken one at a time in a scratch
# tree; test/run.sh must go red for each (killed). A mutant whose text is gone counts as BROKEN. Core's own classes
# are mutated by PIT too (lumen-core EdidDolbyTest, HdmiDvTest, DvTargetTest, DvBlackCapTest).
#   sh apps/modules/dv-input/test/mutate.sh            (MUT_ONLY=<regex>: only the mutants whose name matches)
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
export JAVA_HOME
W=$(mktemp -d "${TMPDIR:-/tmp}/dvinput_mut.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
KILLED=0
SURVIVED=0
# the scratch tree: the module and the sources its test compiles, at the same paths
copy() {
  rm -rf "$W/g"
  mkdir -p "$W/g/apps/modules" "$W/g/apps/core/lumen-core" "$W/g/apps/core/lumen-module-api" \
    "$W/g/apps/core/lumen-netapi/src/org/lumen/netapi"
  cp -R "$HERE" "$W/g/apps/modules/dv-input"
  cp -R "$G/apps/core/lumen-core/src" "$W/g/apps/core/lumen-core/src"
  cp -R "$G/apps/core/lumen-module-api/src" "$W/g/apps/core/lumen-module-api/src"
  cp "$G/apps/core/lumen-netapi/src/org/lumen/netapi/Projector.java" "$W/g/apps/core/lumen-netapi/src/org/lumen/netapi/"
}
mut() {
  if [ -n "${MUT_ONLY:-}" ] && ! printf '%s\n' "$1" | grep -Eq "$MUT_ONLY"; then return; fi
  copy
  python3 - "$W/g/$2" "$3" "$4" <<'PY' || { echo "BROKEN mutant $1 (text not found)"; SURVIVED=$((SURVIVED + 1)); return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
PY
  if sh "$W/g/apps/modules/dv-input/test/run.sh" > "$W/log" 2>&1; then
    echo "SURVIVED $1"; SURVIVED=$((SURVIVED + 1))
  else
    echo "killed   $1   $(grep -m1 '^FAIL' "$W/log" | cut -c1-110)"; KILLED=$((KILLED + 1))
  fi
}
copy
if sh "$W/g/apps/modules/dv-input/test/run.sh" > "$W/log" 2>&1; then echo "ok       unmutated"; else echo "FAIL unmutated"; tail -5 "$W/log"; exit 1; fi
S=apps/modules/dv-input/src/org/lumen/module/dvinput/DvInputs.java
C=apps/core/lumen-core/src/org/lumen/core/HdmiAudioCap.java
# the module's own row writes are no picks of the user
mut own_write_is_a_pick "$S" "            if (v.equals(wrote)) {" "            if (false) {"
# the row follows the input on screen
mut row_stays "$S" "        shown = port;
        row(port > 0 && off.contains(port) ? OFF : ON);
    }" "        shown = port;
    }"
# a pick only for an HDMI input with Dolby Vision on screen
mut pick_any_input "$S" "if (!CorePort.ok(r) || port <= 0 || !ports.contains(port)) {" "if (!CorePort.ok(r)) {"
# the choice is kept per input for the next start
mut pick_not_kept "$S" "        core.call(CoreProtocol.CAP_SETTINGS + \".put\", keep());          // kept for the next start" ""
# a refused pick leaves the kept choice as it was
mut refusal_kept "$S" "            if (wantOff) off.remove(port);" "            if (false) off.remove(port);"
# Core that lost the list gets it again, after a pause, not at every poll
mut retry_every_poll "$S" "if (!off.isEmpty() && !CorePort.b(r, CoreProtocol.KEY_HELD) && retry == 0) {" "if (!off.isEmpty() && !CorePort.b(r, CoreProtocol.KEY_HELD)) {"
mut never_retried "$S" "if (!off.isEmpty() && !CorePort.b(r, CoreProtocol.KEY_HELD) && retry == 0) {" "if (false) {"
# the kept list: only inputs 1..4, only inputs with the Dolby block
mut parse_any "$S" "if (t.length() == 1 && t.charAt(0) >= '1' && t.charAt(0) <= '4')" "if (!t.isEmpty())"
mut list_not_cleaned "$S" "if (!ports.isEmpty() && off.retainAll(ports))" "if (false)"
# Core: the Dolby Vision layer goes into the copies; its holder's death gives the stock block back
mut core_layer_ignored "$C" "e = EdidDolby.compose(f.getValue(), ch, off.contains(port), fl);" "e = EdidDolby.compose(f.getValue(), ch, false, fl);"
mut core_no_kill_switch "$C" "            worker.execute(() -> dvRelease(\"client gone\", client));" ""
# the Dolby Vision black level row (DvBlackRow) and Core's dv_black under it (DvBlackCap)
B=apps/modules/dv-input/src/org/lumen/module/dvinput/DvBlackRow.java
K=apps/core/lumen-core/src/org/lumen/core/DvBlackCap.java
mut black_kept_not_sent "$B" "        if (CORRECTED.equals(want)) {
            send(CORRECTED);" "        if (false) {
            send(CORRECTED);"
mut black_pick_not_sent "$B" "        Map<String, Object> r = send(v);
        if (r == null) {" "        Map<String, Object> r = null;
        if (r == null) {"
mut black_no_notice "$B" "        notice.show(CoreProtocol.DV_BLACK_NO_FILES" "        if (false) notice.show(CoreProtocol.DV_BLACK_NO_FILES"
mut black_row_not_back "$B" "        row(CorePort.ok(now) && CORRECTED.equals(now.get(CoreProtocol.KEY_VALUE)) ? CORRECTED : STOCK);" "        want = v;"
mut black_retry_every_poll "$B" "if (!CORRECTED.equals(want) || retry > 0) return;" "if (!CORRECTED.equals(want)) return;"
mut black_never_retried "$B" "if (!CORRECTED.equals(want) || retry > 0) return;" "if (true) return;"
mut black_held_ignored "$B" "if (!CorePort.ok(r) || CorePort.b(r, CoreProtocol.KEY_HELD)) return;" "if (!CorePort.ok(r)) return;"
mut black_core_no_kill_switch "$K" "        worker.execute(() -> release(\"client gone\", client));" ""
mut black_core_floor_ignored "$K" "c = corrected ? DvTarget.withTmin(f.getValue(), DvTarget.CORRECTED)" "c = corrected ? f.getValue().clone()"
echo "dv-input mutants: $KILLED killed, $SURVIVED survived or broken"
[ "$SURVIVED" -eq 0 ]
