#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of apps/core/lumen-netadb/image/live_netadb.sh (Lumen OS Live with open adb for a remote tester): save on a fake stock
# system (the joined network's password out of the Wi-Fi store, XML entities decoded, never another network's), load on
# a fake Lumen OS Live (the store imported on the first start only, the log folder rotated, the saved copy deleted),
# and the refusals (no root, no store, a damaged copy, a store of its own). Stubs on PATH stand for id, cmd, getprop,
# setprop, chown, restorecon and dmesg. Exit 0 only if all pass.
#   sh apps/core/lumen-netadb/test/live_netadb_test.sh [SCRIPT]
set -u
G=$(cd "$(dirname "$0")/../../../.." && pwd)
SCRIPT=${1:-$G/apps/core/lumen-netadb/image/live_netadb.sh}
SH=$(command -v mksh || command -v sh)
T=$(mktemp -d "${TMPDIR:-/tmp}/lnetadb.XXXXXX")
case "$T" in *[!A-Za-z0-9._/-]*) echo "temp dir path has unusual characters: $T"; exit 1 ;; esac
trap 'rm -rf "$T"' EXIT
PASS=0
FAIL=0
ok() { PASS=$((PASS + 1)); }
bad() { FAIL=$((FAIL + 1)); echo "FAIL $*"; }
check() { if eval "$2"; then ok; else bad "$1: $2"; fi; }

B=$T/bin
mkdir -p "$B"
cat >"$B/id" <<'EOF'
#!/bin/sh
echo "${LNT_UID:-0}"
EOF
cat >"$B/cmd" <<'EOF'
#!/bin/sh
[ "$1 $2" = "wifi status" ] && [ -n "${LNT_SSID:-}" ] && printf 'Wifi is enabled\nWifi is connected to "%s"\n' "$LNT_SSID"
exit 0
EOF
cat >"$B/getprop" <<'EOF'
#!/bin/sh
echo
EOF
cat >"$B/setprop" <<'EOF'
#!/bin/sh
echo "$1=$2" >>"$LNT_SETPROP"
EOF
# sync too: never the host's, which flushes every disk of the host and waits minutes for writeback on a busy CI host
for s in chown restorecon dmesg dumpsys sync; do printf '#!/bin/sh\nexit 0\n' >"$B/$s"; done
chmod +x "$B"/*
export PATH="$B:$PATH" LNT_SETPROP=$T/setprop.log

store() {  # DIR: a stock Wi-Fi store with two networks (the joined one has XML entities in name and password)
  mkdir -p "$1"
  cat >"$1/WifiConfigStore.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<WifiConfigStoreData>
<int name="Version" value="3" />
<NetworkList>
<Network>
<WifiConfiguration>
<string name="SSID">&quot;Other&quot;</string>
<string name="PreSharedKey">&quot;not this one&quot;</string>
</WifiConfiguration>
</Network>
<Network>
<WifiConfiguration>
<string name="SSID">&quot;Home &amp;Net&quot;</string>
<string name="PreSharedKey">&quot;p&amp;ss &quot;w&lt;d&apos;&quot;</string>
</WifiConfiguration>
</Network>
<Network>
<WifiConfiguration>
<string name="SSID">&quot;Cafe&quot;</string>
</WifiConfiguration>
</Network>
</NetworkList>
</WifiConfigStoreData>
EOF
}
conf() { sed -n "s/^$2=//p" "$1/wifi.conf" | head -n 1 | base64 -d 2>/dev/null; }
run() { "$SH" "$SCRIPT" "$@" 2>&1 | tail -n 1; }

# ---- save on the stock system
S=$T/stock; M=$T/meta
store "$S/misc/apexdata/com.android.wifi"
export NA_DATA=$S NA_METADATA=$M NA_SYS=$T/sys
out=$(LNT_SSID='Home &Net' run save)
check save_word '[ "$out" = "result saved networks=3 joined=Home &Net password=yes" ]'
check save_ssid '[ "$(conf "$M/lumen_netadb" ssid)" = "Home &Net" ]'
check save_psk "[ \"\$(conf \"$M/lumen_netadb\" psk)\" = 'p&ss \"w<d'\\''' ]"
check save_store 'cmp -s "$M/lumen_netadb/WifiConfigStore.xml" "$S/misc/apexdata/com.android.wifi/WifiConfigStore.xml"'
check save_mode '[ "$(ls -ld "$M/lumen_netadb" | cut -c1-10)" = drwx------ ] && [ "$(ls -l "$M/lumen_netadb/wifi.conf" | cut -c1-10)" = -rw------- ]'
check save_no_tmp '[ ! -e "$M/.lumen_netadb.new" ]'
check save_stock_same '[ "$(ls "$S/misc/apexdata/com.android.wifi")" = WifiConfigStore.xml ]'
out=$(LNT_SSID=Cafe run save)
check save_open '[ "$out" = "result saved networks=3 joined=Cafe password=no" ] && ! grep -q "^psk=" "$M/lumen_netadb/wifi.conf"'
out=$(run save)
check save_not_joined '[ "$out" = "result saved networks=3 joined=none password=no" ] && ! grep -q "^ssid=" "$M/lumen_netadb/wifi.conf"'
out=$(LNT_UID=2000 run save)
check save_needs_root '[ "$out" = "result none not_root" ]'
S2=$T/stock_old; store "$S2/misc/wifi"
out=$(NA_DATA=$S2 NA_METADATA=$T/meta2 LNT_SSID='Home &Net' run save)
check save_old_path '[ "$out" = "result saved networks=3 joined=Home &Net password=yes" ]'
out=$(NA_DATA=$T/nostore NA_METADATA=$T/meta3 run save)
check save_no_store '[ "$out" = "result none no_wifi_store" ] && [ ! -e "$T/meta3/lumen_netadb" ]'

# ---- load on Lumen OS Live (first start: no store of its own)
LNT_SSID='Home &Net' run save >/dev/null
L=$T/live; mkdir -p "$L/local/tmp/lumenlog" "$T/sys/fs/pstore"
echo old >"$L/local/tmp/lumenlog/status.txt"
echo last-kmsg >"$T/sys/fs/pstore/console-ramoops-0"
: >"$LNT_SETPROP"
out=$(NA_DATA=$L run load)
W=$L/misc/apexdata/com.android.wifi/WifiConfigStore.xml
check load_word '[ "$out" = "result imported" ]'
check load_store 'cmp -s "$W" "$S/misc/apexdata/com.android.wifi/WifiConfigStore.xml"'
check load_store_mode '[ "$(ls -l "$W" | cut -c1-10)" = -rw------- ]'
check load_copy_gone '[ ! -e "$M/lumen_netadb" ]'
check load_conf_kept '[ "$(conf "$L/lumen_netadb" ssid)" = "Home &Net" ] && [ "$(ls -l "$L/lumen_netadb/wifi.conf" | cut -c1-10)" = -rw------- ]'
check load_prev '[ "$(cat "$L/local/tmp/lumenlog/prev/status.txt")" = old ]'
check load_pstore '[ "$(cat "$L/local/tmp/lumenlog/pstore/console-ramoops-0")" = last-kmsg ]'
check load_logs '[ -f "$L/local/tmp/lumenlog/boot_info.txt" ] && grep -q "load: wifi store imported" "$L/local/tmp/lumenlog/netadb.txt"'
check load_prop 'grep -qx "sys.lumen.netadb.wifi=imported" "$LNT_SETPROP"'
check load_no_password_in_logs '! grep -r -q "p&ss" "$L/local/tmp/lumenlog"'
# the next start of the same Live: one generation of old logs, no copy, the store stays
out=$(NA_DATA=$L run load)
check load_again '[ "$out" = "result none" ] && [ ! -e "$L/local/tmp/lumenlog/prev/prev" ] && [ -f "$L/local/tmp/lumenlog/prev/netadb.txt" ]'
check load_again_store 'cmp -s "$W" "$S/misc/apexdata/com.android.wifi/WifiConfigStore.xml"'
# a Live with a store of its own keeps it
LNT_SSID='Home &Net' run save >/dev/null
echo own >"$W"
out=$(NA_DATA=$L run load)
check load_keeps_own '[ "$out" = "result kept_own_store" ] && [ "$(cat "$W")" = own ] && [ ! -e "$M/lumen_netadb" ]'
# a damaged copy (no store data) is not imported
L2=$T/live2; mkdir -p "$L2/local/tmp"
LNT_SSID='Home &Net' run save >/dev/null
echo broken >"$M/lumen_netadb/WifiConfigStore.xml"
out=$(NA_DATA=$L2 run load)
check load_damaged '[ "$out" = "result skipped_damaged" ] && [ ! -e "$L2/misc/apexdata/com.android.wifi/WifiConfigStore.xml" ] && [ ! -e "$M/lumen_netadb" ]'
# another format is ignored and deleted
L3=$T/live3; mkdir -p "$L3/local/tmp"
LNT_SSID='Home &Net' run save >/dev/null
sed -i.bak 's/^format=1$/format=2/' "$M/lumen_netadb/wifi.conf"
out=$(NA_DATA=$L3 run load)
check load_format '[ "$out" = "result none" ] && [ ! -e "$L3/misc/apexdata/com.android.wifi/WifiConfigStore.xml" ] && [ ! -e "$M/lumen_netadb" ]'
# usage
"$SH" "$SCRIPT" >/dev/null 2>&1; rc=$?
check usage '[ $rc = 2 ]'

# ---- the rc: every trigger only while Lumen OS Live runs, the script path the rc names is the one the steps place
RC=$G/apps/core/lumen-netadb/image/live_netadb.rc
check rc_triggers '[ -z "$(grep "^on " "$RC" | grep -v "property:ro.gsid.image_running=1")" ] && [ "$(grep -c "^on " "$RC")" -ge 4 ]'
# every model row that places the script puts it where the rc runs it from
check rc_script 'grep -q "/system/etc/lumen/live_netadb.sh load" "$RC" && [ -n "$(cat "$G"/devices/*/image/model_steps.tsv | grep -E "place\s+live_netadb.sh\s")" ] && [ -z "$(cat "$G"/devices/*/image/model_steps.tsv | grep -E "place\s+live_netadb.sh\s" | grep -v "{sys}/etc/lumen/live_netadb.sh")" ]'
check rc_no_adb_wifi '! grep -q "adb_wifi_enabled 1" "$SCRIPT"'

echo "live_netadb_test: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
