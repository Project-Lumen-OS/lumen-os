#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS: the state a unit saved under a name of an image before the round 2 rename (tools/rename/README.md
# "Compatibility") moves to its name by function once, at the first start of a new build. Image path
# /system/etc/lumen/lumen_migrate.sh (0755 root:root), run only by /system/etc/init/lumen_migrate.rc as root
# (u:r:su:s0) at post-fs-data: init.rc's own post-fs-data action has loaded the persistent properties by then
# (load_persist_props waits for them), and every reader of these values runs later (the first-start language
# rule at load_bpf_programs, the apps, the services). The /metadata state of the boot rescue is read earlier
# ('on init'): that script moves its own folder first.
#
# The names come from the one table of old names, /system/etc/lumen/legacy_names.tsv (written by
# tools/kt/kt rename compat from the compat rows of tools/rename/names.tsv): KIND OLD NEW HOW, rows with HOW migrate:
#   prop  a persistent property: a value under OLD becomes the value of NEW, OLD is emptied. A value under OLD is
#         always the newest one: only an image before the rename writes it (the first update, or a rollback to such
#         an image and an update again), so it wins over NEW (which may only be the image's build.prop default).
#   path  a folder or file in /data or /metadata: moved to NEW; when NEW is there already, each entry of OLD that NEW
#         lacks moves into it, then OLD goes.
# marker rows (the one-time resets of /data/system) are not moved: lumen_first_boot.rc makes the new marker next to the
# old one, which an older image still needs after a rollback. prefs rows are the apps' own (org.lumen.system.LegacyPrefs).
#
# What an image has no more leaves no state behind: the folder of the 4K interface start, which was never on, and up to
# 40 MB of the boot logger, which only the image of the Z9X has. A problem report would show the old log as the last start.
#
# Once per build: persist.lumen.migrated holds the build id it last ran for (a rollback to an older image and an update
# again is a new build id: it runs again). Writes only these names and that one property; no HAL call.
# Log: logcat tag lumen_migrate, one line per moved name.

R=${LUMEN_ROOT:-}      # empty on the projector; platform/image/test/migrate_test.sh points it at a temp dir
TABLE=${LUMEN_LEGACY:-$R/system/etc/lumen/legacy_names.tsv}
TAG=lumen_migrate

say() { log -t "$TAG" "$*"; }

bid=$(getprop ro.lumen.build_id)
[ -n "$bid" ] && [ "$(getprop persist.lumen.migrated)" = "$bid" ] && exit 0
[ -r "$TABLE" ] || { say "no table $TABLE"; exit 0; }

move_path() {  # move_path OLD NEW: OLD and NEW absolute paths on the unit
  old=$R$1; new=$R$2
  [ -e "$old" ] || [ -L "$old" ] || return 0
  if [ ! -e "$new" ] && [ ! -L "$new" ]; then
    mkdir -p "${new%/*}" && mv "$old" "$new" && say "moved $1 to $2"
    return 0
  fi
  if [ -d "$old" ] && [ -d "$new" ] && [ ! -L "$old" ]; then
    for e in "$old"/* "$old"/.[!.]*; do
      [ -e "$e" ] || [ -L "$e" ] || continue
      b=${e##*/}
      [ -e "$new/$b" ] || [ -L "$new/$b" ] || mv "$e" "$new/$b"
    done
  fi
  rm -rf "$old" && say "merged $1 into $2"
}

while IFS='	' read -r kind old new how; do
  case $kind in ''|'#'*) continue ;; esac
  [ "$how" = migrate ] || continue
  case $kind in
    prop)
      v=$(getprop "$old")
      [ -n "$v" ] || continue
      setprop "$new" "$v" && setprop "$old" "" && say "property $old -> $new"
      ;;
    path)
      case $old in /data/*|/metadata/*) move_path "$old" "$new" ;; esac
      ;;
  esac
done < "$TABLE"
rm -rf "$R/metadata/lumen_uires" "$R/metadata/z9x_uires"
[ -e "$R/system/etc/init/lumen_diag.rc" ] || rm -rf "$R/data/misc/lumen_diag"

[ -n "$bid" ] && setprop persist.lumen.migrated "$bid"
exit 0
