# Lumen decoder (hosted EDID and CEC log decoder)

A public page where anyone decodes an EDID (a `.bin` file or its hex) or an HDMI-CEC log without a projector. The
decoders are Avalones' (HDMI Edid Center 2.1.0a: `edid.js`, `edid-text.js`, `data-tables.js`,
`edid-tables-gen.js`; HDMI-CEC Inspector 2.1.0a: `cec-data.js`, `cec-codec.js`), the same files the Lumen Store modules
EDID info and CEC tools serve on a projector (`apps/modules/edid-info`, `apps/modules/cec-tools`): one copy, taken by
the image at build time. Not deployed yet.

## What it does with an upload

1. nginx in front: TLS, 1 MiB body limit, the body kept in memory, `limit_req` per address (`nginx.conf.example`).
2. `server.js` (Node's own `http`, no dependency): only `GET /`, `/app.js`, `/style.css` (three files read at start,
   served by exact name: no path ever reaches the file system) and `POST /api/edid`, `POST /api/cec`. A body needs a
   `Content-Length` within the limit (refused before a byte is read), no `Content-Encoding` (a compressed upload is never
   inflated), `Content-Type` `application/octet-stream` or `text/plain` (EDID) / `text/plain` (CEC). Per-client rate
   limit (30 a minute, burst 10) and at most 4 decodes at once (503 beyond).
3. `lib/limits.js` checks the bytes, not a name or a declared type:
   - EDID: a raw EDID (header `00 FF FF FF FF FF FF 00`, whole 128-byte blocks, at most 4 KiB) or hex text (UTF-8, no
     control characters, at most 64 KiB, hex pairs with `0x`, spaces, commas, colons, dashes, comment lines, a hex
     dump's offsets) that gives such an EDID;
   - CEC: UTF-8 text of at most 1 MiB, lines of at most 512 characters, HDMI-CEC Inspector's format (one frame of 1 to
     16 bytes a line, optional `TX`/`RX`, `#` or `//` comments), at most 20000 frames, more frames than other lines;
   - zip, gzip, bzip2, xz, 7z, rar, zstd, PDF, images and executables are refused by their magic bytes: nothing is
     ever unpacked, so a zip bomb is a 415.
4. `worker.js` decodes in a fresh worker thread (64 MiB heap, 3 s, then terminated): a decoder that loops or grows on a
   malformed file takes nothing else down. The CEC scripts run in an empty `vm` context.
5. The answer is JSON (the page shows it as text, never as HTML) with `Content-Security-Policy: default-src 'none';
   script-src 'self'; ...`, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Cache-Control:
   no-store`. Nothing is stored: no file is written, the log has method, path, status and time only.

## The container

`Dockerfile` (from the repository root: `docker build -f tools/hosted/lumen-decoder/Dockerfile -t lumen-decoder:test .`)
and `compose.yaml`: user 10001, read-only root, `cap_drop: ALL`, `no-new-privileges`, Docker's default seccomp
profile, `network_mode: none` (no egress and no ingress but the socket), a noexec 8 MiB `/tmp`, 256 MiB memory
without swap, half a CPU, 64 processes, 256 open files, no core dumps. nginx reaches it through
`/run/lumen-decoder/decoder.sock`: that host folder belongs to user 10001 and nginx's group, mode 2750, so the
socket (mode 660) is nginx's and the service's only.

```
sudo install -d -o 10001 -g www-data -m 2750 /run/lumen-decoder     # and in /etc/tmpfiles.d for reboots
docker compose -f tools/hosted/lumen-decoder/compose.yaml up -d --build
```

## Third-party data

No EDID collection ships: the `collection/` and `_ref/collection-cache` folders of HDMI Edid Center (EDID files of
Vertex, HDFury, Integral, Linker and other makers' devices, their redistribution rights unknown), its `samples/`
(displays of other makers), its `_ref/` (edid-decode sources, the HDFury web page) and its PC server stay out of the
module and of this image. The decoders' semantics follow edid-decode (v4l-utils, MIT); the CEC tables follow the HDMI
specification and CEC-O-MATIC.

## Tests

`sh tools/hosted/lumen-decoder/test/run.sh` (node 20+ of the host, else a throwaway `node:22-alpine` container without
network over a read-only copy of the tree): the upload rules, fuzzing of the rules and of the decoders through the
server (random, bit-flipped, truncated, wrong extension counts and offsets, random CEC lines), oversized and
compressed uploads, zip bombs, path tricks, methods and types, the rate limit, the headers, and the code guards (no
`child_process`, no file written, no package besides Node's own, the container's hardening in `compose.yaml`).
