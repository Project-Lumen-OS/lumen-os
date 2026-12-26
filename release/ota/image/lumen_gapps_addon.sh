#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS PUBLIC images (image path /system/etc/lumen/lumen_gapps_addon.sh 0755; lumen_gapps_addon.rc runs it as an exec
# at post-fs-data, like lumen_blobs.sh: default mount namespace, before zygote-start, so PackageManager and
# SystemConfig see the add-on at their first scan). Only Lumen OS without Google (ro.lumen.gms=0) uses it.
#
# The user's own Google services add-on lives in the logical partition lumen_gapps_addon<slot> in super, made from the
# user's own MindTheGapps download (no Google file is in any Lumen OS image or release): erofs, built by the install
# for good out of a trial of Lumen OS Live (vendors/xgimi/apps/live-installer, Erofs.java). A projector that was installed from a
# computer, which is no way for these models any more, has an erofs or an ext4 one and keeps it across its updates. Both
# are accepted, with the same checks; sys.lumen.gapps_addon.fs says which one was mounted. Not in /data, so it survives factory resets; a PARTIAL VAB payload (the
# only kind that is made) keeps every partition it does not list, renamed to the target slot, so it
# survives Lumen OS updates (the same mechanism as lumen_blobs).
#   boot (the rc):
#    1. nothing on the Google edition (sys.lumen.gapps_addon=skip) or without the partition (none);
#    2. off after failed starts: when the boot rescue counter (/metadata/lumen_rescue/count of lumen_rescue.sh,
#       this start included) says this is the 3rd start of this slot in a row that has not completed, the
#       add-on stays off from now on (marker /metadata/lumen_gapps_addon/off = "<n> <slot> <ro.lumen.build_id>"),
#       so a system that fails with Google services gets one start
#       without them before the rescue at the 4th start sends it to fastbootd. The marker holds only for
#       the slot and build that failed: after a 'rescue' with another build, or on the other slot, the add-on
#       is on again. Not on an update slot that the OTA gate (lumen_ota.sh) can still roll back (libsnapshot's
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
#       hashing ~450 MB would take seconds while init waits; the install hashed each one); nothing else is
#       in it (no other file, no link / device / fifo, no directory that holds no listed file). One find lists
#       the partition and one awk compares (JUDGE), no process for a single file;
#    5. read-only overlays (lower layers only): the image's sysconfig layer /system/etc/lumen/gapps/sysconfig
#       (the Google edition's sysconfig entries for these packages) over /system/etc/sysconfig, then the
#       partition's product, system_ext/priv-app, system_ext/etc/permissions, system/app and
#       system/etc/permissions over the same /system paths (/product and /system_ext are symlinks into
#       /system here). None of them holds a lumen_blobs target, so the order of the two scripts does not
#       matter. One overlay fails -> every overlay of this run and the partition are unmounted again;
#    6. ro.com.google.gmsversion from the zip's allow-list line (MindTheGapps' gapps.rc sets it at 'on init',
#       but init parses /product/etc/init long before this mount, so the add-on does not carry that file).
#   rights (the service lumen_gapps_rights at sys.boot_completed=1, on every model with an add-on, the Play 6 too):
#       what a start with or without the add-on leaves to be put right, see "rights" below. Nobody waits for it.
#   check: steps 3 and 4 only, at /mnt/lumen_gapps_addon_check, on a running system (root;
#       the host tests of the install call it): prints 'ok: ...' (exit 0) or the problem (exit 1); no repair, no property,
#       no overlay, no marker, the block device's read-only flag untouched.
# Result: sys.lumen.gapps_addon = ok | none | skip | off | bad:<why> (allow, config, mkdir, mount, manifest, zip,
# path, missing, size, entry, overlay, slow), sys.lumen.gapps_addon.zip = the zip's sha256, sys.lumen.gapps_addon.fs =
# erofs | ext4 (with ok). The install from Lumen OS Live reads these names.
# Shared signal: sys.lumen.gapps, the one Google services property of every model's add-on reader (the Play 6's
# lumen_gapps.sh writes the same words), for whatever has to start with Google services: ok =
# mounted:<overlays>, skip (the Google edition) = builtin, any other result the same word. It is set just before
# sys.lumen.gapps_addon, so whatever waits for that one already reads the right word here.
# sys.lumen.gapps_addon.ms = the time that the run took until its result, when there is a partition: a problem report
# shows it (props.txt), as it does the line in logcat.
# Log: every boot run that finds the partition adds one line to /metadata/lumen_gapps_addon/log.txt (moved to log.old
# at 16 KiB): time, uptime, slot, build, start number of the boot rescue counter, update slot (1) or not (0),
# the result with its reason and the time the run took. The property and logcat are gone after the next
# restart; this line tells later why a start went without Google services. Nothing is written without the
# partition.
# Any failure: the system starts without Google services, never a boot loop. Writes a partition only in the one
# repair (20 bytes of the add-on's own superblock, an exact match first, read back); the only files it writes are
# the marker, the log (after the budget's last check, about 3 short processes) and the repair's marker FIX.
# Bounded: init waits for this exec, and the vendor's PWM watchdog restarts the projector when early-boot is late.
# On the Z9X the vendor's service starts at 7 to 9 s and waits 12 s for a driver that comes with early-boot, at about
# 13 s in a good start: a margin of about 7 s. On the Z9X HB that service starts only behind post-fs-data, so a
# long run moves both.
# Until December 2026 the check ran a find for each file, 68 programs in a start: 0.9 s on the arm64 models, and on the
# Z9X HB 1.9 to 2.15 s with a limit of 2 s, so there it was left to chance whether a start had Google services.
# Now it is 27 programs. BUDGET is 4 s, asked from /proc/uptime (a shell read, no process) before every step
# that can take long: each try to mount (2 s at most), the repair, the listing (2 s at most) and the overlays, which
# go through without a further question, since taking them away again takes as long. So init waits 6 s at most.
# Over it: bad:slow. Nothing is kept of that, the next start tries again. Later in the same start is too late:
# PackageManager looks at the folders once, right after zygote-start. 'check' has no budget.
TAG=lumen_gapps_addon
R=${Z9X_ROOT:-}        # empty on the projector, a folder of the test in :ota-image
MODE=${1:-boot}
ALLOW=$R/system/etc/lumen/gapps_allow.txt
CFG=$R/system/etc/lumen/gapps/sysconfig
OFF=$R/metadata/lumen_gapps_addon/off
LOG=$R/metadata/lumen_gapps_addon/log.txt
FIX=$R/metadata/lumen_gapps_addon/repair
LOGON=                 # set once a boot run found the partition: its result goes into LOG
CTX=u:object_r:system_file:s0
BUDGET=400             # centiseconds, the last moment at which the boot run begins another step (see above)
RIGHTS=$R/data/lumen/gapps_rights   # "<ro.lumen.build_id> <shared signal>": 'rights' is done with this build, and no start since then was without the add-on
PARKED=$R/data/lumen/gapps_parked   # the apps that 'rights' has switched off, one in a line
case "$MODE" in
  boot|rights) M=$R/mnt/lumen_gapps_addon ;;
  check) M=$R/mnt/lumen_gapps_addon_check ;;
  *) echo "usage: lumen_gapps_addon.sh [boot|check|rights]" >&2; exit 2 ;;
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
# result WORD: the boot run's result, the time first, then the shared signal (see the header), then this reader's own property
result() {
  case "$1" in ok) sv=mounted:$NOV ;; skip) sv=builtin ;; *) sv=$1 ;; esac
  if [ -n "$LOGON" ]; then took; setprop sys.lumen.gapps_addon.ms "$ms"; fi
  setprop sys.lumen.gapps "$sv"
  setprop sys.lumen.gapps_addon "$1"
}
fail() {
  undo
  if [ "$MODE" = check ]; then echo "$1${2:+: $2}"; exit 1; fi
  if [ -e "$RIGHTS" ]; then rm -f "$RIGHTS"; fi   # PackageManager forgets the Google apps in this start
  result "$1"
  say "$1${2:+: $2}${ms:+ ($ms ms)}"
  glog "$1${2:+: $2}"
  exit 0
}
# glog TEXT: the boot run's one line in LOG (see the header); never fails the run, never prints
glog() {
  [ -n "$LOGON" ] || return 0
  up=?; [ -z "$t0" ] || up=$((t0 / 100))
  [ -d "${LOG%/*}" ] || mkdir -p "${LOG%/*}" 2>/dev/null
  [ -z "$(find "$LOG" -size +16384c 2>/dev/null)" ] || mv -f "$LOG" "${LOG%.txt}.old" 2>/dev/null
  echo "$(date +%m%d-%H%M%S 2>/dev/null) up ${up}s $cur $bid start ${rn:-?} update ${upd:-0}: $1 ($ms ms)" 2>/dev/null >> "$LOG"
}
# ota_waits: 0 = this start is on an update slot that lumen_ota.sh can still roll back by itself (lumen_rescue.sh's
# rule): libsnapshot's indicator names the other slot (upd=1), the gate is on, no no_rollback for this slot
ota_waits() {
  [ "$upd" = 1 ] && [ "$(getprop ro.lumen.ota.gate)" != 0 ] || return 1
  nr=; read -r nr _ 2>/dev/null < "$R/metadata/lumen_ota/no_rollback"
  [ "$nr" != "$cur" ]
}
# now: centiseconds since boot in c (/proc/uptime, "12.34 ..."); c empty when that cannot be read
now() {
  c=; read -r c _ 2>/dev/null < "$R/proc/uptime"
  case "$c" in [0-9]*.[0-9][0-9]) c=${c%.*}${c#*.} ;; *) c= ;; esac
  while :; do case "$c" in 0?*) c=${c#0} ;; *) break ;; esac; done
  case "$c" in *[!0-9]*) c= ;; esac
}
# took: ms = the milliseconds of the boot run so far, ? without a clock
ms=
took() { ms=?; now; [ -z "$c" ] || [ -z "$t0" ] || ms=$(( (c - t0) * 10 )); }
# budget STEP: in the boot run, fail (bad:slow) once BUDGET is used up; nothing when the clock is unreadable
budget() {
  [ -n "$t0" ] || return 0
  now
  [ -z "$c" ] || [ $((c - t0)) -lt $BUDGET ] || fail bad:slow "$((c - t0))0 ms, at $1"
}
# ---- rights: behind a start (sys.boot_completed=1), nobody waits
# Android gives the default permissions of an image (etc/default-permissions) once for each ro.build.fingerprint, at the
# first start with it. A start without the add-on (slow, damaged, off) takes the Google apps out of PackageManager, and when
# they are back they are new apps without a permission; that first start may have been the one without them, too. On the
# Z9X HB, the Z9X and the Play 6 the fingerprint is the one of the base, so not even an update repaired it: the remote
# service of Android TV crashed for want of BLUETOOTH_CONNECT, over and over (nine projectors in the problem reports).
#   with the add-on: the lists in the add-on's own etc/default-permissions are asked again, once for each build and after
#     each start without it. As Android does it: what the user or a policy has decided stays, only what nobody has
#     decided and the app asks for is given. Apps that PARKED names are switched on again first.
#   without it: an updated Google app stays in /data as an ordinary app. Two of them cannot run without the rights of a
#     system app and crash at every start: Google Play services (its provider for all users; that crash can take
#     system_server with it) and the remote service. They are switched off and written into PARKED, each once: an app
#     that the user switches on again stays on. The same goes for Play services that somebody has installed by hand in
#     a trial of Lumen OS Live without Google. microG has the same package name, but not that provider, and is left alone.
# sys.lumen.gapps_addon.rights says what it did, for a problem report: same | given:<n> | parked:<n> | failed.
pk() { cmd package "$@" < /dev/null 2>/dev/null; }
# named PACKAGE: whether PARKED has it
named() {
  [ -e "$PARKED" ] || return 1
  while read -r x; do [ "$x" = "$1" ] && return 0; done < "$PARKED"
  return 1
}
# has LIST PACKAGE: whether the output of 'list packages' names exactly this package
has() { case "$1
" in *"package:$2
"*) return 0 ;; esac; return 1; }
# LISTS: "<package> <permission>..." for each package of the default-permissions files
LISTS='
BEGIN { RS = ">" }
/<!--/ { remark = 1 }
remark { if (/--$/) remark = 0; next }
/<exception[ \t\n]/ { app = match($0, /package="[A-Za-z0-9_.]+"/) ? substr($0, RSTART + 9, RLENGTH - 10) : ""; next }
/<\/exception$/ { app = ""; next }
/<permission[ \t\n]/ && app != "" && match($0, /name="[A-Za-z0-9_.]+"/) {
  if (!(app in all)) name[++n] = app
  all[app] = all[app] " " substr($0, RSTART + 6, RLENGTH - 7)
}
END { for (i = 1; i <= n; i++) print name[i] all[name[i]] }'
# OPEN: those permissions of "want" that the app asks for and nobody has decided, out of its dumpsys package; "!" when that said nothing
OPEN='
/permissions:$/ { asks = $1 == "requested"; next }
/^ *User [0-9]+:/ { asks = 0 }
{ key = $1; sub(/:$/, "", key) }
asks { asked[key] = 1; next }
/: granted=/ { if (/granted=true/ || /USER_SET|USER_FIXED|POLICY_FIXED|SYSTEM_FIXED/) decided[key] = 1 }
END {
  if (!NR) print "!"
  n = split(want, w, " ")
  for (i = 1; i <= n; i++) if ((w[i] in asked) && !(w[i] in decided)) print w[i]
}'
# unpark: 0 = every app of PARKED is on again (or is not there any more)
unpark() {
  [ -e "$PARKED" ] || return 0
  off=$(pk list packages -d --user 0) || return 1
  while read -r p; do has "$off" "$p" && pk default-state --user 0 "$p" > /dev/null; done < "$PARKED"
  off=$(pk list packages -d --user 0) || return 1
  while read -r p; do has "$off" "$p" && return 1; done < "$PARKED"
  say "on again: $(echo $(cat "$PARKED"))"
  rm -f "$PARKED"
}
# give: the default permissions of the add-on (its partition is M, on the Play 6 /mnt/lumen_gapps); 0 = nothing is left to do
give() {
  given=0 left=0
  set --
  for f in "$M"/product/etc/default-permissions/*.xml "$R"/mnt/lumen_gapps/etc/default-permissions/*.xml \
    "$R"/mnt/lumen_gapps/product/etc/default-permissions/*.xml; do [ -f "$f" ] && set -- "$@" "$f"; done
  [ $# -gt 0 ] || return 0
  lists=$(awk "$LISTS" "$@" 2>/dev/null)
  while read -r p want; do
    [ -n "$p" ] || continue
    for q in $(dumpsys package "$p" < /dev/null 2>/dev/null | awk -v want="$want" "$OPEN"); do
      if [ "$q" != "!" ] && pk grant --user 0 "$p" "$q" > /dev/null; then given=$((given + 1)); say "given: $p $q"
      else left=$((left + 1)); say "not given: $p $q"; fi
    done
  done <<EOF
$lists
EOF
  [ $left = 0 ]
}
# park: see above. What is switched off is asked again after 12 s, for PackageManager writes it down after 10, and a
# system_server that fell in between has forgotten it; three times at most
park() {
  for try in 1 2 3; do
    todo=
    on=$(pk list packages -3 -e --user 0 com.google.android) || return 1
    for p in com.google.android.gms com.google.android.tv.remote.service; do
      has "$on" "$p" || continue
      named "$p" && continue
      [ "$p" != com.google.android.gms ] || dumpsys package "$p" < /dev/null 2>/dev/null | awk '/SingletonComponentRouterProvider/ { found = 1 } END { exit !found }' || continue
      pk disable-user --user 0 "$p" > /dev/null
      todo="$todo $p"
    done
    [ -n "$todo" ] || return 0
    sleep 12
    off=$(pk list packages -d --user 0) again=
    for p in $todo; do
      has "$off" "$p" || { again=1; continue; }
      echo "$p" >> "$PARKED" && parked=$((parked + 1)) && say "switched off, it cannot run without the add-on: $p"
    done
    [ -n "$again" ] || return 0
  done
  return 1
}
if [ "$MODE" = rights ]; then
  word=$(getprop sys.lumen.gapps)
  case "$word" in ''|builtin) exit 0 ;; esac    # Google is a part of the image
  mkdir -p "${RIGHTS%/*}" 2>/dev/null
  this="$(getprop ro.lumen.build_id) $word"
  was=; read -r was 2>/dev/null < "$RIGHTS"
  did=same parked=0
  case "$word" in
    mounted:*)
      if ! unpark; then did=failed
      elif [ "$was" != "$this" ]; then if give; then did=given:$given; else did=failed; fi; fi ;;
    *)
      rm -f "$RIGHTS"   # the reader of the Play 6 does not do it
      if ! park; then did=failed; elif [ $parked -gt 0 ]; then did=parked:$parked; fi ;;
  esac
  case "$did" in given:*) echo "$this" 2>/dev/null > "$RIGHTS" ;; esac
  setprop sys.lumen.gapps_addon.rights "$did"
  exit 0
fi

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
MOUNTED=1
# mnt: erofs (the install from Lumen OS Live), then ext4 (a partition that a computer filled, see the header);
# 0 = mounted, fs says which
mnt() {
  for try in "erofs ,context=$CTX" "erofs " "ext4 ,context=$CTX"; do
    budget mount
    fs=${try%% *}
    timeout 2 mount -t "$fs" -o "ro,nosuid,nodev${try#* }" "$dev" "$M" 2>/dev/null && return 0
  done
  return 1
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

# JUDGE: whether the partition is exactly one zip of the allow-list. Its input is the listing, a line "<type and mode>
# <size> <path>" for each entry and "whole" behind the last one, then the allow-list (part 2), then MANIFEST (part 3).
# It says "ok <files> <sha256 of the zip> <name of the zip> <gmsversion>" or "bad:<why> <what>". awk alone, for the
# grep and sed of toybox 0.8 crash now and then.
JUDGE='
function bad(why, what) { print "bad:" why, what; done = 1; exit }
part == 1 && $0 == "whole" { whole = 1; next }
part == 1 {
  type = substr($1, 1, 1); size = $2; path = $0
  sub(/^[^ ]+ +[^ ]+ /, "", path)
  is[path] = type; long[path] = size
  if (type == "-") files++
  else if (type == "d") dirs[path] = 1
  else if (odd == "") odd = path
  next
}
!asked {   # before MANIFEST is opened
  asked = 1
  if (!whole) bad("entry", "it cannot be listed")
  if (is["MANIFEST"] != "-") bad("manifest", "no MANIFEST")
  if (long["MANIFEST"] + 0 > 16384) bad("manifest", "MANIFEST larger than 16 KiB")
}
part == 2 && $1 ~ /^zip=/ { block = substr($1, 5); if (!(block in head)) head[block] = $0; next }
part == 2 { if (block != "" && NF == 3 && $1 !~ /^#/) want[block, ++wants[block]] = $1 " " $2 " " $3; next }
/^zip=/ { zips++; zip = $0; next }
/^#/ || NF == 0 || $1 ~ /^zip=/ { next }
{ have[++haves] = NF == 3 ? $1 " " $2 " " $3 : "BAD" }
END {
  if (done) exit
  if (!asked) bad("allow", "it cannot be read")
  if (zips != 1) bad("manifest", "not exactly one zip= line")
  split(zip, f, " "); z = substr(f[1], 5)
  if (length(z) != 64 || z ~ /[^0-9a-f]/ || zip !~ /^zip=[0-9a-f]+ /) bad("manifest", "bad zip= line")
  if (!(z in head)) bad("zip", substr(z, 1, 16) "... is not in gapps_allow.txt")
  n = wants[z] + 0
  same = n > 0 && haves == n
  for (i = 1; i <= n && same; i++) same = have[i] == want[z, i]
  if (!same) bad("manifest", "file lines differ from gapps_allow.txt")
  for (i = 1; i <= n; i++) {
    split(want[z, i], f, " "); size = f[2]; path = f[3]
    if (path ~ /^\// || path ~ /\/$/ || path ~ /\/\// || path ~ /\.\./) bad("path", path)
    if (path !~ /^(product|system_ext\/priv-app|system_ext\/etc\/permissions|system\/app|system\/etc\/permissions)\/./) bad("path", path)
    if (size ~ /[^0-9]/) bad("manifest", "size of " path)
    if (is[path] != "-") bad("missing", path)
    if (long[path] "" != size "") bad("size", path)
    while (sub(/\/[^\/]*$/, "", path)) holds[path] = 1
  }
  if (odd != "") bad("entry", odd)
  if (files != n + 1) bad("entry", files " files, expected " (n + 1) " (the listed ones and MANIFEST)")
  for (path in dirs) if (!(path in holds) && path != "lost+found") bad("entry", "directories differ from the listed files: " path)
  gms = ""
  if (match(head[z], / gmsversion=[0-9A-Za-z_.-]* /)) gms = substr(head[z], RSTART + 12, RLENGTH - 13)
  split(head[z], f, " ")
  print "ok", n, z, f[2], gms
}'
budget check
said=$({ timeout 2 find "$M" -mindepth 1 -printf '%M %s %P\n' 2>/dev/null && echo whole; } |
  awk "$JUDGE" part=1 - part=2 "$ALLOW" part=3 "$M/MANIFEST" 2>/dev/null)
case "$said" in
  "ok "*) set -f; set -- $said; set +f; n=$2 z=$3 zn=$4 gv=$5 ;;
  bad:*) fail "${said%% *}" "${said#* }" ;;
  *) fail bad:manifest "it cannot be compared" ;;
esac

if [ "$MODE" = check ]; then
  undo
  echo "ok: $n files of $zn ($fs)"
  exit 0
fi

# ov LOWER TARGET: LOWER over the /system path TARGET, read-only, TARGET itself as the bottom layer
ov() {
  [ -d "$1" ] || return 0
  [ -d "$R$2" ] || fail bad:overlay "no $2"
  mount -t overlay overlay -o "ro,lowerdir=$1:$R$2" "$R$2" 2>/dev/null || fail bad:overlay "$2"
  ON="$R$2 $ON"
  NOV=$((NOV + 1))
}
budget overlays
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
say "ok: $n files of $zn (gmsversion $gv, $fs${REP:+, $REP}) ($ms ms)"
glog "ok: $n files ($fs${REP:+, $REP})"
exit 0
