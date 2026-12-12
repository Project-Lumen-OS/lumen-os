#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The network API's input list on every family (check.py): bash apps/core/lumen-menu/test/remote_inputs/run.sh
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=$(cd "$HERE/../../../../.." && pwd)
python3 -B "$HERE/check.py" "$G"
