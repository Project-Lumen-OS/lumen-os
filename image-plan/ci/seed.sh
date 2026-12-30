#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# What the jobs of image.yml have in common beside the results of tasks, each as one file in LUMEN_SEED. Only the job `plan` keeps them, and the others read them.
#   sources-<commit>.bundle  the history of main up to this commit, so one job of a run asks GitHub for sources and no other. git works the digest of every object out while it unpacks them
#   <digest>.tar             the downloads of Gradle: its distribution and the libraries, and the JARs that it makes of itself. Every library is compared with gradle/verification-metadata.xml
#                            again by each build, the distribution is not
#   scripts-<commit>.tar     the build scripts as Gradle has compiled them for this commit. It names each by the digest of what it was made of, so those of another commit help too and do no harm
# No job uses the home of another one: a file in it, such as a script for every build, could change whatever is built later. So a job begins with an empty home and these parts alone.
# A stage of a release gets none of them, see step.sh. It has a folder of the same form that only stages of the very same commit fill and read, see own below.
# Each file is written beside its place and gets its name when all of it is on the disk. So a job that is killed in the middle, or a computer that goes off, leaves a draft and never half of a file.
# usage: seed.sh give|keep, with GRADLE_USER_HOME, or LUMEN_GRADLE_USER_HOME and RUNNER_TEMP as step.sh has them. Outside of Git LUMEN_REVISION names the commit
#        seed.sh own, which prints the folder of a stage, or fails if there is no place for one
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
# The newest files of one kind, the newest first. Another job may take one away meanwhile, and a fresh runner of GitHub has no such folder.
newest() { [[ ! -d $LUMEN_SEED ]] || find "$LUMEN_SEED" -maxdepth 1 -name "$1" -printf '%T@ %p\n' 2> /dev/null | sort -rn | cut -d ' ' -f 2-; }
# A folder of this account that nobody else can open, and no link on the way to it. So whatever lies below it is from this account.
alone() { [[ -d $1 && -O $1 && $(stat --format=%a -- "$1") == 700 && $(realpath -- "$1") == "$1" ]]; }
# What the stages of a release keep for each other: the folder programs/<commit> beside LUMEN_RELEASES. The account of that place runs nothing but stages, and the commit is the one of this checkout, as git
# says it: no variable names it, and a checkout that was changed has none. The two commits that were used last keep theirs, for a stage that goes on with the one before.
own() {
  local all commit changed folder
  [[ ${LUMEN_RELEASES:-} == /* && -d .git ]] || return 1
  commit=$(git --git-dir=.git rev-parse --verify --quiet 'HEAD^{commit}') && changed=$(git --git-dir=.git --work-tree=. status --porcelain) && [[ -z $changed ]] || return 1
  all=$(dirname -- "$LUMEN_RELEASES")
  for folder in "$all" "$all/programs" "$all/programs/$commit"; do
    if [[ $folder != "$all" && ! -e $folder && ! -L $folder ]]; then mkdir --mode=700 -- "$folder"; fi
    alone "$folder" || { echo "$folder is not a folder that this account has for itself, so this stage takes nothing from an earlier one and keeps nothing" >&2; return 1; }
  done
  touch -- "$folder"
  LUMEN_SEED=$all/programs newest '[0-9a-f]*' | { grep --invert-match --line-regexp --fixed-strings -- "$folder" || true; } | tail -n +2 | xargs -r -d '\n' rm -rf --
  find "$folder" -type f -name '.draft-*' -mmin +60 -delete
  echo "$folder"
}
if [[ ${1:?} == own ]]; then own; exit; fi
[[ -n ${LUMEN_SEED:-} ]] || exit 0
home=${GRADLE_USER_HOME:-${LUMEN_GRADLE_USER_HOME:-${RUNNER_TEMP:?}/image-gradle}}
key=$({ echo 2; sha256sum gradle/wrapper/gradle-wrapper.properties gradle/libs.versions.toml gradle/verification-metadata.xml build-logic/build.gradle.kts; } | sha256sum | cut -c 1-32)
downloads=$LUMEN_SEED/$key.tar
if [[ -d .git ]]; then commit=$(git rev-parse HEAD); else commit=${LUMEN_REVISION:-}; fi # a rehearsal has no Git of its own, and in a stage LUMEN_REVISION is the commit of the images
# usage: keep KIND FILE COMMAND..., which writes to the place in $draft. It comes to its own place when it is whole, and the newest four of its kind stay.
keep() {
  local kind=$1 file=$2; shift 2
  [[ ! -e $file ]] || return 0
  "$@"; sync --data "$draft"; chmod 644 "$draft"; mv "$draft" "$file"
  newest "$kind" | tail -n +5 | xargs -r -d '\n' rm -f --
}
parts() { (cd "$home" && find . -mindepth 1 -maxdepth 3 -type d \( "$@" \) -printf '%P\n' | sort); }
pack() { parts "$@" | tar --create --file "$draft" --exclude='*.lock' --exclude=gc.properties --directory "$home" --files-from -; }
case $1 in
  give)
    [[ ! -e $home/caches ]] || exit 0
    scripts=$LUMEN_SEED/scripts-$commit.tar
    [[ -f $scripts ]] || scripts=$(newest 'scripts-*.tar' | sed -n 1p)
    mkdir -p "$home"
    for part in "$downloads" "$scripts"; do
      if [[ -f $part ]] && ! tar --extract --file "$part" --directory "$home"; then echo "$part is damaged, this job goes on with an empty home"; rm -rf "$home"; mkdir -p "$home"; break; fi
    done ;;
  keep)
    mkdir -p "$LUMEN_SEED"
    draft=$(mktemp "$LUMEN_SEED/.draft-XXXXXX")
    trap 'rm -f "$draft"' EXIT
    if [[ -d .git ]]; then keep 'sources-*.bundle' "$LUMEN_SEED/sources-$commit.bundle" git bundle create --quiet "$draft" HEAD refs/remotes/origin/main; fi
    [[ -d $home/caches/modules-2 && -d $home/wrapper/dists ]] || exit 0
    keep '[0-9a-f]*.tar' "$downloads" pack -path ./caches/modules-2 -o -path ./wrapper/dists -o -path './caches/*/generated-gradle-jars'
    if [[ -n $commit ]]; then keep 'scripts-*.tar' "$LUMEN_SEED/scripts-$commit.tar" pack -path './caches/*/kotlin-dsl' -o -path './caches/*/transforms' -o -path './caches/jars-*'; fi ;;
  *) exit 2 ;;
esac
