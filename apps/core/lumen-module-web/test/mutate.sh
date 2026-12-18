#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the module web page's guards (lumen-module-web WebAccess, the CEC tools and EDID info modules'
# /api/): each guard is broken one at a time in a scratch copy of its folder and that folder's host test must go red
# (killed). auth_*: /api/ only for a paired token; path_*: nothing but the page's plain names; head_*: the security
# headers; edid_*: the EDID page never writes (no method but GET reaches Core); cec_*: only a valid frame reaches Core.
# A mutant whose text is gone counts as survived.
#   sh apps/core/lumen-module-web/test/mutate.sh            (MUT_ONLY=<regex>: only the mutants whose name matches)
set -u
GSI=$(cd "$(dirname "$0")/../../../.." && pwd)
export GSI
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
export JAVA_HOME
W=$(mktemp -d "${TMPDIR:-/tmp}/moduleweb_mut.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
KILLED=0
SURVIVED=0
# mut NAME DIR FILE OLD NEW: DIR (from the tree's root) copied, FILE (in DIR) changed, DIR/test/run.sh must fail
mut() {
  if [ -n "${MUT_ONLY:-}" ] && ! printf '%s\n' "$1" | grep -Eq "$MUT_ONLY"; then return; fi
  rm -rf "$W/m" && cp -R "$GSI/$2" "$W/m"
  python3 - "$W/m/$3" "$4" "$5" <<'PY' || { echo "BROKEN mutant $1 (text not found)"; SURVIVED=$((SURVIVED + 1)); return; }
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
for d in apps/core/lumen-module-web apps/modules/cec-tools apps/modules/edid-info; do
  rm -rf "$W/m" && cp -R "$GSI/$d" "$W/m"
  if sh "$W/m/test/run.sh" > "$W/log" 2>&1; then echo "ok       unmutated $d"; else echo "FAIL unmutated $d"; tail -5 "$W/log"; exit 1; fi
done
D=apps/core/lumen-module-web
A=src/org/lumen/moduleweb/WebAccess.java
mut auth_no_check "$D" "$A" "            if (client == null) return error(401," "            if (false) return error(401,"
mut auth_any_token "$D" "$A" "return token == null ? null : pairing.client(token);" "return token == null ? null : \"anyone\";"
mut auth_any_header "$D" "$A" "        String a = r.header(\"Authorization\");" "        String a = \"Bearer x\";"
mut auth_forget_anyone "$D" "$A" "            if (token == null || pairing.client(token) == null) return error(401, \"unauthorized\", \"not paired\");" ""
mut auth_code_hidden "$D" "$A" "        codeChanged.run();" ""
mut path_any_name "$D" "$A" "static final Pattern FILE = Pattern.compile(\"" "static final Pattern FILE = Pattern.compile(\"[^\\\\u0000]*|"
mut path_dot_segments "$D" "$A" "[A-Za-z0-9_-]+(?:\\\\.[A-Za-z0-9_-]+)*/)*" "[A-Za-z0-9_.-]+/)*"
mut path_any_type "$D" "$A" "return dot < 0 ? null : TYPES.get(name.substring(dot + 1).toLowerCase(Locale.ROOT));" "return \"text/plain\";"
mut path_put_files "$D" "$A" "        if (!\"GET\".equals(r.method)) return error(405," "        if (false) return error(405,"
mut head_no_csp "$D" "$A" "        return r.with(\"Content-Security-Policy\", CSP)" "        return r"
mut head_csp_inline "$D" "$A" "script-src 'self';" "script-src 'self' 'unsafe-inline';"
mut head_refused_bare "$D" "$A" "        return secure(error(status, code, message));" "        return error(status, code, message);"
mut edid_put_reaches_core apps/modules/edid-info src/org/lumen/module/edidinfo/EdidApi.java "        if (!\"GET\".equals(r.method)) {" "        if (\"PATCH\".equals(r.method)) {"
mut edid_page_saves apps/modules/edid-info assets/web/js/lumen-edid.js "    if (method !== 'GET') {" "    if (method === 'X') {"
mut cec_byte_256 apps/modules/cec-tools src/org/lumen/module/cectools/CecApi.java "            if (b > 255) return null;" ""
mut cec_frame_17 apps/modules/cec-tools src/org/lumen/module/cectools/CecApi.java "if (l.isEmpty() || l.size() > 16) return null;" "if (l.isEmpty()) return null;"
mut cec_string_bytes apps/modules/cec-tools src/org/lumen/module/cectools/CecApi.java "            if (!(v instanceof Json.Num)) return null;" "            if (v == null) return null;"
mut cec_send_by_get apps/modules/cec-tools src/org/lumen/module/cectools/CecApi.java "                if (!\"POST\".equals(r.method)) return WebAccess.error(405, \"method_not_allowed\", \"POST {" "                if (false) return WebAccess.error(405, \"method_not_allowed\", \"POST {"
echo "module web mutants: $KILLED killed, $SURVIVED survived"
[ "$SURVIVED" -eq 0 ]
