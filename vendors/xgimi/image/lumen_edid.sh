#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen EDID bridge (/system/etc/lumen/lumen_edid.sh 0755, started by lumen_edid.rc as a root oneshot).
# The vendor HAL reads each HDMI input's EDID from /mnt/vendor/xgimiconfig/<model>/tv/<name>_<port>.bin whenever it
# writes that input's EDID index (research/devices/g0111/X50_EDID_STOCK.md); Lumen Core's hdmi_audio (lumen-core
# HdmiAudioCap) puts copies there that say LPCM 5.1 or 7.1. The app (system uid) cannot mount; it asks here:
#   sys.lumen.edid.req = "VERB-token"   VERB = stock | bind | unbind
#   sys.lumen.edid.done = "VERB-token STATUS"   STATUS = ok [N|was] | none | refused | failed
# stock   copy every stock edid*_[1-4].bin of this model to /dev/lumen_edid/stock (0640 root:system). Never while a
#         bind is up (the path then shows a copy): the stock copies of before the bind stay.
# bind    every file in /dev/lumen_edid/new (at most MAX_FILES) must be a stock name with the stock size, differ from it
#         in at most 5 bytes, none in the base block (bytes 1..128): the LPCM descriptor, the speaker allocation and a
#         checksum. Then the copies go into a tmpfs of their own (read-only, the vendor file's SELinux label), each bound
#         read-only over the real path of its vendor file. Any failure: everything unbound, "failed". A bad file:
#         nothing, "refused".
# unbind  every bind and the tmpfs away ("ok was" when there was a bind).
# The Dolby Vision target files (Lumen Core dv_black, Core API 11): the
# vendor's DV config parser (libdvpqcfg) builds the DM target from HDR_BIN/dolby_factory_0N.cfg overridden by the
# user file dolby_user_0N.txt (Tmax, Tmin, Tgamma, TPrimaries per picture mode), the names HDR/HDR.ini [dolby_level]
# gives (*dolby_user = "..."). The vendor writes the user file from its in-memory table on every DV screen size change
# (HAL setDolbyVisionTmax) and reads it back at once. Lumen puts ONE RAM layer over every user file of this model
# (a tmpfs of its own at $DVM, a plain bind per file) and never takes it away before a restart: while it is up, every
# vendor write lands in RAM, so the vendor partition never sees a value of Lumen's (an unbind could let the vendor's
# table, read from the layer, be written to the real file).
# dvstock  copy every existing user file of this model to /dev/lumen_edid/dv/stock (0640 root:system). Never while the
#          layer is up (the copies of before it stay: the real files cannot change under it).
# dvopen   the layer up and writable: made on the first call (each file a copy of what its path shows now, the vendor
#          file's SELinux label, bound over the real path), remounted read-write after that. The app then has the
#          vendor rebuild (it writes its table into the layer).
# dvsnap   copy what each layered file holds now to /dev/lumen_edid/dv/top (0640 root:system).
# dvseal   every file in /dev/lumen_edid/dv/new must be a layered name of the same size as what the layer holds now,
#          differ only in whole "Tmin = d.dddd" lines whose new value is 0.0001..0.9999 nit, end with a newline; then
#          the layer files get these bytes and the layer is remounted read-only (the vendor's next write fails, its
#          rebuild reads them). A bad file: nothing changes, "refused".
# dvstate  "ok N" = N files under the layer (0 none) and "ro" or "rw".
# A request that comes while this runs is not started twice by init (a running oneshot): the script serves the newest
# token before it exits, so the app never waits for an answer nobody computes.
# The bridge's own log: /dev/lumen_edid/log.txt (0640 root:system, at most LOG_MAX bytes): a line when a request starts
# (the app reads it as the sign that the bridge runs), one per refusal, failure and answer, and the words of any command
# that failed; the problem report carries it (lumen-report ReportCollector, helpers/lumen_edid.txt). Nothing else: no
# vendor write, no vendor call. mksh + toybox only.

# R is empty on the device (init gives services a clean environment); the host test sets it.
R=${LUMEN_EDID_ROOT:-}
D=$R/dev/lumen_edid
M=$R/mnt/lumen_edid
LIST=$D/bound.txt
LOG=$D/log.txt
LOG_MAX=32768
MAX_DIFF=5
# Lumen Core binds at most this many copies (HdmiAudioCap.MAX_FILES: 8 names x 4 inputs)
MAX_FILES=32
# tmpfs counts whole pages, one per file however small (4, 16 or 64 KiB): 4 MiB holds MAX_FILES copies at any page
# size and costs only the pages the copies use. size=64k (16 pages of 4 KiB) failed every bind of the 25 files of an X50
# Ultra or a TITAN at the 17th copy (a user report, "bind: failed").
TMPFS_OPTS=mode=0755,size=4m,nr_inodes=64
# the Dolby Vision target files: their folders in /dev/lumen_edid, the layer's tmpfs, the paths under it
DV=$D/dv
DVM=$R/mnt/lumen_dv
DVLIST=$DV/layer.txt
DV_MAX_BYTES=8192
DV_TMPFS_OPTS=mode=0755,size=512k,nr_inodes=16
# the Tmin a sealed file may hold, in 0.0001 nit: 0.0001..0.9999 (Dolby's parser takes 0.00001..2; the vendor writes %.4f)
DV_TMIN_LO=1
DV_TMIN_HI=9999

valid() {
  case "$1" in ''|*[!0-9a-z-]*) return 1 ;; esac
  [ "${#1}" -le 32 ]
}

say() {
  [ -d "$D" ] && echo "$(date '+%m-%d %H:%M:%S') $req: $*" >> "$LOG"
}

# the log: capped, readable by the app's group, and the stderr of every command (a failure in its own words)
open_log() {
  [ -d "$D" ] || return 0
  if [ -f "$LOG" ] && [ "$(wc -c < "$LOG")" -gt "$LOG_MAX" ]; then
    tail -c $((LOG_MAX / 2)) "$LOG" > "$LOG.cut" && mv -f "$LOG.cut" "$LOG"
  fi
  : >> "$LOG"
  chmod 0640 "$LOG"
  chown root:system "$LOG" 2>/dev/null
  exec 2>> "$LOG"
}

answer() {
  say "answer $1"
  setprop sys.lumen.edid.done "$req $1"
  exit 0
}

refuse() {
  say "$1"
  answer refused
}

fail() {
  say "$1"
  unbind_all
  answer failed
}

edid_name() {
  case "$1" in edid*_[1-4].bin) ;; *) return 1 ;; esac
  case "$1" in *[!a-z0-9_.]*) return 1 ;; esac
  return 0
}

unbind_all() {
  was=0
  if [ -s "$LIST" ]; then
    while IFS= read -r t; do
      [ -n "$t" ] && umount -l "$t"
      was=1
    done < "$LIST"
  fi
  rm -f "$LIST"
  grep -q " $M " "$R/proc/mounts" 2>/dev/null && { umount -l "$M"; was=1; }
  return 0
}

# ---- the Dolby Vision target files (dv* verbs): one RAM layer, never taken away before a restart

dv_up() {
  grep -q " $DVM " "$R/proc/mounts" 2>/dev/null
}

# "NAME REALPATH" for every *dolby_user line of this model's HDR.ini whose file exists
dv_files() {
  ini=$R/mnt/vendor/xgimiconfig/$model/HDR/HDR.ini
  [ -f "$ini" ] || return 0
  grep -E '^[a-z_]*dolby_user[ ]*=' "$ini" | while IFS= read -r l; do
    p=${l#*\"}
    p=${p%%\"*}
    case "$p" in /mnt/vendor/xgimiconfig/"$model"/HDR_BIN/dolby_user_0[1-9].txt) ;; *) continue ;; esac
    [ -f "$R$p" ] || continue
    t=$(readlink -f "$R$p")
    [ -n "$t" ] && [ -f "$t" ] && echo "${p##*/} $t"
  done
}

# 0 when NEW ($2) is CUR ($1) with only whole "Tmin = d.dddd" lines changed to 0.0001..0.9999, both the same size and
# line count, both ending with a newline (so read sees every line of both)
dv_tmin_only() {
  [ "$(wc -c < "$1")" -eq "$(wc -c < "$2")" ] && [ "$(wc -l < "$1")" -eq "$(wc -l < "$2")" ] || return 1
  [ -z "$(tail -c 1 "$2" | tr -d '\n')" ] && [ -z "$(tail -c 1 "$1" | tr -d '\n')" ] || return 1
  r=0
  exec 3< "$1" 4< "$2"
  while IFS= read -r a <&3; do
    IFS= read -r b <&4 || { r=1; break; }
    [ "$a" = "$b" ] && continue
    case "$a" in "Tmin = "[0-9].[0-9][0-9][0-9][0-9]) ;; *) r=1; break ;; esac
    case "$b" in "Tmin = 0."[0-9][0-9][0-9][0-9]) ;; *) r=1; break ;; esac
    v=${b#Tmin = 0.}
    v=${v#0}
    v=${v#0}
    v=${v#0}
    [ -n "$v" ] && [ "$v" -ge "$DV_TMIN_LO" ] && [ "$v" -le "$DV_TMIN_HI" ] || { r=1; break; }
  done
  exec 3<&- 4<&-
  return $r
}

# a failure: whatever is bound stays (taking it away could expose a real file to the vendor's next write); a tmpfs
# that holds no bind yet goes
dv_fail() {
  say "$1"
  [ -s "$DVLIST" ] || { dv_up && umount -l "$DVM"; }
  answer failed
}

serve_dv() {
  mkdir -p "$DV/new" || { say "mkdir $DV/new failed"; answer failed; }
  chmod 0770 "$DV" "$DV/new"
  chown root:system "$DV" 2>/dev/null
  chown system:system "$DV/new" 2>/dev/null
  case "$verb" in
    dvstock)
      if dv_up; then
        n=$(ls "$DV/stock" 2>/dev/null | wc -l)
        [ "$n" -gt 0 ] && answer "ok $n"
        answer none
      fi
      rm -rf "$DV/stock"
      mkdir -p "$DV/stock" || { say "mkdir $DV/stock failed"; answer failed; }
      chmod 0750 "$DV/stock"
      chown root:system "$DV/stock" 2>/dev/null
      dv_files > "$DV/files.txt"
      n=0
      while read -r name t; do
        s=$(wc -c < "$t")
        [ "$s" -gt 0 ] && [ "$s" -le "$DV_MAX_BYTES" ] || { say "$name: $s bytes, not taken"; continue; }
        cat "$t" > "$DV/stock/$name" || { say "copy of $name failed"; answer failed; }
        chmod 0640 "$DV/stock/$name"
        chown root:system "$DV/stock/$name" 2>/dev/null
        n=$((n + 1))
      done < "$DV/files.txt"
      [ "$n" -gt 0 ] || { say "no Dolby Vision user file of $model"; answer none; }
      answer "ok $n"
      ;;
    dvopen)
      if dv_up; then
        mount -o remount,rw "$DVM" || dv_fail "read-write remount of $DVM failed"
        answer "ok $(grep -c . "$DVLIST" 2>/dev/null)"
      fi
      [ -s "$DV/files.txt" ] && [ -n "$(ls "$DV/stock" 2>/dev/null)" ] || refuse "no stock copy of the Dolby Vision user files"
      mkdir -p "$DVM" || dv_fail "mkdir $DVM failed"
      mount -t tmpfs -o "$DV_TMPFS_OPTS" lumen_dv "$DVM" || dv_fail "tmpfs mount on $DVM failed"
      : > "$DVLIST"
      chmod 0600 "$DVLIST"
      n=0
      while read -r name t; do
        [ -f "$DV/stock/$name" ] || continue
        cat "$t" > "$DVM/$name" && chmod 0644 "$DVM/$name" || dv_fail "$name: copy into the layer failed"
        label=$(ls -Z "$t" 2>/dev/null | cut -d' ' -f1)
        case "$label" in u:object_r:*) chcon "$label" "$DVM/$name" ;; esac
        mount -o bind "$DVM/$name" "$t" || dv_fail "bind of $name over $t failed"
        echo "$name $t" >> "$DVLIST"
        n=$((n + 1))
      done < "$DV/files.txt"
      [ "$n" -gt 0 ] || dv_fail "nothing to layer"
      answer "ok $n"
      ;;
    dvsnap)
      dv_up && [ -s "$DVLIST" ] || refuse "no Dolby Vision layer"
      rm -rf "$DV/top"
      mkdir -p "$DV/top" || { say "mkdir $DV/top failed"; answer failed; }
      chmod 0750 "$DV/top"
      chown root:system "$DV/top" 2>/dev/null
      n=0
      while read -r name t; do
        cat "$DVM/$name" > "$DV/top/$name" || { say "copy of $name failed"; answer failed; }
        chmod 0640 "$DV/top/$name"
        chown root:system "$DV/top/$name" 2>/dev/null
        n=$((n + 1))
      done < "$DVLIST"
      answer "ok $n"
      ;;
    dvseal)
      dv_up && [ -s "$DVLIST" ] || refuse "no Dolby Vision layer"
      n=0
      for f in "$DV/new"/*; do
        [ -f "$f" ] || continue
        name=${f##*/}
        case "$name" in dolby_user_0[1-9].txt) ;; *) refuse "not a Dolby Vision user file: $name" ;; esac
        grep -q "^$name " "$DVLIST" || refuse "not under the layer: $name"
        dv_tmin_only "$DVM/$name" "$f" || refuse "$name: more than its Tmin lines changed, or a Tmin out of range"
        n=$((n + 1))
      done
      [ "$n" -gt 0 ] || refuse "nothing to seal"
      mount -o remount,rw "$DVM" || dv_fail "read-write remount of $DVM failed"
      for f in "$DV/new"/*; do
        cat "$f" > "$DVM/${f##*/}" || dv_fail "${f##*/}: write into the layer failed"
      done
      mount -o remount,ro "$DVM" || dv_fail "read-only remount of $DVM failed"
      answer "ok $n"
      ;;
    dvstate)
      dv_up || answer "ok 0"
      o=$(grep " $DVM " "$R/proc/mounts" | tail -n 1 | cut -d' ' -f4)
      case "$o" in ro|ro,*) m=ro ;; *) m=rw ;; esac
      answer "ok $(grep -c . "$DVLIST" 2>/dev/null) $m"
      ;;
    *)
      refuse "unknown verb $verb"
      ;;
  esac
}

# one request ($req, $verb), in a subshell: answer ends it
serve() {
  model=$(getprop ro.boot.xgimi.modelname)
  say "request (model $model)"
  case " $(getprop ro.lumen.models) " in *" ${model:-none} "*) ;; *) refuse "this image is not for model '$model'" ;; esac
  [ "$(getprop ro.lumen.cap.edid_bridge)" = yes ] || refuse "model '$model' has no EDID bridge"
  case "$verb" in dv*) serve_dv ;; esac
  TV=$R/mnt/vendor/xgimiconfig/$model/tv
  [ -d "$TV" ] || { say "no folder $TV"; answer none; }
  case "$verb" in
    stock)
      [ -s "$LIST" ] && { n=$(ls "$D/stock" 2>/dev/null | wc -l); [ "$n" -gt 0 ] && answer "ok $n"; answer none; }
      rm -rf "$D/stock"
      mkdir -p "$D/stock" || { say "mkdir $D/stock failed"; answer failed; }
      chmod 0750 "$D/stock"
      chown root:system "$D/stock" 2>/dev/null
      n=0
      for f in "$TV"/edid*_[1-4].bin; do
        [ -f "$f" ] || continue
        name=${f##*/}
        edid_name "$name" || continue
        size=$(wc -c < "$f")
        [ "$size" -ge 256 ] && [ "$size" -le 512 ] && [ $((size % 128)) -eq 0 ] || continue
        cat "$f" > "$D/stock/$name" || { say "copy of $name failed"; answer failed; }
        chmod 0640 "$D/stock/$name"
        chown root:system "$D/stock/$name" 2>/dev/null
        n=$((n + 1))
      done
      [ "$n" -gt 0 ] || { say "no EDID file in $TV"; answer none; }
      answer "ok $n"
      ;;
    bind)
      n=0
      for f in "$D/new"/*; do
        [ -f "$f" ] || continue
        name=${f##*/}
        edid_name "$name" || refuse "not an EDID file name: $name"
        s=$D/stock/$name
        [ -f "$s" ] && [ -f "$TV/$name" ] || refuse "no stock file $name"
        [ "$(wc -c < "$f")" -eq "$(wc -c < "$s")" ] || refuse "$name: not the stock size"
        # one cmp per file: the changed bytes and those of them in the base block
        set -- $(cmp -l "$s" "$f" 2>/dev/null | { c=0; b=0; while read -r off x y; do c=$((c + 1)); [ "$off" -le 128 ] && b=$((b + 1)); done; echo "$c $b"; })
        [ "$1" -le "$MAX_DIFF" ] || refuse "$name: $1 bytes changed"
        [ "$2" -eq 0 ] || refuse "$name: a change in the base block"
        n=$((n + 1))
        [ "$n" -le "$MAX_FILES" ] || refuse "more than $MAX_FILES files"
      done
      [ "$n" -gt 0 ] || refuse "nothing to bind"
      unbind_all
      mkdir -p "$M" || fail "mkdir $M failed"
      mount -t tmpfs -o "$TMPFS_OPTS" lumen_edid "$M" || fail "tmpfs mount on $M failed"
      : > "$LIST"
      for f in "$D/new"/*; do
        name=${f##*/}
        t=$(readlink -f "$TV/$name")
        [ -n "$t" ] && [ -f "$t" ] || fail "$name: no real vendor path"
        cat "$f" > "$M/$name" && chmod 0644 "$M/$name" || fail "$name: copy into the tmpfs failed"
        label=$(ls -Z "$t" 2>/dev/null | cut -d' ' -f1)
        case "$label" in u:object_r:*) chcon "$label" "$M/$name" ;; esac
      done
      mount -o remount,ro "$M" || fail "read-only remount of $M failed"
      for f in "$D/new"/*; do
        name=${f##*/}
        t=$(readlink -f "$TV/$name")
        mount -o bind,ro "$M/$name" "$t" || fail "bind of $name over $t failed"
        echo "$t" >> "$LIST"
      done
      chmod 0600 "$LIST"
      answer "ok $n"
      ;;
    unbind)
      unbind_all
      [ "$was" -eq 1 ] && answer "ok was"
      answer ok
      ;;
    *)
      refuse "unknown verb $verb"
      ;;
  esac
}

req=$(getprop sys.lumen.edid.req)
valid "$req" || exit 0
# this request has its answer: init only looks for a newer one (lumen_edid.rc)
case "$(getprop sys.lumen.edid.done)" in "$req "*) exit 0 ;; esac
open_log
while :; do
  verb=${req%%-*}
  ( serve )
  next=$(getprop sys.lumen.edid.req)
  [ "$next" != "$req" ] && valid "$next" || break
  req=$next
done
exit 0
