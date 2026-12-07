#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# sign.sh CODENAME VERSION DIR (Mac, the only host with ~/.lumen-keys): sign the small files of one model's release in
# DIR with that model's OTA key (tools/release/model.py OTA_KEY), never an image: DIR/SHA256SUMS and, for a model with
# updates, DIR/channel/update-<channel>.json of every channel of model.py CHANNEL_LIST (openssl dgst -sha256, PKCS#1 v1.5: the
# same input gives the same signature bytes) plus the payload digests DIR/payload.hash and DIR/metadata.hash that the
# builder computed (openssl pkeyutl, 512-byte signatures payload.sig / metadata.sig for make_ota.py finish). Every
# signature is verified with the model's certificate and must be refused by a sibling model's certificate (a build
# signed with the wrong model's key stops here). Ends SIGN_OK.
#   sign.sh CODENAME VERSION DIR --digests: only DIR/payload.hash and metadata.hash (the round before make_ota.py
#   finish, tools/release/ota.sh), both required; ends SIGN_DIGESTS_OK.
set -euo pipefail
C=${1:?CODENAME}; V=${2:?VERSION}; DIR=${3:?DIR}; MODE=${4:-}
H=$(cd "$(dirname "$0")" && pwd)
OSSL=${OPENSSL:-$(command -v /opt/homebrew/bin/openssl || command -v openssl)}
eval "$(python3 -B "$H/model.py" "$C" "$V")"
# no release of a model with pins while pin inputs that landed wait for the Mac's pin record (gate.py pending)
python3 -B "$H/gate.py" pending --model "$C" >&2 || exit 1
KEY=${OTA_KEY:-$KEYS/ota/ota.pk8}
[ -f "$KEY" ] || { echo "sign: no key $KEY (sign on the Mac only)" >&2; exit 1; }
W=$(mktemp -d "${TMPDIR:-/tmp}/lumen_sign.XXXXXX"); trap 'rm -rf "$W"' EXIT
"$OSSL" x509 -in "$CERT" -pubkey -noout > "$W/own.pem"
[ -z "$SIBLING_CERT" ] || "$OSSL" x509 -in "$SIBLING_CERT" -pubkey -noout > "$W/sib.pem"
dgst() {  # FILE: FILE.sig, verified, refused by the sibling
  "$OSSL" dgst -sha256 -sign "$KEY" -keyform DER -out "$1.sig" "$1"
  "$OSSL" dgst -sha256 -verify "$W/own.pem" -signature "$1.sig" "$1" > /dev/null
  if [ -f "$W/sib.pem" ] && "$OSSL" dgst -sha256 -verify "$W/sib.pem" -signature "$1.sig" "$1" > /dev/null 2>&1; then
    echo "sign: $1 verifies with the sibling certificate $SIBLING_CERT" >&2; exit 1
  fi
  echo "signed $(basename "$1") $(shasum -a 256 "$1.sig" | cut -c1-64)"
}
digests() {  # payload.hash / metadata.hash present in DIR -> payload.sig / metadata.sig (512 bytes, verified)
  local n
  for n in payload metadata; do
    [ -f "$DIR/$n.hash" ] || continue
    [ "$(wc -c < "$DIR/$n.hash" | tr -d ' ')" = 32 ] || { echo "sign: $n.hash is not a sha256 digest" >&2; exit 1; }
    "$OSSL" pkeyutl -sign -keyform DER -inkey "$KEY" -pkeyopt digest:sha256 -in "$DIR/$n.hash" -out "$DIR/$n.sig"
    [ "$(wc -c < "$DIR/$n.sig" | tr -d ' ')" = 512 ] || { echo "sign: $n.sig size" >&2; exit 1; }
    "$OSSL" pkeyutl -verify -pubin -inkey "$W/own.pem" -pkeyopt digest:sha256 -in "$DIR/$n.hash" -sigfile "$DIR/$n.sig" > /dev/null
    if [ -f "$W/sib.pem" ] && "$OSSL" pkeyutl -verify -pubin -inkey "$W/sib.pem" -pkeyopt digest:sha256 -in "$DIR/$n.hash" \
        -sigfile "$DIR/$n.sig" > /dev/null 2>&1; then
      echo "sign: $n.sig verifies with the sibling certificate $SIBLING_CERT" >&2; exit 1
    fi
    echo "signed $n.hash"
  done
}
if [ "$MODE" = --digests ]; then
  [ "$KIND" = ota ] && [ -f "$DIR/payload.hash" ] && [ -f "$DIR/metadata.hash" ] \
    || { echo "sign: --digests needs a model with updates and DIR/payload.hash + metadata.hash" >&2; exit 1; }
  digests
  echo "SIGN_DIGESTS_OK $C $TAG"; exit 0
fi
[ -z "$MODE" ] || { echo "sign: unknown option $MODE" >&2; exit 2; }
[ -f "$DIR/SHA256SUMS" ] || { echo "sign: no $DIR/SHA256SUMS" >&2; exit 1; }
dgst "$DIR/SHA256SUMS"
if [ "$KIND" = ota ]; then
  for cs in $CHANNEL_LIST; do
    ch=${cs%%:*}; f=$DIR/channel/update-$ch.json
    [ -f "$f" ] || { echo "sign: no $f" >&2; exit 1; }
    python3 - "$f" "$WIRE" "$V" "$VCODE" "$ch" <<'PY' || { echo "sign: $f is not this release" >&2; exit 1; }
import json, sys
m = json.load(open(sys.argv[1], encoding="utf-8"))
assert m["device"] == sys.argv[2] and m["version"] == sys.argv[3] and m["version_code"] == int(sys.argv[4]), m
assert m["channel"] == sys.argv[5], m["channel"]
PY
    dgst "$f"
  done
  digests
fi
echo "SIGN_OK $C $TAG"
