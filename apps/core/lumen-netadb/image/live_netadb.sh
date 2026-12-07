#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# live_netadb.sh: Lumen OS Live with open adb for a tester who reaches the projector only through a computer (adb over
# USB and the network, scrcpy, a smart socket): nothing on the screen may wait for a key. live_netadb.rc runs it in
# the image; the computer kit runs `save` on the stock system. Never in a release image without its recorded
# exception (tools/devices/test/adb_release_guard.py).
#
#   save   on the STOCK system, as root (the kit, right before it starts Lumen OS Live): the stock Wi-Fi store and the
#          network it is joined to now, read only, into /metadata/lumen_netadb (a folder of the stock store's size,
#          written whole or not at all, 0700 root). Nothing of the stock system changes.
#   load   in Lumen OS Live, init at post-fs-data (before the Wi-Fi service starts): the log folder
#          /data/local/tmp/lumenlog (the logs of the previous boot of this Live move to prev/, the kernel's saved
#          log of the last boot to pstore/), then the saved Wi-Fi store goes into this system's store when it has
#          none of its own yet (its first start). The copy in /metadata is deleted after every load.
#   boot   in Lumen OS Live, at boot completed: adb on in Settings, the first-start wizard finished without a key, the
#          screen kept on (stay on while plugged in, no screen saver, no sleep), Wi-Fi on and, if the imported store
#          did not join a network within 90 s, the saved network joined by name and password; then boot facts and a
#          status line a minute (every 5 minutes after the first 15) in the log folder.
# Wireless debugging (Settings adb_wifi_enabled) is NOT switched on: on a network it does not know, Android's
# AdbDebuggingManager asks on the screen and switches it off again; adb on port 5555 needs no such switch.
# The password of the saved network is never written to a log. Portability: Android's sh (mksh) with toybox.
# Paths are overridable for the host test (NA_*; init and the kit pass none of them).

DATA=${NA_DATA:-/data}
METADATA=${NA_METADATA:-/metadata}
SYSFS=${NA_SYS:-/sys}
SNAP=$METADATA/lumen_netadb
STATE=$DATA/lumen_netadb
LOG=${NA_LOG:-$DATA/local/tmp/lumenlog}
WIFI_STORES="$DATA/misc/apexdata/com.android.wifi $DATA/misc/wifi"
STORE=WifiConfigStore.xml
# a Wi-Fi store of many megabytes is no store of saved networks (bytes)
CAP=4194304
FORMAT=1

have() { command -v "$1" >/dev/null 2>&1; }
prop() { getprop "$1" 2>/dev/null; }
now() { date '+%m-%d %H:%M:%S' 2>/dev/null; }
note() { mkdir -p "$LOG" 2>/dev/null; echo "$(now) $*" >>"$LOG/netadb.txt" 2>/dev/null; echo "$*"; }
fsize() { ls -lnL "$1" 2>/dev/null | awk '{print $5}'; }
b64() { printf '%s' "$1" | base64 | tr -d '\n'; }
unb64() { printf '%s' "$1" | base64 -d 2>/dev/null; }
size_ok() {
  case "$1" in ''|*[!0-9]*) return 1 ;; esac
  [ ${#1} -le 8 ] && [ "$1" -le "$CAP" ]
}

# the SSID the stock system is joined to now (Android's own status lines), empty if none
current_ssid() {
  s=$(cmd wifi status 2>/dev/null | sed -n 's/.*[Cc]onnected to "\(.*\)".*/\1/p' | head -n 1)
  [ -n "$s" ] || s=$(dumpsys wifi 2>/dev/null | sed -n 's/.*mWifiInfo SSID: "\([^"]*\)".*/\1/p' | head -n 1)
  echo "$s"
}

# the passphrase of network SSID ($2) in the store $1: the quoted PreSharedKey of the <Network> block whose SSID it is
# (XML entities decoded); nothing for an open network, a raw hex key or a key the store keeps encrypted
store_psk() {
  awk -v want="$2" '
    function dec(s) { gsub(/&quot;/, "\"", s); gsub(/&apos;/, "\047", s); gsub(/&lt;/, "<", s); gsub(/&gt;/, ">", s); gsub(/&amp;/, "\\&", s); return s }
    function val(line, name,   p, v) {
      p = "<string name=\"" name "\">"
      if (index(line, p) == 0) return ""
      v = substr(line, index(line, p) + length(p)); sub(/<\/string>.*/, "", v); return dec(v)
    }
    /<Network>/ { ssid = ""; psk = ""; inn = 1 }
    inn && /<string name="SSID">/ { ssid = val($0, "SSID") }
    inn && /<string name="PreSharedKey">/ { psk = val($0, "PreSharedKey") }
    /<\/Network>/ {
      inn = 0
      if (ssid == "\"" want "\"" && psk ~ /^".*"$/) { print substr(psk, 2, length(psk) - 2); exit }
    }' "$1" 2>/dev/null
}

save() {
  [ "$(id -u 2>/dev/null)" = 0 ] || { echo "result none not_root"; return 0; }
  src=
  for d in $WIFI_STORES; do
    [ -f "$d/$STORE" ] && { src=$d/$STORE; break; }
  done
  [ -n "$src" ] || { echo "result none no_wifi_store"; return 0; }
  size_ok "$(fsize "$src")" || { echo "result none too_big"; return 0; }
  NEW=$METADATA/.lumen_netadb.new
  rm -rf "$NEW"
  mkdir -p "$NEW" && chmod 700 "$NEW" || { echo "result none no_folder"; return 0; }
  cp "$src" "$NEW/$STORE" && chmod 600 "$NEW/$STORE" || { rm -rf "$NEW"; echo "result none copy_failed"; return 0; }
  ssid=$(current_ssid)
  psk=
  [ -n "$ssid" ] && psk=$(store_psk "$NEW/$STORE" "$ssid")
  {
    echo "format=$FORMAT"
    echo "from=$src"
    if [ -n "$ssid" ]; then echo "ssid=$(b64 "$ssid")"; fi
    if [ -n "$psk" ]; then echo "psk=$(b64 "$psk")"; fi
  } >"$NEW/wifi.conf" && chmod 600 "$NEW/wifi.conf" || { rm -rf "$NEW"; echo "result none no_space"; return 0; }
  rm -rf "$SNAP"
  mv "$NEW" "$SNAP" || { rm -rf "$NEW"; echo "result none no_folder"; return 0; }
  sync
  n=$(grep -c '<Network>' "$SNAP/$STORE" 2>/dev/null)
  echo "result saved networks=${n:-0} joined=${ssid:-none} password=$([ -n "$psk" ] && echo yes || echo no)"
}

load() {
  # the log folder of this boot; the previous boot's logs move to prev/
  if [ -d "$LOG" ]; then
    rm -rf "$LOG.prev"
    mv "$LOG" "$LOG.prev" 2>/dev/null
  fi
  mkdir -p "$LOG"
  [ -d "$LOG.prev" ] && { rm -rf "$LOG.prev/prev"; mv "$LOG.prev" "$LOG/prev"; }
  if [ -d "$SYSFS/fs/pstore" ]; then
    mkdir -p "$LOG/pstore"
    for f in "$SYSFS"/fs/pstore/*; do [ -f "$f" ] && cp "$f" "$LOG/pstore/" 2>/dev/null; done
  fi
  {
    echo "boot reason: $(prop ro.boot.bootreason) / $(prop sys.boot.reason.last)"
    echo "build: $(prop ro.lumen.build_id) vendor $(prop ro.vendor.build.fingerprint)"
    echo "uptime at post-fs-data: $(cut -d' ' -f1 /proc/uptime 2>/dev/null)"
    echo "cmdline: $(cat /proc/cmdline 2>/dev/null)"
  } >"$LOG/boot_info.txt" 2>/dev/null
  dmesg >"$LOG/dmesg_postfs.txt" 2>/dev/null
  # the saved stock Wi-Fi store: into this system's store on its first start only
  w=none
  if [ -f "$SNAP/wifi.conf" ] && [ "$(sed -n 's/^format=//p' "$SNAP/wifi.conf" | head -n 1)" = "$FORMAT" ]; then
    dst=${WIFI_STORES%% *}
    if [ -e "$dst/$STORE" ]; then
      w=kept_own_store
    elif ! size_ok "$(fsize "$SNAP/$STORE")" || ! grep -q '<WifiConfigStoreData>' "$SNAP/$STORE" 2>/dev/null; then
      w=skipped_damaged
    else
      if [ ! -d "$dst" ]; then
        mkdir -p "$dst" && chown root:system "$dst" && chmod 771 "$dst"
      fi
      t=$dst/.$STORE.lumen
      if cp "$SNAP/$STORE" "$t" && chown system:system "$t" && chmod 600 "$t" && mv "$t" "$dst/$STORE"; then
        have restorecon && restorecon "$dst/$STORE" 2>/dev/null
        w=imported
      else
        rm -f "$t"
        w=skipped_copy_failed
      fi
    fi
    mkdir -p "$STATE" && chmod 700 "$STATE" && cp "$SNAP/wifi.conf" "$STATE/wifi.conf" && chmod 600 "$STATE/wifi.conf"
  fi
  rm -rf "$SNAP"
  have setprop && setprop sys.lumen.netadb.wifi "$w" 2>/dev/null
  note "load: wifi store $w"
  chown -R shell:shell "$LOG" 2>/dev/null
  chmod -R a+rX "$LOG" 2>/dev/null
  sync
  echo "result $w"
}

wifi_joined() { cmd wifi status 2>/dev/null | grep -q -i 'connected to'; }
wait_wifi() {
  i=0
  while [ $i -lt "$1" ]; do
    wifi_joined && return 0
    sleep 5
    i=$((i + 5))
  done
  return 1
}
setup_done() {
  [ "$(settings get secure user_setup_complete 2>/dev/null)" = 1 ] && [ "$(settings get secure tv_user_setup_complete 2>/dev/null)" = 1 ]
}

boot() {
  mkdir -p "$LOG"
  note "boot: completed at uptime $(cut -d' ' -f1 /proc/uptime 2>/dev/null) s"
  # adb on in Settings (AdbService keeps it in step with persist.sys.usb.config=adb of the image)
  settings put global adb_enabled 1
  settings put global development_settings_enabled 1
  # the screen stays on for the test: on while plugged in, no screen saver, no sleep or inactivity timeout
  settings put global stay_on_while_plugged_in 7
  settings put system screen_off_timeout 2147483647
  settings put secure sleep_timeout -1
  settings put secure attentive_timeout -1
  settings put secure screensaver_enabled 0
  settings put secure screensaver_activate_on_sleep 0
  settings put secure screensaver_activate_on_dock 0
  note "boot: adb_enabled=$(settings get global adb_enabled) stay_on=$(settings get global stay_on_while_plugged_in)"
  # the first-start wizard: Lumen Setup's own safe finish (honoured for root and shell only), else the flags directly
  if ! setup_done; then
    if pm path org.lumen.setup >/dev/null 2>&1; then
      am start -S -n org.lumen.setup/.SetupActivity --ez safe_finish true >/dev/null 2>&1
      i=0
      while [ $i -lt 60 ] && ! setup_done; do sleep 2; i=$((i + 2)); done
    fi
    if ! setup_done; then
      settings put global device_provisioned 1
      settings put secure user_setup_complete 1
      settings put secure tv_user_setup_complete 1
      pm path org.lumen.setup >/dev/null 2>&1 && pm disable org.lumen.setup/.SetupActivity >/dev/null 2>&1
      pm path com.google.android.tungsten.setupwraith >/dev/null 2>&1 \
        && pm disable com.google.android.tungsten.setupwraith/.MainActivity >/dev/null 2>&1
      am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1
      note "boot: setup finished by the flags"
    else
      note "boot: setup finished by Lumen Setup"
    fi
  else
    note "boot: setup was finished already"
  fi
  input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
  # Wi-Fi on; the imported store joins by itself, else the saved network by name and password
  cmd wifi set-wifi-enabled enabled >/dev/null 2>&1
  if wait_wifi 90; then
    note "boot: wifi joined ($(prop sys.lumen.netadb.wifi) store)"
  elif [ -f "$STATE/wifi.conf" ]; then
    ssid=$(unb64 "$(sed -n 's/^ssid=//p' "$STATE/wifi.conf" | head -n 1)")
    psk=$(unb64 "$(sed -n 's/^psk=//p' "$STATE/wifi.conf" | head -n 1)")
    if [ -z "$ssid" ]; then
      note "boot: wifi not joined, no saved network name"
    elif [ -z "$psk" ]; then
      cmd wifi connect-network "$ssid" open >/dev/null 2>&1
      wait_wifi 45 && note "boot: wifi joined $ssid (open)" || note "boot: wifi NOT joined $ssid (open)"
    else
      cmd wifi connect-network "$ssid" wpa2 "$psk" >/dev/null 2>&1
      if wait_wifi 45; then
        note "boot: wifi joined $ssid (wpa2)"
      else
        cmd wifi connect-network "$ssid" wpa3 "$psk" >/dev/null 2>&1
        wait_wifi 45 && note "boot: wifi joined $ssid (wpa3)" || note "boot: wifi NOT joined $ssid"
      fi
    fi
    psk=
  else
    note "boot: wifi not joined, nothing saved by the kit"
  fi
  rm -f "$STATE/wifi.conf"
  # adbd listens on 5555 (the image's props); one restart if it does not
  if ! netstat -tln 2>/dev/null | grep -q ':5555 '; then
    setprop service.adb.tcp.port 5555
    setprop ctl.restart adbd
    sleep 3
    note "boot: adbd restarted for port 5555"
  fi
  facts boot
  n=0
  while :; do
    status
    n=$((n + 1))
    [ $((n % 5)) = 0 ] && dmesg >"$LOG/dmesg_now.txt" 2>/dev/null
    chown -R shell:shell "$LOG" 2>/dev/null
    chmod -R a+rX "$LOG" 2>/dev/null
    if [ $n -lt 15 ]; then sleep 60; else sleep 300; fi
  done
}

facts() {
  {
    echo "== $1 at $(now), uptime $(cut -d' ' -f1 /proc/uptime 2>/dev/null) s"
    echo "build $(prop ro.lumen.build_id), live $(prop ro.gsid.image_running), adb secure $(prop ro.adb.secure) debuggable $(prop ro.debuggable)"
    echo "adb: usb config $(prop sys.usb.config) state $(prop sys.usb.state), tcp port $(prop service.adb.tcp.port), adbd $(prop init.svc.adbd)"
    ip -4 addr 2>/dev/null | grep -E '^[0-9]+:|inet '
    netstat -tln 2>/dev/null | grep ':5555 '
    cmd wifi status 2>/dev/null | head -n 4
  } >>"$LOG/boot_info.txt" 2>/dev/null
  getprop >"$LOG/getprop.txt" 2>/dev/null
  dmesg >"$LOG/dmesg_boot.txt" 2>/dev/null
}

status() {
  ips=$(ip -4 addr 2>/dev/null | sed -n 's/.*inet \([0-9.]*\)\/.* \([a-z0-9]*\)$/\2=\1/p' | grep -v '^lo=' | tr '\n' ' ')
  adbp=$(netstat -tln 2>/dev/null | grep -q ':5555 ' && echo listening || echo closed)
  focus=$(dumpsys window 2>/dev/null | grep -m 1 mCurrentFocus | sed 's/^ *//')
  echo "$(now) up $(cut -d' ' -f1 /proc/uptime 2>/dev/null) ip ${ips:-none} adb5555 $adbp $focus" >>"$LOG/status.txt" 2>/dev/null
}

case "${1:-}" in
  save) save ;;
  load) load ;;
  boot) boot ;;
  *) echo "usage: live_netadb.sh save|load|boot" >&2; exit 2 ;;
esac
exit 0
