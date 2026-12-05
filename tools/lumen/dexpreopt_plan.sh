#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# dexpreopt_plan.sh: dexpreopt.sh (speed, arm64) of every APK the install plan of lumen_checks.py apks marks for it
# (column 4 'yes'), against the reference odex of the base: the self-build of the Z9X (devices/g0082/image/selfbuild.tsv).
#   bash dexpreopt_plan.sh PLAN APPS_DIR ODEX_DIR REF_ODEX
# Each APK gets ODEX_DIR/<Name>/oat/arm64/<Name>.odex and .vdex; its log is ODEX_DIR/<Name>.log (the last lines are
# printed, the whole log on a failure). Env: LINEAGE (dexpreopt.sh).
set -euo pipefail
[ $# -eq 4 ] || { echo "usage: dexpreopt_plan.sh PLAN APPS_DIR ODEX_DIR REF_ODEX" >&2; exit 2; }
PLAN=$1 APPS=$2 ODEX=$3 REF=$4
H=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$ODEX"
while IFS=$'\t' read -r n pkg dest dexo _; do
  [ "$dexo" = yes ] || continue
  bash "$H/dexpreopt.sh" arm64 "$APPS/$n.apk" "/$dest" "$ODEX/$n" "$REF" > "$ODEX/$n.log" 2>&1 \
    || { cat "$ODEX/$n.log"; echo "dexpreopt of $n failed" >&2; exit 1; }
  tail -n 3 "$ODEX/$n.log"
done < "$PLAN"
