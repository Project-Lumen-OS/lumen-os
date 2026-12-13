#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Mutation check of Lumen HDR's hub client (../lumen_hdr_main.c): each edit below takes one rule of its pq.tmo_lut
# handler away (when it passes and the vendor curve stays, when a curve is due, the custom LUT, the metadata peak,
# restore, unregister at unload); the host test (test/client_test.sh) must turn red on each and pass unmutated. Edits
# are made on a copy; the tree is never changed. CI mutator lumen_hdr_client.
#   sh kernel/test/client_mutate.sh (in the vendor module's folder)
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_hdr_client_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
S=$HERE/lumen_hdr_main.c
PASS=0
FAIL=0
suite() { LH_MAIN=$W/lumen_hdr_main.c timeout 120 sh "$HERE/test/client_test.sh" > "$W/out" 2>&1; }
# name old new: one exact text of the file replaced (it must be there exactly once)
mut() {
  name=$1; old=$2; new=$3
  if ! python3 -B - "$S" "$W/lumen_hdr_main.c" "$old" "$new" <<'PY'
import sys
src, dst, old, new = sys.argv[1:5]
s = open(src, encoding="utf-8").read()
if s.count(old) != 1:
    sys.exit("edit: %r found %d times" % (old, s.count(old)))
open(dst, "w", encoding="utf-8").write(s.replace(old, new))
PY
  then FAIL=$((FAIL + 1)); echo "BROKEN $name (edit not applied)"; return; fi
  if suite; then FAIL=$((FAIL + 1)); echo "FAIL $name (test still green)"; else PASS=$((PASS + 1)); echo "ok   $name"; fi
}
cp "$S" "$W/lumen_hdr_main.c"
if ! suite; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi

# when the vendor curve stays
mut off_sets 'if (!enable || mode <= 0 || !lh_hdr10) {' 'if (mode <= 0 || !lh_hdr10) {'
mut sdr_sets 'if (!enable || mode <= 0 || !lh_hdr10) {' 'if (!enable || mode <= 0) {'
mut hdr10_type_ignored 'lh_hdr10 = hdr10_type < 0 ? i->hdr10 : i->hdr_type == (u32)hdr10_type;' 'lh_hdr10 = i->hdr10;'
mut refused_ignored 'if (i->refused) {' 'if (0) {'
mut old_info_taken 'if (!i || i->size < sizeof(*i) || out->size != sizeof(lh_cur))' 'if (!i || out->size != sizeof(lh_cur))'
mut any_blob_size 'if (!i || i->size < sizeof(*i) || out->size != sizeof(lh_cur))' 'if (!i || i->size < sizeof(*i))'
mut observe_sets 'if (mode != 3)
		goto out;' ''
mut no_data_curve 'if (!i->hist_ok && !lh_c.meta_mode) {' 'if (0) {'
mut scene_kept 'if (lh_have_cur || lh_st.frames)
			lh_forget();' ''
# when a curve is due
mut written_ignored 'due = !lh_have_cur || !i->written || cut ||' 'due = !lh_have_cur || cut ||'
mut always_due '(lh_curve_diff(lh_next, lh_cur) >= (u32)max(min_delta, 1) &&' '(1 &&'
# the custom LUT, the metadata peak, restore, unload
mut custom_dropped 'memcpy(out->data, lh_custom, sizeof(lh_custom));' ''
mut custom_falling 'if (x > 1023 || (i && x < v[i - 1]))' 'if (x > 1023)'
mut mastering_units 'return m->max_lum / 10000;' 'return m->max_lum;'
mut restore_noop 'mutex_lock(&lh_lock);
	enable = 0;' 'mutex_lock(&lh_lock);'
mut exit_keeps_handler 'lumen_port_unregister(lh_reg);' ''

echo "lumen_hdr_client_mutate: $PASS killed, $FAIL not"
[ "$FAIL" -eq 0 ]
