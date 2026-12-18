#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# wrapper_tests.sh: image/lumen_dsu_install.sh and image/lumen_dsu_install.rc on the Mac (POSIX sh), with the
# getprop/setprop stubs of release/ota/test/stubs and a fake app_process that records its arguments.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
APP=$(cd "$HERE/.." && pwd)
GSI=$(cd "$APP/../.." && pwd)
SCRIPT=$APP/image/lumen_dsu_install.sh
RCF=$APP/image/lumen_dsu_install.rc
W=$(mktemp -d "${TMPDIR:-/tmp}/dsu_wrap.XXXXXX") || exit 1
trap 'rm -rf "$W"' EXIT
BIN=$W/bin
mkdir -p "$BIN"
for f in getprop setprop; do cp "$GSI/release/ota/test/stubs/$f" "$BIN/$f"; chmod 755 "$BIN/$f"; done
PASS=0; FAIL=0
ID=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef

begin() {  # name: a DSU try with the APK in place
  CASE=$1; T=$W/$1; R=$T/root
  mkdir -p "$R/system/bin" "$R/system/priv-app/LumenDsuInstall"
  : > "$R/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk"
  printf '#!/bin/sh\necho "CLASSPATH=$CLASSPATH $*" > "%s/app_process.args"\n' "$T" > "$R/system/bin/app_process"
  chmod 755 "$R/system/bin/app_process"
  printf '%s\n' ro.gsid.image_running=1 sys.lumen.dsu.request=check > "$T/props"
  : > "$T/setprop.log"
}
run() { env LUMEN_DSU_ROOT="$R" Z9X_T="$T" PATH="$BIN:$PATH" sh "$SCRIPT" "$@" > "$T/out" 2>&1; echo $? > "$T/rc"; }
prop() { Z9X_T=$T "$BIN/getprop" "$1"; }
ok() { PASS=$((PASS + 1)); echo "ok   $CASE"; }
bad() { FAIL=$((FAIL + 1)); echo "FAIL $CASE: $*"; }
ran() { [ -f "$T/app_process.args" ]; }

sh -n "$SCRIPT" && { CASE=syntax; ok; } || { CASE=syntax; bad "sh -n"; }

begin check; run check
if ran && grep -q "CLASSPATH=$R/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk /system/bin org.lumen.dsuinstall.RootMain check$" "$T/app_process.args" \
   && [ -z "$(prop sys.lumen.dsu.request)" ] && [ -d "$R/data/lumen_dsu" ]; then ok; else bad "$(cat "$T/app_process.args" "$T/out" 2>/dev/null)"; fi

begin not_dsu; printf '%s\n' ro.gsid.image_running=0 > "$T/props"; run check
if ! ran && [ "$(cat "$T/rc")" = 1 ] && [ "$(prop sys.lumen.dsu.state)" = blocked ]; then ok; else bad "ran without DSU"; fi

begin kill_switch; printf '%s\n' ro.gsid.image_running=1 ro.lumen.dsu_install=0 > "$T/props"; run check
if ! ran && [ "$(prop sys.lumen.dsu.state)" = blocked ]; then ok; else bad "ran with ro.lumen.dsu_install=0"; fi

begin no_apk; rm "$R/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk"; run check
if ! ran && [ "$(cat "$T/rc")" = 1 ]; then ok; else bad "ran without the APK"; fi

begin install_needs_confirm; run install
if ! ran && [ "$(prop sys.lumen.dsu.msg)" = "no confirmed plan" ]; then ok; else bad "install without a confirmed plan"; fi

begin install_bad_id; printf '%s\n' sys.lumen.dsu.confirm='abc;reboot' >> "$T/props"; run install
if ! ran; then ok; else bad "install with a malformed id"; fi

begin install_short_id; printf '%s\n' sys.lumen.dsu.confirm=0123abcd >> "$T/props"; run install
if ! ran; then ok; else bad "install with a short id"; fi

begin install; printf '%s\n' "sys.lumen.dsu.confirm=$ID" >> "$T/props"; run install
if ran && grep -q "RootMain install $ID$" "$T/app_process.args" && [ -z "$(prop sys.lumen.dsu.confirm)" ]; then ok; else bad "$(cat "$T/app_process.args" "$T/out" 2>/dev/null)"; fi

# ---- 2026-11-18 the consent to the copy of the XGIMI files goes with the install request (live G0130: it was lost)
begin install_consent; printf '%s\n' "sys.lumen.dsu.confirm=$ID" "sys.lumen.dsu.fwcopy=$ID" >> "$T/props"; run install
if ran && grep -q "RootMain install $ID $ID$" "$T/app_process.args" && [ -z "$(prop sys.lumen.dsu.confirm)" ]; then ok; else bad "$(cat "$T/app_process.args" "$T/out" 2>/dev/null)"; fi

begin dry_consent; printf '%s\n' "sys.lumen.dsu.confirm=$ID" "sys.lumen.dsu.fwcopy=$ID" >> "$T/props"; run dry
if ran && grep -q "RootMain dry $ID $ID$" "$T/app_process.args"; then ok; else bad "$(cat "$T/app_process.args" "$T/out" 2>/dev/null)"; fi

for c in 'abc;reboot' 0123abcd "${ID}0"; do
  begin "install_bad_consent_$(printf %s "$c" | tr -c 'a-z0-9' _)"
  printf '%s\n' "sys.lumen.dsu.confirm=$ID" "sys.lumen.dsu.fwcopy=$c" >> "$T/props"; run install
  if ! ran && [ "$(prop sys.lumen.dsu.msg)" = "a malformed consent" ]; then ok; else bad "ran with the consent '$c'"; fi
done

begin unknown_mode; run format
if ! ran && [ "$(cat "$T/rc")" = 1 ]; then ok; else bad "unknown mode ran"; fi

# ---- 2026-11-11 the lock of the final install: a kernel wake lock for install / dry, and no writing state left behind
fake_ap() {  # body of the fake app_process (sh; $T, $R and the getprop/setprop stubs are there)
  { printf '#!/bin/sh\n'; printf '%s\n' "$1"; } > "$R/system/bin/app_process"; chmod 755 "$R/system/bin/app_process"
}
power() { mkdir -p "$R/sys/power"; : > "$R/sys/power/wake_lock"; : > "$R/sys/power/wake_unlock"; }

begin install_wakelock; power; printf '%s\n' "sys.lumen.dsu.confirm=$ID" sys.lumen.dsu.state=installing >> "$T/props"
fake_ap "cat '$R/sys/power/wake_lock' > '$T/held'; cat '$R/sys/power/wake_unlock' > '$T/unheld'; setprop sys.lumen.dsu.state done"
run install
if [ "$(cat "$T/held")" = lumen_dsu ] && [ ! -s "$T/unheld" ] && [ "$(cat "$R/sys/power/wake_unlock")" = lumen_dsu ] \
   && [ "$(prop sys.lumen.dsu.state)" = done ] && [ "$(cat "$T/rc")" = 0 ] && [ ! -s "$T/out" ]; then ok
else bad "held '$(cat "$T/held" 2>/dev/null)' unheld '$(cat "$T/unheld" 2>/dev/null)' after '$(cat "$R/sys/power/wake_unlock")' state $(prop sys.lumen.dsu.state) out $(cat "$T/out")"; fi

begin install_crash; power; printf '%s\n' "sys.lumen.dsu.confirm=$ID" sys.lumen.dsu.state=installing >> "$T/props"
fake_ap "exit 3"; run install
if [ "$(prop sys.lumen.dsu.state)" = failed ] && [ "$(prop sys.lumen.dsu.msg)" = "the installer stopped (exit 3)" ] \
   && [ "$(cat "$T/rc")" = 3 ] && [ "$(cat "$R/sys/power/wake_unlock")" = lumen_dsu ]; then ok
else bad "state $(prop sys.lumen.dsu.state) msg '$(prop sys.lumen.dsu.msg)' rc $(cat "$T/rc")"; fi

begin install_failed_kept; power; printf '%s\n' "sys.lumen.dsu.confirm=$ID" sys.lumen.dsu.state=installing >> "$T/props"
fake_ap "setprop sys.lumen.dsu.msg 'FAILED at lp: x'; setprop sys.lumen.dsu.state failed_stock_safe; exit 1"; run install
if [ "$(prop sys.lumen.dsu.state)" = failed_stock_safe ] && [ "$(prop sys.lumen.dsu.msg)" = "FAILED at lp: x" ]; then ok
else bad "RootMain's own end overwritten: $(prop sys.lumen.dsu.state) '$(prop sys.lumen.dsu.msg)'"; fi

begin dry_crash; power; printf '%s\n' "sys.lumen.dsu.confirm=$ID" sys.lumen.dsu.state=installing >> "$T/props"
fake_ap "cat '$R/sys/power/wake_lock' > '$T/held'; kill -9 \$\$"; run dry
if [ "$(prop sys.lumen.dsu.state)" = failed ] && [ "$(cat "$T/held")" = lumen_dsu ] && [ "$(cat "$R/sys/power/wake_unlock")" = lumen_dsu ]; then ok
else bad "state $(prop sys.lumen.dsu.state) held '$(cat "$T/held" 2>/dev/null)'"; fi

begin check_crash; power; printf '%s\n' sys.lumen.dsu.state=checking >> "$T/props"
fake_ap "exit 2"; run check
if [ "$(prop sys.lumen.dsu.state)" = blocked ] && [ "$(prop sys.lumen.dsu.msg)" = "the check stopped (exit 2)" ] \
   && [ ! -s "$R/sys/power/wake_lock" ] && [ ! -s "$R/sys/power/wake_unlock" ]; then ok
else bad "state $(prop sys.lumen.dsu.state) msg '$(prop sys.lumen.dsu.msg)', wake lock '$(cat "$R/sys/power/wake_lock")'"; fi

begin check_ready_kept; power; printf '%s\n' sys.lumen.dsu.state=checking >> "$T/props"
fake_ap "setprop sys.lumen.dsu.state ready"; run check
if [ "$(prop sys.lumen.dsu.state)" = ready ] && [ "$(cat "$T/rc")" = 0 ]; then ok; else bad "state $(prop sys.lumen.dsu.state)"; fi

begin no_power_files; printf '%s\n' "sys.lumen.dsu.confirm=$ID" >> "$T/props"; run install
if ran && [ ! -s "$T/out" ] && [ "$(cat "$T/rc")" = 0 ]; then ok; else bad "no /sys/power: rc $(cat "$T/rc") out '$(cat "$T/out")'"; fi

# the rc: every trigger is gated on the DSU property, every service is disabled + oneshot and runs the script
CASE=rc_gated
n=$(grep -c '^on property:sys.lumen.dsu.request=' "$RCF"); g=$(grep -c '^on property:sys.lumen.dsu.request=[a-z]* && property:ro.gsid.image_running=1$' "$RCF")
s=$(grep -c '^service lumen_dsu_' "$RCF"); dis=$(grep -c '^    disabled$' "$RCF"); one=$(grep -c '^    oneshot$' "$RCF")
if [ "$n" = 3 ] && [ "$g" = 3 ] && [ "$s" = 3 ] && [ "$dis" = 3 ] && [ "$one" = 3 ] \
   && [ "$(grep -c '^service lumen_dsu_[a-z]* /system/bin/sh /system/etc/lumen/lumen_dsu_install.sh [a-z]*$' "$RCF")" = 3 ]; then ok; else bad "triggers $n gated $g services $s disabled $dis oneshot $one"; fi

echo "wrapper: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
