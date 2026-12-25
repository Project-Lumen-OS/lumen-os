#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# aidl_stock.sh LIB JAR OUT.tsv: the stock code table of the stable AIDL interface xgimi.hardware.gmpf, read offline from two files of an
# unpacked firmware (no device). hidl_stock.py does the same for the HIDL one.
#   LIB   vendor/lib/xgimi.hardware.gmpf-V1-ndk.so, the 32-bit library: aidl_ndk.py reads the codes out of its proxies
#   JAR   system_ext/framework/com.xgimi.middle.jar: aidl_java.py reads the constants TRANSACTION_* of its stubs
# aidl_merge.py puts both together and refuses a table on which the two do not agree.
# LLVM_BIN is a folder with llvm-readelf, llvm-nm, llvm-objdump and llvm-cxxfilt, such as toolchains/llvm/prebuilt/linux-x86_64/bin of the NDK,
# and DEXDUMP the program of the Android build-tools (default: the one on PATH).
# The table is devices/<code>/research/aidl_codes*.tsv, and hal_codes in the [device] of the model or its family names it. The list of the calls that
# nobody may send (hal_banned) is kept by hand: look there first at every method that a new firmware has more.
set -euo pipefail
[ $# = 3 ] || { sed -n '3,12p' "$0" >&2; exit 2; }
LIB=$1; JAR=$2; OUT=$3
H=$(cd "$(dirname "$0")" && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/aidl_stock.XXXXXX")
trap 'rm -rf "$W"' EXIT
python3 "$H/aidl_ndk.py" "${LLVM_BIN:?a folder with llvm-objdump}" "$LIB" "$W/ndk.tsv"
unzip -q -o "$JAR" classes.dex -d "$W"
"${DEXDUMP:-dexdump}" -f "$W/classes.dex" > "$W/dex.txt" 2> /dev/null
python3 "$H/aidl_java.py" "$W/dex.txt" "$W/java.tsv"
python3 "$H/aidl_merge.py" "$W/ndk.tsv" "$W/java.tsv" "$OUT"
sha256sum "$LIB" "$JAR"
