#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutation check of the Lumen kernel module loader (platform/image/lumen_kmod.sh): each edit below takes one of its
# checks away (who may ask, a refusal before the insmod, the transaction and its rollback, the loop guard, unload and
# parameters, the journal); its host test (platform/image/test/kmod_loader_test.sh) must turn red on each and pass
# unmutated. Edits are made on a copy; the tree is never changed.   sh platform/image/test/kmod_loader_mutate.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/kmod_loader_mutate.XXXXXX") || exit 2
: "${W:?}"
trap 'rm -rf "$W"' EXIT
S=$G/platform/image/lumen_kmod.sh
PASS=0
FAIL=0
suite() { KMOD_LOADER_SCRIPT=$W/lumen_kmod.sh sh "$G/platform/image/test/kmod_loader_test.sh" > "$W/out" 2>&1; }
# name old new: one exact text of the script replaced (it must be there exactly once)
mut() {
  name=$1; old=$2; new=$3
  if ! python3 -B - "$S" "$W/lumen_kmod.sh" "$old" "$new" <<'PY'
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
cp "$S" "$W/lumen_kmod.sh"
if ! suite; then echo "FAIL unmutated test is red"; tail -20 "$W/out"; exit 1; fi

# who may ask
mut any_package 'case "$1" in org.lumen.projector|org.lumen.*.projector) ;; *) continue ;; esac' 'case "$1" in *) ;; esac'
mut any_signer 'case "$5" in platform|platform:*) ;; *) continue ;; esac' 'case "$5" in *) ;; esac'
mut any_owner '[ "$(stat -c %u "$d/req" 2>/dev/null)" = "$2" ] || continue' ':'
mut any_token '[ "$(sed -n 1p "$d/req")" = "req $req" ] || continue' ':'
mut any_line '      *) return 1 ;;
    esac
  done < "$CDIR/req"' '      *) ;;
    esac
  done < "$CDIR/req"'
# refusals before the insmod
mut modules_disabled_ignored '[ "$(cat "$R/proc/sys/kernel/modules_disabled" 2>/dev/null)" = 0 ] || { answer refused modules_disabled; return; }' ':'
mut no_profile_loads '[ -n "$KPROF" ] || { answer refused no_profile; return; }' ':'
mut other_profile_loads '[ "$KPROF" = "$RPROF" ] || { answer refused profile; return; }' ':'
mut disabled_loads '[ "$DISABLED" = 0 ] || { answer refused disabled; return; }' ':'
mut sha_unchecked '[ "$got" = "$sha" ] || { unstage; answer refused sha; return; }' ':'
mut hub_sha_unchecked 'hub_row "$KPROF" && [ "$HUB_SHA" = "$sha" ] || { unstage; answer refused hub; return; }' 'hub_row "$KPROF" || { unstage; answer refused hub; return; }'
mut blocked_loads '[ "$MODE" = auto ] && blocked "$sha" && { unstage; answer refused blocked; return; }' ':'
mut blocked_always '[ "$MODE" = auto ] && blocked "$sha"' 'blocked "$sha"'
mut no_log_loads 'log_since | grep -q . || { unstage; answer refused kernel_log; return; }' ':'
mut taken_loads '        rollback; unstage; answer refused taken; return' '        :'
# the transaction
mut no_rollback '  for m in $DONE; do
    s=$(state_sha "$m")' '  for m in ; do
    s=$(state_sha "$m")'
mut log_unwatched "BAD='Oops|BUG:|Unknown symbol|disagrees about version|CFI failure|Internal error'" "BAD='^never this line'"
mut cfi_unwatched "BAD='Oops|BUG:|Unknown symbol|disagrees about version|CFI failure|Internal error'" "BAD='Oops|BUG:|Unknown symbol|disagrees about version|Internal error'"
mut no_settle '  why=$(bad_word)
  if [ -n "$why" ]; then
    for m in $DONE; do' '  why=
  if [ -n "$why" ]; then
    for m in $DONE; do'
mut no_pending '    jadd "pending $BOOT $name $sha"' '    :'
mut hub_order_reversed '    DONE="$name $DONE"' '    DONE="$DONE $name"'
mut update_keeps_old '      rmmod "$name" < /dev/null > /dev/null 2>&1
      if loaded "$name"; then' '      if loaded "$name"; then'
# the loop guard
mut pending_forgiven 'grep -qE "^(ok|failed|crashed) $2 $3 $4( |\$)" "$JOURNAL" || jadd "crashed $2 $3 $4 load"' ':'
mut pstore_ignored 'grep -qF "[$3]" "$f" && jadd "crashed $2 $3 $4 oops"' ':'
mut pstore_linked_in 'grep -qF "[$3]" "$f" && jadd "crashed $2 $3 $4 oops"' 'grep -qF "$3" "$f" && jadd "crashed $2 $3 $4 oops"'
mut guard_every_run '  grep -qx "boot $BOOT" "$JOURNAL" && return 0' '  :'
mut three_crashes '[ "$boots" -ge 2 ] && jadd "disabled $CORE"' '[ "$boots" -ge 3 ] && jadd "disabled $CORE"'
mut same_core_lifts '  if [ "$CORE" -gt "$d" ]; then' '  if [ "$CORE" -ge "$d" ]; then'
# unload, parameters, result, journal
mut unload_not_ours '    [ -n "$s" ] || continue
    if loaded "$name"; then' '    if loaded "$name"; then'
mut unload_busy_ok '      loaded "$name" && { answer failed busy; return; }' '      :'
mut param_any_module '    [ -n "$(state_sha "$name")" ] && loaded "$name" || return 1' '    :'
mut param_follows_link '    [ -f "$p" ] && [ ! -L "$p" ] || return 1' '    :'
mut result_created '  [ -n "$CDIR" ] && [ -f "$CDIR/result" ] && [ ! -L "$CDIR/result" ] || return 0' '  [ -n "$CDIR" ] || return 0'
mut trim_drops_mark '    [ -n "$m" ] && echo "$m"' '    :'
mut one_request_only 'while valid_req "$req" && [ "$k" -lt 4 ]; do' 'while valid_req "$req" && [ "$k" -lt 1 ]; do'
mut answered_served_again 'case "$(getprop sys.lumen.kmod.done)" in "$req "*) exit 0 ;; esac' ':'

echo "kmod_loader_mutate: $PASS killed, $FAIL survived or broken"
[ "$FAIL" -eq 0 ]
