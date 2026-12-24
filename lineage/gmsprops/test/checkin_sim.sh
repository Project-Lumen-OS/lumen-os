#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host simulation of the check-in service (lumen_gmsprops checkin): the real gmsprops_init.c, built with host
# stand-ins for bionic's property and log calls (test/host), its paths in a scratch folder, short times and a fixed
# number of rounds per "boot". A fake am plays GMS and Google (finishes the check-in and writes the verdict), a
# fake sqlite3 (python3) reads the copy, a local TCP listener is "the network". Checks: one check-in per boot and
# its reason, the marker, the wait for the network, the re-run after an expiry, the off cases, stopping a Google
# process that runs without the library, and that Google's own files are only read. Needs cc and python3:
#   sh lineage/gmsprops/test/checkin_sim.sh       (run.sh runs it; GP_SIM_PROCS=0 skips the process part)
set -eu
D=$(cd "$(dirname "$0")/.." && pwd)
R=$(cd "$D/../.." && pwd)
CC=${CC:-cc}
command -v python3 > /dev/null 2>&1 || { echo "checkin sim: no python3 (skipped)"; exit 0; }
O=$(mktemp -d "${TMPDIR:-/tmp}/gmsprops-sim.XXXXXX")
cleanup() {
    set +e
    for f in "$O"/*.pid; do [ -f "$f" ] && kill "$(cat "$f")" 2> /dev/null; done
    rm -rf "$O"
}
trap cleanup EXIT
fail() { echo "FAIL checkin sim: $*" >&2; [ -f "$O/run.log" ] && sed 's/^/  | /' "$O/run.log" >&2; exit 1; }
PORT=$(python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])')
mkdir -p "$O/gsf" "$O/gms" "$O/lumen" "$O/lib"

# the helper with the simulation's paths and times, 4 rounds per boot
q() { printf '"%s"' "$1"; }
build() {
    $CC -std=c11 -D_GNU_SOURCE -Wall -Wextra -Werror -Wno-unused-parameter -O1 -I"$D/test/host" \
        -DSYS_FILE="$(q "$O/sys.conf")" -DDATA_FILE="$(q "$O/data.conf")" \
        -DGSERVICES="$(q "$O/gsf/gservices.db")" -DCHECKIN_XML="$(q "$O/gms/Checkin.xml")" \
        -DMARKER="$(q "$O/lumen/gms_checkin.state")" -DCOPY_DIR="$(q "$O/lumen/.gservices")" \
        -DAM="$(q "$O/am")" -DSQLITE="$(q "$O/sqlite3")" -DNET_HOST='"127.0.0.1"' -DNET_PORT="$(q "$PORT")" \
        -DNET_POLL_S=1 -DSETTLE_S=1 -DROUND_S=0 -DCHECKIN_WAIT_S=4 -DSTEP_S=1 -DLAG_S=1 -DTEST_ROUNDS=4 \
        -DGP_REREAD_MS=0 -DGP_EXPIRY_GRACE_MS=0 -o "$O/h" \
        "$D/src/gmsprops_conf.c" "$D/src/gmsprops_checkin.c" "$D/src/gmsprops_init.c" "$D/test/host/host_stubs.c"
}
build || fail "the helper does not build on the host"
printf 'int lumen_gmsprops_sim;\n' > "$O/lib.c"
$CC -shared -fPIC -o "$O/lib/liblumen_gmsprops.so" "$O/lib.c"

# GMS and Google: the broadcast finishes a check-in (Checkin.xml) and Google answers as $O/google says:
# 1 = allowed for 25 h, 3 = blocked, keep = verdict unchanged, none = no check-in finishes
cat > "$O/am" << 'EOF'
#!/usr/bin/env python3
import os, sqlite3, sys, time
O = os.path.dirname(os.path.abspath(__file__))
open(O + "/am.log", "a").write(" ".join(sys.argv[1:]) + "\n")
if sys.argv[1:] != ["broadcast", "-a", "android.server.checkin.CHECKIN"]:
    sys.exit(1)
mode = open(O + "/google").read().strip()
print("Broadcast completed: result=0")
if mode == "none":
    sys.exit(0)
now = int(time.time() * 1000)
db = sqlite3.connect(O + "/gsf/gservices.db")
if mode in ("1", "3"):
    db.execute("insert or replace into main values ('uncertified_status', ?)", (mode,))
    db.execute("delete from main where name = 'uncertified_status_expiration_time_ms'")
    if mode == "1":
        db.execute("insert into main values ('uncertified_status_expiration_time_ms', ?)", (str(now + 25 * 3600 * 1000),))
db.commit()
db.close()
with open(O + "/gms/Checkin.xml", "w") as f:
    f.write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
            '    <long name="CheckinService_lastCheckinSuccessTime" value="%d" />\n</map>\n' % now)
EOF
cat > "$O/sqlite3" << 'EOF'
#!/usr/bin/env python3
import os, sqlite3, sys
O = os.path.dirname(os.path.abspath(__file__))
open(O + "/sqlite.log", "a").write(sys.argv[2] + "\n")
if len(sys.argv) != 4 or sys.argv[1] != "-batch":
    sys.exit(2)
for row in sqlite3.connect(sys.argv[2]).execute(sys.argv[3]):
    print("|".join(str(c) for c in row))
EOF
chmod 755 "$O/am" "$O/sqlite3"

# Google's verdict before a boot: STATUS ('' = none) and EXPIRY in ms from now ('' = none)
gsf() {
    python3 - "$O/gsf/gservices.db" "$1" "$2" << 'EOF'
import sqlite3, sys, time
db = sqlite3.connect(sys.argv[1])
db.execute("create table if not exists main (name text primary key, value text)")
db.execute("delete from main")
db.execute("insert into main values ('android_id', '4536896016232575549')")
if sys.argv[2]:
    db.execute("insert into main values ('uncertified_status', ?)", (sys.argv[2],))
if sys.argv[3]:
    db.execute("insert into main values ('uncertified_status_expiration_time_ms', ?)",
               (str(int(time.time() * 1000) + int(sys.argv[3])),))
db.commit()
EOF
}
status_now() {
    python3 -c 'import sqlite3, sys; print("".join(r[0] for r in sqlite3.connect(sys.argv[1]).execute(
        "select value from main where name = ?", ("uncertified_status",))))' "$O/gsf/gservices.db"
}
# the network; with "flip" the first connection also turns the switch off (while the helper settles)
listen() {
    python3 -c '
import socket, sys
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
s.bind(("127.0.0.1", int(sys.argv[1]))); s.listen(8)
while True:
    s.accept()[0].close()
    if sys.argv[2] == "flip":
        open(sys.argv[3], "a").write("persist.sys.lumen.gms_compat=0\n")
        sys.argv[2] = ""' "$PORT" "${1:-}" "$O/props" > /dev/null 2>&1 &
    echo $! > "$O/net.pid"
    sleep 1
}
unlisten() { kill "$(cat "$O/net.pid")"; rm -f "$O/net.pid"; sleep 0.3; }
boot() {
    : > "$O/am.log"
    GP_PROPS="$O/props" timeout 20 "$O/h" checkin 2> "$O/run.log" || fail "the helper failed or hung"
    [ ! -e "$O/lumen/.gservices" ] || fail "the copy of gservices.db was left behind"
}
broadcasts() { wc -l < "$O/am.log" | tr -d ' '; }
expect() { [ "$(broadcasts)" = "$1" ] || fail "$2: $(broadcasts) check-ins asked for, want $1"; }
alive() { s=$(ps -o stat= -p "$1" 2> /dev/null | tr -d ' '); [ -n "$s" ] && [ "${s#Z}" = "$s" ]; }
logs() { grep -q -F -- "$1" "$O/run.log" || fail "$2: no log line with '$1'"; }

# GSF keeps gservices.db open in WAL mode, so Google's newest answer sits in gservices.db-wal until a checkpoint
python3 -c '
import sqlite3, sys, time
db = sqlite3.connect(sys.argv[1])
db.execute("pragma journal_mode=wal")
db.execute("create table if not exists main (name text primary key, value text)")
db.commit()
db.execute("select count(*) from main").fetchall()
time.sleep(600)' "$O/gsf/gservices.db" > /dev/null 2>&1 &
echo $! > "$O/gsf.pid"
for _ in 1 2 3 4 5 6 7 8 9 10; do [ -e "$O/gsf/gservices.db-wal" ] && break; sleep 0.2; done
cp "$R/devices/_image/gmsprops/gms_props.conf" "$O/sys.conf"
ID="serial 2 procs 15 $(sed -n 's/^FINGERPRINT=//p' "$O/sys.conf")"
echo "sys.z9x.gapps=ok" > "$O/props"
printf '<?xml version="1.0"?>\n<map>\n    <long name="CheckinService_lastCheckinSuccessTime" value="1000" />\n</map>\n' > "$O/gms/Checkin.xml"
listen

# 1. the first boot after an update from beta14 (no marker): blocked, one check-in, Google allows it
gsf 3 ""
[ -s "$O/gsf/gservices.db-wal" ] || fail "the simulated GSF keeps no WAL"
echo 1 > "$O/google"
boot
expect 1 "first boot after the update"
logs "checkin: no check-in with this identity yet, asking once the network is up" "first boot"
logs "asked for a check-in (broadcast sent), it finished, status 3 -> status 1, expires in 1499 min" "first boot"
[ "$(cat "$O/lumen/gms_checkin.state")" = "$ID" ] || fail "marker: $(cat "$O/lumen/gms_checkin.state")"
[ "$(status_now)" = 1 ] || fail "verdict after the first boot"
grep -v -q "/lumen/.gservices/g.db$" "$O/sqlite.log" && fail "sqlite3 opened something else than the copy"

# 2. the next boot: allowed, not expired, marker matches: nothing; Google's files only read
sum0=$(cd "$O" && ls -a gsf gms && cksum gsf/* gms/*)
boot
expect 0 "allowed boot"
logs "checkin: not needed, status 1, expires in 14" "allowed boot"
[ "$sum0" = "$(cd "$O" && ls -a gsf gms && cksum gsf/* gms/*)" ] || fail "Google's files changed without a check-in"

# 3. Google blocks the ID again and keeps blocking: one check-in per boot, the marker stays
gsf 3 ""
echo 3 > "$O/google"
boot
expect 1 "blocked boot"
logs "checkin: not allowed, asked for a check-in (broadcast sent), it finished, status 3 -> status 3" "blocked boot"
boot
expect 1 "blocked boot again (next boot)"
[ "$(cat "$O/lumen/gms_checkin.state")" = "$ID" ] || fail "marker after a blocked boot"

# 4. an allowed verdict that expired: one check-in, Google renews it
gsf 1 -120000
echo 1 > "$O/google"
boot
expect 1 "expired"
logs "checkin: allowed status expired, asked for a check-in (broadcast sent), it finished, status 1, expires in -2 min -> status 1, expires in 1499 min" "expired"

# 5. expired and Google does not renew it: still one check-in for that expiry
gsf 1 -120000
echo keep > "$O/google"
boot
expect 1 "expired, not renewed"

# 6. the check-in never finishes: one try per boot, no marker
rm -f "$O/lumen/gms_checkin.state"
gsf 3 ""
echo none > "$O/google"
boot
expect 1 "check-in never finishes"
logs "no finished check-in seen" "check-in never finishes"
[ ! -e "$O/lumen/gms_checkin.state" ] || fail "marker written without a finished check-in"

# 7. off: switch 0, no Google services, a data file without the main GMS process, an inert data file
echo 1 > "$O/google"
printf 'sys.z9x.gapps=ok\npersist.sys.lumen.gms_compat=0\n' > "$O/props"
boot; expect 0 "switch 0"
echo "sys.z9x.gapps=none" > "$O/props"
boot; expect 0 "no Google services"
echo "sys.z9x.gapps=skip" > "$O/props"
sed -e 's/^serial=2$/serial=3/' -e 's/^PROCESSES=.*/PROCESSES=com.google.android.gms.unstable,com.android.vending/' \
    "$O/sys.conf" > "$O/data.conf"
boot; expect 0 "data file without the main GMS process"
echo "serial=3" > "$O/data.conf"
boot; expect 0 "inert data file"
rm -f "$O/data.conf"

# 8. no network at boot: waits, asks once the network is there (Google edition)
unlisten
: > "$O/am.log"
GP_PROPS="$O/props" timeout 20 "$O/h" checkin 2> "$O/run.log" &
echo $! > "$O/h.pid"
sleep 3
expect 0 "before the network"
listen
wait "$(cat "$O/h.pid")" || fail "the helper failed while waiting for the network"
rm -f "$O/h.pid"
expect 1 "after the network came up"
[ "$(cat "$O/lumen/gms_checkin.state")" = "$ID" ] || fail "marker after the network wait"

# 9. no network and the switch goes off meanwhile: leaves the wait, asks nothing
rm -f "$O/lumen/gms_checkin.state"
unlisten
: > "$O/am.log"
GP_PROPS="$O/props" timeout 20 "$O/h" checkin 2> "$O/run.log" &
echo $! > "$O/h.pid"
sleep 2
printf 'sys.z9x.gapps=ok\npersist.sys.lumen.gms_compat=0\n' > "$O/props"
wait "$(cat "$O/h.pid")" || fail "the helper failed after the switch went off"
rm -f "$O/h.pid"
expect 0 "switch off while waiting"
echo "sys.z9x.gapps=ok" > "$O/props"

# 9b. the switch goes off while the helper lets GMS's own check-in go first: decides again, asks nothing
listen flip
boot
expect 0 "switch off while settling"
echo "sys.z9x.gapps=ok" > "$O/props"
unlisten
listen

# 9c. the one signal of every model's add-on reader decides (sys.lumen.gapps): on with it alone (an add-on, the
# Google edition), off when it says no while the old name sys.z9x.gapps still says ok
echo 1 > "$O/google"
for p in mounted:6 builtin; do
    rm -f "$O/lumen/gms_checkin.state"
    gsf 3 ""
    echo "sys.lumen.gapps=$p" > "$O/props"
    boot; expect 1 "sys.lumen.gapps=$p alone"
done
rm -f "$O/lumen/gms_checkin.state"
gsf 3 ""
printf 'sys.lumen.gapps=none\nsys.z9x.gapps=ok\n' > "$O/props"
boot; expect 0 "sys.lumen.gapps=none over sys.z9x.gapps=ok"
printf 'sys.lumen.gapps=mounted:6\nsys.z9x.gapps=ok\n' > "$O/props"
boot; expect 1 "sys.lumen.gapps=mounted:6 with sys.z9x.gapps=ok"
echo "sys.z9x.gapps=ok" > "$O/props"

# 10. a listed Google process without the library is stopped before the check-in, one with it stays (the stop
# looks at every process on the host: mutate.sh runs this part alone, GP_SIM_PROCS=0 leaves it out)
if [ "${GP_SIM_PROCS:-1}" = 1 ]; then
gsf 3 ""
python3 -c 'import os; os.execv("/bin/sleep", ["com.google.android.gms", "60"])' > /dev/null 2>&1 &
echo $! > "$O/bare.pid"
LD_PRELOAD="$O/lib/liblumen_gmsprops.so" python3 -c \
    'import os; os.execv("/bin/sleep", ["com.google.android.gms.persistent", "60"])' > /dev/null 2>&1 &
echo $! > "$O/wrapped.pid"
sleep 0.5
boot
expect 1 "process restart"
logs "(Google processes without the identity restarted first)" "process restart"
sleep 0.3
! alive "$(cat "$O/bare.pid")" || fail "the GMS process without the library still runs"
alive "$(cat "$O/wrapped.pid")" || fail "the GMS process with the library was stopped"
else
gsf 3 ""
echo 1 > "$O/google"
boot
fi

# 11. other users of wrap properties (a tester's Netflix wrap, netflix-and-live-access notes): apply sets and clears the
# wrap property of the four Google processes only, on and off, and never touches another one
NFX="wrap.com.netflix.ninja=LD_PRELOAD=/data/local/tmp/nfxm/libnfxmnf.so"
printf 'sys.lumen.gapps=mounted:6\n%s\n' "$NFX" > "$O/props"
GP_PROPS="$O/props" "$O/h" apply > "$O/apply_on.out" 2> /dev/null || fail "apply with a foreign wrap"
printf 'sys.lumen.gapps=none\n%s\n' "$NFX" > "$O/props"
for p in com.google.android.gms.unstable com.android.vending com.google.android.gms com.google.android.gms.persistent; do
    echo "wrap.$p=LD_PRELOAD=liblumen_gmsprops.so" >> "$O/props"
done
GP_PROPS="$O/props" "$O/h" apply > "$O/apply_off.out" 2> /dev/null || fail "apply off with a foreign wrap"
for f in apply_on apply_off; do
    [ "$(grep -c '^setprop ' "$O/$f.out")" = 4 ] || { cat "$O/$f.out"; fail "$f: not exactly four properties set"; }
    ! grep -v -E "^setprop wrap\.(com\.google\.android\.gms(\.unstable|\.persistent)?|com\.android\.vending) '" "$O/$f.out" |
        grep -q . || { cat "$O/$f.out"; fail "$f: set a property other than the four Google wraps"; }
done
grep -qx "setprop wrap.com.google.android.gms 'LD_PRELOAD=liblumen_gmsprops.so'" "$O/apply_on.out" &&
    grep -qx "setprop wrap.com.google.android.gms ''" "$O/apply_off.out" || fail "apply: the Google wraps on, then off"
echo "sys.z9x.gapps=ok" > "$O/props"

# 12. status prints the verdict and the marker state
GP_PROPS="$O/props" "$O/h" status > "$O/status.out" 2>&1
grep -q -F "checkin: status 1, expires in 1499 min, helper check-in finished with this identity" "$O/status.out" ||
    { cat "$O/status.out"; fail "status"; }
echo "checkin sim: ok (14 scenarios)"
