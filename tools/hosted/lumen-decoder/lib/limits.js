// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen decoder (tools/hosted/lumen-decoder): what an upload may be, checked by its content, never by a name or a
// declared type. Pure functions, no I/O: server.js calls them on the bytes it read, tests call them directly.
'use strict';

const LIMITS = Object.freeze({
  edidRaw: 4096,            // a raw EDID: 1 to 32 blocks of 128 bytes
  edidText: 64 * 1024,      // an EDID as hex text (edid-decode, a dump, a hex editor's copy)
  cecText: 1024 * 1024,     // a CEC log
  cecLine: 512,             // one line of a CEC log
  cecFrames: 20000,         // frames decoded from one log
});

const EDID_HEADER = [0x00, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00];

// containers and documents an upload must not be: it is refused as itself, never opened (no zip bomb can expand)
const MAGIC = [
  ['zip', [0x50, 0x4b, 0x03, 0x04]], ['zip', [0x50, 0x4b, 0x05, 0x06]], ['zip', [0x50, 0x4b, 0x07, 0x08]],
  ['gzip', [0x1f, 0x8b]], ['bzip2', [0x42, 0x5a, 0x68]], ['xz', [0xfd, 0x37, 0x7a, 0x58, 0x5a, 0x00]],
  ['7z', [0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c]], ['rar', [0x52, 0x61, 0x72, 0x21]], ['zstd', [0x28, 0xb5, 0x2f, 0xfd]],
  ['pdf', [0x25, 0x50, 0x44, 0x46]], ['png', [0x89, 0x50, 0x4e, 0x47]], ['jpeg', [0xff, 0xd8, 0xff]],
  ['elf', [0x7f, 0x45, 0x4c, 0x46]], ['pe', [0x4d, 0x5a]], ['gif', [0x47, 0x49, 0x46, 0x38]],
];

class Refused extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

function container(buf) {
  for (const [name, sig] of MAGIC) {
    if (buf.length >= sig.length && sig.every((b, i) => buf[i] === b)) return name;
  }
  return null;
}

function startsWithHeader(buf) {
  return buf.length >= 8 && EDID_HEADER.every((b, i) => buf[i] === b);
}

// Strict UTF-8 text without NUL or other control characters than tab, CR and LF.
function text(buf) {
  let s;
  try {
    s = new TextDecoder('utf-8', { fatal: true }).decode(buf);
  } catch (e) {
    throw new Refused(415, 'not_text', 'not UTF-8 text');
  }
  if (s.charCodeAt(0) === 0xfeff) s = s.slice(1);
  // eslint-disable-next-line no-control-regex
  if (/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/.test(s)) throw new Refused(415, 'not_text', 'control characters in text');
  return s;
}

// The bytes of an EDID upload: a raw EDID (its header first) or hex text of one. Throws Refused otherwise.
function edid(buf) {
  if (!Buffer.isBuffer(buf) || buf.length === 0) throw new Refused(400, 'empty', 'no EDID');
  const kind = container(buf);
  if (kind) throw new Refused(415, 'wrong_type', 'a ' + kind + ' file is not an EDID (archives are never opened)');
  let bytes;
  if (startsWithHeader(buf)) {
    if (buf.length > LIMITS.edidRaw) throw new Refused(413, 'too_large', 'a raw EDID is at most ' + LIMITS.edidRaw + ' bytes');
    bytes = Uint8Array.from(buf);
  } else {
    if (buf.length > LIMITS.edidText) throw new Refused(413, 'too_large', 'EDID text is at most ' + LIMITS.edidText + ' bytes');
    bytes = hexText(text(buf));
  }
  if (bytes.length < 128 || bytes.length % 128 !== 0) {
    throw new Refused(422, 'not_edid', 'an EDID is whole 128-byte blocks (got ' + bytes.length + ' bytes)');
  }
  if (bytes.length > LIMITS.edidRaw) throw new Refused(413, 'too_large', 'an EDID is at most 32 blocks');
  if (!EDID_HEADER.every((b, i) => bytes[i] === b)) throw new Refused(422, 'not_edid', 'no EDID header (00 FF FF FF FF FF FF 00)');
  return bytes;
}

// Hex text: pairs of hex digits, optionally 0x-prefixed, separated by spaces, commas, colons or dashes; lines starting
// with '#' or '//' and an edid-decode style header line are skipped. Anything else is refused.
function hexText(s) {
  const out = [];
  for (const raw of s.split(/\r?\n/)) {
    let line = raw.trim();
    if (!line || line.startsWith('#') || line.startsWith('//')) continue;
    if (/^edid-decode \(hex\):$/i.test(line) || /^HDMI Edid Center \(hex\):$/.test(line)) continue;
    line = line.replace(/^[0-9a-f]{4,8}:\s+/i, '');                   // a hex dump's offset column
    for (let tok of line.split(/[\s,;:-]+/)) {
      if (!tok) continue;
      if (/^0x/i.test(tok)) tok = tok.slice(2);
      if (!/^(?:[0-9a-f]{2})+$/i.test(tok)) throw new Refused(422, 'not_hex', 'not hex: "' + tok.slice(0, 20) + '"');
      for (let i = 0; i < tok.length; i += 2) {
        out.push(parseInt(tok.substr(i, 2), 16));
        if (out.length > LIMITS.edidRaw) throw new Refused(413, 'too_large', 'an EDID is at most 32 blocks');
      }
    }
  }
  return Uint8Array.from(out);
}

const CEC_LINE = /^(?:(TX|RX|tx|rx)\b[:\s]?\s*)?((?:0x)?[0-9A-Fa-f]{2}(?:[\s,;:\-\u2192]+(?:0x)?[0-9A-Fa-f]{2}){0,15})\s*(?:(?:#|\/\/).*)?$/;

// The frames of a CEC log (HDMI-CEC Inspector's format: one frame a line, optional TX/RX, '#' or '//' comments).
// Lines that are not frames are counted; a log with no frame, or more other lines than frames, is refused.
function cec(buf) {
  if (!Buffer.isBuffer(buf) || buf.length === 0) throw new Refused(400, 'empty', 'no log');
  if (buf.length > LIMITS.cecText) throw new Refused(413, 'too_large', 'a CEC log is at most 1 MiB');
  const kind = container(buf);
  if (kind) throw new Refused(415, 'wrong_type', 'a ' + kind + ' file is not a CEC log (archives are never opened)');
  if (startsWithHeader(buf)) throw new Refused(415, 'wrong_type', 'this is an EDID, not a CEC log');
  const s = text(buf);
  const frames = [];
  let other = 0;
  for (const raw of s.split(/\r?\n/)) {
    if (raw.length > LIMITS.cecLine) throw new Refused(422, 'line_too_long', 'a line of a CEC log is at most ' + LIMITS.cecLine + ' characters');
    const line = raw.trim();
    if (!line || line.startsWith('#') || line.startsWith('//')) continue;
    const m = CEC_LINE.exec(line);
    if (!m) { other++; continue; }
    const bytes = m[2].split(/[\s,;:\-\u2192]+/).filter(Boolean).map((t) => parseInt(t.replace(/^0x/i, ''), 16));
    frames.push({ dir: m[1] ? m[1].toUpperCase() : null, bytes });
    if (frames.length > LIMITS.cecFrames) throw new Refused(413, 'too_many_frames', 'at most ' + LIMITS.cecFrames + ' frames a log');
  }
  if (frames.length === 0) throw new Refused(422, 'not_cec', 'no CEC frame in the text');
  if (other > frames.length) throw new Refused(422, 'not_cec', 'more lines are not CEC frames than are');
  return { frames, skipped: other };
}

module.exports = { LIMITS, Refused, container, edid, hexText, cec, text };
