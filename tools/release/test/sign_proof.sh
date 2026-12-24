#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# sign_proof.sh (signing computer): tools/release/sign.sh reproduces the published signatures byte for byte. For each model the
# small signed files of its live release are downloaded (SHA256SUMS and, for a model with updates, every channel file
# of model.py CHANNEL_LIST; the version is the one those channel files name now), signed again with
# tools/release/sign.sh and compared with the published .sig files (PKCS#1 v1.5 is deterministic). A model with
# updates thus proves its key, certificate, wire id, channel names and version code against what its units read.
set -u
G=${G:?G}; OUT=${OUT:?OUT}
B=https://github.com/Project-Lumen-OS/lumen-os/releases/download
rm -rf "$OUT"; mkdir -p "$OUT"
FAIL=0
while read -r C V; do
  eval "$(python3 -B "$G/tools/release/model.py" "$C")"
  D=$OUT/$C; L=$OUT/$C.live; mkdir -p "$D/channel" "$L/channel"
  if [ "$KIND" = ota ]; then
    for f in $CHANNELS; do
      curl -sfL -m 60 --retry 3 -o "$L/channel/$f" "$B/$MANIFEST_TAG/$f" || { echo "FAIL $C: live $MANIFEST_TAG/$f"; FAIL=1; continue 2; }
      case $f in *.json) cp "$L/channel/$f" "$D/channel/" ;; esac
    done
    V=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["version"])' "$L/channel/${CHANNELS%% *}")
  fi
  eval "$(python3 -B "$G/tools/release/model.py" "$C" "$V")"
  for f in SHA256SUMS SHA256SUMS.sig; do curl -sfL -m 60 --retry 3 -o "$L/$f" "$B/$TAG/$f" || { echo "FAIL $C: no live $TAG/$f"; FAIL=1; continue 2; }; done
  cp "$L/SHA256SUMS" "$D/SHA256SUMS"
  bash "$G/tools/release/sign.sh" "$C" "$V" "$D" > "$OUT/$C.log" 2>&1 || { echo "FAIL $C: sign.sh $(tail -1 "$OUT/$C.log")"; FAIL=1; continue; }
  n=0; same=0
  for s in $(cd "$D" && find . -name '*.sig' | sort); do
    n=$((n + 1)); cmp -s "$D/$s" "$L/$s" && same=$((same + 1)) || echo "DIFF $C $s"
  done
  [ $n -gt 0 ] && [ $same = $n ] && echo "SAME $C $TAG: $same of $n signatures byte-identical to the published ones" || { echo "FAIL $C: $same of $n"; FAIL=1; }
done << 'L'
g0082 -
g0130 -
g0111 -
g0100 -
h0061 -
h0062 -
h0063 -
g0170 1.0.10-beta12
L
[ $FAIL = 0 ] && echo SIGN_PROOF_GREEN || echo SIGN_PROOF_RED
