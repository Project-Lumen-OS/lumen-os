// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen decoder worker: decodes ONE upload with Avalones' decoders (HDMI Edid Center's edid.js and
// edid-text.js, HDMI-CEC Inspector's cec-data.js and cec-codec.js, the same files the Lumen modules serve) and exits.
// A fresh worker per request, with its own heap limit, killed by server.js after its time: a decoder that loops or
// grows on a malformed file takes nothing else down, and nothing of one upload is left for the next.
'use strict';

const { parentPort, workerData } = require('node:worker_threads');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

// Avalones' decoder files: decoders/ in the image (Dockerfile), else where the Lumen modules keep them
const IN_IMAGE = fs.existsSync(path.join(__dirname, 'decoders'));
const EDID_JS = IN_IMAGE ? path.join(__dirname, 'decoders', 'edid') : path.join(__dirname, '../../../apps/modules/edid-info/assets/web/js');
const CEC_JS = IN_IMAGE ? path.join(__dirname, 'decoders', 'cec') : path.join(__dirname, '../../../apps/modules/cec-tools/assets/web/js');

function edid(bytes) {
  const E = require(path.join(EDID_JS, 'edid.js'));
  const T = require(path.join(EDID_JS, 'edid-text.js'));
  const model = E.parseEdid(bytes);
  const blocks = bytes.length / 128;
  const checksums = [];
  for (let b = 0; b < blocks; b++) {
    let sum = 0;
    for (let i = b * 128; i < b * 128 + 128; i++) sum = (sum + bytes[i]) & 0xff;
    checksums.push(sum === 0);
  }
  return {
    kind: 'edid',
    bytes: bytes.length,
    blocks,
    checksums,
    warnings: Array.isArray(model.warnings) ? model.warnings.slice(0, 100).map(String) : [],
    report: String(T.report(bytes)),
  };
}

// cec-data.js and cec-codec.js are browser scripts (top-level consts, no exports): run once in a fresh context of
// this worker, nothing of the server in reach.
function cecCodec() {
  const src = ['cec-data.js', 'cec-codec.js'].map((f) => fs.readFileSync(path.join(CEC_JS, f), 'utf8')).join('\n;\n');
  const ctx = vm.createContext({});
  return new vm.Script(src + '\n;CECCodec', { filename: 'cec-codec.js' }).runInContext(ctx, { timeout: 2000 });
}

function cec(frames) {
  const C = cecCodec();
  const out = [];
  for (const f of frames) {
    const d = C.decodeBytes(f.bytes);
    out.push({
      dir: f.dir,
      hex: C.hexAll(f.bytes),
      from: d.initiatorName || null,
      to: d.destinationName || null,
      opcode: d.opcodeName || null,
      feature: d.feature || null,
      fields: Array.isArray(d.fields) ? d.fields.map((x) => ({ n: String(x.n), v: String(x.v) })) : [],
      errors: Array.isArray(d.errors) ? d.errors.map(String) : [],
    });
  }
  let devices = [];
  try {
    devices = C.buildDeviceChain(frames.map((f) => C.decodeBytes(f.bytes))) || [];
    if (!Array.isArray(devices)) devices = Array.from(devices.values ? devices.values() : []);
    devices = devices.map((d) => ({ la: d.la, name: d.name, pa: d.pa, vendor: d.vendor, osdName: d.osdName,
      powerState: d.powerState, cecVersion: d.cecVersion, frames: d.frameCount }));
  } catch (e) {
    devices = [];
  }
  return { kind: 'cec', count: out.length, frames: out, devices };
}

try {
  const job = workerData;
  const result = job.kind === 'edid' ? edid(Uint8Array.from(job.bytes)) : cec(job.frames);
  parentPort.postMessage({ ok: true, result });
} catch (e) {
  parentPort.postMessage({ ok: false, error: 'the decoder could not read this file' });
}
