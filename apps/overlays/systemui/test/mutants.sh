#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Mutants of apps/overlays/systemui: each one breaks the overlay or one place that ships it, in a throwaway copy of
# the tree, and test/run.sh must fail on every one of them (and pass on the unchanged copy).
# Usage: bash apps/overlays/systemui/test/mutants.sh   (needs the SDK that run.sh uses)
set -eu
G=$(cd "$(dirname "$0")/../../../.." && pwd)
. "$G/tools/devices/descriptor.sh"   # the descriptors: a file, else its table in the folder's TOML
W=$(mktemp -d "${TMPDIR:-/tmp}/sysui_mut.XXXXXX"); trap 'rm -rf "$W"' EXIT
: "${W:?}"
git -C "$G" ls-files -z | (cd "$G" && xargs -0 cp --parents -t "$W" 2>/dev/null || true)
mkdir -p "$W/apps/overlays" && cp -r "$G/apps/overlays/systemui" "$W/apps/overlays/"
O=apps/overlays/systemui
V=$O/res/values/integers.xml M=$O/AndroidManifest.xml B=$O/res/values/config.xml
L=$(cd "$G" && echo vendors/*/lines)   # the vendor's line layers (one vendor today)
# the line descriptor of the one image of devices/g0130 (its apps list), found through that model
LD=$(python3 -B "$G/tools/devices/layered.py" --files "$G/devices/g0130/device.conf" | sed -n 2p); LD=${LD#"$G"/}
MUTANTS=(
  "end, the TvSystemUI value|$V|s/>21</>8388629</"
  "left|$V|s/>21</>19</"
  "start|$V|s/>21</>8388627</"
  "right without center_vertical|$V|s/>21</>5</"
  "not static|$M|s/isStatic=\"true\"/isStatic=\"false\"/"
  "other target|$M|s/\"com.android.systemui\"/\"com.android.settings\"/"
  "a third resource|$V|s#</resources>#<bool name=\"x\">true</bool></resources>#"
  "the volume panel blur back on|$B|s/>false</>true</"
  "no volume panel blur switch|$B|/config_volumeDialogUseBackgroundBlur/d"
  "X50 family apps=|$L/x50-ultra/x50-ultra.build.conf|s/ LumenSystemUIOverlay//"
  "HB device.conf apps=|$LD|s/ LumenSystemUIOverlay//"
  "X50 steps place|devices/g0111/image/steps.tsv|/place\tstage\/LumenSystemUIOverlay/d"
  "RS 20 steps place|$L/rs20/image/steps.tsv|/place\tstage\/LumenSystemUIOverlay/d"
  "RS30 steps place|devices/g0155/image/steps.tsv|/place\tsigned_stage\/apps\/LumenSystemUIOverlay/d"
  "RS30 image compare|devices/g0155/image/steps.tsv|/same\t.*LumenSystemUIOverlay/d"
  "HB steps install|devices/g0130/image/steps.tsv|/install\t0644\tsigned_stage\/apps\/LumenSystemUIOverlay/d"
  "Z9X steps place|devices/g0082/image/steps.tsv|/place\tstage\/LumenSystemUIOverlay/d"
  "Play 6 steps install|devices/g0058/image/steps.tsv|/install\t0644\tLumenSystemUIOverlay/d"
  "X50 verifier|devices/g0111/image/verify.tsv|/overlay\/LumenSystemUIOverlay.apk/d"
  "HB verifier|devices/g0130/image/verify.tsv|/overlay\/LumenSystemUIOverlay.apk/d"
  "Play 6 build|tools/build/build_play6.sh|/apps\/overlays\/systemui\" /d"
  "Play 6 build table|devices/g0058/model.toml|s# build/[a-z0-9]*/LumenSystemUIOverlay\.apk##"
)
bash "$W/$O/test/run.sh" > "$W/base.out" 2>&1 || { tail -5 "$W/base.out"; echo "the unchanged copy fails"; exit 1; }
k=0 n=0
for m in "${MUTANTS[@]}"; do
  IFS='|' read -r name file expr <<< "$m"
  n=$((n + 1))
  desc_unfold "$W/$file" 2>/dev/null || :   # a descriptor of the copy as its own file (the file wins over the TOML table)
  cp "$W/$file" "$W/$file.orig"
  sed -i "$expr" "$W/$file"
  if cmp -s "$W/$file" "$W/$file.orig"; then echo "NOOP    $name"; mv "$W/$file.orig" "$W/$file"; continue; fi
  if bash "$W/$O/test/run.sh" > "$W/m.out" 2>&1; then echo "SURVIVED $name"; else echo "killed  $name"; k=$((k + 1)); fi
  mv "$W/$file.orig" "$W/$file"
done
echo "mutants $k/$n killed"
[ "$k" = "$n" ]
