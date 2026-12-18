# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen decoder (tools/hosted/lumen-decoder, README.md). Built from the repository root so the decoders are the very
# files the CEC tools and EDID info modules serve (one copy of Avalones' code):
#   docker build -f tools/hosted/lumen-decoder/Dockerfile -t lumen-decoder:test .
# Node's own modules only (no npm install, no package from the network), no shell use at run time, files owned by
# root and read only for the service's user.
ARG NODE_IMAGE=node:22-alpine
FROM ${NODE_IMAGE}
WORKDIR /app
COPY tools/hosted/lumen-decoder/server.js tools/hosted/lumen-decoder/worker.js ./
COPY tools/hosted/lumen-decoder/lib/ ./lib/
COPY tools/hosted/lumen-decoder/public/ ./public/
COPY apps/modules/edid-info/assets/web/js/data-tables.js apps/modules/edid-info/assets/web/js/edid.js \
     apps/modules/edid-info/assets/web/js/edid-tables-gen.js apps/modules/edid-info/assets/web/js/edid-text.js ./decoders/edid/
COPY apps/modules/cec-tools/assets/web/js/cec-data.js apps/modules/cec-tools/assets/web/js/cec-codec.js ./decoders/cec/
ENV NODE_ENV=production LISTEN=/run/decoder/decoder.sock
USER 10001:10001
# a small heap for the server; each decode runs in its own worker with its own limit (server.js CONFIG)
CMD ["node", "--max-old-space-size=96", "--max-http-header-size=8192", "--disallow-code-generation-from-strings", "server.js"]
