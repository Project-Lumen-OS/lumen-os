#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the HDMI report's guards (lumen-hdmi-report): each guard is broken one at a time in a scratch copy
# of the module and test/run.sh must go red (killed). payload_*: the body holds the listed keys only, never the serial
# hash; edid_* / cec_* / note_*: the caps and the last 10 minutes; contact_*: No contact with Lumen servers stops the
# send; answer_*: the server's answer is checked; page_*: the page sends exactly its preview, once, never while the
# switch is on; screen_*: the screen lists every value that goes. A mutant whose text is gone counts as survived.
#   sh apps/core/lumen-hdmi-report/test/mutate.sh            (MUT_ONLY=<regex>: only the mutants whose name matches)
set -u
GSI=$(cd "$(dirname "$0")/../../../.." && pwd)
export GSI
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
export JAVA_HOME
W=$(mktemp -d "${TMPDIR:-/tmp}/hdmireport_mut.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
D=apps/core/lumen-hdmi-report
KILLED=0
SURVIVED=0
# mut NAME FILE OLD NEW: the module copied, FILE (in it) changed, its test/run.sh must fail
mut() {
  if [ -n "${MUT_ONLY:-}" ] && ! printf '%s\n' "$1" | grep -Eq "$MUT_ONLY"; then return; fi
  rm -rf "$W/m" && cp -R "$GSI/$D" "$W/m"
  python3 - "$W/m/$2" "$3" "$4" <<'PY' || { echo "BROKEN mutant $1 (text not found)"; SURVIVED=$((SURVIVED + 1)); return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if old not in s:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
PY
  if sh "$W/m/test/run.sh" > "$W/log" 2>&1; then
    echo "SURVIVED $1"; SURVIVED=$((SURVIVED + 1))
  else
    echo "killed   $1   $(grep -m1 '^FAIL' "$W/log" | cut -c1-110)"; KILLED=$((KILLED + 1))
  fi
}
rm -rf "$W/m" && cp -R "$GSI/$D" "$W/m"
if sh "$W/m/test/run.sh" > "$W/log" 2>&1; then echo "ok       unmutated $D"; else echo "FAIL unmutated $D"; tail -5 "$W/log"; exit 1; fi
H=src/org/lumen/hdmireport/HdmiReport.java
U=src/org/lumen/hdmireport/Upload.java
A=src/org/lumen/hdmireport/ReportApi.java
mut payload_extra_field "$H" '.put("note", note).toString();' '.put("note", note).put("device", "x").toString();'
mut payload_serial_hash "$H" 'text(i.get(CoreProtocol.KEY_UNIT), "[0-9a-f]{4}", false)' 'text(i.get(CoreProtocol.KEY_SERIAL_SHA256), "[0-9a-f]{4,64}", false)'
mut payload_any_model "$H" 'text(i.get(CoreProtocol.KEY_MODEL), "[a-z0-9_]{1,32}", true)' 'text(i.get(CoreProtocol.KEY_MODEL), ".*", true)'
mut edid_any_size "$H" 'if (n < EDID_MIN || n > EDID_MAX || n % EDID_BLOCK != 0) return false;' 'if (n < 1) return false;'
mut edid_no_header "$H" 'if (Integer.parseInt(hex.substring(2 * k, 2 * k + 2), 16) != (HEADER[k] & 0xFF)) return false;' ''
mut edid_no_count "$H" 'if (edid.size() >= MAX_EDIDS || name.isEmpty()' 'if (name.isEmpty()'
mut cec_any_time "$H" 'if (when <= 0 || when < now - WINDOW_MS || when > now + WINDOW_MS) continue;' 'if (when < 0) continue;'
mut cec_no_count "$H" 'while (messages.size() > MAX_MESSAGES) messages.remove(0);' ''
mut cec_any_frame "$H" '|| !d.matches("[RSH]") || !frame(d, f)) continue;' ') continue;'
mut cec_name_raw "$H" 'printable(n[k], MAX_TEXT)));' 'n[k]));'
mut note_no_cap "$H" 'for (int k = 0; k < text.length() && b.length() < MAX_NOTE; k++) {' 'for (int k = 0; k < text.length(); k++) {'
mut note_control "$H" "if (c == '\\n' || c >= 0x20 && c != 0x7F) b.append(c);" 'b.append(c);'
mut screen_hides_bytes "$H" 'for (int k = 0; k < x.hex.length(); k += 32)' 'for (int k = 0; k < 32; k += 32)'
mut screen_hides_note "$H" 'if (!note.isEmpty()) out.add(new Line(Texts.NOTE, note));' ''
mut contact_ignored "$U" 'if (!LumenServers.allowed(url, noContact)) throw new Failure(Failure.NO_CONTACT, null);' ''
mut contact_after_connect "$U" 'if (raw.length > MAX_JSON) throw new Failure(Failure.TOO_BIG, raw.length + " bytes");' ''
mut answer_any_code "$U" 'if (!(code instanceof String) || !CODE.matcher((String) code).matches())' 'if (!(code instanceof String))'
mut answer_any_token "$U" '|| !TOKEN.matcher((String) token).matches()) throw' ') throw'
mut answer_any_link "$U" 'if (!l.startsWith(LINK_PREFIX) || !l.endsWith("=h_" + token) || l.length() > 200) l = "";' ''
mut answer_429_retry "$U" 'if (status == 429) throw new Failure(Failure.BUSY, null);' ''
mut page_reads_under_cut "$A" '        if (noContact.getAsBoolean()) {
            return new Http.Response(200, new Json.Obj().put("no_contact", true)' '        if (false) {
            return new Http.Response(200, new Json.Obj().put("no_contact", true)'
mut page_sends_under_cut "$A" 'if (noContact.getAsBoolean()) return WebAccess.error(409, Upload.Failure.NO_CONTACT' 'if (false) return WebAccess.error(409, Upload.Failure.NO_CONTACT'
mut page_sends_twice "$A" 'snaps.remove(id);                                    // one send per preview' ''
mut page_send_by_get "$A" 'if (!"POST".equals(r.method)) return WebAccess.error(405, "method_not_allowed", "POST {' 'if (false) return WebAccess.error(405, "method_not_allowed", "POST {'
mut page_never_expires "$A" 'snaps.values().removeIf(s -> now - s.at >= KEEP_MS);' ''
mut page_sends_fresh "$A" 'Upload.Result res = sender.send(s.report.withNote(note).json());' 'Upload.Result res = sender.send(take.get().withNote(note).json());'
mut page_chain_swallows "$A" 'return a != null ? a : then.handle(r, path, client);' 'return a;'
echo "hdmi report mutants: $KILLED killed, $SURVIVED survived"
[ "$SURVIVED" -eq 0 ]
