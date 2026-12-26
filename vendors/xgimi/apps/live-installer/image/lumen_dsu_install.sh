#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen_dsu_install.sh: root side of "Install Lumen OS on this projector" (image path /system/etc/lumen/
# lumen_dsu_install.sh 0755; run only by /system/etc/init/lumen_dsu_install.rc as root, u:r:su:s0).
#
#   lumen_dsu_install.sh check      read-only checks; the plan id goes to sys.lumen.dsu.plan
#   lumen_dsu_install.sh install    the install, ONLY with the plan id the app put in sys.lumen.dsu.confirm; the
#                                   consent to the copy of the XGIMI files (sys.lumen.dsu.fwcopy) goes with it
#   lumen_dsu_install.sh dry        the same run without a single write (every write printed as WOULD)
#   lumen_dsu_install.sh reboot     restart into the recovery data wipe, only after a finished install
#
# It does nothing unless Lumen OS runs as a DSU try (ro.gsid.image_running=1) and the kill switch
# ro.lumen.dsu_install is not 0. The work is done by org.lumen.dsuinstall.RootMain (Java, in the app's APK) under
# app_process; progress in sys.lumen.dsu.{state,step,pct,plan,msg,beat}, report and log in /data/lumen_dsu (the DSU's
# own /data, wiped with everything else at the next start). The run does not depend on the app's screen: closing or
# killing the app never stops it. install / dry hold the kernel wake lock lumen_dsu, and a RootMain that ends without
# its final state (killed, crashed) leaves failed (blocked for a check), never a state the app would wait on for ever.
R=${LUMEN_DSU_ROOT:-}       # empty on the projector; the test InstallScriptTest points it at a folder
APK=${LUMEN_DSU_APK:-$R/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk}
W=$R/data/lumen_dsu
MODE=${1:-}

stop_here() { setprop sys.lumen.dsu.state blocked; setprop sys.lumen.dsu.msg "$1"; echo "$1" >&2; exit 1; }

setprop sys.lumen.dsu.request ""
[ "$(getprop ro.gsid.image_running)" = 1 ] || stop_here "not running as a DSU try"
[ "$(getprop ro.lumen.dsu_install)" = 0 ] && stop_here "turned off in this image"
[ -f "$APK" ] || stop_here "no installer APK at $APK"
mkdir -p "$W" && chmod 0755 "$W" || stop_here "cannot create $W"

case "$MODE" in
  check|reboot) set -- "$MODE" ;;
  install|dry)
    id=$(getprop sys.lumen.dsu.confirm)
    case "$id" in *[!0-9a-f]*|'') stop_here "no confirmed plan" ;; esac
    [ ${#id} -eq 64 ] || stop_here "no confirmed plan"
    fw=$(getprop sys.lumen.dsu.fwcopy)
    case "$fw" in *[!0-9a-f]*) stop_here "a malformed consent" ;; esac
    [ -z "$fw" ] || [ ${#fw} -eq 64 ] || stop_here "a malformed consent"
    setprop sys.lumen.dsu.confirm ""
    set -- "$MODE" "$id" ${fw:+"$fw"} ;;
  *) stop_here "usage: lumen_dsu_install.sh check|install|dry|reboot" ;;
esac

# install / dry: a kernel wake lock for the whole run, so the SoC never suspends while slot b is written, whatever
# puts the projector to sleep (a power key, HDMI-CEC standby, a timer); Bluetooth and the screen are left alone.
case "$MODE" in install|dry) echo lumen_dsu 2>/dev/null > "$R/sys/power/wake_lock" ;; esac
CLASSPATH=$APK "$R/system/bin/app_process" /system/bin org.lumen.dsuinstall.RootMain "$@" >> "$W/app_process.log" 2>&1
rc=$?
# RootMain always ends with its own final state; if it was killed or crashed it could not, and the install screen
# (locked while sys.lumen.dsu.state=installing) would wait for ever: the state is ended here instead.
case "$MODE" in
  install|dry)
    echo lumen_dsu 2>/dev/null > "$R/sys/power/wake_unlock"
    if [ "$(getprop sys.lumen.dsu.state)" = installing ]; then
      setprop sys.lumen.dsu.msg "the installer stopped (exit $rc)"
      setprop sys.lumen.dsu.state failed
    fi ;;
  check)
    if [ "$(getprop sys.lumen.dsu.state)" = checking ]; then
      setprop sys.lumen.dsu.msg "the check stopped (exit $rc)"
      setprop sys.lumen.dsu.state blocked
    fi ;;
esac
exit $rc
