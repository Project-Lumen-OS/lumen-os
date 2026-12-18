#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen decoder tests (tools/hosted/lumen-decoder/test/decoder.test.js): node's own test runner, with the node of the
# host, else in a throwaway node container without network over a read-only copy of the tree; neither: skipped (said).
#   sh tools/hosted/lumen-decoder/test/run.sh
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
GSI=$(cd "$HERE/../../.." && pwd)
IMAGE=${NODE_IMAGE:-node:22-alpine}
if command -v node >/dev/null 2>&1 && [ "$(node -p 'process.versions.node.split(".")[0] >= 20' 2>/dev/null)" = true ]; then
  cd "$HERE" && exec node --test test/decoder.test.js
fi
if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
  docker image inspect "$IMAGE" >/dev/null 2>&1 || docker pull -q "$IMAGE" >/dev/null
  exec docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges:true \
    --tmpfs /tmp:size=64m --user "$(id -u):$(id -g)" -v "$GSI:/src:ro" -w /src/tools/hosted/lumen-decoder \
    "$IMAGE" node --test test/decoder.test.js
fi
echo "lumen-decoder: SKIPPED (no node 20+ and no docker on this host)"
