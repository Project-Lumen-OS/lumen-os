#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen OS installer for the XGIMI Play 6 (macOS and Linux, bash 3.2 compatible). It is the only projector that needs a
# computer. Every other one gets Lumen OS from Lumen OS Live, on the projector itself.
#
#   bash lumen-install.sh --ip ADDRESS [options] [command]
#
# The computer talks to stock Android over Wi-Fi (network debugging on). Fastboot mode is reached over a USB A-to-A
# cable in the projector's one USB port, plugged in only for the write. Guide: docs/install/computer-install/<language>.md.
#
# Commands (without one: check, backup (asked), flash, then the first start. It continues where it stopped):
#   check      read-only: computer, Wi-Fi connection, projector, firmware, image, signature, and the pre-checks
#              (Wi-Fi chip, serial, firmware, battery and adapter, what is in the USB port, install.log)
#   backup     copy your user apps (APKs), photos/videos/downloads and setting lists to the computer
#   flash      writes system in fastboot mode and, in the same visit, the erase request for XGIMI's recovery
#              (the 2 KiB in misc that Android's factory reset writes there): the recovery erases all data,
#              Wi-Fi too, BEFORE the first start of Lumen OS, which so runs on clean data. If fastboot mode
#              refuses the request or the recovery does not carry it out, the first start runs on the old
#              data and Android's own factory reset follows (as root over adb). --keep-data: no erase, a repair
#   verify     later, after joining Wi-Fi and turning debugging on again: checks the clean install
#   stick DIR  read-only check of a stock-restore USB stick (MBR, one FAT32 partition, the .bin, an empty
#              factory.txt)
#   gapps      add Google services from YOUR OWN download of MindTheGapps for 32-bit Android 14 TV (the
#              guide names the one accepted file): gapps --zip FILE. They go into their own partition
#              lumen_gapps (kept by updates and factory resets), then the data is wiped by Android's factory
#              reset (--keep-data: not). gapps --remove takes them out again, with the same wipe. 'gapps'
#              alone shows their state
#   gsf        shows the Google Services Framework ID for google.com/android/uncertified
#   status     shows the saved progress.  reset   forgets it (does not touch the projector)
#
# Options:
#   --ip ADDR[:PORT]    the projector's Wi-Fi address (port 5555 if not given): it has no USB debugging. It is saved
#   --image FILE        system image (default: the one lumen-os-play6-*-system.img next to this script or in ..,
#                       with several there --image is required)
#   --serial SERIAL     the projector's serial (default: the projector at that address)
#   --keep-data         'flash' and 'gapps' without the wipe (repair of an installed Lumen OS)
#   --lang LANG         language of the messages: en, ru, de, ... (default from $LANG)
#   --unsigned-image    your own build without SHA256SUMS + SHA256SUMS.sig: the image is NOT
#                       authenticated. Asks you to type UNSIGNED (never use it for a downloaded image)
#   --zip FILE          'gapps': the MindTheGapps zip you downloaded.  --remove  'gapps': take them out
#   --gapps-zip FILE    the full install (no command) with Google services in one pass: the MindTheGapps zip the
#                       guide names. Lumen OS starts once on clean data, the Google apps are filled in as root, then
#                       Android's factory reset. Not with --keep-data
#   --platform-tools DIR  use the adb and fastboot in DIR (Platform-Tools 35 or newer) instead of downloading
#                       them: for a computer without internet access
#   --device play6      accepted and not needed: there is no other projector
#
# adb and fastboot: the installer never uses the ones on PATH. On first use it downloads Google's
# Platform-Tools 35.0.2 (zip from dl.google.com, sha256 pinned in the script) into tools/platform-tools next to
# this script and reuses that folder after checking it again (a platform-tools_r35.0.2-<os>.zip already in tools/
# is checked and used without a download). Its adb server runs on its own port (5038), so adb servers of
# other programs cannot get in the way, and only that server is stopped at the end. Every adb and fastboot
# call has a time limit: a call that hangs stops the installer with a message instead of waiting for ever.
#
# What it writes on the Play 6: 'system', the 2 KiB erase request at the start of misc (the recovery's
# command block, nothing else in misc). 'gapps' also creates, resizes or deletes the logical partition
# lumen_gapps in super (fb_allowed: nothing else, no format, erase or -w), then formats and fills it on the
# projector (adb root, lib/play6/gapps_fill.sh) and writes /cache/lumen_gapps_off while it does. Every data
# wipe is carried out by XGIMI's recovery, as for Settings > Reset. Never vendor, boot, recovery, MBOOT, env
# (MPOOL), calibration or factory data.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
PT_VER=35.0.2           # Google's Platform-Tools this installer downloads (sha256 of each zip as published)
PT_SHA_darwin=1820078db90bf21628d257ff052528af1c61bb48f754b3555648f5652fa35d78
PT_SHA_linux=acfdcccb123a8718c46c46c059b2f621140194e5ec1ac9d81715be3d6ab6cd0a
PT_URL=https://dl.google.com/android/repository
ADB_PORT=5038           # the installer's own adb server (adb's default is 5037)
PT_OPT=${LUMEN_PLATFORM_TOOLS:-}   # --platform-tools DIR
PT_DIR=""               # the adb and fastboot in use (set by pt_setup)
PT_SHA=""
PT_SERVER=0
PT_OWNER=""             # the shell that started our adb server (pt_setup): only that one stops it (pt_cleanup)
PT_SLEEP=/bin/sleep     # the watchdog's clock: the system's own sleep, never one found on PATH
[ -x "$PT_SLEEP" ] || PT_SLEEP=/usr/bin/sleep
[ -x "$PT_SLEEP" ] || PT_SLEEP=$(command -pv sleep 2>/dev/null || echo sleep)
# tests only: a fake clock for the watchdog (release/ota/test/installer_play6.sh), so a time limit runs out when
# a fake adb or fastboot hangs, never because the test host is busy
if [ -n "${LUMEN_TEST_CLOCK:-}" ]; then PT_SLEEP=$LUMEN_TEST_CLOCK; fi
STATE_DIR=${LUMEN_STATE_DIR:-$HOME/.lumen-installer}
BACKUP_ROOT=${LUMEN_BACKUP_DIR:-$HOME/Lumen-backup}
GUIDE_BASE="https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install"   # the overview, the guide of this installer is computer-install/ below it
SERIAL=""
IMG=""
KEEP_DATA=0
UNSIGNED=0
LANG_UI=en            # the language of the messages (lib/messages.tsv): from $LANG, or --lang
case "${LANG:-}" in
  ru*|RU*) LANG_UI=ru ;;
  zh_TW*|zh_HK*|zh_MO*) LANG_UI=zh-TW ;;
  zh*) LANG_UI=zh-CN ;;
  ar*|be*|de*|es*|fr*|it*|ja*|kk*|ko*|pl*|pt*|tr*|uk*) LANG_UI=${LANG%"${LANG#??}"} ;;
esac
VERSION=""
[ -f "$HERE/release.conf" ] && . "$HERE/release.conf"   # VERSION=... of the release that this folder came with
FORCE_HASH=0
GAPPS_ZIP=""
GAPPS_REMOVE=0
GAPPS_WITH=""         # --gapps-zip: the full install with Google services in one pass
IP=""
IP_GIVEN=0
ADB_T=""              # adb over Wi-Fi, ADDR:PORT (SERIAL is the fastboot serial = ro.serialno)
SD=$STATE_DIR/play6   # the progress of the install and its log
IMG_GLOB=""           # lumen-os-<token>-*-system.img (load_projector)
STICK=""
ERASE_NOW=0
WIPED_NOW=0
P6_BCB_OK=0           # set only while p6_bcb_write writes its checked erase request into misc
P6_PRE_DONE=0         # the pre-checks of this run are done (p6_prechecks)

# ------------------------------------------------------------------ helpers
MSG_FILE=$HERE/lib/messages.tsv   # every text the user reads, by id, in each language
MSG_LANG=""
msg_load() {  # the texts of $LANG_UI as M_<id> (lib/messages.tsv; English where a text has no translation)
  local id s
  [ -f "$MSG_FILE" ] || { printf '%s\n' "lib/messages.tsv is missing: download the installer again. Nothing was done." >&2; exit 1; }
  while IFS=$'\t' read -r id s; do
    printf -v "M_$id" '%b' "$s"
  done < <(awk -F '\t' -v l="$LANG_UI" '/^#/ { next }
    !h { for (i = 2; i <= NF; i++) if ($i == l) c = i; h = 1; next }
    $1 ~ /^[a-z0-9_]+$/ { print $1 "\t" ((c && $c != "") ? $c : $2) }' "$MSG_FILE")
  MSG_LANG=$LANG_UI
}
m() {  # id [value...]: the text of id in the language of the messages, {1}, {2}, ... filled in with the values
  local n=M_$1 s r="" k
  [ "$MSG_LANG" = "$LANG_UI" ] || msg_load   # --lang given just now (the option loop)
  s=${!n-"[$1]"}
  shift
  while :; do
    case $s in
      *\{[1-9]*) ;;
      *) break ;;
    esac
    k=${s%%\{[1-9]*}; r=$r$k; s=${s#"$k"}
    case $s in
      \{[1-9]\}*) k=${s:1:1}; s=${s:3} ;;
      \{[1-9][0-9]\}*) k=${s:1:2}; s=${s:4} ;;
      *) r=$r{; s=${s:1}; continue ;;
    esac
    r=$r${!k-}
  done
  printf '%s' "$r$s"
}
msg_load
say() { printf '%s %s\n' "$(date +%H:%M:%S)" "$*"; }
ok() { say "  ✓ $*"; }
warn() { say "  ! $*"; }
die() { say "$(m stop): $*"; exit 1; }
sha256() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }
# identity of the file on disk (size, mtime, inode): a cached check is only valid for exactly that file
filekey() { local m; m=$(stat -f '%z %m %i' "$1" 2>/dev/null) || m=$(stat -c '%s %Y %i' "$1" 2>/dev/null) || m="?"; printf '%s' "$m" | tr ' ' ':'; }
ask() {  # ask "question" -> 0 if yes
  local a
  printf '%s [%s] ' "$1" "$(m yes_no)"
  read -r a
  case "$a" in y|Y|yes|Yes|YES|д|Д|да|Да|ДА) return 0 ;; '') return 1 ;; esac
  case " $(m answer_yes) " in *" $a "*) return 0 ;; esac   # the words of the language of the messages
  return 1
}
state_get() { [ -f "$SD/state" ] && sed -n "s/^$1=//p" "$SD/state" | tail -1; }
state_set() {
  mkdir -p "$SD"
  { [ -f "$SD/state" ] && grep -v "^$1=" "$SD/state"; echo "$1=$2"; } > "$SD/state.tmp"
  mv "$SD/state.tmp" "$SD/state"
}
# ------------------------------------------------------------------ adb and fastboot (own copy, time limits)
adb() { pt_call adb "$@"; }
fastboot() { pt_call fastboot "$@"; }
pt_run() {  # seconds program args...: runs it; 124 = it did not finish in time and was stopped
  local secs=$(pt_cap "$1") p w rc fired; shift
  "$@" <&0 9>&- &
  p=$!
  ( st=1; s=""
    trap 'kill $s 2>/dev/null; exit $st' TERM
    "$PT_SLEEP" "$secs" & s=$!; wait $s || exit 1
    st=0; kill -TERM "$p" 2>/dev/null
    "$PT_SLEEP" 3 & s=$!; wait $s; kill -KILL "$p" 2>/dev/null; exit 0 ) </dev/null >/dev/null 2>&1 9>&- &
  w=$!
  pt_reap "$p"; rc=$?
  kill -TERM "$w" 2>/dev/null; pt_reap "$w"; fired=$?
  [ "$fired" = 0 ] && [ "$rc" -ge 128 ] && return 124
  return "$rc"
}
# SPDX-SnippetBegin
# contributed under the Apache License 2.0, the author is credited in NOTICE
# SPDX-License-Identifier: Apache-2.0
pt_reap() {  # pid: waits for it and returns its exit status. bash 3.2 (macOS /bin/bash) can miss the SIGCHLD of a
  # child that ends just as 'wait' starts and then sleeps until another child ends: in pt_run the watchdog, minutes
  # later (seen: a 7 s flash waited 300 s, an adb shell 1800 s). Short sleeps keep children ending, so a missed
  # signal costs at most a tenth of a second.
  while kill -0 "$1" 2>/dev/null; do "$PT_SLEEP" 0.1; done
  wait "$1" 2>/dev/null
}
# SPDX-SnippetEnd
pt_cap() { if [ -n "${LUMEN_TIMEOUT_MAX:-}" ] && [ "$1" -gt "$LUMEN_TIMEOUT_MAX" ]; then echo "$LUMEN_TIMEOUT_MAX"; else echo "$1"; fi; }   # tests only
pt_sub() {  # args...: the command word after the options (-s SERIAL, --fs-options=...)
  while [ $# -gt 0 ]; do
    case "$1" in
      -s|-t) if [ $# -ge 2 ]; then shift 2; else shift; fi ;;
      --version) echo version; return ;;
      -*) shift ;;
      *) echo "$1"; return ;;
    esac
  done
}
pt_limit() {  # adb|fastboot args...: seconds the call may take (generous: only a hang reaches it)
  local tool=$1 sub sz; shift
  sub=$(pt_sub "$@")
  case "$tool $sub" in
    *" version"|"adb devices"|"adb start-server"|"adb kill-server"|"adb get-state"|"adb get-serialno"|"adb disconnect"|"adb mdns") echo 20 ;;
    "adb connect") echo 30 ;;
    "adb root"|"adb unroot"|"adb reboot"|"adb reconnect") echo 60 ;;
    "adb wait-for-"*) echo 180 ;;
    "adb pull") echo 7200 ;;
    "adb shell"|"adb push"|"adb install"*) echo 1800 ;;
    "fastboot devices") echo 20 ;;
    "fastboot getvar") echo 60 ;;
    "fastboot reboot"*) echo 180 ;;
    "fastboot flash")   # at least 2 MB/s from the disk to the projector (USB 2.0 does about 30)
      eval "sz=\${$#}"; sz=$(wc -c < "$sz" 2>/dev/null | tr -d ' '); echo $((300 + ${sz:-0} / 2097152)) ;;
    *) echo 600 ;;
  esac
}
pt_call() {  # adb|fastboot args...: our own copy, within the time limit of that call
  local tool=$1 secs rc; shift
  [ -n "$PT_DIR" ] || die "internal: $tool before the Platform-Tools check"
  secs=$(pt_cap "$(pt_limit "$tool" "$@")")
  pt_run "$secs" "$PT_DIR/$tool" "$@"; rc=$?
  [ "$rc" = 124 ] || return "$rc"
  if [ "$tool" = fastboot ] && [ "$(pt_sub "$@")" = flash ]; then   # the caller says what that means for the projector
    say "  ! $(m fastboot_did_not_finish_s "$*" "$secs")" >&9
    return 124
  fi
  say "$(m stop): $(m did_not_answer_within_s "$tool" "$*" "$secs")" >&9   # fd 9: the terminal, also when the caller hides stderr
  kill -TERM $$ 2>/dev/null   # the whole installer stops, also from inside $(...)
  exit 1
}
pt_major() { sed -n -e 's/^Version \([0-9][0-9]*\)\..*/\1/p' -e 's/^fastboot version \([0-9][0-9]*\)\..*/\1/p' | head -n 1; }
pt_files() { echo adb; echo fastboot; }   # what the installer runs
pt_marker_ok() {  # DIR: our checked unpack (zip sha256, and the sha256 of each file it runs)
  local d=$1 f want
  [ -f "$d/.lumen-platform-tools" ] || return 1
  [ "$(sed -n 's/^zip //p' "$d/.lumen-platform-tools")" = "$PT_SHA" ] || return 1
  for f in $(pt_files); do
    want=$(awk -v f="$f" '$2 == f { print $1 }' "$d/.lumen-platform-tools")
    [ -n "$want" ] && [ -f "$d/$f" ] && [ "$(sha256 "$d/$f")" = "$want" ] || return 1
  done
}
pt_fetch() {  # zip name: the pinned zip into $HERE/tools (kept: a later run checks it again instead of downloading)
  local zip=$1 url=$PT_URL/$1 dir=$HERE/tools
  mkdir -p "$dir" 2>/dev/null && [ -w "$dir" ] || die "$(m cannot_write_copy_installer_folder "$dir")"
  if [ -f "$dir/$zip" ] && [ "$(sha256 "$dir/$zip")" = "$PT_SHA" ]; then return 0; fi
  say "$(m downloading_googles_android_sdk "$PT_VER" "$url")"
  if command -v curl >/dev/null 2>&1; then
    curl -fsSL --retry 3 --connect-timeout 20 --speed-limit 1024 --speed-time 60 -o "$dir/$zip.part" "$url"
  elif command -v wget >/dev/null 2>&1; then
    wget -q -T 60 -t 3 -O "$dir/$zip.part" "$url"
  else
    false
  fi || die "$(m download_failed_no_internet "$url" "$dir")"
  [ "$(sha256 "$dir/$zip.part")" = "$PT_SHA" ] || { rm -f "${dir:?}/${zip:?}.part"; die "$(m downloaded_not_googles_file_sha256 "$zip")"; }
  mv "$dir/$zip.part" "$dir/$zip"
}
pt_unpack() {  # zip name -> $HERE/tools/platform-tools, with the marker that lets later runs reuse it
  local zip=$HERE/tools/$1 new=$HERE/tools/.platform-tools.new f
  rm -rf "${new:?}"; mkdir -p "$new"
  if command -v unzip >/dev/null 2>&1; then unzip -q "$zip" -d "$new"
  else python3 -I -m zipfile -e "$zip" "$new"; fi \
    || { rm -rf "${new:?}"; die "$(m cannot_unpack_install_unzip "$zip")"; }
  [ -f "$new/platform-tools/adb" ] || { rm -rf "${new:?}"; die "internal: $zip has no platform-tools/adb"; }
  for f in $(pt_files); do [ -f "$new/platform-tools/$f" ] && chmod 755 "$new/platform-tools/$f"; done
  { echo "zip $PT_SHA"; for f in $(pt_files); do [ -f "$new/platform-tools/$f" ] && echo "$(sha256 "$new/platform-tools/$f") $f"; done; } \
    > "$new/platform-tools/.lumen-platform-tools"
  rm -rf "${HERE:?}/tools/platform-tools"; mv "$new/platform-tools" "$HERE/tools/platform-tools"; rm -rf "${new:?}"
}
pt_setup() {  # adb and fastboot of our own, checked; our own adb server started (it answers within seconds)
  local os="" zip dir v src
  case "$(uname -s)" in
    Darwin) os=darwin ;;
    Linux) case "$(uname -m)" in x86_64|amd64) os=linux ;; esac ;;
  esac
  if [ -n "$PT_OPT" ]; then
    dir=$(cd "$PT_OPT" 2>/dev/null && pwd) && [ -x "$dir/adb" ] && [ -x "$dir/fastboot" ] \
      || die "$(m platform_tools_no_adb_fastboot "$PT_OPT")"
    src=$dir
  else
    [ -n "$os" ] || die "$(m googles_platform_tools_run_macos "$(uname -s)" "$(uname -m)")"
    eval "PT_SHA=\$PT_SHA_$os"; zip=platform-tools_r$PT_VER-$os.zip; dir=$HERE/tools/platform-tools
    if ! pt_marker_ok "$dir"; then
      pt_fetch "$zip"; pt_unpack "$zip"
      pt_marker_ok "$dir" || die "internal: the unpacked Platform-Tools do not check out"
    fi
    src="tools/platform-tools, $(m checked)"
  fi
  PT_DIR=$dir
  exec 9>&2
  export ANDROID_ADB_SERVER_PORT=$ADB_PORT; unset ADB_SERVER_SOCKET
  PT_ADBV=$(pt_run 20 "$dir/adb" version 2>/dev/null </dev/null | tr -d '\r')
  PT_FBV=$(pt_run 20 "$dir/fastboot" --version 2>/dev/null </dev/null | tr -d '\r')
  for v in "$(printf '%s\n' "$PT_ADBV" | pt_major)" "$(printf '%s\n' "$PT_FBV" | pt_major)"; do
    [ -n "$v" ] && [ "$v" -ge 35 ] 2>/dev/null || die "$(m adb_fastboot_too_old_not "$dir")"
  done
  PT_ADBV=$(printf '%s\n' "$PT_ADBV" | head -n 1 | awk '{print $NF}'); PT_FBV=$(printf '%s\n' "$PT_FBV" | head -n 1 | awk '{print $3}')
  trap pt_cleanup EXIT; trap 'exit 1' TERM; trap 'exit 130' INT
  PT_OWNER=${BASHPID:-$BASH_SUBSHELL}; PT_SERVER=1   # bash 3.2 (macOS /bin/bash) has no BASHPID
  pt_run 20 "$dir/adb" start-server >/dev/null 2>&1 </dev/null
  case $? in
    0) ;;
    124) die "$(m adb_did_not_start_within "$ADB_PORT")" ;;
    *) die "$(m adb_did_not_start_port "$ADB_PORT")" ;;
  esac
  ok "Platform-Tools $(printf '%s' "$PT_FBV" | cut -d- -f1) ($src), $(m own_adb_server_port) $ADB_PORT"
}
pt_cleanup() {  # only our own adb server, never another program's, and only from the shell that started it
  # (PT_OWNER): bash can run this EXIT trap in a watchdog child of pt_run too. The EXIT trap makes bash catch TERM
  # itself, so a TERM that reaches the child before it has dropped the installer's traps runs the EXIT trap there
  # instead of just ending it: a second kill-server (CI run 47407521754; 77 of 16000 runs of pt_run's shape on a
  # loaded builder)
  [ "$PT_SERVER" = 1 ] && [ "${BASHPID:-$BASH_SUBSHELL}" = "$PT_OWNER" ] \
    && pt_run 10 "$PT_DIR/adb" kill-server >/dev/null 2>&1 </dev/null
  PT_SERVER=0
}
adbs() { adb -s "$ADB_T" "$@"; }
prop() { adbs shell getprop "$1" 2>/dev/null | tr -d '\r'; }
fb() { fastboot -s "$SERIAL" "$@"; }

fb_allowed() {  # action partition -> 0 if the installer may touch it
  # system, and the Google services add-on partition lumen_gapps ('gapps': create, resize, delete. It is formatted and
  # filled on the projector). Never format, erase or another flash.
  # misc: only the 2 KiB erase request for XGIMI's recovery (p6_bcb_write checks its bytes before the write).
  case "$1:$2" in flash:system|create:lumen_gapps|resize:lumen_gapps|delete:lumen_gapps) return 0 ;; esac
  [ "$1:$2" = flash:misc ] && [ "$P6_BCB_OK" = 1 ]
}
fb_do() {  # action partition [args...]: every partition write goes through here
  local act=$1 part=$2; shift 2
  fb_allowed "$act" "$part" || die "internal: $act $part is not on the allow-list"
  case "$act" in
    flash) fb flash "$part" "$@" ;;
    create) fb create-logical-partition "$part" "$@" ;;
    resize) fb resize-logical-partition "$part" "$@" ;;
    delete) fb delete-logical-partition "$part" ;;
  esac
}

find_image() {
  [ -n "$IMG" ] && { [ -f "$IMG" ] || die "$(m no_image "$IMG")"; return; }
  local found f n=0
  for f in "$HERE"/$IMG_GLOB "$HERE"/../$IMG_GLOB; do
    [ -f "$f" ] || continue
    n=$((n + 1)); found=$f
  done
  [ "$n" -gt 0 ] || die "$(m no_found_use_image_file "$IMG_GLOB")"
  # never pick one of several by name order
  [ "$n" = 1 ] || die "$(m several_images_found_without)"
  IMG=$found
}

# ------------------------------------------------------------------ check
check_tools() {  # pt_setup ran: adb and fastboot of our own, 35 or newer
  ok "adb $PT_ADBV, fastboot $PT_FBV"
}

# ------------------------------------------------------------------ backup
cmd_backup() {
  play6_adb 60 || die "$(p6_noconn_text)"
  local d="$BACKUP_ROOT/play6-$(date +%Y%m%d-%H%M)" p path n=0
  mkdir -p "$d/apps" "$d/sdcard" "$d/settings"
  say "$(m backup "$d")"
  say "$(m over_wi_fi_takes_about)"
  for p in $(adbs shell pm list packages -3 2>/dev/null | tr -d '\r' | sed 's/^package://'); do
    for path in $(adbs shell pm path "$p" 2>/dev/null | tr -d '\r' | sed 's/^package://'); do
      mkdir -p "$d/apps/$p"
      adbs pull "$path" "$d/apps/$p/" >/dev/null 2>&1 && n=$((n + 1))
    done
  done
  ok "$(m apk_files_apps_app_data "$n")"
  for p in Download Movies Music Pictures DCIM Documents; do
    adbs shell "[ -d /sdcard/$p ] && [ -n \"\$(ls -A /sdcard/$p 2>/dev/null)\" ]" 2>/dev/null \
      && adbs pull "/sdcard/$p" "$d/sdcard/" >/dev/null 2>&1 && ok "/sdcard/$p"
  done
  for p in global secure system; do adbs shell settings list "$p" 2>/dev/null | tr -d '\r' > "$d/settings/$p.txt"; done
  adbs shell pm list packages -3 2>/dev/null | tr -d '\r' > "$d/settings/user_apps.txt"
  state_set backup "$d"
  state_set step_backup done
  ok "$(m backup_done)"
}

# ------------------------------------------------------------------ the projector (lib/projector.conf)
# What the Play 6 IS comes from lib/projector.conf, which is made of devices/g0058/model.toml: data only, checked line by
# line here and never sourced. What the installer DOES stays in this script, so that file cannot widen what is written.
PROJECTORCONF="$HERE/lib/projector.conf"
P_NAME=""; P_MODEL=""; P_BOARD=""; P_FB_PRODUCT=""; P_VENDOR_OK=""; P_CERT=""; P_TOKEN=""; P_FS=""; P_VERSION_PROP=""
P_LUMEN_PROP=""; P_LOGICAL=""; P_RESERVE=0; P_RESTORE_BIN=""; P_RESTORE_MD5=""; P_RESTORE_URL=""
load_projector() {  # the P_* values. Stops on a missing file, a broken line, an unknown key, a key given twice or left out
  local k v n=0 seen=" " bad="internal: lib/projector.conf line"
  [ -f "$PROJECTORCONF" ] || die "internal: lib/projector.conf is missing: re-download the installer"
  while IFS= read -r v || [ -n "$v" ]; do
    n=$((n + 1)); v=${v%$'\r'}
    case "$v" in '#'*|'') continue ;; esac
    k=${v%%=*}; bad="internal: lib/projector.conf line $n is not valid: re-download the installer"
    [ "$k" != "$v" ] || die "$bad"
    v=${v#*=}
    case "$v" in ''|*[!A-Za-z0-9\ ._:/,-]*) die "$bad" ;; esac
    case "$seen" in *" $k "*) die "$bad" ;; esac
    seen="$seen$k "
    case "$k" in
      NAME) P_NAME=$v ;; MODEL) P_MODEL=$v ;; BOARD) P_BOARD=$v ;; FB_PRODUCT) P_FB_PRODUCT=$v ;;
      VENDOR_OK) P_VENDOR_OK=$v ;; CERT) P_CERT=$v ;; IMAGE_TOKEN) P_TOKEN=$v ;; IMAGE_FS) P_FS=$v ;;
      VERSION_PROP) P_VERSION_PROP=$v ;; LUMEN_PROP) P_LUMEN_PROP=$v ;; LOGICAL) P_LOGICAL=$v ;;
      SUPER_RESERVE) P_RESERVE=$v ;; RESTORE_BIN) P_RESTORE_BIN=$v ;; RESTORE_MD5) P_RESTORE_MD5=$v ;;
      RESTORE_URL) P_RESTORE_URL=$v ;;
      *) die "$bad" ;;
    esac
  done < "$PROJECTORCONF"
  for k in NAME MODEL BOARD FB_PRODUCT VENDOR_OK CERT IMAGE_TOKEN IMAGE_FS VERSION_PROP LUMEN_PROP LOGICAL SUPER_RESERVE RESTORE_BIN RESTORE_MD5 RESTORE_URL; do
    case "$seen" in *" $k "*) ;; *) die "internal: lib/projector.conf has no $k: re-download the installer" ;; esac
  done
  case "$P_RESERVE" in *[!0-9]*) die "internal: lib/projector.conf: SUPER_RESERVE" ;; esac
  case "$P_LUMEN_PROP" in *" "*) ;; *) die "internal: lib/projector.conf: LUMEN_PROP" ;; esac
  IMG_GLOB="lumen-os-$P_TOKEN-*-system.img"
}

# ------------------------------------------------------------------ XGIMI Play 6
# adb runs over Wi-Fi only (ADB_T = ADDR:PORT): the projector's one USB-A port is a host port under Android.
# fastbootd is reached with 'adb reboot fastboot' sent over Wi-Fi and a USB A-to-A cable in that port; the
# projector does not start while that cable is in, so it goes in only for the write. Steps: check (with the
# pre-checks: Wi-Fi chip, serial, firmware, power, the USB port; logged in $STATE_DIR/play6/install.log) ->
# backup (asked) -> write (fastbootd: system, then the erase request for XGIMI's recovery in misc, the same
# 2 KiB that Android's factory reset writes there) -> boot_fresh (XGIMI's recovery formats userdata and cache,
# as for Settings > Reset, BEFORE the first start of Lumen OS, so that first start is a light one on clean
# data; the computer loses the projector with the Wi-Fi network) -> verify (optional, later, after the user
# joined Wi-Fi and turned debugging on). Since 2026-10-31: the first start on the old stock data was the
# heaviest start of all, and the Play 6 cuts its power when its drivers come up too late
# (H1). The earlier way stays as the fallback, and for --keep-data and
# installs begun by an older installer: boot1 (the first start of Lumen OS on the old data, over Wi-Fi) ->
# wipe (Android's own factory reset, asked for as root over adb). Progress: $STATE_DIR/play6/state.
P6_APP=org.lumen.projector                          # the projector app of the image (1.0.8 and later)
P6_APP_OLD=org.z9x.projector                       # its name up to 1.0.7 (status of an older install)
P6_TUNER=com.zacharee1.systemuituner              # installed on stock to turn debugging on; a wipe removes it
P6_MARKER=/data/local/tmp/lumen-install-wipe      # written before the wipe; a real wipe removes it
# the erase request (struct bootloader_message, 2048 bytes): command "boot-recovery" at 0, recovery
# "recovery\n--wipe_data\n--reason=lumen-install\n" at 64, every other byte zero. Byte for byte what Android's
# factory reset (RecoverySystem through uncrypt) writes at offset 0 of misc, without its --locale line; init
# writes the same 2 KiB for every 'adb reboot fastboot'. XGIMI's recovery reads it at the next start, formats
# userdata and cache, clears it and starts the system. Nothing else in misc is written.
P6_BCB_ARGS='recovery\n--wipe_data\n--reason=lumen-install\n'
P6_BCB_SHA=aa5a031e5dcedc6346b920fd73cc9ccf623ec0a795f31c246f77fd6c26ef16fc
P6_MIN_BATTERY=50                                 # percent, before any write and before the erase
# the USB devices on the running system: "<name> <vid>:<pid> <class of interface 0>" (no double quotes: PowerShell
# 5.1 does not pass them to adb.exe intact; the internal Wi-Fi and
# Bluetooth chip sits on its own bus, the one USB-A port on another; root hubs are 1d6b)
P6_USB_CMD='for d in /sys/bus/usb/devices/*; do [ -f $d/idVendor ] || continue; echo ${d##*/} $(cat $d/idVendor):$(cat $d/idProduct) $(cat $d/*:1.0/bInterfaceClass 2>/dev/null | head -n 1); done'
# XGIMI's power daemon logs the battery level and the adapter (stock Android itself says "battery present: false")
P6_PWR_CMD="logcat -d -v brief 2>/dev/null | grep -E 'POWER_BATTERY_LEVEL|IsAdapterPowered|AdapterOut|AdapterInsert|P6Battery' | tail -n 50"
P6_MNT_CMD="grep ' /mnt/media_rw/' /proc/mounts"
# the vendor's own AIC8800 driver (the last firmware of VENDOR_OK: its wlan_dongle_detect loads it when dongle.cfg maps the chip)
P6_AIC_CMD="grep -c '^[^#]*:368b:8d90:' /vendor/lib/firmware/dongle.cfg"

p6_lprop() { printf '%s' "${P_LUMEN_PROP%% *}"; }  # the property that names the device on Lumen OS
p6_lval() { printf '%s' "${P_LUMEN_PROP#* }"; }    # and its value for this projector
p6_guide() {  # [folder]: the guide of this installer (computer-install/), with '' the overview of all projectors
  if [ "$LANG_UI" = ru ]; then printf '%s/%sru.md' "$GUIDE_BASE" "${1-computer-install/}"; else printf '%s/%sen.md' "$GUIDE_BASE" "${1-computer-install/}"; fi
}
P6_ST=""             # what 'adb get-state' said last in wifi_connect (unauthorized: the allow prompt was not accepted)
p6_noconn_text() {  # [seconds]: why wifi_connect gave up, as the user can act on it
  local w
  case "${1:-60}" in 60) w=$(m within_minute) ;; *) w=$(m within_minutes "$(( ${1} / 60 ))") ;; esac
  case "$P6_ST" in
    *unauthorized*)
      m projector_did_not_allow_computer "$ADB_T" "$w" ;;
    *)
      m no_adb_connection_over_wi "$ADB_T" "$w" "$P_NAME" ;;
  esac
}

p6_discover() {  # [serial]: ADDR:PORT of the one projector that 'adb mdns services' lists (with that serial)
  local l
  l=$(adb mdns services 2>/dev/null | tr -d '\r' \
      | awk -v s="${1:+adb-$1-}" '$1 ~ /^adb-/ && $2 ~ /^_adb\._tcp\.?$/ && (s == "" || index($1, s) == 1) { print $NF }' | sort -u)
  [ "$(printf '%s\n' "$l" | grep -c .)" = 1 ] && printf '%s\n' "$l"
  return 0
}

wifi_connect() {  # seconds: adb to ADB_T until it answers as 'device' (0) or the time is up (1)
  # The time counts both the pauses and the real clock (adb connect and get-state can take seconds each on a
  # network that drops packets), so "a minute" stays about a minute.
  local i=0 st said=0 a t0=$SECONDS
  while :; do
    adb connect "$ADB_T" >/dev/null 2>&1
    st=$(adb -s "$ADB_T" get-state 2>&1 | tr -d '\r')
    P6_ST=$st
    case "$st" in
      device) return 0 ;;
      *unauthorized*)
        [ "$said" = 1 ] || say "$(m projector_allow_debugging_computer)"
        said=1 ;;
      *offline*) adb disconnect "$ADB_T" >/dev/null 2>&1 ;;
    esac
    [ "$i" -lt "$1" ] && [ $((SECONDS - t0)) -lt "$1" ] || return 1
    # the address may have changed (DHCP): the projector's mDNS name carries its serial (only that projector,
    # also with --ip: p6_identity checks the serial again)
    if [ -n "$SERIAL" ] && [ $((i % 30)) = 25 ]; then
      a=$(p6_discover "$SERIAL")
      if [ -n "$a" ] && [ "$a" != "$ADB_T" ]; then
        say "$(m projector_answers_new_address "$a")"
        ADB_T=$a
      fi
    fi
    sleep 5; i=$((i + 5))
  done
}

p6_alive() {  # 0 = the projector answers on a NEW connection (an old one may still say 'device' after a restart)
  adb disconnect "$ADB_T" >/dev/null 2>&1
  adb connect "$ADB_T" >/dev/null 2>&1
  [ "$(adb -s "$ADB_T" get-state 2>/dev/null | tr -d '\r')" = device ]
}
P6_NOMARK=lumen-install-no-check-file
p6_marker() {  # the wipe's check file: 'there' (no wipe since it was written), 'gone' (erased), '' (could not read)
  # Every attempt writes the file before it saves the token and before it asks for the reset, so a file that is
  # there, whatever token it holds, means that no wipe happened after the last request.
  case "$(adbs shell "cat $P6_MARKER 2>/dev/null || echo $P6_NOMARK" 2>/dev/null | tr -d '\r')" in
    "$P6_NOMARK") echo gone ;;
    lumen-*) echo there ;;
  esac
  return 0
}

p6_identity() {  # the device at ADB_T: this projector model, and the saved one (DHCP may give its address away)
  local code board ser
  code=$(prop ro.boot.xgimi.modelname); board=$(prop ro.boot.hardware); ser=$(prop ro.serialno)
  if [ "$code" != "$P_MODEL" ] || [ "$board" != "$P_BOARD" ]; then
    adb disconnect "$ADB_T" >/dev/null 2>&1
    die "$(m projector_not_supported_model "$code" "$board" "$P_NAME ($P_MODEL)" "$(p6_guide '')")"
  fi
  [ -n "$ser" ] || die "$(m projector_reports_no_serial_number "$ADB_T")"
  if [ -n "$SERIAL" ] && [ "$SERIAL" != "$ser" ]; then
    adb disconnect "$ADB_T" >/dev/null 2>&1
    if [ "$SERIAL_FROM_STATE" = 1 ]; then
      die "$(m projector_has_serial_but_install "$ADB_T" "$ser" "$SERIAL")"
    fi
    die "$(m projector_has_serial_not_serial "$ADB_T" "$ser" "$SERIAL")"
  fi
  SERIAL=$ser
}

play6_adb() {  # seconds: adb over Wi-Fi to the Play 6 (--ip, the saved address, or mDNS) and who it is; 1 = no answer
  local a
  if [ -z "$ADB_T" ]; then
    a=$(state_get ip)
    if [ -z "$a" ]; then
      a=$(p6_discover)
      if [ -z "$a" ] || ! ask "$(m projector_answers_yours_one "$a")"; then
        die "$(m give_projectors_wi_fi_address "$P_NAME")"
      fi
    fi
    ADB_T=$a
  fi
  say "$(m connecting_over_wi_fi "$ADB_T")"
  wifi_connect "$1" || return 1
  p6_identity
}

p6_fw_list() {  # "V<first> and V<second>" from VENDOR_OK
  printf '%s\n' "$P_VENDOR_OK" | awk -v conj="$(m and)" '{ for (i = 1; i <= NF; i++) s = s (i > 1 ? (i == NF ? " " conj " " : ", ") : "") "V" substr($i, 2); print s }'
}
p6_fw_first() { printf '%s\n' "$P_VENDOR_OK" | awk '{ print "V" substr($1, 2) }'; }
p6_fw_last() { printf '%s\n' "$P_VENDOR_OK" | awk '{ print "V" substr($NF, 2) }'; }   # the newest (VENDOR_OK is oldest first)
p6_restore_md5() { printf '%s\n' $P_RESTORE_MD5 | awk -F: -v v="$1" '$2 == v { print $1; exit }'; }   # VERSION: md5 of its .bin
p6_restore_url() { printf '%s\n' $P_RESTORE_URL | awk -v v="$1:" 'index($0, v) == 1 { print substr($0, length(v) + 1); exit }'; }
p6_fw_back() {  # CHIP PREFIX: the stock .bin that brings this unit back: the newest firmware for the newer batch (serial
  # XHF or the AIC chip: the first one has no driver for its chip), else the firmware it ran (saved by play6_device)
  local v
  case "$2:$1" in XHF:*|*:368b:*) p6_fw_last; return 0 ;; esac
  v=$(state_get vendor)
  case " $P_VENDOR_OK " in *" $v "*) printf 'V%s\n' "${v#v}" ;; *) p6_fw_first ;; esac
}
p6_vendor_aic() {  # FIRMWARE: 0 = the running vendor drives the AIC chip itself (its dongle.cfg maps 368b:8d90: XGIMI
  # the last firmware of VENDOR_OK). Unreadable file: only the first firmware of VENDOR_OK counts as one without it
  local n
  n=$(adbs shell "$P6_AIC_CMD" 2>/dev/null | tr -d '\r' | tail -n 1)
  case "$n" in
    ''|*[!0-9]*) [ "V${1#v}" != "$(p6_fw_first)" ] ;;
    0) return 1 ;;
    *) return 0 ;;
  esac
}

play6_device() {  # connected: firmware, single slot, stock or Lumen OS; saves serial, address, firmware
  local vend slot lum ver up all first
  vend=$(prop ro.vendor.build.version.incremental); slot=$(prop ro.boot.slot_suffix); lum=$(prop "$(p6_lprop)")
  case " $P_VENDOR_OK " in
    *" $vend "*) ;;
    *) all=$(p6_fw_list); first=$(p6_fw_first)
       die "$(m xgimi_firmware_not_supported_lumen "$vend" "$P_NAME" "$all" "$first")" ;;
  esac
  [ -z "$slot" ] || die "$(m projector_has_second_system_slot "$slot" "$P_NAME")"
  case "$lum" in
    '') state_set dev_lumen 0; state_set dev_version ""; ver=$(m xgimi_stock)
        # a downloaded XGIMI update arms the next restart; the installer's own restart into fastbootd does not
        # run it (adb reboot fastboot writes its own command, fastbootd clears it), a restart by hand would
        up=$(prop xgimi.ota.update.onboot)
        [ -n "$up" ] || up=$(adbs shell settings get system xgimi_ota_update 2>/dev/null | tr -d '\r')
        case "$up" in 1|2) warn "$(m downloaded_xgimi_update_waits_next)" ;; esac ;;
    "$(p6_lval)") ver=$(prop "$P_VERSION_PROP"); state_set dev_lumen 1; state_set dev_version "$ver"; ver="Lumen OS $ver" ;;
    *) die "$(m projector_runs_lumen_os_another "$lum")" ;;
  esac
  state_set serial "$SERIAL"; state_set ip "$ADB_T"; state_set vendor "$vend"
  ok "$P_NAME $SERIAL ($ADB_T), $(m firmware) $vend, $(m system): $ver"
}

# ------------------------------------------------------------------ XGIMI Play 6: pre-checks, log, erase request, help
# The install log ($STATE_DIR/play6/install.log) keeps what the pre-checks saw and every step of the light first start,
# so that a user whose projector does not come back can send it with the boot log of the diagnostic build.
p6_logpath() { printf '%s' "$SD/install.log"; }
p6_log() { mkdir -p "$SD" 2>/dev/null; printf '%s %s\n' "$(date +%Y%m%d-%H%M%S)" "$*" >> "$SD/install.log" 2>/dev/null; return 0; }
p6_chip_name() {  # vid:pid -> the Wi-Fi and Bluetooth chip it is (memory: MediaTek on the first batch, AIC on newer ones)
  case "$1" in
    0e8d:7663) echo "MediaTek MT7663 ($1)" ;;
    0e8d:7961) echo "MediaTek MT7961 ($1)" ;;
    0e8d:*) echo "MediaTek ($1)" ;;
    368b:8d90|368b:8d91) echo "AIC8800 ($1)" ;;
  esac
}
p6_usb_scan() { P6_USB=$(adbs shell "$P6_USB_CMD" 2>/dev/null | tr -d '\r'); p6_usb_parse "$P6_USB"; }
p6_usb_parse() {  # TEXT ("<name> <vid>:<pid> <class>" lines): P6_CHIP/P6_CHIPID, P6_STICK (0/1), P6_OTHER (other ids)
  local name id cls n
  P6_CHIP=""; P6_CHIPID=""; P6_STICK=0; P6_OTHER=""
  while read -r name id cls; do
    [ -n "$id" ] || continue
    case "$id" in 1d6b:*) continue ;; esac   # root hubs
    n=$(p6_chip_name "$id")
    if [ -n "$n" ]; then P6_CHIP=$n; P6_CHIPID=$id; continue; fi
    if [ "$cls" = 08 ]; then P6_STICK=1; else P6_OTHER="$P6_OTHER $id"; fi   # 08: mass storage
  done <<EOF
$1
EOF
  P6_OTHER=${P6_OTHER# }
}
p6_power() { p6_power_parse "$(adbs shell "$P6_PWR_CMD" 2>/dev/null | tr -d '\r')"; }
p6_power_parse() {  # TEXT (XGIMI's power log): P6_LVL (percent) and P6_AD (1 adapter, 0 battery), empty when it does not tell
  local l=$1
  P6_LVL=$(printf '%s\n' "$l" | sed -n -e 's/.*POWER_BATTERY_LEVEL[^0-9]*\([0-9][0-9]*\).*/\1/p' -e 's/.*P6Battery: read level=\([0-9][0-9]*\).*/\1/p' | tail -n 1)
  P6_AD=$(printf '%s\n' "$l" | awk '/IsAdapterPowered:1|AdapterInsert|adapter=true/ { a = 1 } /IsAdapterPowered:0|AdapterOut|adapter=false/ { a = 0 } END { if (a != "") print a }')
}
p6_prechecks() {  # before any write, on the running system over adb: which unit, its power and its USB port (logged)
  local pre model fw disp mnt fs a
  [ "$P6_PRE_DONE" = 1 ] && return 0
  pre=$(printf '%s' "$SERIAL" | cut -c1-3)
  model=$(prop ro.boot.xgimi.modelname); fw=$(prop ro.vendor.build.version.incremental); disp=$(prop ro.build.display.id)
  p6_usb_scan; p6_power
  mnt=$(adbs shell "$P6_MNT_CMD" 2>/dev/null | tr -d '\r'); fs=$(printf '%s\n' "$mnt" | awk 'NF >= 3 { print $3; exit }')
  state_set chip "${P6_CHIPID:-unknown}"; state_set serial_prefix "$pre"
  p6_log "pre-check: serial $SERIAL ($pre), model $model, firmware $fw${disp:+ ($disp)}, chip ${P6_CHIP:-unknown}, battery ${P6_LVL:-?}, adapter ${P6_AD:-?}, usb [$(printf '%s' "$P6_USB" | tr '\n' ';')], stick ${fs:--}"
  ok "$(m unit): $(m serial) $SERIAL ($pre), $(m model) $model, $(m firmware) $fw${disp:+ ($disp)}"
  if [ -n "$P6_CHIP" ]; then ok "$(m wi_fi_bluetooth_chip): $P6_CHIP"
  else warn "$(m wi_fi_bluetooth_chip_not) ($(printf '%s\n' "$P6_USB" | awk 'NF >= 2 { printf "%s%s", s, $2; s = " " }'))"; fi
  # the AIC chip runs only on XGIMI's own AIC driver (the last firmware of VENDOR_OK): Lumen OS brings none, so the first would leave it
  # without Wi-Fi and Bluetooth. Refused before anything is written, also when an older Lumen OS runs on it
  if [ "${P6_CHIPID%%:*}" = 368b ] && ! p6_vendor_aic "$fw"; then
    p6_log "pre-check: refused, AIC chip $P6_CHIPID on firmware $fw without XGIMI's AIC driver"
    die "$(m aic_chip_firmware_no_driver "$P_NAME" "$P6_CHIP" "$fw" "$(p6_fw_last)" "$(p6_restore_url "$(p6_fw_last)")" "$(p6_restore_md5 "$(p6_fw_last)")")"
  fi
  # power: an erase or a write cut off by an empty battery leaves the projector without a system
  if [ -n "$P6_LVL" ] && [ "$P6_LVL" -lt "$P6_MIN_BATTERY" ]; then
    p6_log "pre-check: refused, battery $P6_LVL"
    die "$(m battery_charge_least_power_adapter "$P6_LVL" "$P6_MIN_BATTERY")"
  fi
  if [ "$P6_AD" = 0 ]; then
    p6_log "pre-check: refused, on battery"
    die "$(m projector_runs_battery_connect)"
  fi
  if [ -n "$P6_LVL" ] && [ "$P6_AD" = 1 ]; then
    ok "$(m battery_power_adapter_connected "$P6_LVL")"
  else
    say "$(m installer_could_not_read_battery)${P6_LVL:+ ($P6_LVL %)}"
    ask "$(m power_adapter_connected_projector "$P6_MIN_BATTERY")" \
      || die "$(m connect_power_adapter_charge "$P6_MIN_BATTERY")"
    p6_log "pre-check: power confirmed by the user"
  fi
  # the newer batch (memory play6-wifi-chip-variants): the first-batch stock .bin kills its Wi-Fi and Bluetooth
  if [ "$pre" = XHF ] || [ "${P6_CHIPID%%:*}" = 368b ]; then
    echo
    m newer_batch_serial_xhf_aic "$P_NAME" "$(p6_fw_first)" "$(p6_fw_last)" "$(p6_restore_url "$(p6_fw_last)")" "$(p6_restore_md5 "$(p6_fw_last)")"; echo
    ask "$(m install_lumen_os_projector)" || die "$(m cancelled_nothing_written)"
    p6_log "pre-check: newer batch confirmed by the user"
  fi
  # what is in the USB port at power-on matters: a FAT32 stick is good, a USB Ethernet adapter or an A-to-A cable is not
  if [ -n "$P6_OTHER" ]; then
    warn "$(m usb_device_not_usb_stick "$P6_OTHER" "$P_NAME")"
    if ask "$(m device_projectors_only_connection)"; then
      say "$(m keep_now_when_installer_asks)"
      p6_log "pre-check: other USB device kept as the network: $P6_OTHER"
    else
      printf '%s ' "$(m take_out_projectors_usb_port)"
      read -r a
      p6_usb_scan
      [ -z "$P6_OTHER" ] || die "$(m usb_device_still_projectors_usb "$P6_OTHER")"
      ok "$(m no_other_device_usb_port)"
      p6_log "pre-check: other USB device removed"
    fi
  fi
  if [ "$P6_STICK" = 1 ] && [ -n "$fs" ] && [ "$fs" != vfat ]; then
    warn "$(m usb_stick_projector_not_fat32 "$fs" "$P_NAME")"
  fi
  say "$(m every_power_during_install_keep)"
  P6_PRE_DONE=1
}

p6_noboot_help() {  # the projector did not come back after a start: what to do, and the way back for its batch
  local chip pre
  chip=$(state_get chip); pre=$(state_get serial_prefix)
  p6_log "no start reported (serial $pre, chip ${chip:-?})"
  echo
  m if_projector_not_come_back "$(p6_logpath)" "$P_NAME"; echo
  case "$pre:$chip" in
    XHF:*|*:368b:*) m projector_serial_chip_newer_batch "$pre" "${chip:-?}" "$(p6_fw_first)" "$(p6_fw_last)" "$(p6_restore_url "$(p6_fw_last)")" "$(p6_restore_md5 "$(p6_fw_last)")" ;;
    *:0e8d:*) m projector_serial_mediatek_chip_bin "$pre" "$chip" "$(p6_fw_back "$chip" "$pre")" ;;
    *) m serial_xhn_mediatek_wi_fi "$(p6_fw_back "" "$pre")" "$(p6_fw_first)" "$(p6_fw_last)" ;;
  esac
  echo
}

p6_marker_write() {  # the check file for 'verify' (a real wipe removes /data/local/tmp); 1 = not written
  local tok got
  tok="lumen-$(date +%Y%m%d%H%M%S)-$$"
  adbs shell "echo $tok > $P6_MARKER" >/dev/null 2>&1
  got=$(adbs shell cat "$P6_MARKER" 2>/dev/null | tr -d '\r')
  [ "$got" = "$tok" ] || return 1
  state_set wipe_marker "$tok"
}
p6_bcb_make() {  # FILE: the erase request, 2048 bytes (see P6_BCB_ARGS)
  dd if=/dev/zero of="$1" bs=2048 count=1 2>/dev/null
  printf 'boot-recovery' | dd of="$1" conv=notrunc 2>/dev/null
  printf "$P6_BCB_ARGS" | dd of="$1" bs=1 seek=64 conv=notrunc 2>/dev/null
}
p6_bcb_write() {  # fastbootd, system written: the erase request into misc; 1 = not written (then the earlier way)
  local f rc
  f=$SD/bcb.bin
  mkdir -p "$SD"; p6_bcb_make "$f"
  [ "$(wc -c < "$f" | tr -d ' ')" = 2048 ] && [ "$(sha256 "$f")" = "$P6_BCB_SHA" ] || { rm -f "$f"; p6_fb_stop "internal: the erase request is not the known one."; }
  say "$(m writing_erase_request_xgimis)"
  P6_BCB_OK=1; fb_do flash misc "$f"; rc=$?; P6_BCB_OK=0
  rm -f "$f"
  if [ "$rc" = 0 ]; then state_set step_bcb done; p6_log "erase request written"; return 0; fi
  state_set step_bcb failed; p6_log "erase request refused by fastbootd"
  warn "$(m fastboot_mode_did_not_take)"
  return 1
}

play6_boot_fresh() {  # the start after the write: XGIMI's recovery erases the data, then the first, light start of Lumen OS
  local a
  [ -n "$ADB_T" ] || ADB_T=$(state_get ip)
  echo
  m projector_now_starts_xgimis; echo
  p6_log "light first start: waiting for the user"
  if ! ask "$(m wait_lumen_os_projector_first)"; then
    p6_log "light first start: not seen"
    p6_noboot_help
    die "$(m when_lumen_os_shows_run)"
  fi
  # erased: the projector is off Wi-Fi now. Still answering with the old data: the recovery did not take the request.
  say "$(m checking_old_data_gone_up)"
  if [ -n "$ADB_T" ] && wifi_connect 60; then
    p6_identity
    case "$(p6_marker)" in
      there)
        p6_log "light first start: the old data is still there"
        warn "$(m projector_still_has_old_data)"
        # from here on the earlier way: its messages ("Nothing was erased.") and a resumed run go straight to boot1
        state_set step_bcb ignored
        play6_boot1
        return 0 ;;
      gone) ok "$(m data_erased_check_file_written)"
            state_set step_wipe done ;;
      *) warn "$(m check_file_could_not_read)"
         state_set step_wipe requested ;;
    esac
  else
    ok "$(m projector_off_wi_fi_data)"
    state_set step_wipe requested
    WIPED_NOW=1
  fi
  p6_log "light first start: done (step_wipe=$(state_get step_wipe))"
  state_set step_boot1 done
}
p6_gapps_fresh_fill() {  # one pass after the light first start: debugging on again, the Google apps in, then one more reset
  local a
  if [ -z "$GAPPS_WITH" ]; then p6_gapps_fill_step; return 0; fi   # asks whether to finish without Google
  echo
  m lumen_os_runs_clean_data "$P_NAME"; echo
  printf '%s ' "$(m press_enter_when_done)"
  read -r a
  [ -n "$ADB_T" ] || ADB_T=$(state_get ip)
  wifi_connect 600 || die "$(p6_noconn_text 600) $(m run_same_command_again_continues)"
  # the fill is followed by Android's factory reset (play6_install): the first start after it sets Google up.
  # The check file of the erase before the first start must not count for that reset.
  state_set step_wipe ""; state_set wipe_marker ""; ERASE_NOW=1
  p6_gapps_fill_step
}

p6_bound_text() {  # version from the name (empty: an own build): what binds the image without reading its content
  if [ -n "$1" ]; then
    m signed_sha256sums_lists_file_lumen "$1"
  else
    m own_build_unsigned_image
  fi
}
p6_image_props() {  # the image's properties in the order init reads them (a later file wins: product is read last)
  local p
  for p in /system/etc/prop.default /system/build.prop /system/system_ext/etc/build.prop /system/product/etc/build.prop; do
    debugfs -R "cat $p" "$IMG" 2>/dev/null
  done
  return 0
}

play6_check_image() {  # the release image of this projector: name, file system, size, signature, checksum, content
  local name dir sums sig cert pub want got a f sz bp v sec nv=""
  find_image
  name=$(basename "$IMG"); dir=$(dirname "$IMG"); sums="$dir/SHA256SUMS"; sig="$sums.sig"; cert="$HERE/$P_CERT"
  case "$name" in *"$P_TOKEN"*) ;; *) die "$(m not_image_name_must_contain "$name" "$P_NAME" "$P_TOKEN")" ;; esac
  case "$name" in *PRIVATE*) die "$(m private_image_never_installed "$name" "$P_NAME")" ;; esac
  if [ "$UNSIGNED" = 0 ]; then
    case "$name" in *-nogms-*) ;; *) die "$(m not_release_file_has_lumen "$name" "$P_NAME")" ;; esac
    # the release version is in the name, and the signed SHA256SUMS lists the image under that name: a file of
    # another release (signed with the same key) next to this installer stops here, before anything is written
    [ -n "${VERSION:-}" ] || die "internal: release.conf has no VERSION: re-download the installer of the $P_NAME release"
    case "$name" in "lumen-os-$P_TOKEN-"*"-nogms-system.img") nv=${name#"lumen-os-$P_TOKEN-"}; nv=${nv%-nogms-system.img} ;; esac
    [ -n "$nv" ] || die "$(m not_named_like_release_file "$name" "$P_TOKEN")"
    [ "$nv" = "$VERSION" ] || die "$(m lumen_os_but_installer_download "$name" "$nv" "$VERSION" "$P_NAME")"
  fi
  # the file system, read without any tool: raw ext4 has 53 ef at byte 1080
  if [ "$P_FS" = ext4 ] && [ "$(od -An -tx1 -j1080 -N2 "$IMG" 2>/dev/null | tr -d ' \n')" != 53ef ]; then
    if [ "$(od -An -tx1 -N4 "$IMG" 2>/dev/null | tr -d ' \n')" = 3aff26ed ]; then
      die "$(m sparse_image_not_release_file "$name")"
    fi
    die "$(m not_ext4_system_image_nothing "$name")"
  fi
  sz=$(wc -c < "$IMG" | tr -d ' ')
  [ $((sz % 4096)) = 0 ] || die "$(m has_size_not_multiple_4096 "$name")"
  if [ -f "$sums" ] && [ -f "$sig" ] && [ -f "$cert" ] && command -v openssl >/dev/null 2>&1; then
    pub=$(mktemp)
    openssl x509 -in "$cert" -pubkey -noout > "$pub"
    openssl dgst -sha256 -verify "$pub" -signature "$sig" "$sums" >/dev/null 2>&1 \
      || { rm -f "$pub"; die "$(m sha256sums_not_signed_lumen_os_2 "$P_NAME")"; }
    rm -f "$pub"
    ok "$(m sha256sums_signature_lumen_os_key "$P_NAME")"
  elif [ "$UNSIGNED" = 1 ]; then
    warn "$(m unsigned_image_image_not)"
    if [ "$(state_get unsigned_ok)" != "$name:$(filekey "$IMG")" ]; then
      printf '%s ' "$(m type_unsigned_install_anyway "$name")"
      read -r a
      [ "$a" = UNSIGNED ] || die "$(m cancelled_nothing_written)"
      state_set unsigned_ok "$name:$(filekey "$IMG")"
    fi
    if [ ! -f "$sums" ]; then   # a list that names the image, or the image's own .sha256 (tools/play6/build_test.sh)
      sums=""
      for f in "$dir"/SHA256SUMS* "$IMG.sha256"; do
        case "$f" in *.sig) continue ;; esac
        [ -f "$f" ] && awk -v n="$name" '$2==n || $2=="*"n {f=1} END{exit !f}' "$f" && { sums=$f; break; }
      done
    fi
  else
    [ -f "$sums" ] || die "$(m no_sha256sums_next_image_cannot)"
    [ -f "$sig" ] || die "$(m no_sha256sums_sig_next_image)"
    [ -f "$cert" ] || die "$(m installer_certificate_missing_re "$P_CERT" "$P_NAME")"
    die "$(m openssl_needed_check_image)"
  fi
  if [ -n "$sums" ] && [ -f "$sums" ]; then
    want=$(awk -v f="$name" '$2==f || $2=="*"f {print $1}' "$sums")
    [ -n "$want" ] || die "$(m not_listed "$name" "$(basename "$sums")")"
    if [ "$FORCE_HASH" = 1 ] || [ "$(state_get image_ok)" != "$want:$(filekey "$IMG")" ]; then
      say "$(m checking_image_checksum_about)"
      got=$(sha256 "$IMG")
      [ "$got" = "$want" ] || { state_set image_ok none; die "$(m checksum_mismatch_image_damaged)"; }
      state_set image_ok "$want:$(filekey "$IMG")"
    fi
    ok "$name sha256 ${want:0:16}…"
  else
    warn "$(m unsigned_image_without_any)"
  fi
  # what the image says about itself, when debugfs (e2fsprogs) is installed. Without it the name (its version,
  # checked above against release.conf) and the signed SHA256SUMS (which lists the file under that name) bind the
  # image to this release; this also catches a release built wrong.
  if command -v debugfs >/dev/null 2>&1; then
    bp=$(p6_image_props)
    if [ -n "$bp" ]; then
      v=$(printf '%s\n' "$bp" | sed -n "s/^$(p6_lprop)=//p" | tail -1)
      [ "$v" = "$(p6_lval)" ] || die "$(m not_lumen_os_nothing_written "$name" "$P_NAME" "$(p6_lprop)" "$v")"
      v=$(printf '%s\n' "$bp" | sed -n "s/^$P_VERSION_PROP=//p" | tail -1)
      sec=$(printf '%s\n' "$bp" | sed -n 's/^ro\.adb\.secure=//p' | tail -1)
      if [ "$UNSIGNED" = 0 ]; then
        [ "$v" = "${VERSION:-}" ] || die "$(m holds_lumen_os_release_nothing "$name" "$v" "${VERSION:-?}")"
        [ "$sec" = 1 ] || die "$(m test_build_ro_adb_secure "$name" "$sec")"
      fi
      ok "$(m image_lumen_os "$v" "$P_NAME")"
    else
      warn "$(m debugfs_could_not_read_image "$(p6_bound_text "$nv")")"
    fi
  else
    say "$(m image_content_not_read_debugfs "$(p6_bound_text "$nv")")"
  fi
  ok "$(m edition_lumen_os_without_google)"
}

play6_check() {
  local free
  check_tools
  play6_adb 60 || die "$(p6_noconn_text)"
  play6_device
  p6_prechecks
  free=$(df -k "$HOME" | awk 'NR==2{print $4}')
  [ "${free:-0}" -ge 4194304 ] || warn "$(m less_4_gb_free_computer)"
  play6_check_image
  ok "$(m check_passed_nothing_written)"
  state_set step_check done
}

p6_in_fastboot() { [ -n "$SERIAL" ] && fastboot devices 2>/dev/null | awk '{print $1}' | grep -qx "$SERIAL"; }
p6_fb_wait() {  # seconds: the projector (SERIAL) in fastboot mode on the cable
  local i=0
  while [ "$i" -lt "$1" ]; do
    p6_in_fastboot && return 0
    [ "$i" -gt 0 ] && [ $((i % 60)) = 0 ] && say "$(m still_waiting_fastboot_mode)"
    sleep 2; i=$((i + 2))
  done
  return 1
}
p6_fb_stop() {  # message: leave fastbootd for the old system, nothing was written
  fb reboot >/dev/null 2>&1
  die "$1 $(m nothing_written_unplug_cable)"
}
gv_val() { printf '%s\n' "$GV" | awk -F: -v k="(bootloader) $1" '$1==k {sub(/^[^:]*:/,""); gsub(/[ \r]/,""); print; exit}'; }
gv_size() { printf '%s\n' "$GV" | sed -n "s/^(bootloader) partition-size:$1: *\(0x[0-9a-fA-F]*\).*/\1/p" | head -n 1; }
play6_fbd_check() {  # fastbootd: this Play 6 (serial), its firmware and the known layout of super; else STOP
  local why="" l want wantg v fw=0
  GV=$(fb getvar all 2>&1)
  [ "$(gv_val is-userspace)" = yes ] || why=$(m not_fastbootd)
  [ -n "$why" ] || [ "$(gv_val product)" = "$P_FB_PRODUCT" ] || why="$(m fastbootd_not_one "$P_NAME") ($(gv_val product))"
  [ -n "$why" ] || [ "$(gv_val unlocked)" = yes ] || why=$(m bootloader_locked)
  [ -n "$why" ] || [ "$(gv_val serialno)" = "$SERIAL" ] || why="$(m another_projector_fastboot_mode) (serialno $(gv_val serialno), $(m expected) $SERIAL)"
  if [ -z "$why" ]; then case "$(gv_val slot-count)" in ''|0) ;; *) why="slot-count $(gv_val slot-count)" ;; esac; fi
  [ -n "$why" ] || [ -z "$(gv_val current-slot)" ] || why="current-slot $(gv_val current-slot)"
  [ -n "$why" ] || [ "$(gv_val super-partition-name)" = super ] || why="super-partition-name '$(gv_val super-partition-name)'"
  l=$(printf '%s\n' "$GV" | sed -n 's/^(bootloader) is-logical:\([^:]*\):yes.*/\1/p' | LC_ALL=C sort -u | tr '\n' ' ' | sed 's/ $//')
  want=$(printf '%s\n' $P_LOGICAL | LC_ALL=C sort -u | tr '\n' ' ' | sed 's/ $//')
  # the Google services add-on ('gapps') adds one partition of its own
  wantg=$(printf '%s\n' $P_LOGICAL "$P6_GAPPS" | LC_ALL=C sort -u | tr '\n' ' ' | sed 's/ $//')
  [ -n "$why" ] || [ "$l" = "$want" ] || [ "$l" = "$wantg" ] || why="$(m partitions_super_not_known_ones) ($l)"
  if [ -z "$why" ]; then
    for v in $P_VENDOR_OK; do case "$(gv_val vendor-fingerprint)" in */"${v#v}":*) fw=1 ;; esac; done
    [ "$fw" = 1 ] || why="$(m xgimi_firmware_not_supported) ($(gv_val vendor-fingerprint))"
  fi
  [ -z "$why" ] || p6_fb_stop "$(m fastboot_mode_check_failed): $why."
  ok "$(m fastboot_mode "$P_NAME" "$SERIAL")"
}
p6_room() {  # [bytes]: the image must fit into super next to the other logical partitions (each rounded up to 1 MiB);
  # with --gapps-zip the image and lumen_gapps at that size together (an existing lumen_gapps is resized to it)
  local sup p sz used=0 room need
  sup=$(gv_size super)
  [ -n "$sup" ] || p6_fb_stop "$(m fastbootd_did_not_report_size)"
  for p in $P_LOGICAL; do
    [ "$p" = system ] && continue
    sz=$(gv_size "$p")
    [ -n "$sz" ] || p6_fb_stop "$(m fastbootd_did_not_report_size_2 "$p")"
    used=$(( used + (sz + 1048575) / 1048576 * 1048576 ))
  done
  sz=$(gv_size "$P6_GAPPS")   # the Google services add-on ('gapps') keeps its space
  [ -n "${1-}" ] || [ -z "$sz" ] || used=$(( used + (sz + 1048575) / 1048576 * 1048576 ))
  room=$(( sup - used - P_RESERVE ))
  sz=$(wc -c < "$IMG" | tr -d ' ')
  if [ -n "${1-}" ]; then
    need=$(( (sz + 1048575) / 1048576 * 1048576 + ($1 + 1048575) / 1048576 * 1048576 ))
    [ "$need" -le "$room" ] || p6_fb_stop "$(m image_google_services_not_fit "$((room / 1048576))" "$((need / 1048576))")"
    return 0
  fi
  [ "$sz" -le "$room" ] || p6_fb_stop "$(m image_not_fit_super_mb "$((room / 1048576))" "$(( (sz + 1048575) / 1048576 ))")"
}
p6_cable_out() {  # after 'fastboot reboot': the projector does not start while the computer's cable is in
  local a
  echo
  m written_unplug_cable_projector_now "$P_NAME"; echo
  printf '%s ' "$(m press_enter_when_cable_out)"
  read -r a
}

play6_write() {  # check, confirmation, cable, fastbootd, write system, restart (resumes in fastbootd)
  local a infb=0 k
  check_tools
  if [ -n "$(state_get step_fastboot)" ] && [ "$(state_get step_flash)" != done ] && p6_in_fastboot; then
    infb=1
    if [ "$(state_get step_flash_system)" = done ]; then   # fastboot said OKAY, the restart was not sent
      [ -z "$GAPPS_WITH" ] || state_set gapps_plan "$P6G_SHA"
      if [ -n "$(state_get gapps_plan)" ] && [ "$(state_get step_gapps_part)" != done ]; then play6_fbd_check; p6_gapps_add; fi
      if [ "$KEEP_DATA" = 0 ] && [ "$(state_get wipe_plan)" = bcb ] && [ -z "$(state_get step_bcb)" ]; then play6_fbd_check; p6_bcb_write; fi
      ok "$(m system_already_written_restarting)"
      fb reboot >/dev/null 2>&1
      state_set step_flash done
      p6_cable_out
      return 0
    fi
    say "$(m projector_waits_fastboot_mode)"
  else
    if ! play6_adb 60; then
      # an earlier run sent the projector to fastboot mode: it is neither there (on the cable) nor back in its system
      [ -z "$(state_get step_fastboot)" ] || die "$(m projector_neither_fastboot_mode "$ADB_T" "$P_NAME")"
      die "$(p6_noconn_text)"
    fi
    play6_device
    p6_prechecks
  fi
  FORCE_HASH=1 play6_check_image
  echo
  if [ "$KEEP_DATA" = 1 ]; then
    m writing_lumen_os_system_partition "$P_NAME"; echo
    printf '%s ' "$(m type_write_continue)"
    read -r a
    [ "$a" = WRITE ] || die "$(m cancelled_nothing_written)"
    state_set wipe_plan keep
  else
    m writing_lumen_os_system_partition_2 "$P_NAME"; echo
    if [ -n "$GAPPS_WITH" ]; then
      m gapps_zip_same_fastboot_session "$P6_GAPPS" "$((P6G_PART / 1048576))" "$P6G_NAME"; echo
    fi
    printf '%s ' "$(m type_erase_continue)"
    read -r a
    [ "$a" = ERASE ] || die "$(m cancelled_nothing_written)"
    ERASE_NOW=1
    state_set erase_ok "$(date +%Y%m%d-%H%M%S)"
    state_set wipe_plan bcb
  fi
  # --gapps-zip: the Google services of this install (p6_gapps_fill_step adds them after the first start). A new
  # write takes this run's choice; a write resumed in fastboot mode keeps the saved one unless --gapps-zip is given.
  if [ "$infb" = 0 ] || [ -n "$GAPPS_WITH" ] || [ "$KEEP_DATA" = 1 ]; then state_set gapps_plan "$P6G_SHA"; fi
  if [ "$infb" = 0 ]; then
    for k in step_fastboot step_flash_system step_flash step_boot1 step_wipe step_verify wipe_marker step_gapps_part step_gapps_fill step_bcb; do state_set "$k" ""; done
    # the proof for 'verify' and for the light first start: /data/local/tmp does not survive the erase
    if [ "$KEEP_DATA" = 0 ]; then
      p6_marker_write || die "$(m could_not_write_check_file "$P6_MARKER")"
    fi
    echo
    m take_usb_stick_whatever_out; echo
    printf '%s ' "$(m press_enter_when_cable)"
    read -r a
    say "$(m restarting_fastboot_mode_about_30)"
    # saved first: a restart that happens although adb reports an error (the Wi-Fi connection drops with it) is
    # still continued in fastboot mode by the next run
    state_set step_fastboot "$(date +%Y%m%d-%H%M%S)"
    if ! adbs reboot fastboot >/dev/null 2>&1 && p6_alive; then
      state_set step_fastboot ""
      die "$(m adb_reboot_fastboot_failed)"
    fi
    adb disconnect "$ADB_T" >/dev/null 2>&1
  fi
  p6_fb_wait 180 || die "$(m projector_did_not_appear_cable)"
  play6_fbd_check
  p6_room $(p6_plan_part)
  say "$(m writing_system_about_1_minute)"
  fb_do flash system "$IMG" || die "$(m system_not_written_completely)"
  state_set step_flash_system done
  [ -z "$(state_get gapps_plan)" ] || p6_gapps_add
  if [ "$KEEP_DATA" = 0 ] && [ "$(state_get wipe_plan)" = bcb ]; then p6_bcb_write; fi
  fb reboot >/dev/null 2>&1
  state_set step_flash done
  p6_cable_out
}

p6_write_again() {  # the write did not take effect: the next run (or 'flash') writes system again from the start
  local k
  for k in step_fastboot step_flash_system step_flash step_bcb; do state_set "$k" ""; done
}
play6_boot1() {  # the first start of Lumen OS on the old data: Wi-Fi and debugging carry over from stock
  local i=0 t0 v lum
  [ -n "$ADB_T" ] || ADB_T=$(state_get ip)
  [ -n "$ADB_T" ] || die "internal: no saved address of the projector"
  say "$(m waiting_lumen_os_over_wi)"
  if ! wifi_connect 600; then
    case "$P6_ST" in *unauthorized*)
      die "$(m lumen_os_runs_but_did)" ;;
    esac
    p6_noboot_help
    die "$(m lumen_os_did_not_answer "$P_NAME")"
  fi
  p6_identity
  t0=$SECONDS
  while [ "$(prop sys.boot_completed)" != 1 ]; do
    [ "$i" -lt 300 ] && [ $((SECONDS - t0)) -lt 300 ] || die "$(m lumen_os_did_not_finish)"
    sleep 5; i=$((i + 5))
  done
  lum=$(prop "$(p6_lprop)")
  if [ -z "$lum" ]; then
    p6_write_again
    die "$(m projector_still_runs_xgimis_system)"
  fi
  [ "$lum" = "$(p6_lval)" ] || die "$(m projector_runs_lumen_os_another_2 "$lum")"
  v=$(prop "$P_VERSION_PROP")
  if [ "$UNSIGNED" = 0 ] && [ -n "${VERSION:-}" ] && [ "$v" != "$VERSION" ]; then
    if [ "$(state_get dev_lumen)" = 1 ] && [ "$v" = "$(state_get dev_version)" ]; then
      p6_write_again
      die "$(m projector_still_runs_lumen_os "$v")"
    fi
    # the image was checked against this release before the write (name, signature, checksum): only its own
    # version name differs, which does not make the wipe of this projector any less right
    warn "$(m lumen_os_runs_installer_download "$v" "$VERSION")"
  fi
  ok "$(m lumen_os_started "$v") ($SERIAL, $ADB_T)"
  if [ -n "$(adbs shell pidof "$P6_APP" 2>/dev/null | tr -d '\r')" ]; then ok "$(m projector_app_running)"
  else warn "$(m projector_app_not_running_yet "$P6_APP")"; fi
  state_set ip "$ADB_T"
  state_set step_boot1 done
}

p6_root() {  # adb root restarts adbd, so connect again. 0 = root; 1 = this system gives no root (not userdebug);
  # 2 = no answer after 'adb root' (the allow prompt was not accepted, or the network): try again later;
  # 3 = Developer options > Rooted debugging is off (LineageOS adbd asks its adb_root service first and answers
  #     "ADB Root access is disabled by system setting"; Play 6 AIC test unit 2026-10-28)
  local out
  [ "$(prop ro.debuggable)" = 1 ] || return 1
  [ "$(adbs shell id -u 2>/dev/null | tr -d '\r')" = 0 ] && return 0
  out=$(adbs root 2>&1)
  case "$out" in *"disabled by system setting"*) return 3 ;; esac
  sleep 3
  wifi_connect 60 || return 2
  [ "$(adbs shell id -u 2>/dev/null | tr -d '\r')" = 0 ] || return 1
}

play6_wipe() {  # Android's own factory reset on the first Lumen OS start; XGIMI's recovery carries it out
  local tok got out i=0 t0 a rc
  [ "$(state_get step_boot1)" = done ] || die "internal: no factory reset before Lumen OS has started"
  [ "$KEEP_DATA" = 0 ] || die "internal: no factory reset with --keep-data"
  [ -n "$ADB_T" ] || ADB_T=$(state_get ip)
  if ! wifi_connect 120; then
    # a factory reset asked for by an earlier run (cut off before it saved that) erases Wi-Fi and turns debugging off
    if [ -n "$(state_get wipe_marker)" ]; then
      case "$P6_ST" in *unauthorized*) ;; *)
        die "$(m projector_not_answer_over_wi "$ADB_T" "$P_NAME")" ;;
      esac
    fi
    die "$(p6_noconn_text 120)"
  fi
  p6_identity
  [ "$(prop "$(p6_lprop)")" = "$(p6_lval)" ] || die "$(m projector_not_run_lumen_os_2 "$P_NAME")"
  # an earlier run asked for the reset and was cut off before it saved that: the check file tells what happened
  if [ -n "$(state_get wipe_marker)" ] && [ "$(p6_marker)" = gone ]; then
    ok "$(m data_already_erased_check_file)"
    state_set step_wipe done
    return 0
  fi
  if [ "$ERASE_NOW" != 1 ]; then
    echo
    if [ "$(state_get step_bcb)" = done ] && [ "$(state_get step_gapps_fill)" = done ]; then
      m google_apps_copied_next_androids; echo
    else
      m lumen_os_runs_old_data; echo
    fi
    printf '%s ' "$(m type_erase_continue)"
    read -r a
    [ "$a" = ERASE ] || die "$(m cancelled_nothing_erased)"
    ERASE_NOW=1
  fi
  # the proof for 'verify': /data/local/tmp does not survive a real wipe
  p6_marker_write || die "$(m could_not_write_check_file_2 "$P6_MARKER")"
  p6_root; rc=$?
  case "$rc" in
    0) ;;
    2) die "$(m after_adb_root_projector_did)" ;;
    *) [ "$rc" = 3 ] && say "$(m root_debugging_off_settings_device)"
       warn "$(m adb_root_not_possible_system_2)"
       say "$(m projector_settings_device)"
       state_set step_wipe manual
       return 0 ;;
  esac
  say "$(m asking_android_factory_reset)"
  # --user 0: MasterClearReceiver wipes only the sending user when that is not user 0
  out=$(adbs shell am broadcast --user 0 -a android.intent.action.FACTORY_RESET -p android --receiver-foreground \
        --es android.intent.extra.REASON lumen-install 2>&1 | tr -d '\r')
  case "$out" in
    *"Broadcast completed"*) ;;
    *) die "$(m factory_reset_not_accepted_data "$out")" ;;
  esac
  # the projector restarts into XGIMI's recovery: it stops answering. Asked on a new connection each time, since
  # the computer's old one can still say 'device' for a while after the projector went away.
  t0=$SECONDS
  while p6_alive; do
    [ "$i" -lt 60 ] && [ $((SECONDS - t0)) -lt 60 ] || die "$(m projector_still_answers_minute)"
    sleep 5; i=$((i + 5))
  done
  adb disconnect "$ADB_T" >/dev/null 2>&1
  state_set step_wipe requested
  WIPED_NOW=1
  echo
  m projector_restarts_xgimis_recovery; echo
  if ask "$(m wait_lumen_home_projector_up)"; then
    ok "$(m lumen_os_started_clean)"
  else
    warn "$(m press_power_button_once_if "$P_NAME")"
    p6_noboot_help
  fi
}

play6_verify() {  # [seconds]: over Wi-Fi, after the wipe (the user joined Wi-Fi and turned debugging on again)
  local v sec n s flags="" st
  [ -n "$ADB_T" ] || ADB_T=$(state_get ip)
  if [ -z "$ADB_T" ] && [ -n "$SERIAL" ]; then ADB_T=$(p6_discover "$SERIAL"); fi   # only this projector, by its serial
  P6_ST=""
  if [ -z "$ADB_T" ] || ! wifi_connect "${1:-60}"; then
    case "$P6_ST" in
      *unauthorized*)
        warn "$(m projector_did_not_allow_computer_2 "$ADB_T")" ;;
      *)
        warn "$(m no_adb_connection_projector_over "$P_NAME")" ;;
    esac
    return 0
  fi
  p6_identity
  [ "$(prop sys.boot_completed)" = 1 ] && ok "$(m started)" || warn "sys.boot_completed=$(prop sys.boot_completed)"
  [ "$(prop "$(p6_lprop)")" = "$(p6_lval)" ] || die "$(m projector_not_run_lumen_os_3 "$P_NAME")"
  v=$(prop "$P_VERSION_PROP"); sec=$(prop ro.adb.secure)
  if [ "$UNSIGNED" = 0 ] && [ -n "${VERSION:-}" ] && [ "$v" != "$VERSION" ]; then warn "Lumen OS $v ($(m expected_2) $VERSION)"
  else ok "Lumen OS $v ($SERIAL, $ADB_T)"; fi
  [ "$sec" = 1 ] && ok "$(m debugging_asks_before_new_computer)" || warn "ro.adb.secure=$sec ($(m test_build))"
  st=$(state_get step_wipe)
  case "$st" in
    requested|manual|done)
      case "$(p6_marker)" in
        there)
          warn "$(m data_not_erased_check_file)"
          if ask "$(m erase_all_data_now_androids)"; then
            ERASE_NOW=0; play6_wipe; return 0
          fi ;;
        gone)
          ok "$(m data_erased_check_file_before)"
          state_set step_wipe done ;;
        *) warn "$(m check_file_factory_reset_could)" ;;
      esac
      [ -z "$(adbs shell pm path "$P6_TUNER" 2>/dev/null | tr -d '\r')" ] && ok "$(m systemui_tuner_stock_gone)" || warn "$(m systemui_tuner_stock_still)"
      n=$(adbs shell pm list packages -3 2>/dev/null | tr -d '\r' | grep -c '^package:')
      [ "$n" = 0 ] && ok "$(m no_apps_before)" || say "$(m user_apps "$n")" ;;
    keep) ok "$(m data_kept_keep_data)" ;;
  esac
  for s in "global device_provisioned" "secure user_setup_complete" "secure tv_user_setup_complete"; do
    flags="$flags$(adbs shell settings get $s 2>/dev/null | tr -d '\r')"
  done
  [ "$flags" = 111 ] && ok "$(m projector_marked_set_up_home)" \
    || warn "$(m projector_not_marked_set_up "$flags")"
  [ -n "$(adbs shell pidof "$P6_APP" "$P6_APP_OLD" 2>/dev/null | tr -d '\r')" ] && ok "$(m projector_app_running)" || warn "$(m projector_app_not_running "$P6_APP")"
  adbs shell dumpsys media.audio_policy 2>/dev/null | grep -q "Output" && ok "$(m audio_outputs_present)" || warn "$(m no_audio_outputs_listed)"
  state_set step_verify done
}

play6_install() {  # write (with the erase request), first start, wipe: each step once, continued where it stopped
  [ "$(state_get step_flash)" = done ] || play6_write
  if [ "$(state_get step_boot1)" != done ]; then
    # the erase request in misc: XGIMI's recovery erases before the first start. Without it (--keep-data, refused by
    # fastboot mode, or an install begun by an older installer): the first start on the old data, the wipe after it
    if [ "$KEEP_DATA" = 0 ] && [ "$(state_get step_bcb)" = done ]; then play6_boot_fresh; else play6_boot1; fi
  fi
  if [ -n "$(state_get gapps_plan)" ] && [ "$(state_get step_gapps_fill)" != done ]; then
    case "$(state_get step_wipe)" in
      '') p6_gapps_fill_step ;;                                                  # on the old data, as before
      requested|done) [ "$(state_get step_bcb)" = done ] && p6_gapps_fresh_fill ;;  # on clean data
    esac
  fi
  if [ -z "$(state_get step_wipe)" ]; then
    if [ "$KEEP_DATA" = 1 ]; then state_set step_wipe keep; else play6_wipe; fi
  fi
}
play6_flash() {  # the 'flash' command: a new write, unless a write waits in fastbootd (then it continues there)
  if ! { [ -n "$(state_get step_fastboot)" ] && [ "$(state_get step_flash)" != done ] && p6_in_fastboot; }; then
    # a finished earlier write leaves nothing to continue: its step_fastboot must not count for this new write
    [ "$(state_get step_flash)" != done ] || p6_write_again
  fi
  play6_install
  play6_done
}
play6_done() {
  local w
  w=$(state_get step_wipe)
  echo
  case "$w" in
    keep)
      [ "$(state_get step_verify)" = done ] || play6_verify 30
      m done_lumen_os_runs_data "$P_NAME"; echo ;;
    manual)
      m lumen_os_written_finish_factory; echo ;;
    *)
      # a later run: the projector may answer again (Wi-Fi joined, debugging on): then check it
      if [ "$WIPED_NOW" = 0 ] && [ "$(state_get step_verify)" != done ]; then
        [ -n "$ADB_T" ] || ADB_T=$(state_get ip)
        if [ -n "$ADB_T" ] && wifi_connect 0; then play6_verify 0; echo; fi
      fi
      m done_projector_settings_network "$P_NAME"; echo
      if [ -n "$(state_get gapps_plan)" ] && [ "$(state_get step_gapps_fill)" = done ]; then
        ok "$(m google_services_after_joining_wi "$P_NAME")"
      fi ;;
  esac
  echo "  $(m guide): $(p6_guide)"
}
play6_all() {
  [ -z "$GAPPS_WITH" ] || p6_gapps_plan
  [ "$(state_get step_check)" = done ] || play6_check
  if [ -z "$(state_get step_backup)" ] && ! p6_in_fastboot; then
    if ask "$(m make_backup_apps_files_first)"; then cmd_backup; else state_set step_backup skipped; fi
  fi
  play6_install
  play6_done
}

# ------------------------------------------------------------------ XGIMI Play 6: gapps and gsf (the Google services add-on)
# The user's own download of MindTheGapps for 32-bit Android 14 TV (only a zip whose sha256 is in
# lib/play6/gapps_allow.txt) goes into the logical partition lumen_gapps in super (no slot suffix), which the
# image's /system/etc/xgimi/lumen_gapps.sh mounts read-only at every start and lays over /system
# (sys.lumen.gapps: none | off | mount_failed | bad:<what> | mounted:<n>). 'gapps --zip FILE':
#   1. checks: the zip (sha256, on this computer), the projector over Wi-Fi (Lumen OS for the Play 6 with the
#      add-on support, no Google built in, adb root); lib/play6/gapps_fill.sh, pushed to the projector with
#      the allow-list and the sysconfig layer, checks the rest (tools, room in /data for the zip). Google
#      already on (mounted): it stops, nothing written ('gapps --remove' first to put them in again);
#   2. gapps_fill.sh 'off' writes /cache/lumen_gapps_off, so that the next starts leave the partition unmounted;
#   3. fastboot mode over the A-to-A cable: room in super (else it stops, nothing written in super), create
#      lumen_gapps with the allow-list's part= size, or resize an existing one to it; restart, cable out;
#   4. Lumen OS back over Wi-Fi, adb root: the zip is pushed, gapps_fill.sh formats the partition (the
#      projector's own mke2fs: no e2fsprogs on the computer), fills it with exactly the allow-listed files
#      (each checked by sha256 and size), unmounts, checks it with e2fsck and removes the 'off' file;
#   5. the data wipe of the install (Android's factory reset, carried out by XGIMI's recovery: play6_wipe),
#      after which the first start sets Google up; --keep-data: a restart, then sys.lumen.gapps must say mounted.
# 'gapps --remove': deletes lumen_gapps in fastboot mode over the cable, then the same wipe (--keep-data: not).
# 'gapps': the add-on's state. 'gsf': the Google Services Framework ID for google.com/android/uncertified.
P6_GAPPS=lumen_gapps
GAPPS_DIR=/data/local/tmp/lumen-gapps
P6_GAPPS_LIB=$HERE/lib/play6

gapps_field() { printf '%s\n' "$1" | tr ' ' '\n' | sed -n "s/^$2=//p" | head -n 1; }    # zip= line, key -> value
gapps_sh() { adbs shell sh "$GAPPS_DIR/fill.sh" "$@" 2>&1 | tr -d '\r'; }
p6_gapps_line() { awk -v z="zip=$1" '$1 == z' "$P6_GAPPS_LIB/gapps_allow.txt" 2>/dev/null | head -n 1; }
p6_gapps_push() {  # fill.sh, the allow-list and the sysconfig layer into GAPPS_DIR on the projector
  local f
  adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1
  adbs shell mkdir -p "$GAPPS_DIR" >/dev/null 2>&1
  for f in gapps_fill.sh:fill.sh gapps_allow.txt:allow.txt lumen-gapps.xml:lumen-gapps.xml; do
    adbs push "$P6_GAPPS_LIB/${f%%:*}" "$GAPPS_DIR/${f#*:}" >/dev/null 2>&1 || die "adb push lib/play6/${f%%:*}"
  done
}
p6_lumen_only() {  # connected: Lumen OS for this projector runs (play6_device said so), else STOP
  [ "$(state_get dev_lumen)" = 1 ] || die "$(m projector_runs_xgimis_system "$P_NAME")"
}
p6_root_or_die() {  # adb root over Wi-Fi, else STOP (nothing written yet)
  local rc
  p6_root; rc=$?
  case "$rc" in
    0) ;;
    2) die "$(m after_adb_root_projector_did_2)" ;;
    3) die "$(m root_debugging_off_projector_turn)" ;;
    *) die "$(m adb_root_not_possible_system)" ;;
  esac
}
p6_wait_lumen() {  # after a restart: Lumen OS of this projector back over Wi-Fi and started (else STOP with $1)
  local i=0 t0
  say "$(m waiting_lumen_os_over_wi_2)"
  wifi_connect 600 || die "$(m lumen_os_did_not_answer_2) $1"
  p6_identity
  t0=$SECONDS
  while [ "$(prop sys.boot_completed)" != 1 ]; do
    [ "$i" -lt 300 ] && [ $((SECONDS - t0)) -lt 300 ] || die "$(m lumen_os_did_not_finish_2) $1"
    sleep 5; i=$((i + 5))
  done
  [ "$(prop "$(p6_lprop)")" = "$(p6_lval)" ] || die "$(m projector_not_run_lumen_os_3 "$P_NAME")"
}
p6_to_fastboot() {  # Lumen OS runs: cable in, restart into fastboot mode, check it there
  local a
  echo
  m take_usb_stick_out_projectors; echo
  printf '%s ' "$(m press_enter_when_cable)"
  read -r a
  say "$(m restarting_fastboot_mode_about_30)"
  if ! adbs reboot fastboot >/dev/null 2>&1 && p6_alive; then
    die "$(m adb_reboot_fastboot_failed_2)"
  fi
  adb disconnect "$ADB_T" >/dev/null 2>&1
  p6_fb_wait 180 || die "$(m projector_did_not_appear_cable_2)"
  play6_fbd_check
}
p6_super_free() {  # bytes of super that no logical partition uses (each rounded up to 1 MiB), minus SUPER_RESERVE
  local sup p sz used=0
  sup=$(gv_size super)
  [ -n "$sup" ] || { echo 0; return; }
  for p in $(printf '%s\n' "$GV" | sed -n 's/^(bootloader) is-logical:\([^:]*\):yes.*/\1/p' | sort -u); do
    sz=$(gv_size "$p"); [ -n "$sz" ] || continue
    used=$(( used + (sz + 1048575) / 1048576 * 1048576 ))
  done
  echo $(( sup - used - P_RESERVE ))
}
p6_gapps_wipe() {  # the data wipe of the install (Android's factory reset), right after a 'gapps' change
  # play6_wipe works on Lumen OS that has started (step_boot1) and asks again unless ERASE was typed (ERASE_NOW).
  # A check file of an earlier wipe must not count for this one.
  state_set step_boot1 done; state_set wipe_marker ""; state_set step_wipe ""; state_set step_verify ""
  ERASE_NOW=1
  play6_wipe
}

p6_gapps_files() {  # FILE: the zip is there, and the installer's own files for it
  local f
  [ -f "$1" ] || die "$(m no_file "$1")"
  for f in gapps_allow.txt gapps_fill.sh lumen-gapps.xml; do
    [ -f "$P6_GAPPS_LIB/$f" ] || die "internal: lib/play6/$f is missing: re-download the installer of the $P_NAME release"
  done
}
p6_gapps_zipcheck() {  # FILE: the zip on this computer against lib/play6/gapps_allow.txt; sets P6G_SHA, P6G_NAME, P6G_PART
  local zl sc
  say "$(m checking "$(basename "$1")")"
  P6G_SHA=$(sha256 "$1")
  zl=$(p6_gapps_line "$P6G_SHA")
  [ -n "$zl" ] || die "$(m not_mindthegapps_file_installer_2 "$(basename "$1")" "$P_NAME" "${P6G_SHA:0:16}"). $(m nothing_written)"
  P6G_NAME=$(printf '%s\n' "$zl" | cut -d' ' -f2); P6G_PART=$(gapps_field "$zl" part); sc=$(gapps_field "$zl" sysconfig)
  case "$P6G_PART" in ''|*[!0-9]*) die "internal: lib/play6/gapps_allow.txt part=" ;; esac
  [ "$(sha256 "$P6_GAPPS_LIB/lumen-gapps.xml")" = "$sc" ] || die "internal: lib/play6/lumen-gapps.xml is not the allow-listed one: re-download the installer"
  ok "$P6G_NAME, sha256 ${P6G_SHA:0:16}..."
}
p6_gapps_part() {  # part: fastboot mode (GV current): lumen_gapps created, or resized to part; 1 = not (why in P6G_WHY)
  local free cur mb=$(($1 / 1048576))
  free=$(p6_super_free); cur=$(gv_size "$P6_GAPPS"); cur=$(( ${cur:-0} ))
  if [ $(( free + (cur + 1048575) / 1048576 * 1048576 )) -lt "$1" ]; then
    P6G_WHY="$(m not_enough_free_space_super_3 "$(( (free + cur) / 1048576 ))" "$mb")"
    return 1
  fi
  if [ "$cur" = 0 ]; then
    say "$(m creating_mb "$P6_GAPPS" "$mb")"
    fb_do create "$P6_GAPPS" "$1" || { P6G_WHY="$(m could_not_created_2 "$P6_GAPPS")"; return 1; }
  elif [ "$cur" != "$1" ]; then
    say "$(m resizing_mb "$P6_GAPPS" "$mb")"
    fb_do resize "$P6_GAPPS" "$1" || { P6G_WHY="$(m could_not_resized "$P6_GAPPS")"; return 1; }
  else
    ok "$(m there_mb "$P6_GAPPS" "$mb")"
  fi
}

play6_gapps_install() {
  local zip=$GAPPS_ZIP zsha name part have o a mb i
  p6_gapps_files "$zip"
  check_tools
  p6_gapps_zipcheck "$zip"
  zsha=$P6G_SHA; name=$P6G_NAME; part=$P6G_PART
  mb=$((part / 1048576))
  if ! play6_adb 60; then
    # an earlier run may have stopped while the projector waited in fastboot mode on the cable
    if p6_in_fastboot; then
      fb reboot >/dev/null 2>&1
      die "$(m projector_waiting_fastboot_mode)"
    fi
    die "$(p6_noconn_text)"
  fi
  play6_device
  p6_lumen_only
  have=$(prop sys.lumen.gapps)
  case "$have" in
    '') die "$(m lumen_os_projector_has_no "$P_NAME")" ;;
    mounted:*)
      ok "$(m google_services_already_added)"
      return 0 ;;
    none) [ -z "$(prop ro.com.google.gmsversion)" ] || die "$(m projector_runs_lumen_os_google_2)" ;;
  esac
  p6_root_or_die
  echo
  if [ "$KEEP_DATA" = 1 ]; then
    m adding_google_services_installer "$P6_GAPPS" "$mb" "$name"; echo
    say "$(m keep_data_sign_google_later_2)"
    printf '%s ' "$(m type_write_continue)"
    read -r a
    [ "$a" = WRITE ] || die "$(m cancelled_nothing_written)"
  else
    m adding_google_services_installer_2 "$P6_GAPPS" "$mb" "$name"; echo
    if [ "$(state_get step_backup)" != done ] && ask "$(m make_backup_apps_files_first)"; then
      cmd_backup
    fi
    printf '%s ' "$(m type_erase_continue)"
    read -r a
    [ "$a" = ERASE ] || die "$(m cancelled_nothing_written)"
  fi
  # 1. the fill script's own checks on the projector, then the 'off' file (the next starts leave the partition alone)
  p6_gapps_push
  o=$(gapps_sh pre "$zsha" "$(wc -c < "$zip" | tr -d ' ')")
  case "$o" in "OK pre "*) ;; *) adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1; die "$(m projector_not_ready): ${o#FAIL }. $(m nothing_written)" ;; esac
  o=$(gapps_sh off "$zsha")
  adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1
  case "$o" in "OK off"*) ;; *) die "$(m projector_not_ready): ${o#FAIL }. $(m nothing_written)" ;; esac
  # 2. fastboot mode: the partition
  p6_to_fastboot
  p6_gapps_part "$part" || p6_fb_stop "$P6G_WHY"
  fb reboot >/dev/null 2>&1
  p6_cable_out
  # 3. filled over Wi-Fi as root
  p6_wait_lumen "$(m still_empty_lumen_os_starts "$P6_GAPPS")"
  p6_root_or_die
  [ "$(prop sys.lumen.gapps)" = off ] || die "$(m projector_did_not_leave_unmounted "$P6_GAPPS" "$(prop sys.lumen.gapps)")"
  p6_gapps_push
  say "$(m copying_projector_over_wi_fi "$name")"
  adbs push "$zip" "$GAPPS_DIR/gapps.zip" >/dev/null 2>&1 \
    || { adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1; die "$(m adb_push_zip_failed_lumen)"; }
  say "$(m formatting_copying_google_apps "$P6_GAPPS")"
  o=$(gapps_sh fill "$zsha")
  adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1
  case "$o" in
    "OK fill "*) ok "$P6_GAPPS: ${o#OK fill } $(m of) $name" ;;
    *) die "$(m google_services_were_not_added): ${o#FAIL }. $(m lumen_os_starts_without_them_2)" ;;
  esac
  state_set gapps "$name"
  # 4. the wipe, so that the first start sets up Google services
  if [ "$KEEP_DATA" = 1 ]; then
    say "$(m restarting)"
    adbs reboot >/dev/null 2>&1
    i=0; while p6_alive && [ "$i" -lt 60 ]; do sleep 5; i=$((i + 5)); done   # until it goes away
    adb disconnect "$ADB_T" >/dev/null 2>&1
    p6_wait_lumen ""
    case "$(prop sys.lumen.gapps)" in
      mounted:*) ok "$(m google_services_sign_settings)" ;;
      *) warn "$(m projector_not_use_google_services "$(prop sys.lumen.gapps)")" ;;
    esac
  else
    p6_gapps_wipe
    ok "$(m done_join_wi_fi_projector "$P_NAME")"
  fi
  state_set step_gapps done
}

play6_gapps_remove() {
  local a removed=0
  check_tools
  play6_adb 60 || die "$(p6_noconn_text)"
  play6_device
  p6_lumen_only
  case "$(prop sys.lumen.gapps)" in
    none|'') ok "$(m projector_has_no_nothing_remove "$P6_GAPPS")"
             state_set gapps ""; return 0 ;;
  esac
  echo
  if [ "$KEEP_DATA" = 1 ]; then
    m removing_google_services_added_3 "$P6_GAPPS"; echo
    printf '%s ' "$(m type_write_continue)"
    read -r a
    [ "$a" = WRITE ] || die "$(m cancelled_nothing_written)"
  else
    m removing_google_services_added_4 "$P6_GAPPS"; echo
    printf '%s ' "$(m type_erase_continue)"
    read -r a
    [ "$a" = ERASE ] || die "$(m cancelled_nothing_written)"
  fi
  p6_to_fastboot
  if [ -n "$(gv_size "$P6_GAPPS")" ]; then
    fb_do delete "$P6_GAPPS" || p6_fb_stop "$(m could_not_deleted "$P6_GAPPS")"
    removed=1; ok "$(m deleted "$P6_GAPPS")"
  else
    ok "$(m no_super_nothing_remove "$P6_GAPPS")"
  fi
  fb reboot >/dev/null 2>&1
  p6_cable_out
  state_set gapps ""
  if [ "$removed" = 1 ] && [ "$KEEP_DATA" = 0 ]; then
    p6_wait_lumen ""
    p6_gapps_wipe
  fi
  ok "$(m projector_starts_lumen_os_without)"
}

play6_gapps_status() {
  local v
  play6_adb 60 || die "$(p6_noconn_text)"
  play6_device
  p6_lumen_only
  v=$(prop sys.lumen.gapps)
  case "$v" in
    mounted:*) ok "$(m google_services_added) ($(prop ro.com.google.gmsversion))" ;;
    none)
      if [ -n "$(prop ro.com.google.gmsversion)" ]; then ok "$(m lumen_os_has_google_services)"
      else say "$(m no_google_services_added_add_2 "$P_NAME")"; fi ;;
    off) warn "$(m google_services_off_gapps_zip)" ;;
    '') say "$(m lumen_os_has_no_google_2)" ;;
    *) warn "$(m google_services_added_cannot_used "$v")" ;;
  esac
}

play6_gapps() {
  [ -z "$GAPPS_ZIP" ] || [ "$GAPPS_REMOVE" = 0 ] || die "gapps: --zip or --remove, not both"
  if [ "$GAPPS_REMOVE" = 1 ]; then play6_gapps_remove
  elif [ -n "$GAPPS_ZIP" ]; then play6_gapps_install
  else play6_gapps_status; fi
}

play6_gsf() {
  local id
  check_tools
  play6_adb 60 || die "$(p6_noconn_text)"
  play6_device
  p6_lumen_only
  if [ -z "$(adbs shell pm path com.google.android.gsf 2>/dev/null | tr -d '\r')" ]; then
    ok "$(m lumen_os_has_no_google)"
    say "$(m add_them_bash_lumen_install_2 "$P_NAME")"
    return 0
  fi
  p6_root_or_die
  id=$(adbs shell "sqlite3 /data/data/com.google.android.gsf/databases/gservices.db \"select value from main where name='android_id';\"" 2>/dev/null | tr -d '\r')
  [ -n "$id" ] || die "$(m no_gsf_id_yet_connect)"
  echo "GSF ID: $id"
  echo "$(m register_https_www_google_com)"
}

# ------------------------------------------------------------------ stick (read-only check of a restore stick)
p6_md5() { if command -v md5sum >/dev/null 2>&1; then md5sum "$1" | cut -d' ' -f1; else md5 -q "$1"; fi; }
stick_check() {  # DIR: the stock-restore USB stick of this projector, read only (it never formats anything)
  local m=$STICK n f bad=0 sum ver dev fs pt parts src disk
  [ -n "$m" ] || die "$(m which_stick_bash_lumen_install "${USER:-you}")"
  [ -d "$m" ] || die "$(m not_folder "$m")"
  say "$(m checking_stock_restore_stick_read "$m")"
  # the partition table and the file system (MBOOT reads only MBR + one FAT32 partition)
  if command -v diskutil >/dev/null 2>&1; then
    dev=$(diskutil info "$m" 2>/dev/null | sed -n 's/^ *Part of Whole: *//p' | head -1)
    fs=$(diskutil info "$m" 2>/dev/null | sed -n 's/^ *File System Personality: *//p' | head -1)
    pt=$(diskutil info "$dev" 2>/dev/null | sed -n 's/^ *Content (IOContent): *//p' | head -1)
    parts=$(diskutil list "$dev" 2>/dev/null | grep -cE '^ +[1-9][0-9]*:')
    case "$pt" in FDisk_partition_scheme) pt=mbr ;; GUID_partition_scheme) pt=gpt ;; esac
    case "$fs" in *FAT32*) fs=fat32 ;; esac
  elif command -v lsblk >/dev/null 2>&1 && command -v findmnt >/dev/null 2>&1; then
    src=$(findmnt -no SOURCE --target "$m" 2>/dev/null | head -1)
    disk=$(lsblk -no PKNAME "$src" 2>/dev/null | head -1)
    pt=$(lsblk -no PTTYPE "$src" 2>/dev/null | head -1)
    fs="$(lsblk -no FSTYPE "$src" 2>/dev/null | head -1) $(lsblk -no FSVER "$src" 2>/dev/null | head -1)"
    parts=$(lsblk -nlo TYPE "/dev/$disk" 2>/dev/null | grep -c '^part')
    case "$pt" in dos) pt=mbr ;; esac
    case "$fs" in *FAT32*|"vfat ") fs=fat32 ;; esac
  else
    pt=""
  fi
  if [ -z "$pt" ]; then warn "$(m partition_table_could_not_read)"
  else
    [ "$pt" = mbr ] && ok "$(m partition_table_mbr)" || { warn "$(m partition_table_must_mbr_master "$pt")"; bad=1; }
    [ "$parts" = 1 ] && ok "$(m one_partition)" || { warn "$(m partitions_there_must_exactly_one "$parts")"; bad=1; }
    [ "$fs" = fat32 ] && ok "$(m file_system_fat32)" || { warn "$(m file_system_must_fat32 "$fs")"; bad=1; }
  fi
  # exactly the firmware file and an empty factory.txt (folders the computer makes itself do no harm)
  for f in "$m"/* "$m"/.[!.]* "$m"/..?*; do
    [ -e "$f" ] || continue
    n=$(basename "$f")
    case "$n" in
      "$P_RESTORE_BIN"|factory.txt|.fseventsd|.Spotlight-V100|.Trashes|.TemporaryItems|"System Volume Information") ;;
      ._*) warn "$(m macos_helper_file_delete_copy "$n")"; bad=1 ;;
      *) warn "$(m nothing_else_may_stick "$n")"; bad=1 ;;
    esac
  done
  if [ -f "$m/factory.txt" ]; then
    [ -s "$m/factory.txt" ] && { warn "$(m factory_txt_must_empty)"; bad=1; } || ok "$(m factory_txt_empty)"
  else warn "$(m no_factory_txt_create_empty)"; bad=1; fi
  if [ -f "$m/$P_RESTORE_BIN" ]; then
    say "$(m checking_md5_about_minute "$P_RESTORE_BIN")"
    sum=$(p6_md5 "$m/$P_RESTORE_BIN")
    ver=$(printf '%s\n' $P_RESTORE_MD5 | awk -F: -v s="$sum" '$1 == s { print $2 }')
    if [ -n "$ver" ]; then ok "$P_RESTORE_BIN: $(m xgimi_firmware) $ver (md5 $sum)"
    else warn "$(m not_firmware_file_installer_knows "$P_RESTORE_BIN" "$sum")"; bad=1; fi
  else warn "$(m no_stick_exactly_name "$P_RESTORE_BIN")"; bad=1; fi
  [ "$bad" = 0 ] || die "$(m stick_not_ready_fix_lines "$P_NAME")"
  ok "$(m stick_ready_restore_power_cable)"
}

# ------------------------------------------------------------------ XGIMI Play 6: Lumen OS and Google services in one pass (--gapps-zip FILE)
# The full install with the Google services add-on, from the pieces of the install and of 'gapps' (the user's data is
# erased once, before the first start; the clean system is reset once more after the fill):
#   1. before anything is written: the zip and the installer's files for it (p6_gapps_plan, as 'gapps' checks them);
#   2. the write's fastboot session: p6_room counts the image and lumen_gapps together, system is written, then
#      lumen_gapps is created or resized to the allow-list's part= size (p6_gapps_add). A failed create or resize
#      leaves Google out (warned): the install goes on as a clean one;
#   3. the erase request (p6_bcb_write) and the light first start on clean data (play6_boot_fresh); the user joins
#      Wi-Fi and turns debugging and Rooted debugging on (p6_gapps_fresh_fill tells how), then
#      p6_gapps_fill_step: adb root (Rooted debugging off: the installer waits for the user), a lumen_gapps that an
#      earlier Lumen OS left in use (mounted:*) is turned off first ('off', one restart), then gapps_fill.sh
#      'pre', the zip and 'fill' (it formats the partition itself, so a cut-off fill is simply run again).
#      Without the erase request (refused, or not carried out by the recovery) the first start runs on the old data
#      (play6_boot1; Wi-Fi and debugging carry over from stock) and the fill follows right after it;
#   4. play6_wipe, the factory reset after the fill: the first start after it sets Google up.
# State: gapps_plan (the zip's sha256, saved when ERASE is typed), step_gapps_part, step_gapps_fill. A run without
# --gapps-zip while step 3 is not done asks whether to finish without Google.
P6G_SHA=""; P6G_NAME=""; P6G_PART=""; P6G_WHY=""

p6_plan_part() { gapps_field "$(p6_gapps_line "$(state_get gapps_plan)")" part; }   # lumen_gapps bytes of the saved plan
p6_gapps_plan() {  # --gapps-zip, before anything else: the zip, and that the install saved here can take it
  local plan
  p6_gapps_files "$GAPPS_WITH"
  p6_gapps_zipcheck "$GAPPS_WITH"
  plan=$(state_get gapps_plan)
  [ "$(state_get step_flash)" = done ] || return 0
  if [ -n "$(state_get step_wipe)" ]; then
    [ "$(state_get step_gapps_fill)" = done ] || die "$(m lumen_os_installed_here_without_2)"
  elif [ -z "$plan" ]; then
    die "$(m install_started_without_google)"
  elif [ "$plan" != "$P6G_SHA" ]; then
    die "$(m install_started_another)"
  fi
}
p6_gapps_add() {  # fastboot mode, system written: lumen_gapps for the saved plan; a failure leaves Google out (warned)
  local part
  part=$(p6_plan_part)
  GV=$(fb getvar all 2>&1)   # system has its new size now
  P6G_WHY="internal: lib/play6/gapps_allow.txt part="
  if [ -n "$part" ] && p6_gapps_part "$part"; then state_set step_gapps_part done; return 0; fi
  warn "$P6G_WHY $(m lumen_os_installed_without_google "$P_NAME")"
  state_set gapps_plan ""
}
p6_ne() {  # "Nothing was erased." for the earlier way; nothing after the erase before the first start
  [ "$(state_get step_bcb)" = done ] && return 0
  m nothing_erased
}
root_setting_wait() {  # --gapps-zip: Developer options > Rooted debugging is off; 0 = the user turned it on, try again
  # (LineageOS adbd asks its adb_root service first: "ADB Root access is disabled by system setting"; never bypassed)
  echo
  m root_debugging_off_projector; echo
  ask "$(m rooted_debugging_now)"
}
p6_root_wait() {  # adb root over Wi-Fi; Rooted debugging off: waits for the user; else STOP (the next run continues here)
  local rc
  while :; do
    p6_root; rc=$?
    case "$rc" in
      0) return 0 ;;
      3) root_setting_wait || die "$(m turn_rooted_debugging_settings_2 "$(p6_ne)")" ;;
      2) die "$(m after_adb_root_projector_did_3 "$(p6_ne)")" ;;
      *) die "$(m adb_root_not_possible_system_3 "$(p6_ne)")" ;;
    esac
  done
}
p6_gapps_fill_step() {  # step 3: on the first start (old data), fill lumen_gapps as root; Google left out: plan cleared
  local o i
  if [ -z "$GAPPS_WITH" ]; then
    say "$(m install_started_google_services)"
    ask "$(m finish_install_without_google_2)" \
      || die "$(m run_same_command_again_gapps_2 "$(p6_ne)")"
    state_set gapps_plan ""; return 0
  fi
  [ -n "$ADB_T" ] || ADB_T=$(state_get ip)
  wifi_connect 120 || die "$(p6_noconn_text 120) $(p6_ne)"
  p6_identity
  [ "$(prop "$(p6_lprop)")" = "$(p6_lval)" ] || die "$(m projector_not_run_lumen_os_4 "$P_NAME" "$(p6_ne)")"
  case "$(prop sys.lumen.gapps)" in
    ''|none)
      warn "$(m lumen_os_shows_no_sys "$P6_GAPPS" "$(prop sys.lumen.gapps)")"
      state_set gapps_plan ""; return 0 ;;
  esac
  p6_root_wait
  case "$(prop sys.lumen.gapps)" in
    mounted:*)
      # Google from an earlier install is in use: the 'off' file, one restart, then the partition is free to format
      say "$(m google_services_earlier_install)"
      p6_gapps_push
      o=$(gapps_sh off "$P6G_SHA")
      adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1
      case "$o" in "OK off"*) ;; *) die "$(m projector_not_ready): ${o#FAIL }. $(p6_ne)" ;; esac
      adbs reboot >/dev/null 2>&1
      i=0; while p6_alive && [ "$i" -lt 60 ]; do sleep 5; i=$((i + 5)); done   # until it goes away
      adb disconnect "$ADB_T" >/dev/null 2>&1
      p6_wait_lumen "$(p6_ne)"
      p6_root_wait
      [ "$(prop sys.lumen.gapps)" = off ] || die "$(m projector_did_not_leave_unmounted_2 "$P6_GAPPS" "$(prop sys.lumen.gapps)" "$(p6_ne)")" ;;
  esac
  p6_gapps_push
  o=$(gapps_sh pre "$P6G_SHA" "$(wc -c < "$GAPPS_WITH" | tr -d ' ')")
  case "$o" in "OK pre "*) ;; *) adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1; die "$(m projector_not_ready): ${o#FAIL }. $(p6_ne)" ;; esac
  say "$(m copying_projector_over_wi_fi "$P6G_NAME")"
  adbs push "$GAPPS_WITH" "$GAPPS_DIR/gapps.zip" >/dev/null 2>&1 \
    || { adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1; die "$(m adb_push_zip_failed_run "$(p6_ne)")"; }
  say "$(m formatting_copying_google_apps "$P6_GAPPS")"
  o=$(gapps_sh fill "$P6G_SHA")
  adbs shell rm -rf "$GAPPS_DIR" >/dev/null 2>&1
  case "$o" in
    "OK fill "*) ok "$P6_GAPPS: ${o#OK fill } $(m of) $P6G_NAME" ;;
    *) die "$(m google_services_were_not_added): ${o#FAIL }. $(m run_same_command_again_continues_2 "$(p6_ne)")" ;;
  esac
  state_set gapps "$P6G_NAME"
  state_set step_gapps_fill done
}

# ------------------------------------------------------------------ main
CMD=""; DEVICE_OPT=play6; DEVICE_GIVEN=0
while [ $# -gt 0 ]; do
  case "$1" in
    --image) IMG=$2; shift ;;
    --image=*) IMG=${1#*=} ;;
    --serial) SERIAL=$2; shift ;;
    --keep-data) KEEP_DATA=1 ;;
    --lang) LANG_UI=$2; shift ;;
    --lang=*) LANG_UI=${1#*=} ;;
    --unsigned-image) UNSIGNED=1 ;;
    --zip) GAPPS_ZIP=$2; shift ;;
    --zip=*) GAPPS_ZIP=${1#*=} ;;
    --remove) GAPPS_REMOVE=1 ;;
    --gapps-zip) GAPPS_WITH=${2-}; shift ;;
    --gapps-zip=*) GAPPS_WITH=${1#*=} ;;
    --ip) IP=${2-}; IP_GIVEN=1; shift ;;
    --ip=*) IP=${1#*=}; IP_GIVEN=1 ;;
    --device) DEVICE_OPT=${2-}; DEVICE_GIVEN=1; shift ;;
    --device=*) DEVICE_OPT=${1#*=}; DEVICE_GIVEN=1 ;;
    --platform-tools) PT_OPT=${2-}; shift ;;
    --platform-tools=*) PT_OPT=${1#*=} ;;
    -h|--help) awk 'NR == 1 { next } /^set -u$/ { exit } { print }' "$0"; exit 0 ;;
    -*) die "unknown option $1" ;;
    *) if [ "$CMD" = stick ] && [ -z "$STICK" ]; then STICK=$1; else CMD=$1; fi ;;
  esac
  shift
done
[ "$MSG_LANG" = "$LANG_UI" ] || msg_load
case "${CMD:-all}" in gapps) ;; *) [ -z "$GAPPS_ZIP" ] && [ "$GAPPS_REMOVE" = 0 ] || die "--zip / --remove belong to 'gapps'" ;; esac
[ "$DEVICE_OPT" = play6 ] || die "--device play6"
if [ -n "$GAPPS_WITH" ]; then   # one pass, one wipe: the full install only
  [ -z "$CMD" ] || die "$(m gapps_zip_belongs_full_install)"
  [ "$KEEP_DATA" = 0 ] || die "$(m gapps_zip_installs_one_data)"
fi
if [ "$IP_GIVEN" = 1 ]; then
  case "$IP" in ''|*[!A-Za-z0-9.:_-]*|:*|*:) die "$(m ip_not_address_example_ip "$IP")" ;; esac
  case "$IP" in *:*) ADB_T=$IP ;; *) ADB_T=$IP:5555 ;; esac
fi
case "${CMD:-all}" in   # the saved progress only: no projector needed
  status)
    if [ -f "$SD/state" ]; then echo "XGIMI Play 6:"; sed 's/^/  /' "$SD/state"
    else echo "$(m no_saved_progress)"; fi
    exit 0 ;;
  reset)
    # --device play6: only its folder, also when an installer of 2026 kept the progress of another projector beside it
    if [ "$DEVICE_GIVEN" = 1 ]; then rm -rf "$SD"; else rm -rf "$STATE_DIR"; fi
    echo "$(m progress_forgotten)"
    exit 0 ;;
esac
load_projector
SERIAL_FROM_STATE=0
if [ -z "$SERIAL" ]; then SERIAL=$(state_get serial); [ -n "$SERIAL" ] && SERIAL_FROM_STATE=1; fi
case "${CMD:-all}" in
  all) pt_setup; play6_all ;;
  check) pt_setup; play6_check ;;
  backup) pt_setup; cmd_backup ;;
  flash) pt_setup; play6_flash ;;
  verify) pt_setup; play6_verify 60 ;;
  gapps) pt_setup; play6_gapps ;;
  gsf) pt_setup; play6_gsf ;;
  stick) stick_check ;;
  *) die "unknown command $CMD (see --help)" ;;
esac
