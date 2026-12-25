#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# pack_signer.sh: sign_order.py with all that it needs beside a JDK, the Android build-tools and the keys, as one archive.
#   pack_signer.sh HOST MODULE_KEYS OUT.tar.xz
# HOST         out/host/linux-x86 of the base build: the tools that made the modules of the base, with the libraries that they load
# MODULE_KEYS  the public AOSP keys of the modules that keep them, <module>.{pem,pk8,x509.pem,avbpubkey}
# The archive runs from any folder of a Linux computer with x86-64, without root and without a checkout:
#   tar xf OUT.tar.xz && python3 lumen-signer/tools/sign/sign_order.py ORDER SIGNED --keys DIR
# It is not for publication: the AOSP tools in it come without their licence texts.
set -euo pipefail
[ $# = 3 ] || { sed -n '3,6p' "$0" >&2; exit 2; }
HOST=$(cd "$1" && pwd) KEYS=$(cd "$2" && pwd) OUT=$(realpath "$3") HERE=$(cd "$(dirname "$0")" && pwd)
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
T=$W/lumen-signer
mkdir -p "$T/tools/sign/third_party" "$T/tools/sign/testcerts" "$T/apex-tools/bin" "$T/apex-tools/lib64" "$T/module-keys"
cp "$HERE"/{sign_order,apex_sign,apex_laptop,apexlib,sign_tar}.py "$HERE/keymap.json" "$T/tools/sign/"
cp "$HERE"/testcerts/*.x509.pem "$T/tools/sign/testcerts/"
cp "$HERE/third_party/avbtool.py" "$T/tools/sign/third_party/"
for t in $(python3 -B -c 'import sys; sys.path.insert(0, sys.argv[1]); import sign_order as s; print(*s.AOSP_TOOLS)' "$HERE"); do
  cp "$HOST/bin/$t" "$T/apex-tools/bin/"
  for l in $(ldd "$HOST/bin/$t" 2> /dev/null | sed -n "s|.*=> .*/lib64/\(lib[^/ ]*\) (.*|\1|p"); do
    if [ -f "$HOST/lib64/$l" ]; then cp "$HOST/lib64/$l" "$T/apex-tools/lib64/"; fi
  done
  if ldd "$T/apex-tools/bin/$t" 2> /dev/null | grep "not found\|=> $HOST"; then echo "pack_signer: $t would not run on another computer" >&2; exit 1; fi
done
for c in "$KEYS"/*.x509.pem; do
  m=$(basename "$c" .x509.pem)
  openssl x509 -in "$c" -noout -subject | grep -q "O *= *Android" || { echo "pack_signer: $c is no AOSP certificate, own keys do not go into an archive" >&2; exit 1; }
  cp "$KEYS/$m".{pem,pk8,x509.pem,avbpubkey} "$T/module-keys/"
done
chmod -R u=rwX,go=rX "$T"
tar -C "$W" --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner -cf - lumen-signer | xz -9 > "$OUT.part"
mv "$OUT.part" "$OUT"
echo "pack_signer: $(find "$T" -type f | wc -l) files, $(stat -c %s "$OUT") bytes, sha256 $(sha256sum "$OUT" | cut -d' ' -f1)"
