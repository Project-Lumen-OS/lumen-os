#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host checks of the Google sign-in helper (lineage/gmsprops): the data file parser, property table, processes,
# init rules and check-in rules, built twice (plain and with AddressSanitizer + UndefinedBehaviorSanitizer), then
# the image's own data file and init script, the helper's fixed paths and what it may do to Google's data, and the
# check-in service simulation (checkin_sim.sh, needs python3). Needs a host C compiler (cc). Run on a builder:
#   sh lineage/gmsprops/test/run.sh
set -eu
D=$(cd "$(dirname "$0")/.." && pwd)
O=${TMPDIR:-/tmp}/gmsprops-test.$$
mkdir -p "$O"
trap 'rm -rf "$O"' EXIT
CC=${CC:-cc}
W="-std=c11 -D_GNU_SOURCE -Wall -Wextra -Werror -Wno-unused-parameter"
units() { $CC $W "$@" "$D/src/gmsprops_conf.c" "$D/src/gmsprops_checkin.c" "$D/test/test_gmsprops.c"; }
units -O2 -o "$O/t"
"$O/t"
fail() { echo "FAIL $*" >&2; exit 1; }
# the image's own data file: valid, the print and all four processes (PlayIntegrityFix's DroidGuard + Play Store,
# and the main and persistent GMS processes where the check-in and the sign-in run)
$CC $W -O2 -o "$O/check" "$D/src/gmsprops_conf.c" "$D/src/gmsprops_check.c"
R=$(cd "$D/../.." && pwd)/devices/_image/gmsprops
"$O/check" "$R/gms_props.conf" > "$O/conf.out" || { cat "$O/conf.out"; fail "the image data file is refused"; }
head -1 "$O/conf.out"
grep -q '^  ro.build.fingerprint=google/[^ ]*:user/release-keys$' "$O/conf.out" || fail "image data file: no print"
[ "$(grep '^  process ' "$O/conf.out" | tr -d '\n')" = \
  "  process com.google.android.gms.unstable (+3 extras)  process com.android.vending  process com.google.android.gms  process com.google.android.gms.persistent" ] ||
    fail "image data file: processes are not DroidGuard, Play Store, GMS and GMS persistent"
grep -q '^serial=2$' "$R/gms_props.conf" || fail "image data file: serial is not 2"
# the init script: the helper owns every wrap property, four triggers and one service, all through
# /system/bin/lumen_gmsprops
rc=$R/lumen_gmsprops.rc
! grep -v '^#' "$rc" | grep -q 'wrap\.' || fail "rc sets a wrap property itself"
[ "$(grep -c '^on ' "$rc")" = 4 ] || fail "rc: not exactly four triggers"
for t in 'sys.lumen.gapps=\*'; do
    [ "$(grep -A1 "^on property:$t\$" "$rc" | tail -1)" = \
      "    exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops apply" ] || fail "rc: trigger $t"
done
# the Google services trigger: the shared signal of every model only (the add-on reader's own result sits beside it)
[ "$(grep -c '^on property:.*gapps' "$rc")" = 1 ] || fail "rc: not exactly one Google services trigger"
[ "$(grep -A1 '^on property:persist.sys.lumen.gms_compat=\*$' "$rc" | tail -1)" = \
  "    exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops restart" ] || fail "rc: switch trigger"
[ "$(grep -A1 '^on post-fs-data$' "$rc" | tail -1)" = "    mkdir /data/system/lumen 0755 system system" ] ||
    fail "rc: data folder"
[ "$(grep -A1 '^on property:sys.boot_completed=1$' "$rc" | tail -1)" = "    start lumen_gmsprops_checkin" ] ||
    fail "rc: the check-in service does not start after boot"
[ "$(grep -c '^service ' "$rc")" = 1 ] || fail "rc: not exactly one service"
[ "$(sed -n '/^service /,/^$/p' "$rc")" = "service lumen_gmsprops_checkin /system/bin/lumen_gmsprops checkin
    user root
    group root inet
    seclabel u:r:su:s0
    oom_score_adjust -1000
    oneshot
    disabled" ] || fail "rc: the check-in service is not a disabled oneshot root service"
[ "$(grep -c 'lumen_gmsprops' "$rc")" -ge 4 ] || fail "rc: helper runs"
grep -v '^#' "$rc" | grep -v '^$' | grep -v -E '^on |^    (exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops (apply|restart)|mkdir /data/system/lumen 0755 system system|start lumen_gmsprops_checkin|user root|group root inet|seclabel u:r:su:s0|oom_score_adjust -1000|oneshot|disabled)$|^service lumen_gmsprops_checkin /system/bin/lumen_gmsprops checkin$' \
    | grep -q . && fail "rc: an unexpected command"
# the library and the helper read the same files and switch
for f in gmsprops_hook.c gmsprops_init.c; do
    grep -q '^#define SWITCH "persist.sys.lumen.gms_compat"$' "$D/src/$f" || fail "$f: switch name"
    grep -q '^#define SYS_FILE "/system/etc/lumen/gms_props.conf"$' "$D/src/$f" || fail "$f: image file"
    grep -q '^#define DATA_FILE "/data/system/lumen/gms_props.conf"$' "$D/src/$f" || fail "$f: data file"
done
# the check-in service: Google's files, its own files, the programs it runs and its times on the projector
I=$D/src/gmsprops_init.c
# the Google services props the helper reads: the shared signal of every model, then the old name (gmsprops_conf.h)
grep -q '^#define GP_GAPPS "sys.lumen.gapps"$' "$D/src/gmsprops_conf.h" || fail "gmsprops_conf.h: the shared signal is not sys.lumen.gapps"
grep -q '^#define GP_GAPPS_OLD "sys.z9x.gapps"$' "$D/src/gmsprops_conf.h" || fail "gmsprops_conf.h: the old name is not sys.z9x.gapps"
grep -q '__system_property_get(GP_GAPPS, p->gapps);' "$I" && grep -q '__system_property_get(GP_GAPPS_OLD, p->gapps_old);' "$I" ||
    fail "gmsprops_init.c: does not read both Google services props"
while IFS='|' read -r name value; do
    grep -q "^#define $name $value\$" "$I" || fail "gmsprops_init.c: $name is not $value"
done << 'EOF'
GSERVICES|"/data/data/com.google.android.gsf/databases/gservices.db"
CHECKIN_XML|"/data/data/com.google.android.gms/shared_prefs/Checkin.xml"
MARKER|"/data/system/lumen/gms_checkin.state"
COPY_DIR|"/data/system/lumen/.gservices"
AM|"/system/bin/am"
SQLITE|"/system/bin/sqlite3"
NET_HOST|"android.clients.google.com"
NET_PORT|"443"
NET_POLL_S|30 .*
SETTLE_S|60 .*
ROUND_S|1800 .*
CHECKIN_WAIT_S|180 .*
STEP_S|5 .*
LAG_S|20 .*
CHECKIN_ACTION|"android.server.checkin.CHECKIN"
EOF
# Google's data is only read: gservices.db is copied (read-only open), Checkin.xml read, nothing else names them
grep -n -E 'GSERVICES|CHECKIN_XML' "$I" | grep -v -E '#(ifndef|define) ' |
    grep -v -E 'copy_file\(GSERVICES(, | "-wal", )COPY_DIR "/g\.db(-wal)?"\)|slurp\(CHECKIN_XML, ' | grep -q . &&
    fail "gmsprops_init.c touches Google's files otherwise"
grep -q 'int in = open(from, O_RDONLY | O_CLOEXEC), out, ok = 1;' "$I" || fail "copy_file opens its source for writing"
grep -n -E '(^|[^a-z_])(unlink|rmdir|rename|remove|truncate|ftruncate)\(' "$I" |
    grep -v -E '(unlink|rmdir)\(COPY_DIR|rename\(MARKER "\.new", MARKER\)|unlink\(MARKER "\.new"\)' | grep -q . &&
    fail "gmsprops_init.c deletes or renames something besides its own copy and marker"
grep -q -E '"pm"|/bin/pm|clear-data|pm clear|/data/data/[^"]*"[^;]*O_(WRONLY|RDWR)' "$I" &&
    fail "gmsprops_init.c may clear Google's data"
[ "$(grep -c 'char \*const argv\[\] = {' "$I")" = 2 ] || fail "gmsprops_init.c runs other programs"
grep -q 'char \*const argv\[\] = {AM, "broadcast", "-a", CHECKIN_ACTION, NULL};' "$I" || fail "the check-in broadcast"
grep -q 'char \*const argv\[\] = {SQLITE, "-batch", COPY_DIR "/g.db",' "$I" || fail "sqlite3 reads the copy"
echo "image files: ok"
if units -O1 -g -fsanitize=address,undefined -fno-omit-frame-pointer -o "$O/ts" 2>/dev/null; then
    ASAN_OPTIONS=detect_leaks=1 UBSAN_OPTIONS=halt_on_error=1 "$O/ts" > "$O/ts.out"
    echo "sanitizers: $(tail -1 "$O/ts.out")"
else
    echo "sanitizers: not available with $CC (skipped)"
fi
sh "$D/test/checkin_sim.sh"
