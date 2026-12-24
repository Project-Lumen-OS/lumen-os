#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# What runs in the containers of lineage/Dockerfile and Dockerfile.next (docs/BASE.md). The Gradle tasks baseSources and buildBase start it and
# mount the Android sources as /src, the manifest as /manifest.xml and the directory of the build as /out.
#
#   container.sh sources
#       repo init and sync of the pinned manifest into /src. Started again it goes on where it stopped.
#   container.sh build PRODUCT OUT DEXPREOPT UFFD_GC ATTEMPTS TARGET...
#       the Android build. OUT is separate (/src is only read, the result goes to /out) or tree. It ends with
#       0 done, 1 one step failed twice in the same way, 2 no such product, 3 out of attempts or a patch is not mounted.
#
# ROOT stands before /src, /out and /manifest.xml. Only a check of this script sets it.
set -euo pipefail
say() { echo "=== $* $(date '+%F %T')"; }

# the program repo of Google: this release, and only if it is this commit
REPO_ADDRESS=https://gerrit.googlesource.com/git-repo
REPO_TAG=v2.75
REPO_COMMIT=16f1a021f00cb62b8cc8b46e60b4a62060a37dac

sources() {
  cd "${ROOT:-}/src"
  if [ "$(git -C .lumen_repo rev-parse -q --verify pinned 2>/dev/null)" != "$REPO_COMMIT" ]; then
    rm -rf .lumen_repo .repo/repo; git init -q -b none .lumen_repo
    # with its history, because git takes no branch out of a shallow copy
    git -C .lumen_repo fetch -q "$REPO_ADDRESS" "refs/tags/$REPO_TAG"
    git -C .lumen_repo checkout -q -b pinned "$REPO_COMMIT"
  fi
  local pinned; pinned=$(sha256sum < "${ROOT:-}/manifest.xml" | cut -d' ' -f1)
  if [ "$(cat .repo/.lumen_pinned 2>/dev/null)" != "$pinned" ]; then
    # repo wants a repository with the manifest. The addresses that are relative to it lead to GitHub.
    rm -rf .repo/.lumen_pinned .repo/manifests .repo/manifests.git .repo/manifest.xml .lumen_manifest
    mkdir .lumen_manifest
    sed 's#fetch="\.\."#fetch="https://github.com/"#' "${ROOT:-}/manifest.xml" > .lumen_manifest/default.xml
    git -C .lumen_manifest init -q -b main
    git -C .lumen_manifest add default.xml
    git -C .lumen_manifest commit -qm pinned
    # it clones itself from here. Its own check of a signature is not needed, the commit is
    python3 .lumen_repo/repo init -q --repo-url="$PWD/.lumen_repo" --repo-rev=pinned --no-repo-verify \
      -u "$PWD/.lumen_manifest" -b main -m default.xml --depth=1 --git-lfs
    echo "$pinned" > .repo/.lumen_pinned
  fi
  local try
  for try in 1 2 3 4; do
    if python3 .lumen_repo/repo sync -q -c -j16 --no-tags --no-clone-bundle --force-sync; then return 0; fi
    say "sync, attempt $try failed"; sleep 30
  done
  return 1
}

build() {
  [ $# -ge 6 ] || { sed -n '6,11p' "$0" >&2; exit 2; }
  local product=$1 out=$2 dexpreopt=$3 uffd=$4 attempts=$5 src=${ROOT:-}/src log
  shift 5
  cd "$src"
  log=$src/attempt.log
  if [ "$out" = separate ]; then
    export OUT_DIR=${ROOT:-}/out PYTHONDONTWRITEBYTECODE=1
    log=$OUT_DIR/attempt.log
    [ -f "$OUT_DIR/overrides.sha256" ] || { say "END 3, no $OUT_DIR/overrides.sha256"; exit 3; }
    if [ -s "$OUT_DIR/overrides.sha256" ] && ! sha256sum --quiet -c "$OUT_DIR/overrides.sha256"; then
      say "END 3, a patched file is not mounted"; exit 3
    fi
  fi
  set +euo pipefail   # build/envsetup.sh reads variables that nobody has set
  source build/envsetup.sh
  if [ "$dexpreopt" = boot-and-system-server ]; then
    export WITH_DEXPREOPT=true WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY=true
  fi
  export SKIP_ABI_CHECKS=true ALLOW_MISSING_DEPENDENCIES=true
  if [ -n "$uffd" ]; then export OVERRIDE_ENABLE_UFFD_GC=$uffd; fi
  breakfast "$product" || { say "END 2, breakfast $product"; exit 2; }
  local last="" failed attempt
  for attempt in $(seq 1 "$attempts"); do
    say "attempt $attempt"
    m -j"${JOBS:?no JOBS}" "$@" 2>&1 | tee "$log"
    if [ "${PIPESTATUS[0]}" = 0 ]; then say "END 0"; exit 0; fi
    # A step that lacked memory or time goes through the next time. One that fails twice in a row does not.
    failed=$(grep -m1 '^FAILED: ' "$log" | cut -c1-300)
    say "failed step: $failed"
    if [ -n "$failed" ] && [ "$failed" = "$last" ]; then say "END 1, twice: $failed"; exit 1; fi
    last=$failed
  done
  say "END 3, no attempt left"
  exit 3
}

case ${1:-} in
  sources) sources ;;
  build) shift; build "$@" ;;
  *) sed -n '6,11p' "$0" >&2; exit 2 ;;
esac
