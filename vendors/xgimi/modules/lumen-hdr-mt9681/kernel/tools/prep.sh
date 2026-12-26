#!/bin/bash
# run inside the kernel build container as root, /k = the work dir (ack = the ACK tag of the kernel file,
# tc/clang-r487747c, shim.sh of platform/kernel/tools, the stock config). Which stock kernel: KENV=/k/kernels/<release>.env (see kernels/),
# default the X50 line kernel. J = make jobs (keep it low while CI runs on the same host).
set -eu
KENV=${KENV:-/k/kernels/5.15.192-gc245c06d4331.env}
. "$KENV"
: "${KCONFIG:?}" "${KRELEASE:?}"
command -v openssl >/dev/null; [ -f /usr/include/openssl/ssl.h ] || (apt-get -qq update >/dev/null && DEBIAN_FRONTEND=noninteractive apt-get -qq install -y libssl-dev >/dev/null)
export PATH=/k/tc/clang-r487747c/bin:/k/tc/kbt/bin:$PATH
export LD_LIBRARY_PATH=/k/tc/kbt/lib64
O=/k/kout; S=/k/ack
rm -rf "$O"; mkdir -p "$O"
cp "$KCONFIG" "$O/.config"
cd "$S"
bash /k/shim.sh "$S" "$KCONFIG" > /k/shim.log
M="make O=$O ARCH=arm64 LLVM=1 LLVM_IAS=1"
$M olddefconfig > /k/olddefconfig.log 2>&1
set_in() { grep -E '^CONFIG_[A-Za-z0-9_]+=' "$1" | grep -v '^CONFIG_LUMEN_STOCK_SELECTS=' | LC_ALL=C sort; }
diff <(set_in "$KCONFIG") <(set_in "$O/.config") > /k/config.diff || true
echo "config differences: $(grep -c '^[<>]' /k/config.diff) lines (< stock, > ours: only vendor options that the public kernel lacks are expected, so no line with >)"
$M -j"${J:-20}" modules_prepare > /k/modules_prepare.log 2>&1 || { tail -30 /k/modules_prepare.log; exit 1; }
echo "$KRELEASE" > "$O/include/config/kernel.release"
echo "#define UTS_RELEASE \"$KRELEASE\"" > "$O/include/generated/utsrelease.h"
echo PREP_OK "$KRELEASE"
