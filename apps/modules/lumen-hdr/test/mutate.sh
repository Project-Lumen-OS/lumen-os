#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the way Lumen HDR gets into the kernel (apps/modules/lumen-hdr: LoadPath.java, KmodLoader.java):
# each edit below takes one rule away (which Core has the capability kmod, an image without the loader, the unit checked
# against the proven sets before Core is asked, the parameters and their order, refusals, Off, Core's state, the stats
# line, the user's message for Core's reasons); the host test (test/run.sh) must turn red on each and pass unmutated.
# Edits are made on a copy of the sources; the tree is never changed. CI mutator lumen_hdr_module.
#   sh apps/modules/lumen-hdr/test/mutate.sh
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hdr_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
SRC=$HERE/src/org/lumen/module/hdr
PASS=0
FAIL=0
fresh() { rm -rf "$W/src"; cp -r "$SRC" "$W/src"; }
suite() { LH_SRC=$W/src timeout 120 sh "$HERE/test/run.sh" > "$W/out" 2>&1; }
# name file old new: one exact text of the file replaced (it must be there exactly once)
mut() {
  name=$1; file=$2; old=$3; new=$4
  fresh
  if ! python3 -B - "$W/src/$file" "$old" "$new" <<'PY'
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
open(p, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "BROKEN $name (edit not applied)"; return; fi
  if suite; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"; else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
fresh
if ! suite; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi

# LoadPath: which Core loads through kmod
mut api_floor LoadPath.java '< KMOD_API) return false;' '< KMOD_API - 1) return false;'
mut any_capability LoadPath.java 'if (CoreProtocol.CAP_KMOD.equals(c)) return true;' 'if (c != null) return true;'
mut no_loader_ignored LoadPath.java \
  'return CoreProtocol.KMOD_NO_LOADER.equals(kmodInfo.get(CoreProtocol.KEY_REASON)) ? LEGACY_ROOT : CORE_KMOD;' \
  'return CORE_KMOD;'
mut kmod_info_unchecked LoadPath.java 'if (!hasKmod(info) || !CorePort.ok(kmodInfo)) return LEGACY_ROOT;' \
  'if (!hasKmod(info)) return LEGACY_ROOT;'
mut ask_old_core_kmod LoadPath.java 'hasKmod(info) ? core.call(KMOD_INFO, new HashMap<>()) : null' \
  'core.call(KMOD_INFO, new HashMap<>())'
# KmodLoader: the unit first, then Core
mut unit_not_checked KmodLoader.java 'if (m.verdict != Support.Verdict.OK) throw new Failure(m.verdict, "");' ''
mut unreadable_drivers_pass KmodLoader.java 'if (m.verdict != Support.Verdict.OK) throw new Failure(m.verdict, "");' \
  'if (m.verdict != Support.Verdict.OK && m.verdict != Support.Verdict.NEED_ROOT) throw new Failure(m.verdict, "");'
mut param_refusal_ignored KmodLoader.java 'refusal(core.call(PARAM, a), CoreProtocol.KMOD_NOT_LOADED);' 'core.call(PARAM, a);'
mut param_before_load_fails KmodLoader.java 'refusal(core.call(PARAM, a), CoreProtocol.KMOD_NOT_LOADED);' \
  'refusal(core.call(PARAM, a), null);'
mut load_refusal_ignored KmodLoader.java 'refusal(core.call(LOAD, new HashMap<>()), null);' 'core.call(LOAD, new HashMap<>());'
mut enable_first KmodLoader.java 'p.put("mode", "3");' 'p.put("enable", "1");
        p.put("mode", "3");'
mut one_level KmodLoader.java 'String n = "200".equals(level) ? DNITS_200 : DNITS_340;' 'String n = DNITS_340;'
mut no_metadata KmodLoader.java 'p.put("meta_mode", "1");' 'p.put("meta_mode", "0");'
mut off_no_unload KmodLoader.java 'refusal(core.call(UNLOAD, new HashMap<>()), null);' ''
mut state_any_module KmodLoader.java 'if (!NAME.equals(n[k])) continue;' ''
mut state_error_ignored KmodLoader.java 'if (!CorePort.ok(r)) reason = str(r, CoreProtocol.KEY_ERROR);' ''
mut hub_reason_shown_raw KmodLoader.java 'return reason.startsWith("hub_") ? Support.Verdict.KERNEL : null;' 'return null;'
mut modules_off_shown_raw KmodLoader.java 'return Support.Verdict.MODULES_DISABLED;' 'return null;'
mut stats_active_ignores_enable KmodLoader.java \
  'hdr10 && "1".equals(v.get("enable")) && "1".equals(v.get("pq_active"))' 'hdr10 && "1".equals(v.get("pq_active"))'
mut stats_any_file KmodLoader.java \
  'if (!v.containsKey("hdr10") || !v.containsKey("pq_active") || !v.containsKey("enable")) return null;' \
  'if (v.isEmpty()) return null;'

echo "lumen_hdr_module_mutate: $PASS killed, $FAIL not"
[ "$FAIL" -eq 0 ]
