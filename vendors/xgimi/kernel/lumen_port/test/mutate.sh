#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Mutation check of the MT9681 picture binding of the Lumen kernel hub (vendors/xgimi/kernel/lumen_port/bind_mt9681.c):
# each edit below takes one rule away (the layout probe, the handler gate, the HDR10-only reads and writes, the write
# rules, every way back to stock, refusals until the handler set changes); the host test (test/run.sh) must turn red on
# each and pass unmutated. Edits are made on a copy; the tree is never changed. CI mutator lumen_port_bind.
#   sh vendors/xgimi/kernel/lumen_port/test/mutate.sh
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_port_bind_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
S=$HERE/bind_mt9681.c
PASS=0
FAIL=0
suite() { LP_BIND=$W/bind_mt9681.c timeout 60 sh "$HERE/test/run.sh" > "$W/out" 2>&1; }
# name old new: one exact text of the file replaced (it must be there exactly once)
mut() {
  name=$1; old=$2; new=$3
  if ! python3 -B - "$S" "$W/bind_mt9681.c" "$old" "$new" <<'PY'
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
cp "$S" "$W/bind_mt9681.c"
if ! suite; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi

# the layout probe
mut layout_bit_on 'if (KDrv_XC_VR_ReadByte(VR_TMO_MODE) & VR_TMO_BIT)' 'if (0)'
mut layout_desc 'if (KDrv_XC_VR_ReadByte(VR_TMO_DESC + k))' 'if (0)'
mut layout_3dlut_bit 'if (!(KDrv_XC_VR_ReadByte(VR_3DLUT_MODE) & VR_3DLUT_BIT))' 'if (0)'
mut layout_3dlut_at 'if (a != VR_3DLUT_AT || s != VR_3DLUT_SIZE)' 'if (s != VR_3DLUT_SIZE)'
mut layout_3dlut_size 'if (a != VR_3DLUT_AT || s != VR_3DLUT_SIZE)' 'if (a != VR_3DLUT_AT)'
mut layout_tail 'if (KDrv_XC_VR_ReadByte(VR_TAIL + k))' 'if (0)'
mut bind_any_layout '	mt.layout = mt_layout_check();' '	mt.layout = NULL;'
# the handler gate and the handler set
mut runs_without_handler 'if (n <= 0 || mt.paused) {' 'if (mt.paused) {'
mut runs_while_suspended 'if (n <= 0 || mt.paused) {' 'if (n <= 0) {'
mut refused_kept '		mt.gen = gen;
		mt.refused = 0;' '		mt.gen = gen;'
mut dead_kept '		mt.dead = 0;' ''
mut dead_ignored '	if (mt.dead)
		goto out;' ''
mut api_errors_endless 'if (++mt.api_errs > MT_MAX_API_ERRORS) {' 'if (++mt.api_errs > 100000) {'
mut api_errors_reset_kept '	mt.api_errs = 0;
	if (type != mt.hdr_type)' '	if (type != mt.hdr_type)'
# reads
mut reads_every_signal '	if (hdr10)
		mt_read_hdr10(now);' '	mt_read_hdr10(now);'
mut meta_not_at_once '		mt.meta_seen = 0;	/* the next HDR10 tick' '		;	/* the next HDR10 tick'
mut meta_every_tick 'if (!mt.meta_seen || time_after_eq(' 'if (1 || time_after_eq('
mut meta_once 'if (!mt.meta_seen || time_after_eq(now, mt.last_meta' 'if (!mt.meta_seen || 0 * time_after_eq(now, mt.last_meta'
mut no_bins '		mt.info.bins = bins;' ''
mut no_dt '	mt.last_tick = now;' ''
mut hdr10_any 'hdr10 = hdr10_type >= 0 && type == (u32)hdr10_type;' 'hdr10 = 1;'
mut hdr10_no_off 'hdr10 = hdr10_type >= 0 && type == (u32)hdr10_type;' 'hdr10 = type == (u32)hdr10_type;'
# write rules
mut writes_any_signal 'if (!hdr10 || rc == 0 || res.size != sizeof(mt.res)) {' 'if (rc == 0 || res.size != sizeof(mt.res)) {'
mut writes_stock 'if (!hdr10 || rc == 0 || res.size != sizeof(mt.res)) {' 'if (!hdr10 || res.size != sizeof(mt.res)) {'
mut refused_writes '	if (mt.refused)
		goto out;
	if (!mt_curve_ok' '	if (!mt_curve_ok'
mut decreasing_written '		if (i && c[i] < c[i - 1])
			return 0;' ''
mut no_clamp '		if (c[i] > LP_PQ_MAX_CODE)
			c[i] = LP_PQ_MAX_CODE;' ''
mut no_reassert 'force = mt_pq_keep();' 'force = 0; mt_pq_keep();'
mut no_dedup '!memcmp(mt.res, mt.last, sizeof(mt.res))' '0'
mut always_dedup 'if (!force && mt.last_ok && !memcmp' 'if (!force && !memcmp'
mut lut_in_linear '		mt.lut->in[i] = 4 * i;' '		mt.lut->in[i] = i;'
mut lut_flags_lost '	mt.lut->flag2 = (lut_flags >> 16) & 0xff;' '	mt.lut->flag2 = 0;'
mut refusals_endless 'if (++mt.write_fails >= LP_PQ_MAX_REFUSED) {' 'if (++mt.write_fails >= 100000) {'
mut refused_no_restore '			mt_restore("refused");' ''
mut enter_fail_retries '			mt.refused = 1;	/* no usable customer block' '			;	/* no usable customer block'
mut info_written 'mt.info.written = mt.last_ok;' 'mt.info.written = 0;'
mut info_refused 'mt.info.refused = mt.refused;' 'mt.info.refused = 0;'
# every way back to stock
mut restore_keeps_last '	mt.last_ok = 0;
	if (!mt_pq_active())' '	if (!mt_pq_active())'
mut no_restore_without_window '		mt_restore("no video window");' ''
mut no_restore_on_stock '		mt_restore(hdr10 ? "stock curve" : "not HDR10");' ''
mut no_restore_on_bad_curve '		mt_restore("decreasing curve");' ''
mut suspend_no_restore '		mt.paused = 1;
		mt_restore("suspend");' '		mt.paused = 1;'
mut suspend_no_pause '		mt.paused = 1;
		mt_restore' '		mt_restore'
mut unload_no_restore '		mt_restore("unload");' ''

echo "lumen_port_bind_mutate: $PASS killed, $FAIL not"
[ "$FAIL" -eq 0 ]
