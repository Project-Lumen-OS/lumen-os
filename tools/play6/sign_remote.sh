#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# sign_remote.sh: the half of the signing of a Play 6 base that runs on the build computer (tools/sign/sign_play6.py has the
# other half, with the keys):
#   sign_remote.sh base              the base system tree (its APKs, APEXes and text files, tools/sign/base_export.sh)
#                                    -> build/play6/base_platform, copied only when its base id changed
#   sign_remote.sh apex-repack JOB   JOB from sign_play6.py apex-prepare -> JOB/repack/
#   sign_remote.sh apex-verify JOB   JOB after sign_play6.py apex-sign -> JOB/laptop_verify.json
# Sends only the job's public files (plan.json, in.tar, apks/ or final/) and three tools/sign scripts
# (apexlib.py, apex_laptop.py, third_party/avbtool.py, unchanged) plus tools/sign/apex_job.sh to
# ~/play6-work/apex_sign, and runs apex_job.sh in the lineage-builder container. A job that holds anything like a key is
# refused before anything is sent.
set -euo pipefail
die() { echo "ERROR: $*" >&2; exit 1; }
G=$(cd "$(dirname "$0")/../.." && pwd)
# the build host and its container: the build table of devices/g0058 (host, runner; IMAGE_HOST overrides the host for one
# run); host builder.env = BUILDER and BUILDER_KEY of ~/.config/lumen/builder.env (the former way)
desc() { python3 -B -c 'import sys; sys.path.insert(0, sys.argv[1]); import layered; print(layered.effective(sys.argv[2])[sys.argv[3]])' \
  "$G/tools/devices" "$G/devices/g0058/build.conf" "$1"; }
HOST=${IMAGE_HOST:-$(desc host)}
if [ "$HOST" = builder.env ]; then
  . "$HOME/.config/lumen/builder.env"
  SSH=(ssh -i "$BUILDER_KEY" -o IdentitiesOnly=yes -o BatchMode=yes)
  SCP=(scp -q -i "$BUILDER_KEY" -o IdentitiesOnly=yes -o BatchMode=yes)
else
  BUILDER=$HOST
  SSH=(ssh -o BatchMode=yes)
  SCP=(scp -q -o BatchMode=yes)
fi
DOCKER=$(desc runner | sed 's|{home}|~|g')
case $DOCKER in "docker run "*" lineage-builder") ;; *) die "devices/g0058 runner is not a lineage-builder container: $DOCKER" ;; esac

# no private key ever leaves the signing computer
no_keys() {
  if find "$@" \( -name '*.pk8' -o -name '*.pem' -o -name '*.jks' -o -name '*.key' -o -name '*.p12' \) | grep -q . \
     || grep -rlE -- '-----BEGIN [A-Z ]*PRIVATE KEY-----' "$@" >/dev/null 2>&1; then
    die "something like a key file is in $*: nothing sent"
  fi
}

apex_job() {  # repack|verify JOB
  local what=$1 J R=play6-work/apex_sign SEND rc=0
  J=$(cd "$2" 2>/dev/null && pwd) || die "no job dir $2"
  [ -f "$J/.sign_play6_job" ] && [ -f "$J/plan.json" ] && [ -f "$J/in.tar" ] || die "$J is not a sign_play6.py APEX job"
  case $what in
    repack) SEND=("$J/plan.json" "$J/in.tar" "$J/apks") ;;
    verify) [ -d "$J/final" ] || die "no $J/final (sign_play6.py apex-sign)"
            SEND=("$J/plan.json" "$J/in.tar" "$J/final") ;;
  esac
  no_keys "${SEND[@]}"
  "${SSH[@]}" "$BUILDER" "rm -rf ~/$R/job ~/$R/tools && mkdir -p ~/$R/job ~/$R/tools/third_party"
  "${SCP[@]}" -r "${SEND[@]}" "${BUILDER}:$R/job/"
  "${SCP[@]}" "$G/tools/sign/apexlib.py" "$G/tools/sign/apex_laptop.py" "$G/tools/sign/apex_job.sh" "${BUILDER}:$R/tools/"
  "${SCP[@]}" "$G/tools/sign/third_party/avbtool.py" "${BUILDER}:$R/tools/third_party/"
  echo "APEX job ($what) staged on the build host $BUILDER"
  "${SSH[@]}" "$BUILDER" "$DOCKER bash /work/apex_sign/tools/apex_job.sh $what" || rc=$?
  case $what in
    repack) rm -rf "$J/repack"
            "${SCP[@]}" -r "${BUILDER}:$R/repack" "$J/" || [ $rc != 0 ] || die "could not copy the repack back" ;;
    verify) rm -f "$J/laptop_verify.json"
            "${SCP[@]}" "${BUILDER}:$R/verify/verify.json" "$J/laptop_verify.json" || [ $rc != 0 ] \
              || die "could not copy verify.json back" ;;
  esac
  [ $rc = 0 ] || die "apex_job.sh $what failed on the build computer (exit $rc)"
  echo "APEX job ($what) done: $J"
}
# the base system tree of the build computer -> build/play6/base_platform (BASEDIR of sign_play6.py), once per
# base build: the container prints the base id (every entry of the tree), and only a new id is exported
base_sync() {
  local R=play6-work/base L=$G/build/play6/base_platform id part
  "${SSH[@]}" "$BUILDER" "rm -rf ~/$R/tools && mkdir -p ~/$R/tools"
  "${SCP[@]}" "$G/tools/sign/base_export.sh" "${BUILDER}:$R/tools/"
  id=$("${SSH[@]}" "$BUILDER" "$DOCKER bash /work/base/tools/base_export.sh id" | tail -n 1) \
    || die "could not read the base id on the build computer"
  echo "$id" | grep -Eq '^[0-9a-f]{64}$' || die "no base id from the build computer: '$id'"
  if [ -f "$L/.base_export" ] && [ "$(cat "$L/base_id.txt" 2>/dev/null)" = "$id" ]; then
    echo "base: unchanged ($id)"; return 0
  fi
  part=$L.part
  for d in "$part" "$L"; do
    [ ! -e "$d" ] || [ -f "$d/.base_export" ] || die "$d exists and was not written by sign_remote.sh: move it away"
  done
  echo "base: id $id, copying its APKs, APEXes and text files from the build computer"
  "${SSH[@]}" "$BUILDER" "$DOCKER bash /work/base/tools/base_export.sh export"
  rm -rf "$part"; mkdir -p "$part"; : > "$part/.base_export"
  "${SCP[@]}" "${BUILDER}:$R/export/base.tar" "${BUILDER}:$R/export/base.tar.sha256" "${BUILDER}:$R/export/base_id.txt" "$part/"
  (cd "$part" && shasum -a 256 -c base.tar.sha256 >/dev/null) || die "base.tar: sha256 mismatch after copy"
  [ "$(cat "$part/base_id.txt")" = "$id" ] || die "the base changed between its id and the export: run again"
  tar -tf "$part/base.tar" > "$part/files.txt" || die "cannot list base.tar"
  ! grep -Eqv '^system/' "$part/files.txt" && ! grep -Eq '(^|/)\.\.(/|$)' "$part/files.txt" \
    || die "base.tar holds paths outside system/"
  tar -C "$part" -xf "$part/base.tar"
  rm -f "$part/base.tar" "$part/base.tar.sha256" "$part/files.txt"
  [ -f "$part/system/framework/framework-res.apk" ] || die "the exported base has no system/framework/framework-res.apk"
  rm -rf "$L"; mv "$part" "$L"
  echo "base: $(find "$L/system" -type f | wc -l | tr -d ' ') files in $L"
}

case ${1:-} in
  base) base_sync ;;
  apex-repack) apex_job repack "${2:?usage: sign_remote.sh apex-repack JOB}" ;;
  apex-verify) apex_job verify "${2:?usage: sign_remote.sh apex-verify JOB}" ;;
  *) die "usage: sign_remote.sh base | apex-repack JOB | apex-verify JOB" ;;
esac
