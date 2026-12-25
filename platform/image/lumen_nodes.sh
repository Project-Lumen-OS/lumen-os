#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen root node helper (platform/image; install as /system/etc/lumen/lumen_nodes.sh 0755, started by
# /system/etc/init/lumen_nodes.rc; host test platform/image/test/nodes_test.sh, mutants nodes_mutate.sh).
#
# Since 2026-12-13: after the next beta new features ship as a Lumen Core update plus Store modules, so the image keeps
# GENERIC root verbs a future Core can use without a new image (the kernel module loader lumen_kmod is the other one):
#   write PATH VALUE   one value into a kernel node (sysfs /sys/..., sysctl /proc/sys/...)
#   prop NAME VALUE    one property of the Lumen namespaces (persist.lumen.*, sys.lumen.*, vendor.lumen.*)
# Lumen Core writes files/lumen_nodes/req in its own data folder ("req TOKEN", then one verb per line) and sets
# sys.lumen.nodes.req = TOKEN; this root oneshot answers in sys.lumen.nodes.done = "TOKEN ok" or "TOKEN refused WHY" or
# "TOKEN failed LINE". All lines are checked before the first one is done (a refused line = nothing done).
# Three walls, each must pass:
#   1. the caller: only the Lumen Core package (packages.list: org.lumen.projector or org.lumen.NAME.projector,
#      platform-signed) and only a request file its uid owns;
#   2. the declared list: every path and property is declared by the installed Core APK itself
#      (assets/lumen_core/root_nodes.tsv: "node PATTERN" / "prop PATTERN", * within one path segment), so what Core
#      may touch is signed with Core;
#   3. the image's fence, which no Core update can widen: nodes only under /sys/ and /proc/sys/ (also after symlinks),
#      never a block, storage, bus (i2c, spi), firmware, debug, power-state, driver-binding or panic node, never a node
#      whose path names the DLP controller, factory or calibration data, OTP or eFuses (owner: the DLP controller is never
#      written); properties never the watchdog's own (persist.lumen.core.*, sys.lumen.core.*); values printable, short.
# Journal /data/lumen/nodes.log (last 200 lines). Labels: u:r:su:s0 like every Lumen root helper of these userdebug
# images; the images run permissive.
R=${LUMEN_NODES_ROOT:-}
PKGS=$R/data/system/packages.list
ASSET=assets/lumen_core/root_nodes.tsv
MAX_VALUE=256
MAX_PROP_VALUE=91
MAX_LINES=32
KEEP_LOG=200
LOG=$R/data/lumen/nodes.log

log() {
  mkdir -p "$R/data/lumen" 2>/dev/null
  echo "$(date +%s) $*" >> "$LOG"
  if [ "$(wc -l < "$LOG")" -gt "$KEEP_LOG" ]; then tail -n "$KEEP_LOG" "$LOG" > "$LOG.new" && mv "$LOG.new" "$LOG"; fi
}

valid_req() { case "$1" in ''|*[!A-Za-z0-9_-]*) return 1 ;; esac; [ ${#1} -le 40 ]; }

# Core's request: the folder of the Lumen Core package whose uid owns files/lumen_nodes/req for this request
find_core() {
  CDIR=; CPKG=
  [ -f "$PKGS" ] || return 1
  while IFS= read -r l; do
    set -- $l
    [ $# -ge 5 ] || continue
    case "$1" in org.lumen.projector|org.lumen.*.projector) ;; *) continue ;; esac
    case "$1" in org.lumen.*.*.projector) continue ;; esac
    case "$5" in platform|platform:*) ;; *) continue ;; esac
    case "$2" in ''|*[!0-9]*) continue ;; esac
    d=$R$4/files/lumen_nodes
    [ -f "$d/req" ] && [ ! -L "$d/req" ] && [ ! -L "$d" ] || continue
    [ "$(stat -c %u "$d/req" 2>/dev/null)" = "$2" ] || continue
    [ "$(sed -n 1p "$d/req")" = "req $req" ] || continue
    CDIR=$d; CPKG=$1
    return 0
  done < "$PKGS"
  return 1
}

# the declared list of the installed Core APK (wall 2)
declared() {
  apk=$(pm path "$CPKG" 2>/dev/null | sed -n 's/^package://p' | head -n 1)
  [ -n "$apk" ] && [ -f "$R$apk" ] || return 1
  unzip -p "$R$apk" "$ASSET" 2>/dev/null > "$DECL" || return 1
  return 0
}

is_declared() {   # KIND NAME
  while IFS="$(printf '\t')" read -r dkind dpat drest; do
    [ "$dkind" = "$1" ] || continue
    case "$dpat" in ''|*[!A-Za-z0-9_./*:-]*) continue ;; esac
    # * stands for one path segment of a node (never a slash) or one word of a property (never a dot)
    if [ "$1" = node ]; then seg='[^\/]*'; else seg='[^.]*'; fi
    rx=$(printf '%s' "$dpat" | sed "s/[.]/\\\\./g; s/[*]/$seg/g")
    printf '%s\n' "$2" | grep -qx -- "$rx" && return 0
  done < "$DECL"
  return 1
}

# the image's fence for kernel nodes (wall 3)
fenced_node() {
  case "$1" in /sys/*|/proc/sys/*) ;; *) return 1 ;; esac
  case "$1" in *..*|*//*) return 1 ;; esac
  lower=$(printf '%s' "$1" | tr 'A-Z' 'a-z')
  case "$lower" in
    */block/*|*/mmc*|*/mtd*|*/nvme*|*/sd[a-z]*|*/ufs*|*/scsi*|*/usb_storage*|*/i2c*|*/spi*|*/firmware*|*/debug*) return 1 ;;
    *dlp*|*factory*|*calib*|*efuse*|*/otp*|*flash*) return 1 ;;
    */power/state|*/power/disk|*/power/wake_lock*|*/new_device|*/delete_device|*/bind|*/unbind|*/uevent|*/remove|*/rescan) return 1 ;;
    */driver_override|*/modules_disabled|*/core_pattern|*/sysrq*|*/kexec*|*reboot*|*usermodehelper*|*panic*|*/modprobe) return 1 ;;
  esac
  return 0
}

check_node() {
  fenced_node "$1" || { why=fence; return 1; }
  is_declared node "$1" || { why=undeclared; return 1; }
  [ -f "$R$1" ] && [ -w "$R$1" ] || { why=missing; return 1; }
  real=$(readlink -f "$R$1" 2>/dev/null) || { why=missing; return 1; }
  # (a test's fake root stripped; a path out of it stays whole and is outside the fence)
  real=${real#"$RR"}
  fenced_node "$real" || { why=fence; return 1; }
  return 0
}

check_prop() {
  case "$1" in persist.lumen.?*|sys.lumen.?*|vendor.lumen.?*) ;; *) why=fence; return 1 ;; esac
  case "$1" in *[!a-z0-9_.]*|*..*|*.) why=fence; return 1 ;; esac
  case "$1" in persist.lumen.core.*|sys.lumen.core.*) why=fence; return 1 ;; esac
  [ ${#2} -le "$MAX_PROP_VALUE" ] || { why=value; return 1; }
  is_declared prop "$1" || { why=undeclared; return 1; }
  return 0
}

# printable ASCII only (no control character, no newline): Android's mksh has no [[:print:]] in patterns
printable() { ! printf '%s' "$1" | grep -q '[^ -~]'; }

serve() {
  if ! find_core; then setprop sys.lumen.nodes.done "$req refused caller"; log "$req refused caller"; return; fi
  DECL=$TMPD/declared.tsv
  if ! declared; then setprop sys.lumen.nodes.done "$req refused list"; log "$req refused list"; return; fi
  n=0; why=; bad=0
  # pass 1: every line checked
  while IFS= read -r l; do
    n=$((n + 1))
    [ "$n" = 1 ] && continue
    [ "$n" -le $((MAX_LINES + 1)) ] || { why=size; bad=1; break; }
    verb=${l%% *}; rest=${l#* }; name=${rest%% *}; value=${rest#* }
    [ "$rest" != "$l" ] && [ "$value" != "$rest" ] || { why=line; bad=1; break; }
    printable "$value" && [ -n "$value" ] && [ ${#value} -le "$MAX_VALUE" ] || { why=value; bad=1; break; }
    case "$verb" in
      write) check_node "$name" || { bad=1; break; } ;;
      prop) check_prop "$name" "$value" || { bad=1; break; } ;;
      *) why=verb; bad=1; break ;;
    esac
  done < "$CDIR/req"
  if [ "$bad" = 1 ]; then
    setprop sys.lumen.nodes.done "$req refused $why"
    log "$req refused $why line $n"
    return
  fi
  # pass 2: done, in order
  n=0
  while IFS= read -r l; do
    n=$((n + 1))
    [ "$n" = 1 ] && continue
    verb=${l%% *}; rest=${l#* }; name=${rest%% *}; value=${rest#* }
    case "$verb" in
      write) printf '%s' "$value" > "$R$name" 2>/dev/null || { setprop sys.lumen.nodes.done "$req failed $n"; log "$req failed $n $name"; return; } ;;
      prop) setprop "$name" "$value" || { setprop sys.lumen.nodes.done "$req failed $n"; log "$req failed $n $name"; return; } ;;
    esac
    log "$req $verb $name"
  done < "$CDIR/req"
  setprop sys.lumen.nodes.done "$req ok"
}

TMPD=$R/dev/lumen_nodes
RR=
[ -n "$R" ] && RR=$(readlink -f "$R")
mkdir -p "$TMPD" 2>/dev/null
req=$(getprop sys.lumen.nodes.req)
# this request has its answer: init only looks for a newer one (lumen_nodes.rc)
case "$(getprop sys.lumen.nodes.done)" in "$req "*) exit 0 ;; esac
# a request that came while this one ran is served at once
served=0
while valid_req "$req" && [ "$served" -lt 4 ]; do
  serve
  served=$((served + 1))
  next=$(getprop sys.lumen.nodes.req)
  [ "$next" = "$req" ] && break
  req=$next
done
rm -f "$TMPD/declared.tsv"
exit 0
