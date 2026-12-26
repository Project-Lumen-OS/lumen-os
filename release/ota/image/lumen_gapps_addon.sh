#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS PUBLIC images (image path /system/etc/lumen/lumen_gapps_addon.sh 0755; lumen_gapps_addon.rc runs it as an exec
# at post-fs-data, like lumen_blobs.sh: default mount namespace, before zygote-start, so PackageManager and
# SystemConfig see the add-on at their first scan). Only Lumen OS without Google (ro.lumen.gms=0) uses it.
#
# The user's own Google services add-on lives in the logical partition lumen_gapps_addon<slot> in super, made from the
# user's own MindTheGapps download (no Google file is in any Lumen OS image or release): erofs built on the
# computer by the installer's one-pass install (--gapps-zip) and flashed in fastbootd, or ext4 filled on the
# projector by 'gapps --zip FILE' (installer/lib/gapps_fill.sh; also every partition made before erofs). Both
# are accepted, with the same checks; sys.lumen.gapps_addon.fs says which one was mounted. Not in /data, so it survives factory resets; a PARTIAL VAB payload (the only
# kind make_ota.py builds) keeps every partition it does not list, renamed to the target slot, so it
# survives Lumen OS updates (the same mechanism as lumen_blobs).
#   boot (the rc):
#    1. nothing on the Google edition (sys.lumen.gapps_addon=skip) or without the partition (none);
#    2. off after failed starts: when the boot rescue counter (/metadata/lumen_rescue/count of lumen_rescue.sh,
#       this start included) says this is the 3rd start of this slot in a row that has not completed, the
#       add-on stays off from now on (marker /metadata/lumen_gapps_addon/off = "<n> <slot> <ro.lumen.build_id>",
#       removed by the installer's 'gapps'), so a system that fails with Google services gets one start
#       without them before the rescue at the 4th start sends it to fastbootd. The marker holds only for
#       the slot and build that failed: after a 'rescue' with another build, or on the other slot, the add-on
#       is on again. Not on an update slot that the OTA gate (lumen_ota_v1.sh) can still roll back (libsnapshot's
#       indicator /metadata/ota/snapshot-boot names the other slot, ro.lumen.ota.gate is not 0, no no_rollback
#       record for this slot; the same rule as lumen_rescue.sh): there the gate decides, it rolls back at its
#       4th attempt to the old slot with its Google services, and a third start that completes keeps them on
#       the new build too (before, that third start wrote the marker, and the updated system went on without
#       Google services for good after one rough first start);
#    3. the block device read-only, then the partition mounted read-only at /mnt/lumen_gapps_addon: erofs with
#       context=system_file, erofs without it (the image carries the same label on every inode), then ext4
#       with context=system_file (every file labelled system_file as MindTheGapps' own installer does);
#       nosuid, nodev; exec stays allowed: APKs keep native code that is mapped straight from the APK. The
#       kernel refuses the wrong type at once by its magic number, so the extra tries cost nothing. When every
#       try fails, the one repair (sbfix below) may rewrite 20 bytes of the add-on's own erofs superblock, once
#       per unit, and the mount is tried again;
#    4. checked against /system/etc/lumen/gapps_allow.txt: MANIFEST names one allow-listed zip and its file
#       lines are exactly that zip's lines; each file is there, a regular file of its size (metadata only:
#       hashing ~450 MB would take seconds while init waits; the installer hashed each one); nothing else is
#       in it (no other file, no link / device / fifo, no directory that holds no listed file);
#    5. read-only overlays (lower layers only): the image's sysconfig layer /system/etc/lumen/gapps/sysconfig
#       (the Google edition's sysconfig entries for these packages) over /system/etc/sysconfig, then the
#       partition's product, system_ext/priv-app, system_ext/etc/permissions, system/app and
#       system/etc/permissions over the same /system paths (/product and /system_ext are symlinks into
#       /system here). None of them holds a lumen_blobs target, so the order of the two scripts does not
#       matter. One overlay fails -> every overlay of this run and the partition are unmounted again;
#    6. ro.com.google.gmsversion from the zip's allow-list line (MindTheGapps' gapps.rc sets it at 'on init',
#       but init parses /product/etc/init long before this mount, so the add-on does not carry that file).
#   check: steps 3 and 4 only, at /mnt/lumen_gapps_addon_check, on a running system (the installer, adb root, right
#       after filling the partition): prints 'ok: ...' (exit 0) or the problem (exit 1); no repair, no property,
#       no overlay, no marker, the block device's read-only flag untouched.
# Result: sys.lumen.gapps_addon = ok | none | skip | off | bad:<why> (allow, config, mkdir, mount, manifest, zip,
# path, missing, size, entry, overlay, slow), sys.lumen.gapps_addon.zip = the zip's sha256, sys.lumen.gapps_addon.fs =
# erofs | ext4 (with ok). The installers and the install from Lumen OS Live read these names.
# Shared signal: sys.lumen.gapps, the one Google services property of every model's add-on reader (the Play 6's
# lumen_gapps.sh writes the same words), for whatever has to start with Google services: ok =
# mounted:<overlays>, skip (the Google edition) = builtin, any other result the same word. It is set just before
# sys.lumen.gapps_addon, so whatever waits for that one already reads the right word here.
# Log: every boot run that finds the partition adds one line to /metadata/lumen_gapps_addon/log.txt (moved to log.old
# at 16 KiB): time, uptime, slot, build, start number of the boot rescue counter, update slot (1) or not (0),
# the result with its reason and the time the run took. The property and logcat are gone after the next
# restart; this line tells later why a start went without Google services. Nothing is written without the
# partition. The installer's 'gapps' removes the directory with the marker, and the log with it.
# The installer reads the next line from the image (dump.erofs) before it builds an erofs add-on: keep it.
# lumen-gapps-fs: erofs ext4
# Any failure: the system starts without Google services, never a boot loop. Writes a partition only in the one
# repair (20 bytes of the add-on's own superblock, an exact match first, read back); the only files it writes are
# the marker, the log (after the budget's last check, about 3 short processes) and the repair's marker FIX.
# Bounded (init waits for this exec and the vendor PWM watchdog reboots
# when early-boot is late, margin ~7 s): it reads only the partition's metadata (about 60 entries, one stat
# per listed file), the overlay mounts only look up directories: about 68 short processes, 0.9 s on the arm64
# models and 1.9 to 2.15 s on the Z9X HB.
# One time budget for the whole boot run, BUDGET (4 s; it was 2 s, which the Z9X HB met by chance: a start had
# Google services or not), checked from /proc/uptime (a shell read, no process) before the mount, before every find
# and before every overlay: over it, bad:slow. A tree listing has a timeout of 1 s, so with a mounted partition the
# worst case is about 5 s (a refused type returns at once, each try to mount has its own 2 s). 'check' has no budget.
TAG=lumen_gapps_addon
R=${Z9X_ROOT:-}        # empty on the projector; tools/ota/test/gapps.sh points it at a temp dir
MODE=${1:-boot}
ALLOW=$R/system/etc/lumen/gapps_allow.txt
CFG=$R/system/etc/lumen/gapps/sysconfig
OFF=$R/metadata/lumen_gapps_addon/off
LOG=$R/metadata/lumen_gapps_addon/log.txt
FIX=$R/metadata/lumen_gapps_addon/repair
LOGON=                 # set once a boot run found the partition: its result goes into LOG
CTX=u:object_r:system_file:s0
BUDGET=400             # centiseconds for the whole boot run (see above)
case "$MODE" in
  boot) M=$R/mnt/lumen_gapps_addon ;;
  check) M=$R/mnt/lumen_gapps_addon_check ;;
  *) echo "usage: lumen_gapps_addon.sh [boot|check]" >&2; exit 2 ;;
esac
ON=                    # overlay targets mounted by this run, newest first
NOV=0                  # how many of them
MOUNTED=

say() { log -t "$TAG" "$*"; }
# undo: all or nothing, the overlays of this run (newest first), then the partition
undo() {
  for t in $ON; do umount "$t" 2>/dev/null || say "cannot unmount $t"; done
  ON=
  if [ -n "$MOUNTED" ]; then umount "$M" 2>/dev/null; MOUNTED=; fi
}
# parents: file lines on stdin, every directory that holds a listed file (at every level) on stdout
parents() {
  while read -r h s p; do
    d=$p
    while :; do
      case "$d" in */*) d=${d%/*}; echo "$d" ;; *) break ;; esac
    done
  done
}
# result WORD: the boot run's result, the shared signal first (see the header), then this reader's own property
result() {
  case "$1" in ok) sv=mounted:$NOV ;; skip) sv=builtin ;; *) sv=$1 ;; esac
  setprop sys.lumen.gapps "$sv"
  setprop sys.lumen.gapps_addon "$1"
}
fail() {
  undo
  if [ "$MODE" = check ]; then echo "$1${2:+: $2}"; exit 1; fi
  result "$1"
  say "$1${2:+: $2}"
  glog "$1${2:+: $2}"
  exit 0
}
# glog TEXT: the boot run's one line in LOG (see the header); never fails the run, never prints
glog() {
  [ -n "$LOGON" ] || return 0
  ms=?; now; [ -z "$c" ] || [ -z "$t0" ] || ms=$(( (c - t0) * 10 ))
  up=?; [ -z "$t0" ] || up=$((t0 / 100))
  [ -d "${LOG%/*}" ] || mkdir -p "${LOG%/*}" 2>/dev/null
  [ -z "$(find "$LOG" -size +16384c 2>/dev/null)" ] || mv -f "$LOG" "${LOG%.txt}.old" 2>/dev/null
  echo "$(date +%m%d-%H%M%S 2>/dev/null) up ${up}s $cur $bid start ${rn:-?} update ${upd:-0}: $1 ($ms ms)" 2>/dev/null >> "$LOG"
}
# ota_waits: 0 = this start is on an update slot that lumen_ota_v1.sh can still roll back by itself (lumen_rescue.sh's
# rule): libsnapshot's indicator names the other slot (upd=1), the gate is on, no no_rollback for this slot
ota_waits() {
  [ "$upd" = 1 ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 1
  nr=; read -r nr _ 2>/dev/null < "$R/metadata/lumen_ota_v1/no_rollback"
  [ "$nr" != "$cur" ]
}
# now: centiseconds since boot in c (/proc/uptime, "12.34 ..."); c empty when that cannot be read
now() {
  c=; read -r c _ 2>/dev/null < "$R/proc/uptime"
  case "$c" in [0-9]*.[0-9][0-9]) c=${c%.*}${c#*.} ;; *) c= ;; esac
  while :; do case "$c" in 0?*) c=${c#0} ;; *) break ;; esac; done
  case "$c" in *[!0-9]*) c= ;; esac
}
# budget STEP: in the boot run, fail (bad:slow) once BUDGET is used up; nothing when the clock is unreadable
budget() {
  [ -n "$t0" ] || return 0
  now
  [ -z "$c" ] || [ $((c - t0)) -lt $BUDGET ] || fail bad:slow "$((c - t0))0 ms, at $1"
}
t0=
if [ "$MODE" = boot ]; then now; t0=$c; fi

cur=$(getprop ro.boot.slot_suffix)
name=lumen_gapps_addon$cur
dev=$R/dev/block/mapper/$name
old=$R/dev/block/mapper/z9x_gapps$cur   # lumen-compat(3.0): an installer before the rename made the add-on partition under this name; it keeps it across updates
if ! { [ -b "$dev" ] || { [ -n "$R" ] && [ -d "$dev" ]; }; } && { [ -b "$old" ] || { [ -n "$R" ] && [ -d "$old" ]; }; }; then
  name=${old##*/}; dev=$old
fi
if [ "$MODE" = boot ]; then
  [ "$(getprop sys.lumen.gapps_addon)" = ok ] && exit 0
  [ "$(getprop ro.lumen.gms)" = 0 ] || fail skip "not Lumen OS without Google"
fi
case "$cur" in _a|_b) ;; *) fail none "no slot suffix" ;; esac
# (the host test's partition is a directory that its mount stub copies)
[ -b "$dev" ] || { [ -n "$R" ] && [ -d "$dev" ]; } || fail none "no $name"
if [ "$MODE" = boot ]; then
  bid=$(getprop ro.lumen.build_id)
  LOGON=1
  upd=0; src=; read -r src _ 2>/dev/null < "$R/metadata/ota/snapshot-boot"
  [ -z "$src" ] || [ "$src" = "$cur" ] || upd=1
  if [ -e "$OFF" ]; then
    os=; ob=
    read -r _ os ob 2>/dev/null < "$OFF"
    if [ "$os" = "$cur" ] && [ "$ob" = "$bid" ]; then
      fail off "turned off after failed starts of $cur $bid ($OFF; the installer's 'gapps' turns it on again)"
    fi
    say "ignoring $OFF (${os:-?} ${ob:-?}): another slot or build"
  fi
  rn=; s=
  read -r rn s 2>/dev/null < "$R/metadata/lumen_rescue/count"
  case "$rn" in ''|*[!0-9]*) rn=0 ;; esac
  if [ "$s" = "$cur" ] && [ "$rn" -ge 3 ]; then
    if ota_waits; then
      say "start $rn of $cur in a row without a completed boot, on an update slot: Google services stay on (the OTA gate rolls the update back by itself)"
    else
      mkdir -p "${OFF%/*}" 2>/dev/null
      echo "$rn $cur $bid" 2>/dev/null > "$OFF" || say "cannot write $OFF"
      fail off "start $rn of $cur in a row without a completed boot: from now on without Google services on $cur $bid"
    fi
  fi
fi
[ -f "$ALLOW" ] || fail bad:allow "no $ALLOW"
[ -f "$CFG/lumen-gapps-addon.xml" ] || fail bad:config "no $CFG/lumen-gapps-addon.xml"

mkdir -p "$M" || fail bad:mkdir "$M"
if [ "$MODE" = boot ]; then blockdev --setro "$dev" 2>/dev/null || say "cannot set $dev read-only"; fi
budget mount
MOUNTED=1
# mnt: erofs (the one-pass install and the install from Lumen OS Live), then ext4 (the 'gapps' fill and every partition
# made before erofs); 0 = mounted, fs says which
mnt() {
  if timeout 2 mount -t erofs -o ro,nosuid,nodev,context=$CTX "$dev" "$M" 2>/dev/null; then fs=erofs
  elif timeout 2 mount -t erofs -o ro,nosuid,nodev "$dev" "$M" 2>/dev/null; then fs=erofs
  elif timeout 2 mount -t ext4 -o ro,nosuid,nodev,context=$CTX "$dev" "$M" 2>/dev/null; then fs=ext4
  else return 1; fi
}
# The one repair (header, step 3). The install from Lumen OS Live built the add-on between the rename of its erofs
# volume name to the 17-byte lumen_gapps_addon and the fix: the name ran over the
# 16-byte volume_name into feature_incompat (0x6e), which every stock kernel refuses ("unidentified incompatible
# feature"): bad:mount at every start, although every file is right, and an update keeps the partition as it is.
# Only when the partition's first 4 KiB are exactly what that writer wrote (sbwhy: nothing before the superblock,
# the writer's fixed fields, checksum and compat features 0 (no superblock checksum to keep), the old name and 0x6e,
# the rest zero, its block count within the partition, the root inode with the add-on's label), the 20 bytes at 1088
# become what the fixed writer writes there: the head is then byte for byte the fixed writer's
# (test/gapps_heads, which the writer's own host test reads as the kernels do). Once per unit: the marker
# FIX is written before the write (try) and after the read-back (done, or fail), and with it the damage is never
# written again. Never in 'check'. Anything else: no write, bad:mount as before, the reason in the log line
# (repair:refused <why>). No record of the image's sha256 is kept on the unit (the install from Lumen OS Live checks
# it only while it writes the partition), so nothing else has to learn the new bytes.
Z8=00000000
GSB_OLD=6c756d656e5f67617070735f6164646f6e000000   # volume_name lumen_gapps_addo, feature_incompat 0x6e
GSB_NEW=6c756d656e5f6761707073000000000000000000   # volume_name lumen_gapps and 5 NULs, feature_incompat 0
# the root inode (nid 36, 84 bytes): compact, flat, 11 xattr slots, a directory 0755, link count and size and data
# block free, inode 1, uid and gid 0, one inline xattr security.selinux = u:object_r:system_file:s0
GSB_ROOT=00000b00ed41????????????$Z8????????01000000$Z8$Z8$Z8$Z8${Z8}07061a0073656c696e7578753a6f626a6563745f723a73797374656d5f66696c653a733000000000
hd=$dev; if [ -n "$R" ] && [ -d "$dev" ]; then hd=$dev.head; fi   # the host test's partition: a directory and its head
# hx OFFSET COUNT: COUNT bytes of the partition from OFFSET, as hex
hx() { dd if="$hd" bs=1 skip="$1" count="$2" 2>/dev/null | od -An -v -tx1 | tr -d ' \n'; }
# sbwhy VOL: one word for what in the first 4 KiB of the partition differs from the add-on of that writer with the 20
# bytes VOL at 1088; nothing when they are exactly that
sbwhy() {
  [ -z "$(hx 0 1024 | tr -d 0)" ] || { echo boot-area; return; }
  s=$(hx 1024 128)
  p=e2e1f5e0;                          case "$s" in $p*) ;; *) echo magic; return ;; esac
  p=$p$Z8$Z8;                          case "$s" in $p*) ;; *) echo checksum; return ;; esac
  p=${p}0c002400;                      case "$s" in $p*) ;; *) echo layout; return ;; esac
  p=$p????000000000000;                case "$s" in $p*) ;; *) echo inodes; return ;; esac
  p=${p}80075c4900000000$Z8;           case "$s" in $p*) ;; *) echo time; return ;; esac
  p=$p????????$Z8$Z8$Z8$Z8$Z8$Z8;      case "$s" in $p*) ;; *) echo uuid; return ;; esac
  p=$p$1;                              case "$s" in $p*) ;; *) echo mark; return ;; esac
  p=$p$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8$Z8; case "$s" in $p) ;; *) echo tail; return ;; esac
  case "$(hx 1152 84)" in $GSB_ROOT) ;; *) echo root; return ;; esac
  b=$(dd if="$hd" bs=1 skip=1060 count=4 2>/dev/null | od -An -tu4 | tr -d ' \n')
  n=$(blockdev --getsz "$dev" 2>/dev/null)
  case "$b.$n" in *[!0-9.]*|.*|*.) echo size; return ;; esac
  [ "$b" -ge 2 ] && [ $((b * 8)) -le "$n" ] || echo size
}
REP=                   # what the repair did, for the result's log line
sbfix() {
  [ "$MODE" = boot ] || return 1
  budget repair
  why=$(sbwhy "$GSB_OLD")
  if [ -z "$why" ] && [ -e "$FIX" ]; then fw=; read -r fw _ 2>/dev/null < "$FIX"; why="tried-before:${fw:-?}"; fi
  [ -z "$why" ] || { REP="repair:refused $why"; say "$REP"; return 1; }
  blockdev --setrw "$dev" 2>/dev/null || { REP="repair:refused read-only"; say "$REP"; return 1; }
  mkdir -p "${FIX%/*}" 2>/dev/null
  echo "try $cur $bid" 2>/dev/null > "$FIX" || {
    blockdev --setro "$dev" 2>/dev/null; REP="repair:refused marker"; say "$REP"; return 1; }
  printf 'lumen_gapps\000\000\000\000\000\000\000\000\000' | dd of="$hd" bs=1 seek=1088 count=20 conv=notrunc,fsync 2>/dev/null
  wr=$?
  blockdev --setro "$dev" 2>/dev/null || say "cannot set $dev read-only"
  blockdev --flushbufs "$dev" 2>/dev/null
  if [ "$wr" = 0 ]; then why=$(sbwhy "$GSB_NEW"); else why=write; fi
  if [ -n "$why" ]; then
    echo "fail $cur $bid $why" 2>/dev/null > "$FIX"
    REP="repair:failed $why"; say "$REP"; return 1
  fi
  echo "done $cur $bid" 2>/dev/null > "$FIX"
  REP=repair:done; say "repair:done: $dev (the erofs volume name over feature_incompat, now as the fixed writer writes it)"
}
mnt || { sbfix && mnt; } || fail bad:mount "$dev${REP:+ ($REP)}"

mf=$M/MANIFEST
[ -f "$mf" ] && [ ! -L "$mf" ] || fail bad:manifest "no MANIFEST"
budget MANIFEST
[ -z "$(timeout 1 find "$mf" -size +16384c 2>/dev/null)" ] || fail bad:manifest "MANIFEST larger than 16 KiB"
[ "$(grep -c '^zip=' "$mf")" = 1 ] || fail bad:manifest "not exactly one zip= line"
z=$(sed -n 's/^zip=\([0-9a-f]\{64\}\) .*/\1/p' "$mf")
[ -n "$z" ] || fail bad:manifest "bad zip= line"
zl=$(grep "^zip=$z " "$ALLOW" | head -n 1)
[ -n "$zl" ] || fail bad:zip "$(echo "$z" | cut -c1-16)... is not in gapps_allow.txt"
zn=$(echo "$zl" | cut -d' ' -f2)
gv=$(echo "$zl" | sed -n 's/.* gmsversion=\([0-9A-Za-z_.-]*\) .*/\1/p')
want=$(awk -v z="zip=$z" '$1 ~ /^zip=/ { on = ($1 == z); next } on && NF == 3 && $1 !~ /^#/ { print $1, $2, $3 }' "$ALLOW")
have=$(awk '/^#/ || NF == 0 || $1 ~ /^zip=/ { next } { if (NF == 3) print $1, $2, $3; else print "BAD", NR }' "$mf")
[ -n "$want" ] && [ "$have" = "$want" ] || fail bad:manifest "file lines differ from gapps_allow.txt"

n=0
while read -r h s p; do
  case "$p" in ''|/*|*/|*//*|*..*) fail bad:path "$p" ;; esac
  case "$p" in
    product/?*|system_ext/priv-app/?*|system_ext/etc/permissions/?*|system/app/?*|system/etc/permissions/?*) ;;
    *) fail bad:path "$p" ;;
  esac
  case "$s" in ''|*[!0-9]*) fail bad:manifest "size of $p" ;; esac
  [ -f "$M/$p" ] && [ ! -L "$M/$p" ] || fail bad:missing "$p"
  budget "$p"
  [ -n "$(find "$M/$p" -type f -size "${s}c" 2>/dev/null)" ] || fail bad:size "$p"
  n=$((n + 1))
done <<EOF
$want
EOF
budget tree
odd=$(timeout 1 find "$M" ! -type d ! -type f 2>/dev/null | head -n 1)
[ -z "$odd" ] || fail bad:entry "${odd#"$M"/}"
budget tree
nf=$(timeout 1 find "$M" -type f 2>/dev/null | wc -l | tr -d ' ')
[ "$nf" = $((n + 1)) ] || fail bad:entry "$nf files, expected $((n + 1)) (the listed ones and MANIFEST)"
dw=$(echo "$want" | parents | sort -u)
budget tree
dh=$(timeout 1 find "$M" -mindepth 1 -type d ! -path "$M/lost+found" 2>/dev/null | sed "s|^$M/||" | sort -u)
[ "$dh" = "$dw" ] || fail bad:entry "directories differ from the listed files"

if [ "$MODE" = check ]; then
  undo
  echo "ok: $n files of $zn ($fs)"
  exit 0
fi

# ov LOWER TARGET: LOWER over the /system path TARGET, read-only, TARGET itself as the bottom layer
ov() {
  [ -d "$1" ] || return 0
  [ -d "$R$2" ] || fail bad:overlay "no $2"
  budget "overlay $2"
  mount -t overlay overlay -o "ro,lowerdir=$1:$R$2" "$R$2" 2>/dev/null || fail bad:overlay "$2"
  ON="$R$2 $ON"
  NOV=$((NOV + 1))
}
ov "$CFG" /system/etc/sysconfig
ov "$M/product" /system/product
ov "$M/system_ext/priv-app" /system/system_ext/priv-app
ov "$M/system_ext/etc/permissions" /system/system_ext/etc/permissions
ov "$M/system/app" /system/app
ov "$M/system/etc/permissions" /system/etc/permissions
if [ -n "$gv" ]; then setprop ro.com.google.gmsversion "$gv" 2>/dev/null || say "ro.com.google.gmsversion not set"; fi
setprop sys.lumen.gapps_addon.zip "$z"
setprop sys.lumen.gapps_addon.fs "$fs"
result ok
say "ok: $n files of $zn (gmsversion $gv, $fs${REP:+, $REP})"
glog "ok: $n files ($fs${REP:+, $REP})"
exit 0
