#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of assets/lumen_hdr/lumen_hdr_guard.sh on a fake root (LHG_ROOT) with insmod / rmmod / uname shims and a 0.1 s
# tick: load with the kallsyms addresses and the newest curve, kptr_restrict back, level change without a reload,
# off = disable + unload, refusals (other driver, changed module, no kallsyms, modules disabled), data cleared =
# off, app removed = off + exit + /dev/lhdr gone, a replaced guard (TERM) leaves the module as it is, the state file
# is written only into the file the app made.
#   sh test/guard_test.sh (in the module folder; test/run.sh runs it)
set -u
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$HERE/assets/lumen_hdr/lumen_hdr_guard.sh
T=$(mktemp -d "${TMPDIR:-/tmp}/lhg.XXXXXX")
trap 'kill $(cat "$T"/pids 2>/dev/null) 2>/dev/null; rm -rf "$T"' EXIT
fail=0
pass=0
ok() { pass=$((pass + 1)); echo "ok   $1"; }
bad() { fail=$((fail + 1)); echo "FAIL $1"; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }
hash() { sha256sum "$1" | cut -d' ' -f1; }
KREL=5.15.192-android14-11-gc245c06d4331-dirty

mkbin() {
  mkdir -p "$T/bin"
  cat > "$T/bin/insmod" <<'EOF'
#!/bin/sh
echo "$*" >> "$LHG_ROOT/insmod.log"
[ -f "$LHG_ROOT/insmod.refuse" ] && exit 1
P=$LHG_ROOT/sys/module/lumen_hdr/parameters
mkdir -p "$P" "$LHG_ROOT/sys/kernel/lumen_hdr"
for a in "$@"; do case $a in *=*) echo "${a#*=}" > "$P/${a%%=*}" ;; esac; done
printf 'mode 0x00 tmo_bit 0\nenable 0 mode 3 handle 0x36000000 hdr_type 1 hdr10_type 1 dirty 0 paused 0\nluma bits 0 min 0 max 0 avg 0 cust_mode 1 pq_active 1\nmeta mode 1 nits 0\n' > "$LHG_ROOT/sys/kernel/lumen_hdr/stats"
EOF
  cat > "$T/bin/rmmod" <<'EOF'
#!/bin/sh
echo "$*" >> "$LHG_ROOT/rmmod.log"
rm -rf "$LHG_ROOT/sys/module/lumen_hdr" "$LHG_ROOT/sys/kernel/lumen_hdr"
EOF
  printf '#!/bin/sh\necho %s\n' "$KREL" > "$T/bin/uname"
  chmod 755 "$T/bin/insmod" "$T/bin/rmmod" "$T/bin/uname"
}

# a fresh fake unit + app; prints nothing, sets R, F, A, KSHA, DRV
unit() {
  R=$T/r$1
  mkdir -p "$R/dev/lhdr" "$R/proc/sys/kernel" "$R/vendor/lib/modules" "$R/sys/fs/cgroup" \
    "$R/data/user/0/org.lumen.module.hdr/files"
  : > "$R/dev/kmsg"
  : > "$R/sys/fs/cgroup/cgroup.procs"
  echo 0 > "$R/proc/sys/kernel/modules_disabled"
  echo 2 > "$R/proc/sys/kernel/kptr_restrict"
  printf 'ffffffd926f00000 T some_fn\t[mik]\nffffffd926fd97c4 t _enTmoCustomizeType\t[kdrv_xc]\nffffffd926fd9038 d _VR_client\t[kdrv_xc]\nffffffd926fd0000 t _enTmoCustomizeType_x\t[kdrv_xc]\n' > "$R/proc/kallsyms"
  for m in kdrv_xc utpa2k mik; do echo "stock $m" > "$R/vendor/lib/modules/$m.ko"; done
  echo "lumen_hdr module bytes" > "$R/dev/lhdr/lumen_hdr.ko"
  KSHA=$(hash "$R/dev/lhdr/lumen_hdr.ko")
  DRV=$(hash "$R/vendor/lib/modules/kdrv_xc.ko"),$(hash "$R/vendor/lib/modules/utpa2k.ko"),$(hash "$R/vendor/lib/modules/mik.ko")
  A=$R/data/user/0/org.lumen.module.hdr
  F=$A/files
  : > "$F/state"
}

start() {
  LHG_ROOT=$R LHG_TICK=0.1 PATH="$T/bin:$PATH" sh "$G" "$F" "$A" "$KSHA" "$KREL" "$DRV" </dev/null >"$R/guard.out" 2>&1 &
  GP=$!
  echo $GP >> "$T/pids"
}

want() { echo "$1 $2" > "$F/want.tmp" && mv "$F/want.tmp" "$F/want"; }

# waits up to 20 s for a state line (5 s was too short for a CI host under load)
waitfor() {
  n=0
  while [ $n -lt 200 ]; do
    grep -qx "$1" "$F/state" 2>/dev/null && return 0
    sleep 0.1
    n=$((n + 1))
  done
  return 1
}

gone() {
  n=0
  while [ $n -lt 50 ]; do
    kill -0 "$1" 2>/dev/null || return 0
    sleep 0.1
    n=$((n + 1))
  done
  return 1
}

mkbin

# 1. on 200, level 340, off
unit 1
start
check "guard writes its pid and leaves the adbd process group" 'waitfor guard=1 && [ "$(cat $R/dev/lhdr/guard.pid)" = $GP ] && grep -qx $GP $R/sys/fs/cgroup/cgroup.procs'
check "nothing loaded before a request" '[ ! -f $R/insmod.log ] && waitfor loaded=0'
want 200 t1
check "on 200: state answers t1, loaded, enabled, panel 2000" 'waitfor token=t1 && waitfor loaded=1 && waitfor enable=1 && waitfor panel=2000'
check "insmod with both kdrv_xc addresses (not the _x look-alike) and the newest curve" 'grep -q "tmo_type_addr=0xffffffd926fd97c4 vr_client_addr=0xffffffd926fd9038 meta_mode=1 knee_pct=200 knee_min_pct=25 end_slope_pct=85" $R/insmod.log && grep -q "^$R/dev/lhdr/lumen_hdr.ko enable=0 mode=3 hdr10_type=1" $R/insmod.log'
check "kptr_restrict back to 2" '[ "$(cat $R/proc/sys/kernel/kptr_restrict)" = 2 ]'
check "HDR10 and curve state from the module stats" 'waitfor hdr=1 && waitfor pq=1'
want 340 t2
check "level 340 without a reload" 'waitfor token=t2 && waitfor panel=3405 && [ $(wc -l < $R/insmod.log) = 1 ] && [ "$(cat $R/sys/module/lumen_hdr/parameters/target_dnits)" = 3405 ]'
want off t3
check "off: unloaded, state off" 'waitfor token=t3 && waitfor loaded=0 && [ $(wc -l < $R/rmmod.log) = 1 ] && [ ! -d $R/sys/module/lumen_hdr ]'
want 200 t4
check "on again after off loads again" 'waitfor token=t4 && waitfor enable=1 && [ $(wc -l < $R/insmod.log) = 2 ]'
check "same request twice is done once" 'want 200 t4; sleep 0.5; [ $(wc -l < $R/insmod.log) = 2 ]'
check "a request is applied once, not on every tick" 'sleep 0.5; [ $(grep -c "on, panel" $R/dev/kmsg) = 3 ]'
want bogus t4b
check "an unknown level is off" 'waitfor token=t4b && waitfor want=off && waitfor loaded=0 && [ $(wc -l < $R/insmod.log) = 2 ]'
want 200 t4c
check "on again before the clear" 'waitfor token=t4c && waitfor enable=1 && [ $(wc -l < $R/insmod.log) = 3 ]'
rm -f "$F/want"
check "data cleared (no want file): off" 'waitfor loaded=0 && [ $(wc -l < $R/rmmod.log) = 3 ]'
want 340 t5
check "on 340 after the clear" 'waitfor token=t5 && waitfor panel=3405'
rm -rf "$A"
check "app removed: unloaded, guard exits, /dev/lhdr removed" 'gone $GP && [ ! -d $R/sys/module/lumen_hdr ] && [ ! -d $R/dev/lhdr ] && grep -q "app removed" $R/dev/kmsg'

# 2. refusals
unit 2
echo "other build" > "$R/vendor/lib/modules/kdrv_xc.ko"
start
want 200 r1
check "other display driver: refused, nothing loaded" 'waitfor token=r1 && waitfor err=other_driver && waitfor loaded=0 && [ ! -f $R/insmod.log ]'
kill $GP

unit 3
start
echo "changed" >> "$R/dev/lhdr/lumen_hdr.ko"
want 200 r2
check "changed module: refused" 'waitfor err=module_changed && [ ! -f $R/insmod.log ]'
kill $GP

unit 4
grep -v kdrv_xc "$R/proc/kallsyms" > "$R/k" && mv "$R/k" "$R/proc/kallsyms"
start
want 200 r3
check "no kallsyms address: refused, kptr_restrict back" 'waitfor err=no_kallsyms && [ ! -f $R/insmod.log ] && [ "$(cat $R/proc/sys/kernel/kptr_restrict)" = 2 ]'
kill $GP

unit 5
echo 1 > "$R/proc/sys/kernel/modules_disabled"
start
want 200 r4
check "module loading disabled: refused" 'waitfor err=modules_disabled && [ ! -f $R/insmod.log ]'
kill $GP

unit 6
: > "$R/insmod.refuse"
start
want 200 r5
check "kernel refuses the load: error, nothing left" 'waitfor err=load_refused && waitfor loaded=0'
kill $GP

# 3. a replaced guard leaves the module as it is; the state file is written only when the app made it
unit 7
start
want 200 s1
check "on before the TERM" 'waitfor token=s1 && waitfor enable=1'
kill -TERM $GP
check "TERM: guard exits, module still loaded and on, pid file removed" 'gone $GP && [ "$(cat $R/sys/module/lumen_hdr/parameters/enable)" = 1 ] && [ ! -f $R/dev/lhdr/guard.pid ] && [ ! -f $R/rmmod.log ]'
rm -f "$F/state"
start
want off s2
check "no state file: the guard does not create one, still obeys" 'sleep 1; [ ! -e $F/state ] && [ ! -d $R/sys/module/lumen_hdr ]'
ln -s "$R/target" "$F/state"
want 200 s3
check "a symlink as state is never written through" 'sleep 1; [ ! -e $R/target ]'
kill $GP

echo "guard_test: $pass ok, $fail failed"
[ $fail = 0 ]
