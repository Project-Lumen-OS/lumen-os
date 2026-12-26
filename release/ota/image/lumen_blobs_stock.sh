#!/system/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# A trial run of Lumen OS Live: the files of the owner out of the stock half that this start came from, read only (/system/etc/lumen/lumen_blobs_stock.sh, never
# started by itself). lumen_blobs.sh reads it when there is no lumen_blobs partition, and it needs R, cur, ALLOW, MAXF, APEXK and say() of it.
# Shared by every model: the stock system, system_ext and product of the booted slot are still there (first-stage init
# maps every logical partition of the slot) and /vendor is the stock vendor of that slot. stock_collect copies the
# allow-listed files from there into OUT under the names the blobs tar uses, plus a MANIFEST; the checks below then
# treat them exactly as the partition's. Nothing read here is trusted: a file the stock slot lacks, or has with another
# sha256, is refused like a bad partition member.
#   allow-list source (3rd field)   read from
#     /system/...                   stock system<slot> (system-as-root: <root>/system/...)
#     /system_ext/..., /product/... stock system_ext<slot> / product<slot>, else that folder of stock system
#     /vendor/...                   /vendor
#     /apex/<name>/...              the stock APEX <name> in /system/apex or /system_ext/apex of the stock slot, or
#                                   com.android.vndk.current for a VNDK APEX: stock_apex=zip its <name>.apex, whose
#                                   apex_payload.img is mounted; stock_apex=flat its folder, whose own
#                                   apex_manifest.pb names <name>, read in place
#     from=<sha256>:<sed script>    the source must have one of the line's from= sha256 (one per stock firmware whose
#                                   original differs); the file is the source with that one's lines deleted (N,Md
#                                   commands only), as the install derives it
# Read-only: every stock device gets blockdev --setro before its mount, every mount is ro, nodev, nosuid, noexec
# (erofs, or ext4 with noload: no journal replay); a partition first stage did not map is mapped with dmctl create -ro
# from lpdump's extents of the slot and deleted again. Regular files only, no symlink anywhere in the path (the
# resolved path must stay inside the stock mount), at most maxf bytes. Every stock mount, loop device and dm device
# made here is gone when stock_collect returns. STOCK_WHY says why nothing was read, STOCK_N how many files were copied.
stock_dev() {  # PARTITION<slot>: STOCK_DEV = its block device, mapped read-only here when first stage did not
  STOCK_DEV=$R/dev/block/mapper/$1
  if [ -b "$STOCK_DEV" ] || { [ -n "$R" ] && [ -f "$STOCK_DEV" ]; }; then return 0; fi
  STOCK_DEV=
  command -v lpdump >/dev/null 2>&1 && command -v dmctl >/dev/null 2>&1 || return 1
  # lpdump at most once per boot (3 s): a binder client of lpdumpd, which init cannot start while it waits for us
  [ -n "$_lpdone" ] || { _lp=$(timeout 3 lpdump --slot="$_sn" 2>/dev/null); _lpdone=1; }
  _t=$(printf '%s\n' "$_lp" | awk -v n="$1" -v sup="$R/dev/block/by-name/super" '
    $1 == "Name:" { cur = $2; next }
    cur == n && $2 == ".." && $4 == "linear" && $5 == "super" && $1 ~ /^[0-9]+$/ && $3 ~ /^[0-9]+$/ && $6 ~ /^[0-9]+$/ {
      printf "linear %s %d %s %s ", $1, $3 - $1 + 1, sup, $6 }')
  [ -n "$_t" ] || return 1
  # shellcheck disable=SC2086  # the targets are words
  timeout 3 dmctl create "lumen_ro_$1" -ro $_t >/dev/null 2>&1 || return 1
  _dms="lumen_ro_$1 $_dms"
  STOCK_DEV=$(timeout 3 dmctl getpath "lumen_ro_$1" 2>/dev/null)
  [ -n "$STOCK_DEV" ]
}

stock_mount() {  # DEV DIR [loop]: read-only, erofs or ext4 (a loop file: ext4 first, the APEX payload format)
  _o=ro,nodev,nosuid,noexec
  if [ "${3-}" = loop ]; then
    _o=ro,loop,nodev,nosuid,noexec
    timeout 3 mount -t ext4 -o "$_o,noload" "$1" "$2" 2>/dev/null || timeout 3 mount -t erofs -o "$_o" "$1" "$2" 2>/dev/null \
      || return 1
  else
    blockdev --setro "$1" 2>/dev/null
    timeout 3 mount -t erofs -o "$_o" "$1" "$2" 2>/dev/null || timeout 3 mount -t ext4 -o "$_o,noload" "$1" "$2" 2>/dev/null \
      || return 1
  fi
  _mnts="$2 $_mnts"
}

stock_regular() {  # FILE TOP: FILE is a regular file, no symlink in its path (the resolved path is inside TOP)
  [ -f "$1" ] && [ ! -L "$1" ] || return 1
  _rp=$(readlink -f "$1" 2>/dev/null) && _rt=$(readlink -f "$2" 2>/dev/null) || return 1
  case "$_rp" in "$_rt"/*) ;; *) return 1 ;; esac
  [ "$_rp" = "$_rt/${1#"$2"/}" ]
}

stock_inside() {  # FILE TOP: stock_regular and at most maxf bytes
  stock_regular "$1" "$2" && [ $(($(wc -c < "$1"))) -le "$MAXF" ]
}

stock_apex() {  # NAME: STOCK_APEX = the folder with that stock APEX's files (once per name)
  case " $_apexok " in *" $1="*) STOCK_APEX=${_apexok#* $1=}; STOCK_APEX=${STOCK_APEX%% *}; return 0 ;; esac
  case " $_apexbad " in *" $1 "*) return 1 ;; esac
  _apexbad="$_apexbad $1"
  _af=
  _cur=; case "$1" in com.android.vndk.v*) _cur=com.android.vndk.current ;; esac
  for _n in "$1" $_cur; do
    for _d in "$_s/system/system/apex" "$_s/system_ext/apex" "$_s/system/system/system_ext/apex"; do
      if [ "$APEXK" = flat ]; then
        # a real folder whose own apex_manifest.pb names this APEX
        if [ -d "$_d/$_n" ] && [ ! -L "$_d/$_n" ] && stock_regular "$_d/$_n/apex_manifest.pb" "$_s" \
            && grep -q -F "$1" "$_d/$_n/apex_manifest.pb" 2>/dev/null; then
          STOCK_APEX=$_d/$_n; _apexok="$_apexok $1=$STOCK_APEX"; return 0
        fi
      elif stock_regular "$_d/$_n.apex" "$_s"; then _af=$_d/$_n.apex; break 2
      fi
    done
  done
  [ -n "$_af" ] || return 1
  STOCK_APEX=$_s/apex/$1
  mkdir -p "$STOCK_APEX" "$_s/zip/$1" || return 1
  timeout 5 unzip -q -o -d "$_s/zip/$1" "$_af" apex_payload.img >/dev/null 2>&1 || return 1
  [ -f "$_s/zip/$1/apex_payload.img" ] || return 1
  stock_mount "$_s/zip/$1/apex_payload.img" "$STOCK_APEX" loop || return 1
  _apexok="$_apexok $1=$STOCK_APEX"
}

stock_cleanup() {  # the stock mounts newest first, the dm devices made here, the scratch tmpfs
  _left=0
  for _d in $_mnts; do umount "$_d" 2>/dev/null || { _left=1; say "$_d stays mounted (umount failed)"; }; done
  _mnts=
  for _d in $_dms; do timeout 3 dmctl delete "$_d" >/dev/null 2>&1 || say "dm device $_d stays (delete failed)"; done
  _dms=
  [ $_left = 1 ] && return 0
  if [ -z "$R" ]; then umount "$_s" 2>/dev/null && rmdir "$_s" 2>/dev/null; else rm -rf "$_s"; fi
  return 0
}

stock_collect() {  # OUT SCRATCH: the allow-listed files of the stock slot $cur into OUT, plus OUT/MANIFEST
  _out=$1; _s=$2
  STOCK_WHY=; STOCK_N=0; _mnts=; _dms=; _apexok=; _apexbad=; _lp=; _lpdone=
  case "$cur" in _a) _sn=0 ;; _b) _sn=1 ;; *) STOCK_WHY=slot; return 1 ;; esac
  mkdir -p "$_s" "$_out" || { STOCK_WHY=mkdir; return 1; }
  if [ -z "$R" ]; then
    mount -t tmpfs -o mode=0700,uid=0,gid=0,size=64m,nosuid,nodev,noexec tmpfs "$_s" 2>/dev/null \
      || { STOCK_WHY=tmpfs; return 1; }
  fi
  _sys=0
  for _p in system system_ext product; do
    mkdir -p "$_s/$_p"
    if stock_dev "$_p$cur" && stock_mount "$STOCK_DEV" "$_s/$_p"; then
      [ $_p = system ] && _sys=1
    else
      [ $_p = product ] || say "stock $_p$cur not mounted"
    fi
  done
  if [ $_sys = 0 ] || [ ! -d "$_s/system/system" ]; then stock_cleanup; STOCK_WHY=nostock; return 1; fi
  while read -r _h _p _src _opt; do
    case "$_h" in ''|\#*|set=*) continue ;; esac
    case "$_p" in /*|..|../*|*/..|*/../*) continue ;; esac
    _top=$_s; _c=
    case "$_src" in
      /system/*) _c=$_s/system$_src ;;
      /system_ext/*|/product/*)
        _q=${_src#/*/}; _pt=${_src#/}; _pt=${_pt%%/*}
        _c=$_s/$_pt/$_q; [ -f "$_c" ] || _c=$_s/system/system/$_pt/$_q ;;
      /vendor/*) _top=$R/vendor; _c=$R$_src ;;
      /apex/*/*)
        _an=${_src#/apex/}; _q=${_an#*/}; _an=${_an%%/*}
        stock_apex "$_an" && _c=$STOCK_APEX/$_q ;;
    esac
    [ -n "$_c" ] && stock_inside "$_c" "$_top" || continue
    _o=$_out/$_p
    mkdir -p "$(dirname "$_o")" || continue
    case " $_opt " in
      *" from="*)
        _ch=$(sha256sum "$_c" | cut -d' ' -f1); _sc=
        for _fr in $_opt; do
          case "$_fr" in from=*) ;; *) continue ;; esac
          _fr=${_fr#from=}
          [ "${_fr%%:*}" = "$_ch" ] && { _sc=${_fr#*:}; break; }
        done
        case "$_sc" in ''|*[!0-9,d\;]*) continue ;; esac
        sed -e "$_sc" "$_c" > "$_o" || { rm -f "$_o"; continue; } ;;
      *) cat "$_c" > "$_o" || { rm -f "$_o"; continue; } ;;
    esac
    STOCK_N=$((STOCK_N + 1))
  done < "$ALLOW"
  echo "set=$(sed -n 's/^set=//p' "$ALLOW")" > "$_out/MANIFEST"
  stock_cleanup
  return 0
}
