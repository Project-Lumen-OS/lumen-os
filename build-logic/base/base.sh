#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# base.sh: the LineageOS 21 base build, one script for every base; a base is data, a [base] table (keys and types:
# TYPES['base'] of tools/devices/layered.py) in a folder TABLE: lineage/bases/<name>/<name>.toml (the shared bases,
# docs/architecture/BASE_FROM_SOURCE.md) or devices/<code>/model.toml (a bare CODE means devices/CODE).
#
#   build-logic/base/base.sh sync                     repo init + sync of lineage/manifests/lumen-lineage-21.xml (the
#                                                     pinned tree every base is built from) into LINEAGE
#   build-logic/base/base.sh plan TABLE [system|lib]  what the build would run (container command, environment, make
#                                                     line, patches and the files they change, docker line); runs nothing
#   build-logic/base/base.sh build TABLE [system|lib] overlay.sh, then the build in the container (memory guard); a
#                                                     system build writes BASE_INFO.txt into the out folder: the table,
#                                                     its source key (tools/kt/kt base-origin key) and the image sha256,
#                                                     the lines a model's base pin takes (kt base-origin check)
#   build-logic/base/base.sh inside ...               the build in the container (base.sh build mounts this script)
#
# system = the base system image (targets=), lib = single modules the image swaps in (lib_targets=, e.g. a patched
# libandroid_servers). out=separate builds a READ-ONLY tree into the out folder with the patch sets of patches= laid
# over it (build-logic/base/overlay.sh), so one synced tree serves every model; out=tree builds the tree as it is
# into its own out/ (no patches).
#
# Build host settings (environment; nothing of a host is in this repository):
#   LINEAGE        the synced tree (required for sync and build)
#   BASE_OUT       the out folder (default ~/lumen-base/<name>-<mode>, name = the TABLE folder's last part); result
#                  <BASE_OUT>/target/product/generic*/
#   BASE_IMAGE     the build container image (default lineage-builder, lineage/Dockerfile)
#   JOBS           make jobs (default jobs= of the model)
#   BASE_MEM       docker --memory and --memory-swap of the build and the sync (default: no limit)
#   BASE_NICE      the niceness of the build inside the container (default: none; a shared build host: 19)
#   BASE_FLOOR_MB  stop the container when host MemAvailable+SwapFree falls below this (default 6144, 0 = off)
#   BASE_CCACHE_DIR   the compiler cache folder on the host (default: no ccache); with BASE_CCACHE_EXEC, the host path of
#                  a static ccache binary (mounted read-only, the container image has none), the build runs with
#                  USE_CCACHE=1 and CCACHE_MAXSIZE=BASE_CCACHE_SIZE (default 50G). Host settings, not part of the source
#                  key: the cache changes how fast objects are made, not what they are.
# Keep the out folder (BASE_OUT) between builds: with it and the overrides overlay.sh keeps, a rebuild after a patch
# change runs the soong analysis and only the steps the change touches.
#   nohup bash build-logic/base/base.sh build lineage/bases/arm64 > ~/lumen-base/arm64.log 2>&1 < /dev/null &
set -euo pipefail
die() { echo "base: $*" >&2; exit 1; }
HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
IMAGE=${BASE_IMAGE:-lineage-builder}
FLOOR_MB=${BASE_FLOOR_MB:-6144}
stamp() { date "+%F %T"; }
sha_check() { if command -v sha256sum >/dev/null; then sha256sum --quiet -c "$1"; else shasum -a 256 --quiet -c "$1"; fi; }

# conf CODE MODE: the model's build as P_* variables (product, targets, patch sets, dexpreopt, uffd GC, out, attempts,
# jobs); a lib build takes the lib_ keys (their defaults: the system build's values)
conf() {
  local code=$1 mode=$2 kv p="" table
  case $mode in system) ;; lib) p=lib_ ;; *) die "mode $mode: system or lib" ;; esac
  case $code in */*) table=${code%/} ;; *) table=devices/$code ;; esac
  code=${table##*/}
  kv=$(python3 -B "$REPO/tools/devices/layered.py" --typed "$REPO/$table/base.conf") \
    || die "$table: no valid [base] table"
  get() { printf '%s\n' "$kv" | sed -n "s/^$1=//p"; }
  P_PRODUCT=$(get product)
  if [ "$mode" = lib ]; then P_TARGETS=$(get lib_targets); else P_TARGETS=$(get targets); fi
  [ -n "$P_TARGETS" ] || die "devices/$code has no $mode build (${p}targets)"
  P_PATCHES=$(get "${p}patches") P_DEX=$(get "${p}dexpreopt") P_UFFD=$(get "${p}uffd_gc") P_OUT=$(get "${p}out")
  P_ATTEMPTS=$(get "${p}attempts") P_JOBS=${JOBS:-$(get "${p}jobs")}
  local s
  for s in $P_PATCHES; do [ -d "$REPO/lineage/patches/$s" ] || die "$table: no patch set lineage/patches/$s"; done
  [ "$P_OUT" = separate ] || [ -z "$P_PATCHES" ] || die "$table $mode: out=tree builds the tree as it is (no patches)"
  P_CODE=$code P_TABLE=$table P_MODE=$mode P_NAME=lumen-base-$code-$mode
  P_W=${BASE_OUT:-$HOME/lumen-base/$code-$mode}
}

# the environment of the build: env_pre before build/envsetup.sh, env_post after it (one K=V per line)
env_pre() { [ "$1" != separate ] || printf 'OUT_DIR=%s\nPYTHONDONTWRITEBYTECODE=1\n' "${BASE_ROOT:-}/out"; }
env_post() {
  [ "$1" != boot-and-system-server ] || printf 'WITH_DEXPREOPT=true\nWITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY=true\n'
  printf 'SKIP_ABI_CHECKS=true\nALLOW_MISSING_DEPENDENCIES=true\n'
  [ -z "$2" ] || printf 'OVERRIDE_ENABLE_UFFD_GC=%s\n' "$2"
}

# the files the patch sets change, sorted (the overrides overlay.sh writes)
patched_files() {
  local s p
  for s in "$@"; do for p in "$REPO/lineage/patches/$s"/*.patch; do
    grep -E '^\+\+\+ b/' "$p" | sed -e 's#^+++ b/##' -e 's#[[:space:]].*##'
  done; done | LC_ALL=C sort -u
}

# docker_args OVERRIDE_OPTIONS: the docker run arguments of the build (D array)
docker_args() {
  D=(run --name "$P_NAME")
  [ -z "${BASE_MEM:-}" ] || D+=(--memory="$BASE_MEM" --memory-swap="$BASE_MEM")
  D+=(-e "JOBS=$P_JOBS")
  if [ -n "${BASE_CCACHE_DIR:-}" ]; then
    [ -x "${BASE_CCACHE_EXEC:-}" ] || die "BASE_CCACHE_DIR needs BASE_CCACHE_EXEC, the host path of a static ccache binary"
    D+=(-v "$BASE_CCACHE_DIR:/ccache" -v "$BASE_CCACHE_EXEC:/usr/local/bin/ccache:ro" -e USE_CCACHE=1
        -e CCACHE_EXEC=/usr/local/bin/ccache -e CCACHE_DIR=/ccache -e "CCACHE_MAXSIZE=${BASE_CCACHE_SIZE:-50G}")
  fi
  if [ "$P_OUT" = separate ]; then
    D+=(-v "$LINEAGE:/src:ro" -v "$P_W:/out" -v "$P_W/repo_TRACE_FILE:/src/.repo/TRACE_FILE")
    # shellcheck disable=SC2206   # the -v options of overlay.sh, one word each (no spaces in the paths)
    D+=($1)
  else
    D+=(-v "$LINEAGE:/src")
  fi
  D+=(-v "$HERE/base.sh:/base.sh:ro" "$IMAGE")
  # the container's processes are no children of this script: its niceness reaches them only this way
  [ -z "${BASE_NICE:-}" ] || D+=(nice -n "$BASE_NICE")
  # shellcheck disable=SC2206
  D+=(bash /base.sh inside "$P_PRODUCT" "$P_OUT" "$P_DEX" "$P_UFFD" "$P_ATTEMPTS" $P_TARGETS)
}

plan() {
  [ $# -ge 1 ] || die "usage: base.sh plan TABLE [system|lib]"
  conf "$1" "${2:-system}"
  LINEAGE=${LINEAGE:-\$LINEAGE}
  local f o=""
  echo "base $P_CODE $P_MODE"
  echo "product $P_PRODUCT"
  echo "env $( (env_pre "$P_OUT"; env_post "$P_DEX" "$P_UFFD") | tr '\n' ' ' | sed 's/ $//')"
  echo "make m -j$P_JOBS $P_TARGETS"
  echo "attempts $P_ATTEMPTS"
  for f in $P_PATCHES; do (cd "$REPO/lineage/patches" && ls "$f"/*.patch) | sed 's/^/patch /'; done
  for f in $(patched_files $P_PATCHES); do echo "file $f"; o="$o-v $P_W/overrides/$f:/src/$f:ro "; done
  docker_args "$o"
  echo "docker ${D[*]}"
}

guard() {   # stop container $1 when the host runs out of memory
  [ "$FLOOR_MB" -gt 0 ] && [ -r /proc/meminfo ] || return 0
  sleep 30
  while sleep 5; do
    docker ps -q --filter "name=^$1$" | grep -q . || return 0
    local a
    a=$(awk '/^MemAvailable:/{a=$2} /^SwapFree:/{s=$2} END{print int((a+s)/1024)}' /proc/meminfo)
    if [ "$a" -lt "$FLOOR_MB" ]; then echo "=== $(stamp) host memory $a MB < $FLOOR_MB MB: stopping $1"; docker stop "$1"; return 0; fi
  done
}

build() {
  [ $# -ge 1 ] || die "usage: base.sh build TABLE [system|lib]"
  conf "$1" "${2:-system}"
  : "${LINEAGE:?set LINEAGE to the synced LineageOS 21 tree (base.sh sync)}"
  [ -f "$LINEAGE/build/envsetup.sh" ] || die "$LINEAGE is not a synced tree (base.sh sync)"
  local o="" rc key=""
  # the source key of what this build is made of, taken before it starts (kt base-origin key; a tree without the
  # Kotlin tools pins its bases by sha256 alone)
  if [ -x "$REPO/tools/kt/kt" ]; then
    key=$("$REPO/tools/kt/kt" base-origin --root "$REPO" key "$P_TABLE") || die "no source key of $P_TABLE (tools/kt/kt)"
  fi
  mkdir -p "$P_W"
  if [ "$P_OUT" = separate ]; then
    # shellcheck disable=SC2086
    o=$(bash "$HERE/overlay.sh" "$LINEAGE" "$P_W" $P_PATCHES) || die "the patches do not apply (overlay.sh)"
    # the build-manifest rule appends to .repo/TRACE_FILE: an empty writable one over the read-only tree's
    : > "$P_W/repo_TRACE_FILE"
  fi
  docker_args "$o"
  echo "=== $(stamp) $P_NAME: m -j$P_JOBS $P_TARGETS (patches: ${P_PATCHES:-none})"
  docker rm -f "$P_NAME" >/dev/null 2>&1 || true
  docker "${D[@]}" & local pid=$!
  guard "$P_NAME" & wait "$pid" || true
  rc=$(docker inspect -f '{{.State.ExitCode}}' "$P_NAME")
  echo "=== $(stamp) $P_NAME exit $rc"
  [ "$rc" = 0 ] || exit "$rc"
  local img
  [ "$P_MODE" = system ] || return 0
  for img in "$P_W"/target/product/*/system.img "$LINEAGE"/out/target/product/*/system.img; do
    [ ! -f "$img" ] || sha256sum "$img" | tee "$P_W/system.img.sha256"
  done
  # what a model's base pin takes: the image sha256 line, then the source line (kt base-origin check)
  { cut -d' ' -f1 "$P_W/system.img.sha256" | sed 's/$/  system.img/'; [ -z "$key" ] || echo "source $P_TABLE $key"; } \
    | tee "$P_W/BASE_INFO.txt"
}

sync() {
  : "${LINEAGE:?set LINEAGE to the folder of the tree}"
  mkdir -p "$LINEAGE"
  local m=()
  [ -z "${BASE_MEM:-}" ] || m=(--memory="$BASE_MEM")
  docker rm -f lumen-base-sync >/dev/null 2>&1 || true
  docker run --rm --name lumen-base-sync "${m[@]}" -v "$LINEAGE:/src" -v "$REPO/lineage/manifests:/in:ro" "$IMAGE" \
    bash -c '
    set -e; cd /src
    M=/src/.lumen_manifest
    if [ ! -e .repo/.lumen_pinned ]; then
      rm -rf .repo "$M"; mkdir -p "$M"; cd "$M"; git init -q -b main
      sed "s#fetch=\"\.\.\"#fetch=\"https://github.com/\"#" /in/lumen-lineage-21.xml > default.xml
      git add default.xml; git commit -qm pinned; cd /src
      repo init -q -u "$M" -b main -m default.xml --depth=1 --git-lfs
      touch .repo/.lumen_pinned
    fi
    for i in 1 2 3 4; do repo sync -q -c -j16 --no-tags --no-clone-bundle --force-sync && exit 0; echo "sync retry $i"; sleep 30; done
    exit 1' &
  local pid=$!
  guard lumen-base-sync & wait "$pid"
}

# inside PRODUCT OUT DEXPREOPT UFFD_GC ATTEMPTS TARGET...: the build in the container (/src the tree, /out the out
# folder when OUT=separate). A step that fails the same way twice in a row stops the build: EXIT=1; out of attempts:
# EXIT=3; no breakfast: EXIT=2; overrides not mounted: EXIT=3 before anything is built.
inside() {
  set +euo pipefail   # build/envsetup.sh reads unset variables
  [ $# -ge 6 ] || { echo "base: usage: base.sh inside PRODUCT OUT DEXPREOPT UFFD_GC ATTEMPTS TARGET..."; exit 2; }
  local product=$1 out=$2 dex=$3 uffd=$4 attempts=$5 S=${BASE_ROOT:-}/src O=${BASE_ROOT:-}/out log kv
  shift 5
  cd "$S" || exit 2
  log=$S/attempt.log
  if [ "$out" = separate ]; then
    log=$O/attempt.log
    if [ ! -f "$O/overrides.sha256" ]; then echo "EXIT=3 no /out/overrides.sha256 (overlay.sh first) $(stamp)"; exit 3; fi
    if [ -s "$O/overrides.sha256" ] && ! sha_check "$O/overrides.sha256"; then
      echo "EXIT=3 an override is not mounted, /src has the unpatched file $(stamp)"; exit 3
    fi
  fi
  while read -r kv; do [ -z "$kv" ] || export "${kv?}"; done < <(env_pre "$out")
  source build/envsetup.sh
  while read -r kv; do [ -z "$kv" ] || export "${kv?}"; done < <(env_post "$dex" "$uffd")
  breakfast "$product" || { echo "EXIT=2 breakfast $(stamp)"; exit 2; }
  local last="" same=0 attempt failed
  for attempt in $(seq 1 "$attempts"); do
    echo "=== ATTEMPT $attempt $(stamp)"
    m -j"${JOBS:?no JOBS}" "$@" 2>&1 | tee "$log"
    if [ "${PIPESTATUS[0]}" = 0 ]; then echo "EXIT=0 $(stamp)"; exit 0; fi
    failed=$(grep -m1 "^FAILED: " "$log" | cut -c1-300)
    echo "=== FAILED STEP: $failed"
    if [ -n "$failed" ] && [ "$failed" = "$last" ]; then same=$((same + 1)); else same=1; fi
    last=$failed
    if [ "$same" -ge 2 ]; then echo "EXIT=1 repeats: $failed $(stamp)"; exit 1; fi
  done
  echo "EXIT=3 out of attempts $(stamp)"
  exit 3
}

cmd=${1:-}
[ $# -gt 0 ] && shift
case $cmd in
  plan) plan "$@" ;;
  build) build "$@" ;;
  sync) sync ;;
  inside) inside "$@" ;;
  *) sed -n '3,25p' "$0" >&2; exit 2 ;;
esac
