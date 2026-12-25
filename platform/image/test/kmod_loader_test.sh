#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the Lumen kernel module loader (platform/image/lumen_kmod.sh, lumen_kmod.rc) on a fake root:
# getprop / setprop / insmod / rmmod / dmesg / sleep are shims. A fake .ko is a text file the fake insmod reads
# (name=, rc=, log= lines for the kernel log, late= for a line that shows a moment later); its sha256 is real.
# Checks: only Lumen Core's own request is taken (package, signer, owner, token), every refusal before an insmod
# (profile, modules_disabled, sha, hub, blocked, kernel log), a load as one transaction (pending / ok, the hub first,
# install order, parameters), the rollback in reverse order on a refused insmod, an Oops, BUG, Unknown symbol,
# disagrees about version or CFI line and on a late Oops, the loop guard (a pending from an earlier boot, a crash trace
# in pstore, crashes in two boots = everything off until a newer Core), unload, parameters, updates, the result file,
# a request that came while one ran or that has its answer, the journal trim and the rc. What init does with a request that comes
# while the loader ends is asked by kmod_init_test.py beside this file.   sh platform/image/test/kmod_loader_test.sh
# As on the unit: KMOD_SH=<host mksh> runs the loader with Android's shell, KMOD_TOOLS=<dir of toybox applets> puts
# those first in the loader's PATH (the shims stay in front).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../.." && pwd)
SCRIPT="${KMOD_LOADER_SCRIPT:-$G/platform/image/lumen_kmod.sh}"
RC="$G/platform/image/lumen_kmod.rc"
PROFILES_SRC=$(ls "$G"/vendors/*/image/kprofiles.tsv 2>/dev/null | head -n 1)
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_kmod.XXXXXX") && [ -d "$W" ] || { echo "FAIL cannot create a temp dir" >&2; exit 2; }
: "${W:?}"
trap 'rm -rf "$W"' EXIT
R=$W/root
B=$W/bin
LOG=$W/log
TAB=$(printf '\t')
ME=$(id -u)
mkdir -p "$B" "$W/props" "$R/proc/sys/kernel/random" "$R/dev/lumen_kmod" "$R/data/lumen/kmod" "$R/data/system" \
  "$R/system/etc/lumen" "$R/sys/fs/pstore" "$R/sys/kernel/lumen_port"
: > "$LOG"

cat > "$B/getprop" <<EOF
#!/bin/sh
cat "$W/props/\$1" 2>/dev/null || true
EOF
cat > "$B/setprop" <<EOF
#!/bin/sh
printf '%s' "\$2" > "$W/props/\$1"
EOF
cat > "$B/sleep" <<'EOF'
#!/bin/sh
exit 0
EOF
cat > "$B/dmesg" <<EOF
#!/bin/sh
cat "$R/dev/kmsg" 2>/dev/null
if [ -f "$W/late" ]; then cat "$W/late" >> "$R/dev/kmsg"; rm -f "$W/late"; fi
exit 0
EOF
cat > "$B/insmod" <<EOF
#!/bin/sh
f=\$1
name=\$(sed -n 's/^name=//p' "\$f")
rc=\$(sed -n 's/^rc=//p' "\$f")
echo "insmod \$name" >> "$LOG"
sed -n 's/^log=//p' "\$f" >> "$R/dev/kmsg"
sed -n 's/^late=//p' "\$f" > "$W/late"; [ -s "$W/late" ] || rm -f "$W/late"
if [ -n "\$(sed -n 's/^also=//p' "\$f")" ]; then sh -c "\$(sed -n 's/^also=//p' "\$f")"; fi
[ "\${rc:-0}" = 0 ] || exit "\$rc"
echo "\$name 16384 0 - Live 0x0000000000000000 (OE)" >> "$R/proc/modules"
mkdir -p "$R/sys/module/\$name/parameters"
for p in \$(sed -n 's/^parm=//p' "\$f"); do : > "$R/sys/module/\$name/parameters/\$p"; done
exit 0
EOF
cat > "$B/rmmod" <<EOF
#!/bin/sh
echo "rmmod \$1" >> "$LOG"
grep -qx "\$1" "$W/busy" 2>/dev/null && exit 1
grep -v "^\$1 " "$R/proc/modules" > "$R/proc/modules.new" || true
mv "$R/proc/modules.new" "$R/proc/modules"
exit 0
EOF
chmod +x "$B"/*
PATH=$B:$PATH
export PATH
LSH=${KMOD_SH:-sh}
LPATH=$B:${KMOD_TOOLS:+$KMOD_TOOLS:}$PATH

pass=0; fail=0
check() {
  if eval "$2"; then pass=$((pass + 1)); else echo "FAIL $1" >&2; fail=$((fail + 1)); fi
}

# the image: the real kprofiles.tsv of the vendor layer without its hub rows, plus a hub row for k192 (the fake hub file)
mkko() {   # mkko FILE NAME [extra lines]: a fake module
  kf=$1; kn=$2; shift 2
  { echo "name=$kn"; for x in "$@"; do echo "$x"; done; } > "$kf"
}
sha() { sha256sum "$1" | cut -d' ' -f1; }
mkko "$R/system/etc/lumen/lumen_port_k192.ko" lumen_port
HUB_SHA=$(sha "$R/system/etc/lumen/lumen_port_k192.ko")
{ grep -v "^hub${TAB}" "$PROFILES_SRC"; printf 'hub\tk192\t1\tlumen_port_k192.ko\t%s\n' "$HUB_SHA"; } > "$R/system/etc/lumen/kprofiles.tsv"
# one banner per line: the release gc245c06d4331 has two builds with their own rows (time zone CST, and HKT of v1.2.66)
K192_BANNER=$(grep "^kernel${TAB}k192${TAB}" "$PROFILES_SRC" | grep gc245c06d4331 | grep " CST " | head -n 1 | cut -f3)
K192_HKT=$(grep "^kernel${TAB}k192${TAB}" "$PROFILES_SRC" | grep gc245c06d4331 | grep " HKT " | head -n 1 | cut -f3)
K167_BANNER=$(grep "^kernel${TAB}k167${TAB}" "$PROFILES_SRC" | head -n 1 | cut -f3)
printf '%s\n' "$K192_BANNER" > "$R/proc/version"
echo 0 > "$R/proc/sys/kernel/modules_disabled"
# the hub's install order node (the real one comes with the hub)
: > "$R/sys/kernel/lumen_port/install_order"
boot() { echo "$1" > "$R/proc/sys/kernel/random/boot_id"; : > "$R/dev/kmsg"; : > "$R/proc/modules"; rm -f "$R/dev/lumen_kmod/state"; }
boot 11111111-1111-1111-1111-111111111111
echo "mik 4096000 3 - Live 0x0000000000000000 (OE)" > "$R/proc/modules"

CORE=/data/user/0/org.lumen.projector
EVIL=/data/user/0/com.example.evil
D=$R$CORE/files/lumen_kmod
mkdir -p "$D" "$R$EVIL/files/lumen_kmod"
{
  echo "com.example.evil 10099 0 $EVIL default:targetSdkVersion=34 none 0 1"
  echo "org.lumen.projector $ME 0 $CORE platform:targetSdkVersion=34 3002,3003 0 34"
} > "$R/data/system/packages.list"

mkko "$W/client.ko" lumen_hdr parm=mode
CLIENT_SHA=$(sha "$W/client.ko")
cp "$W/client.ko" "$D/$CLIENT_SHA.ko"
: > "$D/result"

echo 0 > "$W/n"
# ask VERB [request lines...]: Core's request and the answer (sys.lumen.kmod.done); a new token every time
ask() {
  verb=$1; shift
  an=$(($(cat "$W/n") + 1)); echo "$an" > "$W/n"
  req="$verb-t$an"
  { echo "req $req"; echo "core ${CORE_V:-100}"; echo "profile ${PROF:-k192}"; echo "mode ${MODE:-auto}"
    for l in "$@"; do echo "$l"; done; } > "$D/req"
  printf '%s' "$req" > "$W/props/sys.lumen.kmod.req"
  rm -f "$W/props/sys.lumen.kmod.done"
  LUMEN_KMOD_ROOT=$R PATH=$LPATH "$LSH" "$SCRIPT"
  a=$(cat "$W/props/sys.lumen.kmod.done" 2>/dev/null || true)
  echo "${a#"$req" }"
}
raw() {   # raw PROP: runs the loader for a request prop as given
  printf '%s' "$1" > "$W/props/sys.lumen.kmod.req"
  rm -f "$W/props/sys.lumen.kmod.done"
  LUMEN_KMOD_ROOT=$R PATH=$LPATH "$LSH" "$SCRIPT"
  cat "$W/props/sys.lumen.kmod.done" 2>/dev/null || true
}
J=$R/data/lumen/kmod/journal
LOAD="ko lumen_port $HUB_SHA hub"
CL="ko lumen_hdr $CLIENT_SHA"
ins() { grep -c '^insmod' "$LOG" || true; }

# --- who may ask
check "bad requests get no answer" '[ -z "$(raw "load x")" ] && [ -z "$(raw "")" ] && [ -z "$(raw "nope-1")" ] \
  && [ -z "$(raw "load-$(printf %050d 0)")" ] && [ -z "$(raw "LOAD-1")" ]'
{ echo "req load-e1"; echo "core 100"; echo "profile k192"; echo "$LOAD"; } > "$R$EVIL/files/lumen_kmod/req"
check "another app's request is not taken" '[ "$(raw load-e1)" = "load-e1 refused caller" ] && [ "$(ins)" -eq 0 ]'
STORE=/data/user/0/org.lumen.store
mkdir -p "$R$STORE/files/lumen_kmod"
echo "org.lumen.store $ME 0 $STORE platform:privapp:targetSdkVersion=34 3003 0 34" >> "$R/data/system/packages.list"
{ echo "req load-e4"; echo "core 100"; echo "profile k192"; echo "$LOAD"; } > "$R$STORE/files/lumen_kmod/req"
check "a platform-signed app that is not Lumen Core is not taken" '[ "$(raw load-e4)" = "load-e4 refused caller" ] && [ "$(ins)" -eq 0 ]'
{ echo "req load-e2"; echo "core 100"; echo "profile k192"; echo "$LOAD"; } > "$D/req"
check "Core's file for another token is not taken" '[ "$(raw load-e3)" = "load-e3 refused caller" ]'
sed -i "s/^org.lumen.projector $ME /org.lumen.projector 4242 /" "$R/data/system/packages.list"
check "a request file Core's uid does not own is not taken" '[ "$(ask load "$LOAD")" = "refused caller" ] && [ "$(ins)" -eq 0 ]'
sed -i "s/^org.lumen.projector 4242 /org.lumen.projector $ME /; s/ platform:targetSdk/ default:targetSdk/" "$R/data/system/packages.list"
check "a Core package that is not platform-signed is not taken" '[ "$(ask load "$LOAD")" = "refused caller" ]'
sed -i "s/ default:targetSdk/ platform:targetSdk/" "$R/data/system/packages.list"
check "a malformed line refuses the whole request" '[ "$(ask load "$LOAD" "ko lumen_hdr nothex")" = "refused request" ] \
  && [ "$(ask load "$LOAD" "insmod /data/x.ko")" = "refused request" ] && [ "$(ask load "$LOAD" "param lumen_hdr a b;c")" = "refused request" ] \
  && [ "$(ins)" -eq 0 ]'

# --- refusals before any insmod
printf '%s\n' "Linux version 5.15.192-android14-11-g975860b61336-dirty (someone@somewhere) #1 SMP PREEMPT" > "$R/proc/version"
check "a kernel without a row loads nothing" '[ "$(ask load "$LOAD" "$CL")" = "refused no_profile" ] && [ "$(ins)" -eq 0 ]'
printf '%s\n' "$K167_BANNER" > "$R/proc/version"
check "a request for another profile is refused" '[ "$(ask load "$LOAD" "$CL")" = "refused profile" ] && [ "$(ins)" -eq 0 ]'
check "a profile without a hub refuses a hub line" '[ "$(PROF=k167 ask load "$LOAD" "$CL")" = "refused hub" ] && [ "$(ins)" -eq 0 ]'
printf '%s\n' "$K192_BANNER" > "$R/proc/version"
echo 1 > "$R/proc/sys/kernel/modules_disabled"
check "kernel.modules_disabled refuses" '[ "$(ask load "$LOAD" "$CL")" = "refused modules_disabled" ] && [ "$(ins)" -eq 0 ]'
# the other build of the same release (its own row, banner HKT): a k192 kernel too, the request goes on to the next check
printf '%s\n' "$K192_HKT" > "$R/proc/version"
check "a second build of a k192 release with its own row is k192" '[ -n "$K192_HKT" ] && [ "$K192_HKT" != "$K192_BANNER" ] \
  && [ "$(ask load "$LOAD" "$CL")" = "refused modules_disabled" ] && [ "$(ins)" -eq 0 ]'
printf '%s\n' "$K192_BANNER" > "$R/proc/version"
echo 0 > "$R/proc/sys/kernel/modules_disabled"
echo "tampered" >> "$D/$CLIENT_SHA.ko"
check "a copy whose sha256 is not the asked one is refused" '[ "$(ask load "$LOAD" "$CL")" = "refused sha" ] && [ "$(ins)" -eq 0 ] \
  && [ -z "$(ls "$R/dev/lumen_kmod" | grep "\.ko")" ]'
cp "$W/client.ko" "$D/$CLIENT_SHA.ko"
check "a hub line with another sha256 than the image's row is refused" \
  '[ "$(ask load "ko lumen_port $CLIENT_SHA hub" "$CL")" = "refused hub" ] && [ "$(ins)" -eq 0 ]'
check "a missing copy is refused" '[ "$(ask load "$LOAD" "ko lumen_x $(printf %064d 0)")" = "refused missing" ] && [ "$(ins)" -eq 0 ]'
cp "$R/dev/kmsg" "$W/kmsg.keep"; ln -sf /nonexistent "$R/dev/kmsg"
check "no kernel log to watch: nothing loads" '[ "$(ask load "$LOAD" "$CL")" = "refused kernel_log" ] && [ "$(ins)" -eq 0 ]'
rm -f "$R/dev/kmsg"; cp "$W/kmsg.keep" "$R/dev/kmsg"

# --- a good load
echo "lumen_port" > "$W/hubname"
check "load: the hub first, then the client, the install order and a parameter" \
  '[ "$(ask load "$LOAD" "$CL" "order lumen_hdr 2" "param lumen_hdr mode 200")" = "ok" ] \
  && [ "$(grep ^insmod "$LOG" | tr "\n" " ")" = "insmod lumen_port insmod lumen_hdr " ] \
  && [ "$(cat "$R/sys/kernel/lumen_port/install_order" 2>/dev/null)" = "lumen_hdr=2" ] \
  && [ "$(cat "$R/sys/module/lumen_hdr/parameters/mode")" = "200" ] \
  && grep -q "^lumen_port " "$R/proc/modules" && grep -q "^lumen_hdr " "$R/proc/modules"'
check "journal: pending before, ok after each insmod" '[ "$(grep -E "^(pending|ok) " "$J" | cut -d" " -f1,3 | tr "\n" " ")" = "pending lumen_port ok lumen_port pending lumen_hdr ok lumen_hdr " ]'
check "the result lists what is loaded, the staged copies are gone" 'grep -qx "status ok" "$D/result" \
  && grep -qx "loaded lumen_port $HUB_SHA" "$D/result" && grep -qx "loaded lumen_hdr $CLIENT_SHA" "$D/result" \
  && grep -qx "profile k192" "$D/result" && [ -z "$(ls "$R/dev/lumen_kmod" | grep "\.ko")" ]'
: > "$LOG"
check "the same load again inserts nothing" '[ "$(ask load "$LOAD" "$CL")" = "ok" ] && [ "$(ins)" -eq 0 ]'
check "param: a parameter of a loaded module" '[ "$(ask param "param lumen_hdr mode 340")" = "ok" ] \
  && [ "$(cat "$R/sys/module/lumen_hdr/parameters/mode")" = "340" ]'
check "param: no file of that name, refused" '[ "$(ask param "param lumen_hdr nokey 1")" = "failed param" ]'
ln -s "$W/elsewhere" "$R/sys/module/lumen_hdr/parameters/link"
check "param: a link is never written" '[ "$(ask param "param lumen_hdr link 1")" = "failed param" ] && [ ! -e "$W/elsewhere" ]'
mkdir -p "$R/sys/module/mik/parameters"; echo 7 > "$R/sys/module/mik/parameters/mode"
check "param: a module this loader did not load is refused" '[ "$(ask param "param mik mode 1")" = "failed param" ] \
  && [ "$(cat "$R/sys/module/mik/parameters/mode")" = 7 ]'

# --- update and unload
mkko "$W/client2.ko" lumen_hdr "log=lumen_hdr: v2"
C2=$(sha "$W/client2.ko"); cp "$W/client2.ko" "$D/$C2.ko"
: > "$LOG"
check "an update: the old build out, the new one in" '[ "$(ask load "$LOAD" "ko lumen_hdr $C2")" = "ok" ] \
  && [ "$(grep -E "^(insmod|rmmod)" "$LOG" | tr "\n" " ")" = "rmmod lumen_hdr insmod lumen_hdr " ] \
  && grep -qx "loaded lumen_hdr $C2" "$D/result" && grep -q "^gone [^ ]* lumen_hdr $CLIENT_SHA" "$J"'
echo "lumen_hdr" > "$W/busy"
check "unload of a busy module fails and keeps it" '[ "$(ask unload "unload lumen_hdr")" = "failed busy" ] && grep -q "^lumen_hdr " "$R/proc/modules"'
rm -f "$W/busy"
: > "$LOG"
check "unload: the client, then the hub; a module not ours is never touched" \
  '[ "$(ask unload "unload lumen_hdr" "unload lumen_port" "unload mik")" = "ok" ] \
  && [ "$(grep ^rmmod "$LOG" | tr "\n" " ")" = "rmmod lumen_hdr rmmod lumen_port " ] && grep -q "^mik " "$R/proc/modules" \
  && ! grep -q "^loaded" "$D/result" && grep -q "^gone [^ ]* lumen_port $HUB_SHA" "$J"'
echo "lumen_hdr 16384 0 - Live 0x0 (OE)" >> "$R/proc/modules"
check "a module of that name this loader did not load: refused, nothing touched" \
  '[ "$(ask load "$LOAD" "$CL")" = "refused taken" ] && grep -q "^lumen_hdr " "$R/proc/modules" && ! grep -q "^lumen_port " "$R/proc/modules"'
grep -v "^lumen_hdr " "$R/proc/modules" > "$R/proc/modules.n"; mv "$R/proc/modules.n" "$R/proc/modules"

# --- rollback
tx() {   # tx WORD LOGLINE [late]: a client whose insmod leaves that line in the kernel log; the hub must go again
  if [ "${3:-}" = late ]; then mkko "$W/bad.ko" lumen_bad "late=$2"; else mkko "$W/bad.ko" lumen_bad "log=$2"; fi
  BS=$(sha "$W/bad.ko"); cp "$W/bad.ko" "$D/$BS.ko"
  : > "$LOG"
  a=$(MODE=user ask load "$LOAD" "ko lumen_bad $BS")
  [ "$a" = "failed $1" ] && [ "$(grep -E "^(insmod|rmmod)" "$LOG" | tr "\n" " ")" = "insmod lumen_port insmod lumen_bad rmmod lumen_bad rmmod lumen_port " ] \
    && ! grep -q "^lumen_" "$R/proc/modules" && grep -q "^failed [^ ]* lumen_bad $BS $1" "$J" && grep -qx "failed lumen_bad $BS $1" "$D/result"
}
check "an Oops right after the insmod: everything of the request out, newest first" 'tx oops "Internal error: Oops: 96000005 [#1] PREEMPT SMP"'
check "a BUG line rolls back" 'tx bug "BUG: scheduling while atomic: insmod/1234"'
check "disagrees about version rolls back" 'tx disagrees "lumen_bad: disagrees about version of symbol lumen_port_v1_register"'
check "a CFI report rolls back" 'tx cfi "CFI failure (target: lumen_bad_tick+0x0/0x40 [lumen_bad])"'
check "a late Oops (after the insmod returned) rolls back" 'tx oops "Unable to handle kernel paging request; Internal error: Oops: 96000004" late'
mkko "$W/vend.ko" lumen_vend "rc=1" "log=lumen_vend: Unknown symbol KDrv_XC_VR_WriteByte (err -2)"
VS=$(sha "$W/vend.ko"); cp "$W/vend.ko" "$D/$VS.ko"
: > "$LOG"
check "a refused insmod (a vendor import: Unknown symbol): failed, the hub out again" \
  '[ "$(ask load "$LOAD" "ko lumen_vend $VS")" = "failed unknown_symbol" ] \
  && [ "$(grep -E "^(insmod|rmmod)" "$LOG" | tr "\n" " ")" = "insmod lumen_port insmod lumen_vend rmmod lumen_port " ] \
  && grep -q "^failed [^ ]* lumen_vend $VS unknown_symbol" "$J" && ! grep -q "^lumen_" "$R/proc/modules"'
check "every pending of this boot has its end" '! grep "^pending " "$J" | while read -r p b m s; do grep -qE "^(ok|failed) $b $m $s" "$J" || echo x; done | grep -q x'

# --- loop guard: a pending an earlier boot left (that build took the kernel down while it loaded)
mkko "$W/client3.ko" lumen_hdr "log=lumen_hdr: v3"
C3=$(sha "$W/client3.ko"); cp "$W/client3.ko" "$D/$C3.ko"
echo "pending 11111111-1111-1111-1111-111111111111 lumen_hdr $C3" >> "$J"
boot 22222222-2222-2222-2222-222222222222
: > "$LOG"
check "a pending of an earlier boot: that sha256 is crashed and never loads automatically" \
  '[ "$(ask load "$LOAD" "ko lumen_hdr $C3")" = "refused blocked" ] && [ "$(ins)" -eq 0 ] \
  && grep -qx "crashed 11111111-1111-1111-1111-111111111111 lumen_hdr $C3 load" "$J" \
  && grep -qx "blocked lumen_hdr $C3" "$D/result"'
check "the guard runs once per boot" '[ "$(ask state)" = "ok" ] && [ "$(grep -c "^crashed " "$J")" -eq 1 ] && [ "$(grep -c "^boot 2222" "$J")" -eq 1 ]'
check "an update of the module (another sha256) loads" '[ "$(ask load "$LOAD" "ko lumen_hdr $C2")" = "ok" ]'
check "the user asking again loads the blocked build (mode user)" \
  '[ "$(MODE=user ask load "$LOAD" "ko lumen_hdr $C3")" = "ok" ] && grep -qx "loaded lumen_hdr $C3" "$D/result"'

# --- loop guard: a crash trace in pstore naming a module of the previous boot
cat > "$R/sys/fs/pstore/console-ramoops-0" <<EOF
[  901.112233] Unable to handle kernel NULL pointer dereference at virtual address 0000000000000008
[  901.112300] Internal error: Oops: 96000005 [#1] PREEMPT SMP
[  901.112400] Modules linked in: lumen_hdr(OE) lumen_port(OE) mik(OE)
[  901.112500] pc : lumen_hdr_tick+0x40/0x120 [lumen_hdr]
[  901.112600] Kernel panic - not syncing: Oops: Fatal exception
EOF
boot 33333333-3333-3333-3333-333333333333
check "a crash trace in pstore names the previous boot's module: crashed, not the hub only linked in" \
  '[ "$(ask state)" = "ok" ] && grep -qx "crashed 22222222-2222-2222-2222-222222222222 lumen_hdr $C3 oops" "$J" \
  && ! grep -q "^crashed 2222[^ ]* lumen_hdr $C2" "$J" \
  && ! grep -q "^crashed 2222[^ ]* lumen_port" "$J"'
check "crashes in two boots: every Lumen kernel module out until Core is updated" \
  '[ "$(tail -n 1 "$J")" = "disabled 100" ] || grep -qx "disabled 100" "$J"'
: > "$LOG"
check "while disabled nothing loads, the result says so" '[ "$(MODE=user ask load "$LOAD" "ko lumen_hdr $C2")" = "refused disabled" ] \
  && [ "$(ins)" -eq 0 ] && grep -qx "disabled 1" "$D/result"'
echo "lumen_hdr 16384 0 - Live 0x0 (OE)" >> "$R/proc/modules"; echo "lumen_hdr $C2" > "$R/dev/lumen_kmod/state"
check "while disabled unload still works" '[ "$(ask unload "unload lumen_hdr")" = "ok" ] && ! grep -q "^lumen_hdr " "$R/proc/modules"'
check "the same Core stays disabled after another boot" 'boot 44444444-4444-4444-4444-444444444444; rm -f "$R/sys/fs/pstore/console-ramoops-0"; \
  [ "$(MODE=user ask load "$LOAD" "ko lumen_hdr $C2")" = "refused disabled" ]'
check "a newer Core lifts it" '[ "$(CORE_V=101 ask load "$LOAD" "ko lumen_hdr $C2")" = "ok" ] && grep -qx "enabled 101" "$J" \
  && grep -qx "disabled 0" "$D/result"'
check "and the crashed build stays blocked for the automatic load" '[ "$(CORE_V=101 ask load "$LOAD" "ko lumen_hdr $C3")" = "refused blocked" ]'

# --- a request that came while one ran, the result file, the journal trim
mkko "$W/chain.ko" lumen_chain "also=printf %s unload-zz > $W/props/sys.lumen.kmod.req; { echo 'req unload-zz'; echo 'core 101'; echo 'profile k192'; echo 'unload lumen_chain'; } > $D/req"
CS=$(sha "$W/chain.ko"); cp "$W/chain.ko" "$D/$CS.ko"
check "a request that came while one ran is served too" '[ "$(CORE_V=101 ask load "ko lumen_chain $CS")" = "unload-zz ok" ] \
  && [ "$(cat "$W/props/sys.lumen.kmod.done")" = "unload-zz ok" ] && ! grep -q "^lumen_chain " "$R/proc/modules"'
echo keep > "$D/result"; cp "$J" "$W/journal.keep"
check "a request that has its answer is not served again" 'LUMEN_KMOD_ROOT=$R PATH=$LPATH "$LSH" "$SCRIPT" \
  && [ "$(cat "$W/props/sys.lumen.kmod.done")" = "unload-zz ok" ] && [ "$(cat "$D/result")" = keep ] && cmp -s "$J" "$W/journal.keep"'
rm -f "$D/result"
check "no result file is ever created (Core makes it)" '[ "$(CORE_V=101 ask state)" = "ok" ] && [ ! -e "$D/result" ]'
: > "$D/result"
i=0; while [ "$i" -lt 450 ]; do echo "gone 0 x $(printf %064d 0)"; i=$((i + 1)); done >> "$J"
check "the journal is trimmed, the last enabled/disabled mark and every crash kept" '[ "$(CORE_V=101 ask state)" = "ok" ] \
  && [ "$(wc -l < "$J")" -le 410 ] && grep -qx "enabled 101" "$J" && [ "$(grep -c "^crashed " "$J")" -ge 2 ] \
  && [ "$(CORE_V=101 ask load "$LOAD" "ko lumen_hdr $C3")" = "refused blocked" ]'

# --- the rc and the script's reach
check "rc: root oneshot on the request prop after the boot, its folders" 'grep -qx "service lumen_kmod /system/bin/sh /system/etc/lumen/lumen_kmod.sh" "$RC" \
  && grep -qx "on property:sys.lumen.kmod.req=\\* && property:sys.boot_completed=1" "$RC" \
  && grep -qx "    mkdir /dev/lumen_kmod 0770 root system" "$RC" && grep -qx "    mkdir /data/lumen/kmod 0750 root system" "$RC" \
  && grep -qx "    seclabel u:r:su:s0" "$RC" && grep -qx "    oneshot" "$RC" && grep -qx "    disabled" "$RC" && grep -qx "    user root" "$RC"'
check "the script writes no vendor file, mounts nothing, runs no vendor tool" \
  '! grep -nE "^[^#]*(/vendor/|mount |[^a-z]dd |service call|/dev/block|setenforce|modules_disabled\" *>|echo .*> *\"?\\\$R/proc)" "$SCRIPT"'
check "kprofiles.tsv: every kernel row has its profile row, no KD11CN kernel" \
  '[ -z "$(grep "^kernel" "$PROFILES_SRC" | cut -f2 | sort -u | while read -r p; do grep -q "^profile${TAB}$p${TAB}" "$PROFILES_SRC" || echo "$p"; done)" ] \
  &&   ! grep -q "g975860b61336" "$PROFILES_SRC" && [ "$(grep -c "^kernel" "$PROFILES_SRC")" -ge 12 ]'

echo "kmod_loader_test: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
