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
# Ultra or a TITAN at the 17th copy (LR-DSYG5C, "bind: failed").
TMPFS_OPTS=mode=0755,size=4m,nr_inodes=64
MODELS=" G0111 G0100 H0061 H0062 H0063 G0155 G0170 G0171 G0169 G0114 G0115 G0124 G0125 G0104 G0109 G0110 "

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

# one request ($req, $verb), in a subshell: answer ends it
serve() {
  model=$(getprop ro.boot.xgimi.modelname)
  say "request (model $model)"
  case "$MODELS" in *" $model "*) ;; *) refuse "model '$model' has no EDID bridge" ;; esac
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
open_log
while :; do
  verb=${req%%-*}
  ( serve )
  next=$(getprop sys.lumen.edid.req)
  [ "$next" != "$req" ] && valid "$next" || break
  req=$next
done
exit 0
