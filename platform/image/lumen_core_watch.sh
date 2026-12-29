#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Core watchdog (platform/image; install as /system/etc/lumen/lumen_core_watch.sh 0755, started by
# /system/etc/init/lumen_core_watch.rc; test CoreWatchTest in platform/image/test).
#
# Lumen Core updates through the Lumen Store with an automatic rollback. The Store stages a Core
# update (a persistent system app: Android takes it only as a staged install, applied at the next restart). After every
# boot this root oneshot watches the Core of the image when the running copy is an update (its code under /data):
#   - Core reports healthy: LumenCore.start sets sys.lumen.core.health to "PACKAGE VERSION_CODE" when its start went
#     through; no such line within HEALTH_S seconds of the boot completing = rollback "no-health";
#   - Core's process restarts more than MAX_RESTARTS times within WINDOW_S seconds = rollback "crash-loop";
#   - an update not yet confirmed comes up for the (MAX_BOOTS + 1)th boot = rollback "boot-loop" (a Core that makes the
#     unit restart before the window ends);
#   - a whole window healthy = confirmed (persist.lumen.core.good), never counted again.
# Rollback = `pm uninstall-system-updates PACKAGE` (always one named package: without one pm reverts EVERY system app),
# the version goes into persist.lumen.core.refused (the Store never offers it on this unit again, apps/store
# CoreUpdate), the reason into persist.lumen.core.rollback and /data/lumen/core/watch.log, and the projector restarts:
# Android gives the persistent app its old process record back, whose code is gone with the update, so without a
# restart there is no menu and no remote until somebody pulls the plug. Once for each version: a version that was
# refused before and is there again gets no second restart, only the call to its provider. The watchdog needs neither
# Core nor the Store, so a broken copy of either cannot stop it. Labels: u:r:su:s0 like every Lumen root helper of these userdebug images; the images run permissive.
#
# Every outside command goes through PATH (the host test puts shims first); R is a fake root only in the host test.
R=${LUMEN_CORE_WATCH_ROOT:-}
HEALTH_S=180
WINDOW_S=600
STEP_S=2
MAX_RESTARTS=3
MAX_BOOTS=3
KEEP_REFUSED=8
KEEP_LOG=200
DIR=$R/data/lumen/core
LOG=$DIR/watch.log

log() {
  mkdir -p "$DIR" 2>/dev/null
  echo "$(date +%s) $*" >> "$LOG"
  if [ "$(wc -l < "$LOG")" -gt "$KEEP_LOG" ]; then
    tail -n "$KEEP_LOG" "$LOG" > "$LOG.new" && mv "$LOG.new" "$LOG"
  fi
}

# Lumen Core is the image's projector app: org.lumen.projector, or org.lumen.NAME.projector where a family kept the
# package name its units were installed with (installed applicationIds stay).
core_packages() {
  pm list packages -s 2>/dev/null | sed -n 's/^package:\(org\.lumen\.\([a-z0-9]*\.\)\{0,1\}projector\)$/\1/p'
}

# The version code of PACKAGE when the running copy is an update of the image's app (its code under /data), else empty.
updated_version() {
  case "$(pm path "$1" 2>/dev/null | head -n 1)" in
    package:/data/*) ;;
    *) return 0 ;;
  esac
  pm list packages --show-versioncode "$1" 2>/dev/null | sed -n "s/^package:$1 versionCode:\([0-9][0-9]*\)\$/\1/p" | head -n 1
}

# The refused list with VERSION added: numbers only, each once, the newest KEEP_REFUSED.
refused_with() {
  seen=" "
  for v in $(getprop persist.lumen.core.refused | tr ',' ' ') "$1"; do
    case "$v" in ''|*[!0-9]*) continue ;; esac
    case "$seen" in *" $v "*) continue ;; esac
    seen="$seen$v "
  done
  echo $seen | tr ' ' '\n' | tail -n "$KEEP_REFUSED" | tr '\n' ' ' | sed 's/ *$//'
}

rollback() {   # PACKAGE VERSION_CODE REASON
  log "rollback $1 $2 $3"
  case " $(getprop persist.lumen.core.refused | tr ',' ' ') " in *" $2 "*) again=1 ;; *) again=0 ;; esac
  setprop persist.lumen.core.refused "$(refused_with "$2")"
  setprop persist.lumen.core.rollback "$1 $2 $3"
  setprop persist.lumen.core.trial ""
  out=$(pm uninstall-system-updates "$1" 2>&1)
  case "$out" in
    *Success*) ;;
    *) log "rollback $1 $2 failed: $out"; setprop sys.lumen.core.watch "failed $1 $2 $3"; return 0 ;;
  esac
  setprop sys.lumen.core.watch "rolled-back $1 $2 $3"
  if [ "$again" = 0 ]; then
    log "restart after the rollback of $1 $2"
    sync
    w=$(getprop ro.lumen.restart_word)   # what the boot loader wants in front of a reason, empty on most projectors
    setprop sys.powerctl "reboot,${w:+$w,}lumen-core-rescue"
    return 0
  fi
  content query --uri content://org.lumen.core/info > /dev/null 2>&1
  return 0
}

watch_core() {   # PACKAGE VERSION_CODE
  pkg=$1
  vc=$2
  if [ "$(getprop persist.lumen.core.good)" != "$pkg $vc" ]; then
    n=0
    trial=$(getprop persist.lumen.core.trial)
    case "$trial" in "$pkg $vc "*) n=${trial##* } ;; esac
    case "$n" in ''|*[!0-9]*) n=0 ;; esac
    n=$((n + 1))
    setprop persist.lumen.core.trial "$pkg $vc $n"
    if [ "$n" -gt "$MAX_BOOTS" ]; then rollback "$pkg" "$vc" boot-loop; return 0; fi
  fi
  t=0
  last=""
  starts=0
  healthy=0
  while [ "$t" -le "$WINDOW_S" ]; do
    [ "$(getprop sys.lumen.core.health)" = "$pkg $vc" ] && healthy=1
    pid=$(pidof "$pkg" 2>/dev/null | cut -d' ' -f1)
    if [ -n "$pid" ] && [ "$pid" != "$last" ]; then
      starts=$((starts + 1))
      last=$pid
    fi
    if [ "$starts" -gt $((MAX_RESTARTS + 1)) ]; then rollback "$pkg" "$vc" crash-loop; return 0; fi
    if [ "$healthy" = 0 ] && [ "$t" -ge "$HEALTH_S" ]; then rollback "$pkg" "$vc" no-health; return 0; fi
    sleep "$STEP_S"
    t=$((t + STEP_S))
  done
  setprop persist.lumen.core.good "$pkg $vc"
  setprop persist.lumen.core.trial ""
  setprop sys.lumen.core.watch "good $pkg $vc"
  log "good $pkg $vc starts $starts"
}

found=0
for pkg in $(core_packages); do
  vc=$(updated_version "$pkg")
  [ -n "$vc" ] || continue
  found=1
  setprop sys.lumen.core.watch "watching $pkg $vc"
  watch_core "$pkg" "$vc"
done
if [ "$found" = 0 ]; then
  setprop persist.lumen.core.trial ""
  setprop sys.lumen.core.watch "image"
fi
exit 0
