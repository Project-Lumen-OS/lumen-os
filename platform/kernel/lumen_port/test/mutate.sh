#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# Mutation check of the Lumen kernel hub's registry and chain (platform/kernel/lumen_port/lumen_port_core.c): each
# edit below takes one rule away (the API and stage gates, the call order, the chain and its faults, a module being
# unloaded, the limits, unregister waiting); the host test (test/run.sh) must turn red on each and pass unmutated.
# Edits are made on a copy; the tree is never changed.   sh platform/kernel/lumen_port/test/mutate.sh
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_port_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
S=$HERE/lumen_port_core.c
PASS=0
FAIL=0
suite() { LP_CORE=$W/lumen_port_core.c timeout 60 sh "$HERE/test/run.sh" > "$W/out" 2>&1; }
# name old new: one exact text of the file replaced (it must be there exactly once)
mut() {
  name=$1; old=$2; new=$3
  if ! python3 -B - "$S" "$W/lumen_port_core.c" "$old" "$new" <<'PY'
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
cp "$S" "$W/lumen_port_core.c"
if ! suite; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi

# API and stage gates
mut any_major '(h->abi >> 16) != LUMEN_PORT_API ||' '0 ||'
mut any_minor '(h->abi & 0xffff) > LUMEN_PORT_API_MINOR ||' '0 ||'
mut any_size 'h->size < sizeof(struct lumen_port_handler))' '0)'
mut no_fn '!h || !out || !h->fn' '!h || !out'
mut register_unbound '	st = find_stage(h->stage);
	if (!st || !st->bound)' '	st = find_stage(h->stage);
	if (!st)'
mut kind_unbound 'if (!st || !st->bound)
		return 0;' 'if (!st)
		return 0;'
mut run_unbound 'if (!st || !st->bound)
		return -ENOENT;
	if (!stock' 'if (!st)
		return -ENOENT;
	if (!stock'
mut run_any_kind 'if (!stock || !result || stock->kind != st->kind || result->kind != st->kind)' 'if (!stock || !result)'
mut twice 'st->r[i]->h.owner == h->owner && st->r[i]->h.fn == h->fn' '0'
mut no_limit 'if (st->n == LUMEN_PORT_MAX_HANDLERS) {' 'if (st->n == LUMEN_PORT_MAX_HANDLERS + 1) {'
# call order
mut priority_desc 'return a->h.priority < b->h.priority;' 'return a->h.priority > b->h.priority;'
mut install_desc 'return oa < ob;' 'return oa > ob;'
mut unknown_first 'unsigned int oa = a->order ? a->order : ~0u, ob = b->order ? b->order : ~0u;' 'unsigned int oa = a->order, ob = b->order;'
mut newest_first 'return a->seq < b->seq;' 'return a->seq > b->seq;'
mut no_install_order 'r->order = install_order(lp_owner_name(h->owner));' 'r->order = 0;'
mut order_rows_twice 'if (!strcmp(order_tab[i].module, module))
			break;' 'if (0)
			break;'
mut order_empty_name '!module || !*module ||' '!module ||'
# the chain
mut pass_is_set 'if (rc == LUMEN_PORT_SET && valid_set(st, &out, nxt)) {' 'if (rc >= LUMEN_PORT_PASS && valid_set(st, &out, nxt)) {'
mut bool_any 'return v->num == 0 || v->num == 1;' 'return 1;'
mut blob_any_buffer 'return v->data == buf && (st->fixed' 'return (st->fixed'
mut blob_any_size '(st->fixed ? v->size == st->size : v->size <= st->size)' '(v->size <= st->size)'
mut out_not_copy 'memcpy(nxt, cur, in.size);' ';'
mut always_changed 'changed = !same(st, &in, stock);' 'changed = 1;'
mut blob_same_by_size 'return a->size == b->size && !memcmp(a->data, b->data, a->size);' 'return a->size == b->size;'
mut no_flags 'ctx.flags = flags;' 'ctx.flags = 0;'
mut no_info 'ctx.info = info;' 'ctx.info = NULL;'
# faults and modules going away
mut no_fault_skip 'if (r->fault_run >= LUMEN_PORT_MAX_FAULTS || !lp_get(r->h.owner))' 'if (!lp_get(r->h.owner))'
mut no_pin 'if (r->fault_run >= LUMEN_PORT_MAX_FAULTS || !lp_get(r->h.owner))' 'if (r->fault_run >= LUMEN_PORT_MAX_FAULTS)'
mut pin_kept '		lp_put(r->h.owner);
		r->calls++;' '		r->calls++;'
mut fault_early '++r->fault_run == LUMEN_PORT_MAX_FAULTS' '(r->fault_run += 2) >= LUMEN_PORT_MAX_FAULTS'
# unregister and exit
mut unregister_no_wait '	lp_rw_write(&lp_lock_all);	/* waits for every running chain */' '	/* no wait */'
mut handler_count_kept '		st->gen++;
		lp_nhandlers--;' '		st->gen++;'
mut exit_keeps_bound '		stages[i].bound = 0;' ''
# the handlers of a stage (bindings)
mut gen_not_on_register '	st->n++;
	st->gen++;' '	st->n++;'
mut gen_not_on_unregister '		st->r[--st->n] = NULL;
		st->gen++;' '		st->r[--st->n] = NULL;'
mut stage_count_all '	n = st->n;
	if (gen)' '	n = lp_nhandlers;
	if (gen)'

echo "lumen_port_mutate: $PASS killed, $FAIL not"
[ "$FAIL" -eq 0 ]
