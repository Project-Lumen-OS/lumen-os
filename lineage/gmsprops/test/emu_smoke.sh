#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# emu_smoke.sh: the runtime smoke of the Google sign-in helper on the android-34 google_apis x86_64 emulator (userdebug,
# adb root, GMS inside; a build host with the Android SDK and /dev/kvm, docker image of the emulator). The same sources
# built for x86 and x86_64 (build.sh OUT emu) go to the paths of the image layout (tools/build/gmsprops.py layout arm64:
# the 32-bit build where the arm one goes, the 64-bit build where the arm64 one goes) with the image's rc and data file,
# owners, modes and labels; then the emulator restarts so init reads the rc, and the checks run:
#   init knows the check-in service; nothing is wrapped before Google services are said to be there; the old name
#   sys.z9x.gapps=ok alone wraps them, the one signal sys.lumen.gapps decides over it (none: nothing, builtin and
#   mounted:6: the four listed processes); the switch restarts them; every running Google process maps the library
#   exactly when it is listed, and the library logs 'on' with the data file's print only in listed ones; app_process
#   with the library prints the data file's print for a listed process name and the emulator's own for another one
#   (64 bit; 32 bit too where the image has a 32-bit zygote), Netflix's name too; a foreign wrap (a tester's Netflix
#   wrap) stays as it was through every cycle; 'status'; the switch 0 unwraps and unmaps; then, as
#   information, the same with SELinux enforcing (setenforce 1): wraps, maps, avc denials naming the helper (every
#   XGIMI unit boots permissive).
# Never on a projector. Kills only its own container.
#   bash emu_smoke.sh TREE WORK [PORT]     TREE: a checkout (lineage/gmsprops, devices/_image/gmsprops, tools/build)
set -eu
T=${1:?usage: emu_smoke.sh TREE WORK [PORT]}
W=${2:?usage: emu_smoke.sh TREE WORK [PORT]}
PORT=${3:-5662}
: "${T:?}" "${W:?}"
SDK=$HOME/kbl-emu/sdk
BT=$HOME/lumen-tools/android-sdk/build-tools/36.0.0
AJ=$HOME/lumen-tools/android-sdk/platforms/android-34/android.jar
ADB=$SDK/platform-tools/adb
S=emulator-$PORT
A="$ADB -s $S"
NAME=gmsprops-smoke-$PORT
mkdir -p "$W"
LOG=$W/smoke.log
: > "$LOG"
bad=0
say() { echo "$*" | tee -a "$LOG"; }
ok() { say "ok   $*"; }
no() { say "FAIL $*"; bad=$((bad + 1)); }
chk() { if eval "$2"; then ok "$1"; else no "$1"; fi; }
sh_() { $A shell "$@" < /dev/null 2>/dev/null | tr -d '\r'; }
boot() { for _ in $(seq 1 150); do [ "$(sh_ getprop sys.boot_completed)" = 1 ] && return 0; sleep 4; done; say "BOOT_TIMEOUT"; return 1; }
root() { $A root > /dev/null 2>&1 || true; sleep 3; $A wait-for-device; }

# ---- the x86 builds of the same sources, the probe
sh "$T/lineage/gmsprops/build.sh" "$W/emu" emu > "$W/build_emu.log" 2>&1 || { cat "$W/build_emu.log"; exit 1; }
mkdir -p "$W/probe"
javac --release 11 -cp "$AJ" -d "$W/probe" "$T/lineage/gmsprops/test/emu/P.java"
"$BT/d8" --min-api 29 --output "$W/probe" "$W/probe/P.class"
FP=$(sed -n 's/^FINGERPRINT=//p' "$T/devices/_image/gmsprops/gms_props.conf")

# ---- the emulator (fresh data, writable system, permissive for the remount)
docker rm -f "$NAME" > /dev/null 2>&1 || true
# the container writes the AVD as root: remove it the same way
[ ! -d "$W/avd" ] || docker run --rm -v "$W:/w" lumen-emu:menuright rm -rf /w/avd
mkdir -p "$W/avd/gmsp.avd"
printf 'avd.ini.encoding=UTF-8\npath=/avd/gmsp.avd\ntarget=android-34\n' > "$W/avd/gmsp.ini"
cat > "$W/avd/gmsp.avd/config.ini" <<EOF
avd.ini.encoding=UTF-8
AvdId=gmsp
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=4
hw.ramSize=3072
disk.dataPartition.size=6G
image.sysdir.1=system-images/android-34/google_apis/x86_64/
tag.id=google_apis
PlayStore.enabled=false
hw.lcd.width=1280
hw.lcd.height=720
hw.lcd.density=240
hw.keyboard=yes
EOF
docker run -d --name "$NAME" --network host --device /dev/kvm -v "$SDK:$SDK" -v "$W/avd:/avd" \
    -v "$HOME/.android:/root/.android" lumen-emu:menuright bash -c "ANDROID_SDK_ROOT=$SDK ANDROID_AVD_HOME=/avd \
    $SDK/emulator/emulator -avd gmsp -no-window -no-audio -no-boot-anim -wipe-data -no-snapshot -port $PORT \
    -gpu swiftshader_indirect -writable-system -selinux permissive -accel on" > /dev/null
trap 'docker rm -f "$NAME" > /dev/null 2>&1 || true' EXIT
$ADB start-server > /dev/null 2>&1
sleep 20
boot
say "== $(sh_ getprop ro.build.fingerprint) type $(sh_ getprop ro.build.type) gms $(sh_ dumpsys package com.google.android.gms | grep -m1 versionName | tr -d ' ')"
root
$A remount > "$W/remount1.log" 2>&1 || true
if grep -qi reboot "$W/remount1.log"; then $A reboot; sleep 15; boot; root; $A remount > "$W/remount2.log" 2>&1; fi
sh_ 'touch /system/.rw && rm /system/.rw && echo RW' | grep -q RW || { say "system not writable"; exit 1; }

# ---- the image layout of a 64-bit userspace, with the x86 builds
python3 -B "$T/tools/build/gmsprops.py" layout arm64 > "$W/layout.tsv"
while IFS=$(printf '\t') read -r path mode owner label src <&3; do
    case $src in
        gmsprops/arm/*) f=$W/emu/x86/${src##*/} ;;
        gmsprops/arm64/*) f=$W/emu/x86_64/${src##*/} ;;
        *) f=$T/devices/_image/gmsprops/$src ;;
    esac
    $A push "$f" "/$path" < /dev/null > /dev/null
    sh_ "chmod $mode /$path && chown $owner /$path && chcon $label /$path"
    say "   placed /$path $mode $owner $label <- ${f#$W/}"
done 3< "$W/layout.tsv"
chk "every file of the arm64 layout placed" '[ "$(grep -c "^   placed" "$LOG")" = 5 ]'
$A push "$W/probe/classes.dex" /data/local/tmp/p.dex > /dev/null
$A reboot
sleep 15
boot
root
sleep 20

# ---- checks
v() { sh_ getprop "$1"; }
chk "init read the rc: the check-in service started after boot (init.svc: $(v init.svc.lumen_gmsprops_checkin))" \
    '[ -n "$(v init.svc.lumen_gmsprops_checkin)" ]'
chk "no Google services prop yet: nothing wrapped" '[ -z "$(v wrap.com.google.android.gms)$(v wrap.com.google.android.gms.persistent)" ]'
# another user of wrap properties (a tester's Netflix wrap, netflix-and-live-access notes): the helper never touches it
NFX=LD_PRELOAD=/data/local/tmp/nfxm/libnfxmnf.so
$A shell setprop wrap.com.netflix.ninja "$NFX"
P4="com.google.android.gms.unstable com.android.vending com.google.android.gms com.google.android.gms.persistent"
wrapped4() { for p in $P4; do [ "$(v wrap.$p)" = "LD_PRELOAD=liblumen_gmsprops.so" ] || return 1; done; }
none4() { [ -z "$(v wrap.com.google.android.gms)$(v wrap.com.google.android.gms.persistent)$(v wrap.com.android.vending)$(v wrap.com.google.android.gms.unstable)" ]; }
# the image's own add-on reader (release/ota/image/lumen_gapps_addon.sh) as on a unit without the add-on (Lumen OS without
# Google, no lumen_gapps_addon partition): its real setprop calls reach init, which runs the helper on the shared signal
$A push "$T/release/ota/image/lumen_gapps_addon.sh" /data/local/tmp/lumen_gapps_addon.sh < /dev/null > /dev/null
sh_ 'setprop ro.lumen.gms 0; mkdir -p /data/local/tmp/zg; Z9X_ROOT=/data/local/tmp/zg sh /data/local/tmp/lumen_gapps_addon.sh; echo rc=$?' > "$W/reader.txt"
sleep 4
chk "the image's add-on reader without an add-on: sys.lumen.gapps=$(v sys.lumen.gapps) sys.z9x.gapps=$(v sys.z9x.gapps), $(cat "$W/reader.txt")" \
    '[ "$(v sys.lumen.gapps)" = none ] && [ "$(v sys.z9x.gapps)" = none ] && grep -qx "rc=0" "$W/reader.txt"'
chk "the reader's 'none': nothing wrapped" 'none4'
# the old name alone (an add-on reader older than the shared signal, the Z9X 1.0.9 copy): an empty shared signal
$A shell setprop sys.lumen.gapps "''"
$A shell setprop sys.z9x.gapps ok
sleep 4
chk "the old name alone (sys.lumen.gapps empty, sys.z9x.gapps=ok) wraps the four listed processes" 'wrapped4'
# the one signal of every model decides over it
$A shell setprop sys.lumen.gapps none
sleep 4
chk "sys.lumen.gapps=none decides over sys.z9x.gapps=ok: nothing wrapped" 'none4'
$A shell setprop sys.lumen.gapps builtin
sleep 4
chk "sys.lumen.gapps=builtin (the Google edition) wraps the four" 'wrapped4'
$A shell setprop sys.lumen.gapps mounted:6
sleep 4
for p in $P4; do
    chk "sys.lumen.gapps=mounted:6 wraps $p" '[ "$(v wrap.$p)" = "LD_PRELOAD=liblumen_gmsprops.so" ]'
done
chk "no other process is wrapped by the helper (the four, and the foreign Netflix wrap as it was)" \
    '[ "$(sh_ getprop | grep "^\[wrap\." | grep -vc "^\[wrap\.com\.netflix\.ninja\]")" = 4 ] && [ "$(v wrap.com.netflix.ninja)" = "$NFX" ]'
$A shell setprop persist.sys.lumen.gms_compat 1
sleep 25
maps() { local pid; pid=$(sh_ pidof "$1" | cut -d" " -f1); [ -n "$pid" ] && sh_ "grep -c liblumen_gmsprops /proc/$pid/maps" | grep -qv '^0$'; }
# every running Google process: the library is mapped exactly in the listed ones
procs() { sh_ 'ps -A -o PID=,NAME= | while read p n; do case $n in com.google.android.gms*|com.android.vending*) echo "$p $n $(grep -c liblumen_gmsprops /proc/$p/maps 2>/dev/null)";; esac; done'; }
[ -n "$(sh_ pidof com.google.android.gms)" ] || $A shell am broadcast -a android.server.checkin.CHECKIN < /dev/null > /dev/null 2>&1
sleep 10
procs > "$W/procs_on.txt"
say "$(sed 's/^/   proc /' "$W/procs_on.txt")"
wrong=$(while read -r pid n m; do
    case " $P4 " in *" $n "*) [ "${m:-0}" -gt 0 ] || echo "$n" ;; *) [ "${m:-0}" = 0 ] || echo "$n" ;; esac
done < "$W/procs_on.txt")
chk "the library is mapped in every listed Google process that runs and in no other one${wrong:+ (wrong: $wrong)}" '[ -z "$wrong" ]'
chk "com.google.android.gms.persistent runs with the library mapped" 'maps com.google.android.gms.persistent'
if [ -z "$(sh_ getprop ro.product.cpu.abilist32)" ]; then BITS=64; say "info: $(sh_ getprop ro.product.cpu.abilist): a 64-bit-only image, no app_process32 (the arm32 layout's library is not run here)"; else BITS="64 32"; fi
for bits in $BITS; do
    out=$(sh_ "LD_PRELOAD=liblumen_gmsprops.so app_process$bits -Djava.class.path=/data/local/tmp/p.dex /system/bin --nice-name=com.google.android.gms.unstable P")
    echo "$out" > "$W/probe_listed_$bits.txt"
    chk "app_process$bits as DroidGuard sees the data file's print" '[ "$(echo "$out" | sed -n "s/^FINGERPRINT=//p")" = "$FP" ]'
    out2=$(sh_ "LD_PRELOAD=liblumen_gmsprops.so app_process$bits -Djava.class.path=/data/local/tmp/p.dex /system/bin --nice-name=com.netflix.ninja P")
    echo "$out2" > "$W/probe_other_$bits.txt"
    chk "app_process$bits as another app (Netflix) sees the emulator's own print" \
        '[ "$(echo "$out2" | sed -n "s/^FINGERPRINT=//p")" = "$(v ro.build.fingerprint)" ]'
done
sh_ /system/bin/lumen_gmsprops status > "$W/status.txt"
chk "lumen_gmsprops status: serial 2 from the image file, four processes on" \
    'grep -q "serial 2 from /system/etc/lumen/gms_props.conf" "$W/status.txt" && [ "$(grep -c "want .LD_PRELOAD" "$W/status.txt")" = 4 ]'
$A logcat -d -s LumenGmsProps > "$W/logcat_helper.txt" 2>&1 || true
chk "LumenGmsProps logs the apply and the restart" \
    'grep -q "apply: switch" "$W/logcat_helper.txt" && grep -q "restart: switch 1" "$W/logcat_helper.txt"'
say "info: the check-in service looks again within 30 min of the switch (ROUND_S), its lines so far: $(grep -c 'checkin:' "$W/logcat_helper.txt")"
on_in=$(sed -n 's/.*LumenGmsProps: on in \([^:]*\):.*/\1/p' "$W/logcat_helper.txt" | sort -u | tr '\n' ' ')
say "info: the library reported 'on' in: $on_in"
chk "the library turned on in GMS persistent and only in listed processes" \
    'case " $on_in" in *" com.google.android.gms.persistent "*) ;; *) false ;; esac && for n in $on_in; do case " $P4 " in *" $n "*) ;; *) false ;; esac; done'
chk "the library's data: serial 2 from the image file, the data file's print" \
    'grep -q "on in com.google.android.gms.persistent: serial 2 from /system/etc/lumen/gms_props.conf, [0-9]* properties, $FP" "$W/logcat_helper.txt"'
$A shell setprop persist.sys.lumen.gms_compat 0
sleep 20
chk "switch 0: nothing wrapped, the foreign Netflix wrap as it was" 'none4 && [ "$(v wrap.com.netflix.ninja)" = "$NFX" ]'
procs > "$W/procs_off.txt"
chk "switch 0: no running Google process maps the library" '! awk "\$3 > 0" "$W/procs_off.txt" | grep -q .'

# ---- enforcing (information: the GSI policy of the helper's paths)
$A logcat -c -b all > /dev/null 2>&1 || true   # the emulator's own fresh buffer, never a unit's
$A shell setenforce 1
say "== getenforce: $(sh_ getenforce)"
$A shell setprop persist.sys.lumen.gms_compat 1
sleep 25
procs > "$W/procs_enforcing.txt"
say "$(sed 's/^/   info enforcing: proc /' "$W/procs_enforcing.txt")"
for p in $P4; do say "info enforcing: wrap.$p='$(v wrap.$p)'"; done
$A logcat -d -b all 2>/dev/null | grep -E "avc: +denied" | grep -E "gmsprops|wrap\.|app_process|liblumen" > "$W/avc_enforcing.txt" || true
say "info enforcing: $(wc -l < "$W/avc_enforcing.txt") avc denials naming the helper (avc_enforcing.txt)"
out=$(sh_ "LD_PRELOAD=liblumen_gmsprops.so app_process64 -Djava.class.path=/data/local/tmp/p.dex /system/bin --nice-name=com.google.android.gms.unstable P")
say "info enforcing: root app_process64 as DroidGuard: $(echo "$out" | sed -n 's/^FINGERPRINT=//p')"
$A shell setenforce 0
chk "after every cycle the foreign Netflix wrap is as it was" '[ "$(v wrap.com.netflix.ninja)" = "$NFX" ]'
say "smoke: $bad failed"
[ "$bad" = 0 ]
