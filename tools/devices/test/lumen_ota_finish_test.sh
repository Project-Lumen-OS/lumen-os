#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of 'lumen_ota.sh finish' (release/ota/image): the last copy the updater asks for right before
# update_engine switches to the updated half (ro.lumen.ota.last_copy, the vendor's read-write xgimiconfig).
# Fake root with files as partitions, the toybox-like stubs of release/ota/test/stubs plus blockdev and a sha256sum
# wrapper that can play the vendor writing the running half in the middle of the step.
#   sh tools/devices/test/lumen_ota_finish_test.sh        (every shell present: sh, dash, ksh)
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
SCRIPT=${LUMEN_OTA_SCRIPT:-$G/release/ota/image/lumen_ota.sh}   # LUMEN_OTA_SCRIPT: an older copy (red proof)
RC=$G/release/ota/image/lumen_ota.rc
ZSTUBS=$G/release/ota/test/stubs
if [ -z "${SH-}" ]; then
  rc=0
  for s in sh dash ksh; do
    command -v "$s" >/dev/null 2>&1 || { echo "($s not found, skipped)"; continue; }
    SH=$s sh "$0" "$@" || rc=1
  done
  exit $rc
fi
REAL_SHA=$(command -v sha256sum) || { echo "FAIL no sha256sum on this host"; exit 1; }
REAL_DD=$(command -v dd) || { echo "FAIL no dd on this host"; exit 1; }
WORK=$(mktemp -d "${TMPDIR:-/tmp}/lumen_ota_finish.XXXXXX") || exit 1
: "${WORK:?}"
trap 'chmod -R u+w "$WORK" 2>/dev/null; rm -rf "$WORK"' EXIT
BIN=$WORK/bin
mkdir -p "$BIN"
for f in getprop setprop log timeout; do cp "$ZSTUBS/$f" "$BIN/$f" && chmod 755 "$BIN/$f"; done
cat > "$BIN/blockdev" <<'EOF'
#!/bin/sh
# blockdev stub: --flushbufs is logged, --getsize64 fails (a file, not a block device: the script falls back to wc -c)
echo "$*" >> "$Z9X_T/blockdev.log"
[ "$1" = --flushbufs ] && { echo "flush ${2##*/}" >> "$Z9X_T/events"; exit 0; }
exit 1
EOF
cat > "$BIN/sync" <<'EOF'
#!/bin/sh
# sync stub: logged in the order of events (the real one needs no test)
echo sync >> "$Z9X_T/events"
EOF
cat > "$BIN/dd" <<EOF
#!/bin/sh
# dd wrapper: logged; when \$Z9X_T/corrupt_at lists this copy's number, the write lands wrong (a flaky write)
case "\$*" in *seek=100*) exec "$REAL_DD" "\$@" ;; esac
for a in "\$@"; do case "\$a" in of=*) echo "dd \${a##*/}" >> "\$Z9X_T/events" ;; esac; done
"$REAL_DD" "\$@" || exit \$?
n=\$(( \$(cat "\$Z9X_T/dd.count" 2>/dev/null || echo 0) + 1 )); echo \$n > "\$Z9X_T/dd.count"
if grep -qx "\$n" "\$Z9X_T/corrupt_at" 2>/dev/null; then
  for a in "\$@"; do case "\$a" in of=*) printf 'BADWRITE' | "$REAL_DD" of="\${a#of=}" bs=1 seek=200 conv=notrunc 2>/dev/null ;; esac; done
fi
exit 0
EOF
cat > "$BIN/sha256sum" <<EOF
#!/bin/sh
# sha256sum wrapper: call number N of a run; when \$Z9X_T/vendor_at lists N, the "vendor" changes the running half first
n=\$(( \$(cat "\$Z9X_T/sha.count" 2>/dev/null || echo 0) + 1 )); echo \$n > "\$Z9X_T/sha.count"
echo "sha \${1##*/}" >> "\$Z9X_T/events"
if grep -qx "\$n" "\$Z9X_T/vendor_at" 2>/dev/null; then
  printf 'vendor-write-%s' "\$n" | dd of="\$(cat "\$Z9X_T/vendor_part")" bs=1 seek=100 conv=notrunc 2>/dev/null
fi
exec "$REAL_SHA" "\$@"
EOF
chmod 755 "$BIN/blockdev" "$BIN/sha256sum" "$BIN/sync" "$BIN/dd"
PASS=0; FAIL=0
ok() { PASS=$((PASS + 1)); echo "ok   [$SH] $*"; }
no() { FAIL=$((FAIL + 1)); echo "FAIL [$SH] $*"; }
same() { cmp -s "$1" "$2"; }

setup() {  # slot list...: a fresh fake root, xgimiconfig_a/_b 3 MiB of different bytes, props
  T=$WORK/t$PASS.$FAIL.$$; rm -rf "$T"; mkdir -p "$T/root/dev/block/by-name" "$T/root/metadata/lumen_ota"
  BN=$T/root/dev/block/by-name
  head -c 3145728 /dev/urandom > "$BN/xgimiconfig_a"; head -c 3145728 /dev/urandom > "$BN/xgimiconfig_b"
  printf 'ro.boot.slot_suffix=%s\nro.lumen.ota.last_copy=%s\n' "$1" "$2" > "$T/props"
  : > "$T/setprop.log"
}
run() { ( PATH=$BIN:$PATH; Z9X_T=$T; LUMEN_OTA_ROOT=$T/root; export PATH Z9X_T LUMEN_OTA_ROOT; $SH "$SCRIPT" finish ); }
answer() { awk -F= '$1 == "sys.lumen.ota.finish" { v = substr($0, length($1) + 2) } END { print v }' "$T/props"; }
saw() { grep -q "^sys.lumen.ota.finish=$1\$" "$T/setprop.log"; }

# 1 the plain case: the other half gets the running half's bytes, checked
setup _a xgimiconfig; cp "$BN/xgimiconfig_a" "$T/a.before"; run
if [ "$(answer)" = ok ] && saw copying && same "$BN/xgimiconfig_b" "$T/a.before" && same "$BN/xgimiconfig_a" "$T/a.before"; then
  ok "copies a -> b and answers ok (copying first)"; else no "plain copy: answer $(answer)"; fi
grep -q 'finish: xgimiconfig_a -> xgimiconfig_b copied and checked, try 1' "$T/root/metadata/lumen_ota/log.txt" \
  && ok "logs the checked copy" || no "no log line of the copy"
grep -q -- '--flushbufs' "$T/blockdev.log" && ok "flushes the block caches before reading" || no "no flushbufs"

# 1b the order of one try: sync and both caches flushed before the first read, the copy, sync and flush again, then
# the copy read and the running half read once more
want_ev="sync flush xgimiconfig_a flush xgimiconfig_b sha xgimiconfig_a dd xgimiconfig_b sync flush xgimiconfig_b flush xgimiconfig_a sha xgimiconfig_b sha xgimiconfig_a"
got_ev=$(tr '\n' ' ' < "$T/events" | sed 's/ $//')
[ "$got_ev" = "$want_ev" ] && ok "one try: sync, flush, read, copy, sync, flush, read the copy, read the running half again" \
  || no "order: [$got_ev]"

# 1c a write that lands wrong once (the copy differs, the running half does not): copied again, the copy is right
setup _a xgimiconfig; echo 1 > "$T/corrupt_at"; run
if [ "$(answer)" = ok ] && same "$BN/xgimiconfig_b" "$BN/xgimiconfig_a" && grep -q 'try 1: before' "$T/root/metadata/lumen_ota/log.txt"; then
  ok "a wrong write: the copy's own read catches it, copied again"; else no "wrong write: $(answer)"; fi

# 2 the running slot is b: b -> a
setup _b xgimiconfig; cp "$BN/xgimiconfig_b" "$T/b.before"; run
[ "$(answer)" = ok ] && same "$BN/xgimiconfig_a" "$T/b.before" && ok "slot _b: copies b -> a" || no "slot _b: $(answer)"

# 3 the vendor writes the running half once during the first try (after the copy, before the last check): once more, ok
setup _a xgimiconfig; echo "$BN/xgimiconfig_a" > "$T/vendor_part"; echo 3 > "$T/vendor_at"; run
if [ "$(answer)" = ok ] && same "$BN/xgimiconfig_b" "$BN/xgimiconfig_a" && grep -q 'vendor-write-3' "$BN/xgimiconfig_b"; then
  ok "a change in the first try: copied again, the copy is the running half with the change"; else no "one change: $(answer)"; fi
grep -q 'try 1: before' "$T/root/metadata/lumen_ota/log.txt" && grep -q 'copied and checked, try 2' "$T/root/metadata/lumen_ota/log.txt" \
  && ok "logs the failed first try and the second" || no "log of the two tries"

# 4 a change after the copy, before the copy's own check (call 2): the running half differs at the end: once more
setup _a xgimiconfig; echo "$BN/xgimiconfig_a" > "$T/vendor_part"; printf '2\n' > "$T/vendor_at"; run
[ "$(answer)" = ok ] && same "$BN/xgimiconfig_b" "$BN/xgimiconfig_a" && ok "a change after the copy: copied again, ok" \
  || no "change after the copy: $(answer)"

# 5 the vendor writes in both tries: bad, the updater leaves the slot alone
setup _a xgimiconfig; echo "$BN/xgimiconfig_a" > "$T/vendor_part"; printf '3\n6\n' > "$T/vendor_at"; run
[ "$(answer)" = "bad:changed xgimiconfig" ] && ok "changes in both tries: bad:changed xgimiconfig" || no "two changes: $(answer)"

# 6 refusals: nothing is written to the other half
refuse() {  # what slot list expected [prep]
  setup "$2" "$3"; cp "$BN/xgimiconfig_a" "$T/a0"; cp "$BN/xgimiconfig_b" "$T/b0"; [ -n "${5-}" ] && eval "$5"; run
  if [ "$(answer)" = "$4" ] && same "$BN/xgimiconfig_b" "$T/b0" && same "$BN/xgimiconfig_a" "$T/a0"; then ok "$1: $4, nothing written"
  else no "$1: answer $(answer), want $4"; fi
}
refuse "no list" _a "" "bad:no last copy"
refuse "only commas" _a ",," "bad:no last copy"
refuse "the AVB root" _a "vbmeta" "bad:never vbmeta"
refuse "a never partition after a good one" _a "xgimiconfig,misc" "bad:never misc"
refuse "the first boot stage" _a "rom_emmc_boot" "bad:never rom_emmc_boot"
refuse "a logical partition" _a "xgimiconfig,system" "bad:never system"
refuse "a slot name" _a "xgimiconfig_a" "bad:name xgimiconfig_a"
refuse "a path" _a "../x" "bad:name ../x"
refuse "no slot" "" "xgimiconfig" "bad:no slot suffix"
refuse "an update slot still pending" _a "xgimiconfig" "bad:pending" 'echo sys.lumen.ota=pending >> "$T/props"'
setup _a xgimiconfig; cp "$BN/xgimiconfig_a" "$T/a0"; rm -f "$BN/xgimiconfig_b"; run
[ "$(answer)" = "bad:no xgimiconfig in both halves" ] && [ ! -e "$BN/xgimiconfig_b" ] && same "$BN/xgimiconfig_a" "$T/a0" \
  && ok "no other half: bad:no xgimiconfig in both halves, nothing written" || no "no other half: $(answer)"
setup _a xgimiconfig; head -c 1048576 /dev/urandom > "$BN/xgimiconfig_b"; cp "$BN/xgimiconfig_b" "$T/b0"; run
case "$(answer)" in "bad:xgimiconfig sizes 3145728/1048576") same "$BN/xgimiconfig_b" "$T/b0" && ok "halves of other sizes: refused, nothing written" || no "sizes: written";; *) no "sizes: $(answer)";; esac

# 7 two partitions: both copied
setup _a xgimiconfig,tvconfig; head -c 1048576 /dev/urandom > "$BN/tvconfig_a"; head -c 1048576 /dev/urandom > "$BN/tvconfig_b"; run
[ "$(answer)" = ok ] && same "$BN/tvconfig_b" "$BN/tvconfig_a" && same "$BN/xgimiconfig_b" "$BN/xgimiconfig_a" \
  && ok "two names: both copied" || no "two names: $(answer)"

# 8 a write that fails (the other half read-only) twice: bad:write
setup _a xgimiconfig; chmod 444 "$BN/xgimiconfig_b"; cp "$BN/xgimiconfig_b" "$T/b0"; run
if [ "$(id -u)" = 0 ]; then ok "(root: read-only file case skipped)"
else [ "$(answer)" = "bad:write xgimiconfig" ] && ok "a write that fails: bad:write xgimiconfig" || no "write fails: $(answer)"; fi

# 9 the deny list is the module's: FwSet.NEVER + POST_ONLY + DYNAMIC
FW=$G/vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/FwSet.java
want=$(awk '/List<String> (NEVER|POST_ONLY|DYNAMIC) =/,/\);/' "$FW" | grep -o '"[a-z0-9_]*"' | tr -d '"' | sort | tr '\n' ' ')
have=$(awk '/^FINISH_NEVER=/,/"$/' "$SCRIPT" | tr -d '\\"' | sed 's/FINISH_NEVER=//' | tr ' ' '\n' | grep . | sort | tr '\n' ' ')
[ -n "$want" ] && [ "$want" = "$have" ] && ok "FINISH_NEVER = FwSet NEVER, POST_ONLY, DYNAMIC" || no "deny list: script [$have] module [$want]"

# 10 init: the request starts the service, which runs the finish mode as root in the su domain
grep -q '^on property:sys.lumen.ota.request=finish$' "$RC" && awk '/^on property:sys.lumen.ota.request=finish$/{getline; print}' "$RC" | grep -q 'start lumen_ota_finish' \
  && ok "rc: request=finish starts lumen_ota_finish" || no "rc trigger"
awk '/^service lumen_ota_finish /,/^$/' "$RC" > "$WORK/svc"
grep -q 'lumen_ota.sh finish$' "$WORK/svc" && grep -q 'seclabel u:r:su:s0' "$WORK/svc" && grep -q 'oneshot' "$WORK/svc" && grep -q 'disabled' "$WORK/svc" \
  && grep -q 'user root' "$WORK/svc" && ok "rc: service lumen_ota_finish (root, su, oneshot, disabled)" || no "rc service"

echo "lumen_ota finish [$SH]: $PASS passed, $FAIL failed"
[ $FAIL = 0 ]
