#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen kernel module loader (/system/etc/lumen/lumen_kmod.sh 0755, started by lumen_kmod.rc as a root oneshot; test
# KernelModulesTest in platform/image/test). The root half of Lumen Core's capability "kmod" (lumen-core
# KernelModules, docs/architecture/LUMEN_CORE_API.md): only Core asks, only after the boot completed. Core checks a
# Store module's kernel modules first (the module key, the running kernel's row in kprofiles.tsv, sha256, vermagic and
# the module_layout CRC against a stock vendor module, imports only of the kernel and the Lumen port hub), writes the
# request into its own data folder (files/lumen_kmod/req, the checked copies <sha256>.ko next to it, an empty
# result file) and sets
#   sys.lumen.kmod.req  = "VERB-token"           VERB = load | unload | param | state
#   sys.lumen.kmod.done = "VERB-token STATUS"    STATUS = ok | refused REASON | failed REASON
# The request is read only from the data folder of the Lumen Core package (packages.list: org.lumen.projector or
# org.lumen.<line>.projector, platform-signed) and only when that package's uid owns the file: no other app can make
# this loader do anything. Checked again here because it depends on the file: the running kernel's banner is a row of
# the profile Core named, kernel.modules_disabled is 0, the sha256 of the copy that is loaded (staged in /dev/lumen_kmod).
#
# load    every "ko NAME SHA256 [hub]" line in order (the profile's Lumen port hub from the image first, then the
#         clients) as one transaction: "pending" in the journal, and on the disk, before each insmod, "ok" after it and a clean kernel
#         log window; a refused insmod, or Oops / BUG / Unknown symbol / disagrees about version / CFI in the window,
#         takes every module this request loaded out again in reverse order ("failed REASON"). Then the "order NAME N"
#         lines (the hub's install order) and the "param NAME KEY VALUE" lines.
# unload  the "unload NAME" lines in order, only modules this loader loaded (the hub goes when Core lists it).
# param   "param NAME KEY VALUE": only /sys/module/NAME/parameters/KEY of a module this loader loaded.
# state   nothing but the answer.
# Loop guard: a "pending" an earlier boot left means that module took the kernel down while it loaded (the 5.15
# kernels panic on an oops), and so does the previous boot's console in pstore when a crash trace names one of its
# modules: that sha256 is "crashed" and never loads again in an automatic request ("mode auto": Core's load after the
# boot) until the module is updated (another sha256). Crashes in two boots: every Lumen kernel module stays out until
# Core is updated ("disabled CORE", lifted by a request of a newer Core).
# Journal /data/lumen/kmod/journal (root, the last JOURNAL_LINES lines and every crash), this boot's modules in
# /dev/lumen_kmod/state, the answer's details in Core's result file (written into, never created).
# Nothing else: no vendor file, no partition, no module this loader did not load. mksh + toybox only.

set -f
# R is empty on the device (init gives services a clean environment); the host test sets it.
R=${LUMEN_KMOD_ROOT:-}
ETC=$R/system/etc/lumen
PROFILES=$ETC/kprofiles.tsv
STAGE=$R/dev/lumen_kmod
STATE=$STAGE/state
JDIR=$R/data/lumen/kmod
JOURNAL=$JDIR/journal
PKGS=$R/data/system/packages.list
KMSG=$R/dev/kmsg
JOURNAL_LINES=400
MAX_LINES=64
MAX_KO=8
# 0.1 s steps after the last insmod before the last look at the kernel log
SETTLE_STEPS=10
BAD='Oops|BUG:|Unknown symbol|disagrees about version|CFI failure|Internal error'
CRASH='Oops|BUG:|Kernel panic|Internal error|Unable to handle'
T=$(printf '\t')
NL='
'

is_name() { case "$1" in ''|*[!a-z0-9_]*) return 1 ;; esac; [ "${#1}" -le 55 ]; }
is_sha() { case "$1" in *[!0-9a-f]*) return 1 ;; esac; [ "${#1}" -eq 64 ]; }
is_num() { case "$1" in ''|*[!0-9]*) return 1 ;; esac; [ "${#1}" -le 12 ]; }
is_value() { case "$1" in *[!A-Za-z0-9_.,:-]*) return 1 ;; esac; [ "${#1}" -le 64 ]; }
valid_req() {
  case "$1" in ''|*[!0-9a-z-]*) return 1 ;; esac
  [ "${#1}" -le 40 ] || return 1
  case "$1" in load-?*|unload-?*|param-?*|state-?*) return 0 ;; esac
  return 1
}

jadd() { echo "$*" >> "$JOURNAL"; }
loaded() { grep -q "^$1 " "$R/proc/modules" 2>/dev/null; }
state_sha() { [ -f "$STATE" ] && sed -n "s/^$1 \\([0-9a-f]*\\)\$/\\1/p" "$STATE" | head -n 1; }
state_del() {
  [ -f "$STATE" ] || return 0
  grep -v "^$1 " "$STATE" > "$STATE.new"
  mv -f "$STATE.new" "$STATE"
}
state_add() { state_del "$1"; echo "$1 $2" >> "$STATE"; }

# Core's request: the folder of the Lumen Core package whose uid owns files/lumen_kmod/req for this request
find_core() {
  CDIR=; CUID=
  [ -f "$PKGS" ] || return 1
  while IFS= read -r l; do
    set -- $l
    [ $# -ge 5 ] || continue
    case "$1" in org.lumen.projector|org.lumen.*.projector) ;; *) continue ;; esac
    case "$5" in platform|platform:*) ;; *) continue ;; esac
    case "$2" in ''|*[!0-9]*) continue ;; esac
    d=$R$4/files/lumen_kmod
    [ -f "$d/req" ] && [ ! -L "$d/req" ] && [ ! -L "$d" ] || continue
    [ "$(stat -c %u "$d/req" 2>/dev/null)" = "$2" ] || continue
    [ "$(sed -n 1p "$d/req")" = "req $req" ] || continue
    CDIR=$d; CUID=$2
    return 0
  done < "$PKGS"
  return 1
}

# the request's lines, checked word by word; anything else = the whole request refused
parse_req() {
  CORE=; RPROF=; MODE=auto; KOS=; ORDERS=; PARAMS=; UNLOADS=; nko=0; n=0
  while IFS= read -r l; do
    n=$((n + 1))
    [ "$n" -le "$MAX_LINES" ] || return 1
    set -- $l
    case "$1" in
      req) [ $# -eq 2 ] && [ "$2" = "$req" ] || return 1 ;;
      core) [ $# -eq 2 ] && is_num "$2" || return 1; CORE=$2 ;;
      profile) [ $# -eq 2 ] && is_name "$2" || return 1; RPROF=$2 ;;
      mode) [ $# -eq 2 ] || return 1; case "$2" in auto|user) MODE=$2 ;; *) return 1 ;; esac ;;
      ko)
        [ $# -eq 3 ] || { [ $# -eq 4 ] && [ "$4" = hub ]; } || return 1
        is_name "$2" && is_sha "$3" || return 1
        nko=$((nko + 1))
        [ "$nko" -le "$MAX_KO" ] || return 1
        KOS="$KOS$2 $3 ${4:--}$NL" ;;
      order) [ $# -eq 3 ] && is_name "$2" && is_num "$3" || return 1; ORDERS="$ORDERS$2 $3$NL" ;;
      param) [ $# -eq 4 ] && is_name "$2" && is_name "$3" && is_value "$4" || return 1; PARAMS="$PARAMS$2 $3 $4$NL" ;;
      unload) [ $# -eq 2 ] && is_name "$2" || return 1; UNLOADS="$UNLOADS$2$NL" ;;
      '') ;;
      *) return 1 ;;
    esac
  done < "$CDIR/req"
  is_num "$CORE" && [ -n "$RPROF" ]
}

# the profile of the running kernel: the row of kprofiles.tsv whose banner is /proc/version, nothing when none
kernel_profile() {
  [ -f "$PROFILES" ] || return 0
  ban=$(cat "$R/proc/version" 2>/dev/null)
  [ -n "$ban" ] || return 0
  while IFS= read -r l; do
    case "$l" in "kernel$T"*) ;; *) continue ;; esac
    rest=${l#kernel$T}
    p=${rest%%$T*}
    [ "${rest#*$T}" = "$ban" ] && is_name "$p" && { echo "$p"; return 0; }
  done < "$PROFILES"
}

# the image's hub of a profile: HUB_FILE HUB_SHA from "hub<TAB>PROFILE<TAB>API<TAB>FILE<TAB>SHA256"
hub_row() {
  HUB_FILE=; HUB_SHA=
  [ -f "$PROFILES" ] || return 1
  while IFS= read -r l; do
    case "$l" in "hub$T$1$T"*) ;; *) continue ;; esac
    rest=${l#hub$T$1$T}
    rest=${rest#*$T}
    HUB_FILE=${rest%%$T*}
    HUB_SHA=${rest#*$T}
    case "$HUB_FILE" in ''|*/*|.*) HUB_FILE=; return 1 ;; esac
    is_sha "$HUB_SHA" || { HUB_FILE=; return 1; }
    return 0
  done < "$PROFILES"
  return 1
}

# once per boot: what earlier boots left (a pending without its end, a crash trace in pstore naming a module)
guard() {
  touch "$JOURNAL" 2>/dev/null || return 0
  grep -qx "boot $BOOT" "$JOURNAL" && return 0
  prev=$(sed -n 's/^boot \([0-9a-z-]*\)$/\1/p' "$JOURNAL" | tail -n 1)
  while IFS= read -r l; do
    set -- $l
    [ "$1" = pending ] && [ $# -eq 4 ] && [ "$2" != "$BOOT" ] || continue
    grep -qE "^(ok|failed|crashed) $2 $3 $4( |\$)" "$JOURNAL" || jadd "crashed $2 $3 $4 load"
  done < "$JOURNAL"
  if [ -n "$prev" ]; then
    set +f
    pst=$(ls -d "$R"/sys/fs/pstore/console-ramoops* "$R"/sys/fs/pstore/dmesg-ramoops* 2>/dev/null)
    set -f
    for f in $pst; do
      [ -f "$f" ] && grep -qE "$CRASH" "$f" 2>/dev/null || continue
      while IFS= read -r l; do
        set -- $l
        [ "$1" = ok ] && [ $# -eq 4 ] && [ "$2" = "$prev" ] || continue
        grep -qE "^(gone|crashed) $2 $3 $4( |\$)" "$JOURNAL" && continue
        grep -qF "[$3]" "$f" && jadd "crashed $2 $3 $4 oops"
      done < "$JOURNAL"
    done
  fi
  jadd "boot $BOOT"
  # crashes in two boots since the last lift: everything out until Core is updated
  last=$(grep -nE '^(enabled|disabled) ' "$JOURNAL" | tail -n 1)
  case "$last" in *:disabled\ *) return 0 ;; esac
  from=${last%%:*}
  is_num "$from" || from=0
  boots=$(sed -n "$((from + 1)),\$p" "$JOURNAL" | sed -n 's/^crashed \([0-9a-z-]*\) .*/\1/p' | sort -u | wc -l)
  [ "$boots" -ge 2 ] && jadd "disabled $CORE"
  return 0
}

# DISABLED=1 while the last mark is "disabled N" and the asking Core is not newer than N (a newer one lifts it)
check_disabled() {
  DISABLED=0
  [ -f "$JOURNAL" ] || return 0
  last=$(grep -E '^(enabled|disabled) ' "$JOURNAL" | tail -n 1)
  case "$last" in disabled\ *) ;; *) return 0 ;; esac
  d=${last#disabled }
  is_num "$d" || d=0
  if [ "$CORE" -gt "$d" ]; then
    jadd "enabled $CORE"
    return 0
  fi
  DISABLED=1
}

blocked() { grep -qE "^crashed [^ ]+ [a-z0-9_]+ $1( |\$)" "$JOURNAL" 2>/dev/null; }

write_result() {
  [ -n "$CDIR" ] && [ -f "$CDIR/result" ] && [ ! -L "$CDIR/result" ] || return 0
  {
    echo "req $req"
    echo "status $status"
    echo "profile ${KPROF:--}"
    echo "disabled $DISABLED"
    [ -f "$STATE" ] && sed 's/^/loaded /' "$STATE"
    [ -f "$JOURNAL" ] && sed -n 's/^crashed [^ ]* \([a-z0-9_]*\) \([0-9a-f]*\) .*/blocked \1 \2/p' "$JOURNAL" | sort -u
    printf '%s' "$FAILS"
  } > "$CDIR/result" 2>/dev/null
}

answer() {
  status="$*"
  write_result
  setprop sys.lumen.kmod.done "$req $status"
}

log_since() {
  dmesg > "$STAGE/kmsg.txt" 2>/dev/null || { rm -f "$STAGE/kmsg.txt"; return 0; }
  at=$(grep -n "$MARK\$" "$STAGE/kmsg.txt" | tail -n 1 | cut -d: -f1)
  [ -n "$at" ] && sed -n "$at,\$p" "$STAGE/kmsg.txt"
  rm -f "$STAGE/kmsg.txt"
}

# the first bad line of the kernel log since the mark, as a word; nothing when clean
bad_word() {
  w=$(log_since | grep -E "$BAD" | head -n 1)
  case "$w" in
    '') ;;
    *Oops*|*'Internal error'*) echo oops ;;
    *'Unknown symbol'*) echo unknown_symbol ;;
    *disagrees*) echo disagrees ;;
    *CFI*) echo cfi ;;
    *) echo bug ;;
  esac
}

# takes out every module this transaction loaded, newest first
rollback() {
  for m in $DONE; do
    s=$(state_sha "$m")
    rmmod "$m" < /dev/null > /dev/null 2>&1
    loaded "$m" && continue
    state_del "$m"
    jadd "gone $BOOT $m $s"
  done
  DONE=
}

unstage() {
  while IFS=' ' read -r name sha hub; do
    [ -n "$sha" ] && rm -f "$STAGE/$sha.ko" "$STAGE/$sha.ko.new"
  done <<EOF
$KOS
EOF
}

do_load() {
  [ "$(cat "$R/proc/sys/kernel/modules_disabled" 2>/dev/null)" = 0 ] || { answer refused modules_disabled; return; }
  [ -n "$KPROF" ] || { answer refused no_profile; return; }
  [ "$KPROF" = "$RPROF" ] || { answer refused profile; return; }
  [ "$DISABLED" = 0 ] || { answer refused disabled; return; }
  [ -n "$KOS" ] || { answer refused request; return; }
  # every file checked and staged before the first insmod
  while IFS=' ' read -r name sha hub; do
    [ -n "$name" ] || continue
    if [ "$hub" = hub ]; then
      hub_row "$KPROF" && [ "$HUB_SHA" = "$sha" ] || { unstage; answer refused hub; return; }
      src=$ETC/$HUB_FILE
    else
      src=$CDIR/$sha.ko
    fi
    [ "$MODE" = auto ] && blocked "$sha" && { unstage; answer refused blocked; return; }
    [ -f "$src" ] || { unstage; answer refused missing; return; }
    cat "$src" > "$STAGE/$sha.ko.new" 2>/dev/null && mv -f "$STAGE/$sha.ko.new" "$STAGE/$sha.ko" \
      || { unstage; answer failed stage; return; }
    got=$(sha256sum "$STAGE/$sha.ko" 2>/dev/null | cut -d' ' -f1)
    [ "$got" = "$sha" ] || { unstage; answer refused sha; return; }
  done <<EOF
$KOS
EOF
  MARK="lumen_kmod $req"
  echo "$MARK" 2>/dev/null >> "$KMSG"
  log_since | grep -q . || { unstage; answer refused kernel_log; return; }
  DONE=
  while IFS=' ' read -r name sha hub; do
    [ -n "$name" ] || continue
    cur=$(state_sha "$name")
    if loaded "$name"; then
      [ "$cur" = "$sha" ] && continue
      if [ -z "$cur" ]; then
        rollback; unstage; answer refused taken; return
      fi
      # an update of a module this loader loaded: the old build out first
      rmmod "$name" < /dev/null > /dev/null 2>&1
      if loaded "$name"; then
        rollback; unstage; answer failed busy; return
      fi
      state_del "$name"
      jadd "gone $BOOT $name $cur"
    fi
    jadd "pending $BOOT $name $sha"
    sync                                        # a kernel that goes down now takes with it what is not on the disk, and the guard would know of nothing
    if ! insmod "$STAGE/$sha.ko" < /dev/null > /dev/null 2>&1; then
      why=$(bad_word)
      jadd "failed $BOOT $name $sha ${why:-insmod}"
      FAILS="${FAILS}failed $name $sha ${why:-insmod}$NL"
      rollback; unstage; answer failed "${why:-insmod}"; return
    fi
    DONE="$name $DONE"
    state_add "$name" "$sha"
    why=$(bad_word)
    if [ -n "$why" ]; then
      jadd "failed $BOOT $name $sha $why"
      FAILS="${FAILS}failed $name $sha $why$NL"
      rollback; unstage; answer failed "$why"; return
    fi
    jadd "ok $BOOT $name $sha"
  done <<EOF
$KOS
EOF
  # an oops a module's init left to a worker shows a moment later
  i=0
  while [ "$i" -lt "$SETTLE_STEPS" ]; do
    sleep 0.1
    i=$((i + 1))
  done
  why=$(bad_word)
  if [ -n "$why" ]; then
    for m in $DONE; do
      jadd "failed $BOOT $m $(state_sha "$m") $why"
      FAILS="${FAILS}failed $m $(state_sha "$m") $why$NL"
    done
    rollback; unstage; answer failed "$why"; return
  fi
  unstage
  while IFS=' ' read -r name num; do
    [ -n "$name" ] || continue
    o=$R/sys/kernel/lumen_port/install_order
    [ -f "$o" ] && echo "$name=$num" > "$o" 2>/dev/null
  done <<EOF
$ORDERS
EOF
  set_params || { rollback; answer failed param; return; }
  answer ok
}

# the "param" lines: a declared parameter of a module this loader loaded (Core checked the key against kmod.rows)
set_params() {
  while IFS=' ' read -r name key value; do
    [ -n "$name" ] || continue
    [ -n "$(state_sha "$name")" ] && loaded "$name" || return 1
    p=$R/sys/module/$name/parameters/$key
    [ -f "$p" ] && [ ! -L "$p" ] || return 1
    printf '%s' "$value" > "$p" 2>/dev/null || return 1
  done <<EOF
$PARAMS
EOF
  return 0
}

do_unload() {
  [ -n "$UNLOADS" ] || { answer refused request; return; }
  while IFS= read -r name; do
    [ -n "$name" ] || continue
    s=$(state_sha "$name")
    [ -n "$s" ] || continue
    if loaded "$name"; then
      rmmod "$name" < /dev/null > /dev/null 2>&1
      loaded "$name" && { answer failed busy; return; }
    fi
    state_del "$name"
    jadd "gone $BOOT $name $s"
  done <<EOF
$UNLOADS
EOF
  answer ok
}

do_param() {
  [ -n "$PARAMS" ] || { answer refused request; return; }
  set_params || { answer failed param; return; }
  answer ok
}

trim() {
  [ -f "$JOURNAL" ] || return 0
  n=$(wc -l < "$JOURNAL")
  [ "$n" -gt "$JOURNAL_LINES" ] || return 0
  m=$(grep -E '^(enabled|disabled) ' "$JOURNAL" | tail -n 1)
  {
    grep '^crashed ' "$JOURNAL" | tail -n 100
    [ -n "$m" ] && echo "$m"
    tail -n "$JOURNAL_LINES" "$JOURNAL"
  } > "$JOURNAL.new" 2>/dev/null && sync && mv -f "$JOURNAL.new" "$JOURNAL"
}

serve() {
  verb=${req%%-*}
  CDIR=; CUID=; FAILS=; KPROF=; DISABLED=0; status=
  if ! find_core; then
    setprop sys.lumen.kmod.done "$req refused caller"
    return
  fi
  parse_req || { answer refused request; return; }
  KPROF=$(kernel_profile)
  guard
  check_disabled
  case "$verb" in
    load) do_load ;;
    unload) do_unload ;;
    param) do_param ;;
    *) answer ok ;;
  esac
  trim
}

req=$(getprop sys.lumen.kmod.req)
# This request has its answer. Init started the loader only to look for a newer one, because it does not start a running oneshot
# and a request that came while this one ended would be lost (lumen_kmod.rc), or Core set the request again while it was served.
case "$(getprop sys.lumen.kmod.done)" in "$req "*) exit 0 ;; esac
BOOT=$(cat "$R/proc/sys/kernel/random/boot_id" 2>/dev/null)
case "$BOOT" in ''|*[!0-9a-f-]*) BOOT=unknown ;; esac
mkdir -p "$STAGE" "$JDIR" 2>/dev/null
# a request that came while this one ran is served at once
k=0
while valid_req "$req" && [ "$k" -lt 4 ]; do
  serve
  k=$((k + 1))
  next=$(getprop sys.lumen.kmod.req)
  [ "$next" = "$req" ] && break
  req=$next
done
exit 0
