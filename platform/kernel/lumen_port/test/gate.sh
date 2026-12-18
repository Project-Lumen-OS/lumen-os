#!/bin/sh
# SPDX-License-Identifier: GPL-2.0
# The prebuilt Lumen kernel hubs against their gate records and kprofiles.tsv (tools/kt/kt kmod gate: sha, the source
# they were built from, every stock kernel row, the insmod model per recorded stock build), suite lumen_port_gate.
#   sh platform/kernel/lumen_port/test/gate.sh
set -eu
G=$(cd "$(dirname "$0")/../../../.." && pwd)
exec sh "$G/tools/kt/kt" kmod gate --root "$G"
