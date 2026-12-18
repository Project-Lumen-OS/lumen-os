// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Author: HDMI-CEC Inspector 2.1.0a by Avalones
'use strict';

/* HDMI-CEC frame decode / encode engine. */

const CECCodec = (() => {

  const hex = b => b.toString(16).toUpperCase().padStart(2, '0');
  const hexAll = bytes => bytes.map(hex).join(' ');

  function laName(la, isDest) {
    if (la === 0xf) return isDest ? 'Broadcast (all)' : 'Unregistered';
    return CEC_LA[la] || `LA ${la}`;
  }

  function paStr(pa) {
    return `${(pa >> 12) & 0xf}.${(pa >> 8) & 0xf}.${(pa >> 4) & 0xf}.${pa & 0xf}`;
  }

  function bcd(b) { return ((b >> 4) & 0xf) * 10 + (b & 0xf); }

  function vendorStr(b3) {
    if (b3.length < 3) return hexAll(b3);
    return hex(b3[0]) + hex(b3[1]) + hex(b3[2]);
  }

  function textFrom(bytes) {
    let s = '';
    for (const b of bytes) {
      if (b === 0) break;
      s += String.fromCharCode(b);
    }
    return s.replace(/\u0000+$/g, '').trim();
  }

  function langStr(b3) {
    if (b3.length < 3) return hexAll(b3);
    const code = String.fromCharCode(b3[0], b3[1], b3[2]).toLowerCase();
    const named = LANG_NAMES[code];
    return named ? `${code} (${named})` : code;
  }

  function enumStr(v, e) {
    if (e && e[v] !== undefined) return e[v];
    return null;
  }

  function bitsStr(v, e) {
    const parts = [];
    for (const [mask, label] of Object.entries(e)) {
      if (v & Number(mask)) parts.push(label);
    }
    return parts.length ? parts.join(', ') : '(none)';
  }

  /* ------------------------- DECODE ------------------------- */

  /**
   * Parse a user text line into bytes.
   * Accepts: "0x00 0x41 0x10", "84:41:10", "844110", "4110", "TV -> ... " no.
   * Optional leading TX/RX token is stripped by the caller.
   */
  function parseFrameBytes(text) {
    const toks = text.trim().split(/[\s,;:\-\u2192]+/).filter(Boolean);
    const bytes = [];
    for (let t of toks) {
      if (/^0x/i.test(t)) t = t.slice(2);
      if (!/^[0-9a-fA-F]+$/.test(t)) continue; // skip non-hex tokens
      if (t.length === 2) {
        bytes.push(parseInt(t, 16));
      } else if (t.length % 2 === 0 && t.length >= 4) {
        for (let i = 0; i < t.length; i += 2) bytes.push(parseInt(t.slice(i, i + 2), 16));
      } else {
        // odd length: treat as invalid, skip token
      }
    }
    return bytes;
  }

  function decodeBytes(bytes) {
    const res = { raw: bytes, errors: [], fields: [] };
    if (bytes.length < 1) { res.errors.push('Empty frame'); return res; }
    const header = bytes[0];
    res.initiator = (header >> 4) & 0xf;
    res.destination = header & 0xf;
    res.initiatorName = laName(res.initiator, false);
    res.destinationName = laName(res.destination, true);

    if (bytes.length === 1) {
      res.isPoll = true;
      res.opcode = null;
      res.opcodeName = 'Poll Message';
      res.feature = 'General Protocol';
      return res;
    }
    const op = bytes[1];
    res.opcode = op;
    const def = OPCODES[op];
    if (!def) {
      res.opcodeName = `Unknown Opcode (0x${hex(op)})`;
      res.feature = '—';
      res.fields.push({ n: 'Payload (hex)', v: hexAll(bytes.slice(2)) });
      return res;
    }
    res.opcodeName = def.name;
    res.feature = def.feature;

    const payload = bytes.slice(2);
    let pos = 0;
    const captured = {}; // field id -> raw byte value (for cond evaluation)

    for (const f of def.fields) {
      if (f.cond && f.cond.field) {
        const ctrl = captured[f.cond.field];
        if (ctrl === undefined || ctrl !== f.cond.v) continue;
      }
      let v;
      let capturedByte = null;
      try {
        switch (f.t) {
          case 'byte': {
            if (pos >= payload.length) throw new Error('missing');
            const b = payload[pos++];
            capturedByte = b;
            let s = `0x${hex(b)} (${b})`;
            if (f.opcodeRef) {
              const d = OPCODES[b];
              s += d ? ` = ${d.name}` : ' = Unknown opcode';
            } else if (f.e) {
              const es = enumStr(b, f.e);
              if (es) s += ` = ${es}`;
            }
            v = s;
            break;
          }
          case 'enum': {
            if (pos >= payload.length) throw new Error('missing');
            const b = payload[pos++];
            capturedByte = b;
            const es = enumStr(b, f.e);
            v = es ? `${es} (0x${hex(b)})` : `0x${hex(b)} (${b})`;
            break;
          }
          case 'u16': {
            if (pos + 1 >= payload.length) throw new Error('missing');
            v = `0x${hex(payload[pos])}${hex(payload[pos + 1])} (${(payload[pos] << 8) | payload[pos + 1]})`;
            pos += 2;
            break;
          }
          case 'pa': {
            if (pos + 1 >= payload.length) throw new Error('missing');
            const pa = (payload[pos] << 8) | payload[pos + 1];
            pos += 2;
            v = paStr(pa);
            break;
          }
          case 'vendor': {
            if (pos + 2 >= payload.length) throw new Error('missing');
            v = vendorStr(payload.slice(pos, pos + 3));
            pos += 3;
            break;
          }
          case 'lang': {
            if (pos + 2 >= payload.length) throw new Error('missing');
            v = langStr(payload.slice(pos, pos + 3));
            pos += 3;
            break;
          }
          case 'text': {
            let rest = payload.slice(pos);
            if (f.max) rest = rest.slice(0, f.max);
            pos += rest.length;
            v = rest.length ? `"${textFrom(rest)}"` : '(empty)';
            break;
          }
          case 'hex': {
            const n = f.len < 0 ? payload.length - pos : Math.min(f.len, payload.length - pos);
            v = hexAll(payload.slice(pos, pos + n)) || '(none)';
            pos += n;
            break;
          }
          case 'bool': {
            if (pos >= payload.length) throw new Error('missing');
            capturedByte = payload[pos];
            v = payload[pos++] ? 'Yes' : 'No';
            break;
          }
          case 'bits': {
            if (pos >= payload.length) throw new Error('missing');
            const b = payload[pos++];
            capturedByte = b;
            v = `0x${hex(b)} — ${bitsStr(b, f.e)}`;
            break;
          }
          case 'bcd_time': {
            if (pos + 2 >= payload.length) throw new Error('missing');
            const h = bcd(payload[pos]), m = bcd(payload[pos + 1]), s = bcd(payload[pos + 2]);
            pos += 3;
            v = `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
            break;
          }
          case 'bcd_hm': {
            // 2-byte BCD hour:minute ([Start Time] / [Duration] in timer messages)
            if (pos + 1 >= payload.length) throw new Error('missing');
            const h = bcd(payload[pos]), m = bcd(payload[pos + 1]);
            pos += 2;
            v = `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
            break;
          }
          case 'aud_status': {
            // HDMI 1.4 [Audio Status]: bit 7 [Audio Mute Status], bits 6-0 [Audio Volume
            // Status] (0x00-0x64 = volume %, 0x65-0x7E reserved, 0x7F unknown).
            if (pos >= payload.length) throw new Error('missing');
            const b = payload[pos++];
            capturedByte = b;
            const mute = (b >> 7) & 1;
            const vol = b & 0x7f;
            const muteStr = mute ? 'Audio Mute On' : 'Audio Mute Off';
            let volStr;
            if (vol <= 0x64) volStr = `Volume ${vol}%`;
            else if (vol <= 0x7e) volStr = `Reserved (0x${hex(vol)})`;
            else volStr = 'Volume status unknown (0x7F)';
            v = `0x${hex(b)} — ${muteStr}, ${volStr}`;
            break;
          }
          case 'bcd_time2': {
            // channel number: format-dependent (1 or 2 part); decode as BCD pair
            if (pos >= payload.length) throw new Error('missing');
            const fmtByte = payload[pos - 1]; // channel number format byte precedes
            const twoPart = fmtByte === 2;
            if (twoPart && pos + 1 < payload.length) {
              const part1 = bcd(payload[pos]), part2 = bcd(payload[pos + 1]);
              pos += 2;
              v = `${part1} . ${part2}`;
            } else {
              const p1 = bcd(payload[pos]);
              pos += 1;
              v = twoPart ? `${p1} . ?` : String(p1);
            }
            break;
          }
          default:
            throw new Error('unknown field type ' + f.t);
        }
      } catch (e) {
        res.errors.push(`Field "${f.n}": not enough data in frame`);
        break; // remaining fields cannot be decoded without data
      }
      if (f.id && capturedByte !== null) captured[f.id] = capturedByte;
      res.fields.push({ n: f.n, v });
    }
    // trailing bytes not covered by schema
    if (pos < payload.length) {
      res.fields.push({ n: 'Additional payload (hex)', v: hexAll(payload.slice(pos)) });
    }
    return res;
  }

  /* ------------------------- DEVICE CHAIN ------------------------- */

  function paToNum(s) {
    const m = String(s).trim().match(/^(\d)\.(\d)\.(\d)\.(\d)$/);
    if (!m) return null;
    return ((+m[1] << 12) | (+m[2] << 8) | (+m[3] << 4) | +m[4]);
  }

  // Parent physical address: zero out the last non-zero nibble
  // (1.1.0.0 -> 1.0.0.0, 1.0.0.0 -> 0.0.0.0). 0.0.0.0 is the root (no parent).
  function paParent(s) {
    const p = s.split('.').map(Number);
    let idx = -1;
    for (let i = 0; i < 4; i++) if (p[i] !== 0) idx = i;
    if (idx < 0) return null;
    p[idx] = 0;
    return p.join('.');
  }

  // "Standby (0x01)" -> "Standby"; leaves non-enum values untouched.
  const stripEnumHex = s =>
    s == null ? null : String(s).replace(/\s*\(0x[0-9a-fA-F]+\)\s*$/, '').trim();

  /**
   * Aggregate decoded frames (decodeBytes results) into the detected device
   * chain. Per logical address: physical address + primary device type
   * (<Report Physical Address>), vendor ID (<Device Vendor ID>), OSD name
   * (<Set OSD Name>), power status (<Report Power Status>), CEC version
   * (<CEC Version> / <Report Features>), <Report Features> capability fields,
   * active-source flag (<Active Source>), stream paths (<Set Stream Path> /
   * <Routing Information>) and a frame count.
   *
   * Returns { devices, rows, unaddressed }:
   *  - devices:     one entry per logical address seen (latest known info)
   *  - rows:        physical-address tree flattened for rendering
   *                 ({ depth, dev }, DFS order, parents before children)
   *  - unaddressed: devices that never reported a physical address
   */
  function buildDeviceChain(decodedList) {
    const byLa = new Map();
    const get = la => {
      if (!byLa.has(la)) byLa.set(la, {
        la, name: laName(la, false),
        pa: null, paNum: null, deviceType: null, vendor: null, osdName: null,
        powerState: null, cecVersion: null, allDevTypes: null, rcProfile: null,
        deviceFeatures: null, activeSource: false, streamPaths: [],
        frameCount: 0, lastOpcode: null
      });
      return byLa.get(la);
    };
    const fv = (d, i) => (d.fields && d.fields[i]) ? d.fields[i].v : null;

    for (const d of decodedList || []) {
      if (!d) continue;
      const dv = get(d.initiator);
      dv.frameCount++;
      if (!d.isPoll) dv.lastOpcode = d.opcodeName;
      switch (d.opcode) {
        case 0x84: { // Report Physical Address
          const pa = fv(d, 0);
          if (pa) { dv.pa = pa; dv.paNum = paToNum(pa); }
          const dt = fv(d, 1);
          if (dt) dv.deviceType = stripEnumHex(dt);
          break;
        }
        case 0x87: { const v = fv(d, 0); if (v) dv.vendor = v; break }               // Device Vendor ID
        case 0x47: {                                                                  // Set OSD Name
          const v = fv(d, 0);
          if (v) dv.osdName = String(v).replace(/^"|"$/g, '');
          break;
        }
        case 0x90: { const v = fv(d, 0); if (v) dv.powerState = stripEnumHex(v); break } // Report Power Status
        case 0x9e: { const v = fv(d, 0); if (v) dv.cecVersion = stripEnumHex(v); break } // CEC Version
        case 0xa6: { // Report Features (CEC 2.0 capability announcement)
          const ver = fv(d, 0); if (ver) dv.cecVersion = stripEnumHex(ver);
          const adt = fv(d, 1); if (adt) dv.allDevTypes = adt;
          const rc = fv(d, 2); if (rc) dv.rcProfile = rc;
          const df = fv(d, 3); if (df) dv.deviceFeatures = df;
          break;
        }
        case 0x82: dv.activeSource = true; break;                                     // Active Source
        case 0x86: {                                                                  // Set Stream Path
          const pa = fv(d, 0);
          if (pa && !dv.streamPaths.includes(pa)) dv.streamPaths.push(pa);
          break;
        }
        case 0x81: {                                                                  // Routing Information
          const pa = fv(d, 0);
          if (pa && !dv.streamPaths.includes(pa)) dv.streamPaths.push(pa);
          break;
        }
      }
    }

    const devices = [...byLa.values()];
    const hasPa = d => d.pa && d.paNum !== null;
    const addressed = devices.filter(hasPa).sort((a, b) => a.paNum - b.paNum);
    const unaddressed = devices.filter(d => !hasPa(d)).sort((a, b) => a.la - b.la);

    const byPa = new Map(addressed.map(d => [d.pa, d]));
    const children = new Map();
    const roots = [];
    for (const d of addressed) {
      const parentPa = paParent(d.pa);
      if (parentPa && byPa.has(parentPa)) {
        if (!children.has(parentPa)) children.set(parentPa, []);
        children.get(parentPa).push(d);
      } else {
        roots.push(d); // 0.0.0.0, or a device whose parent was never seen
      }
    }
    const rows = [];
    const walk = (d, depth) => {
      rows.push({ depth, dev: d });
      for (const k of (children.get(d.pa) || []).slice().sort((a, b) => a.paNum - b.paNum)) {
        walk(k, depth + 1);
      }
    };
    for (const r of roots.slice().sort((a, b) => a.paNum - b.paNum)) walk(r, 0);

    return { devices, rows, unaddressed };
  }

  /* ------------------------- ENCODE ------------------------- */
  function encodeFrameCond(from, to, opcode, values) {
    const bytes = [((from & 0xf) << 4) | (to & 0xf)];
    if (opcode === null) return { bytes, errors: [] };
    bytes.push(opcode);
    const def = OPCODES[opcode];
    if (!def) return { bytes, errors: ['Unknown opcode'] };

    const errors = [];
    const payload = [];
    const cap = {};

    const parseByte = (s) => {
      if (typeof s === 'number') return s & 0xff;
      s = String(s).trim().replace(/^0x/i, '');
      if (!s) return null;
      const v = parseInt(s, 16);
      return isNaN(v) ? null : v & 0xff;
    };
    const parseHexStr = (s) => {
      s = String(s).trim().replace(/[^0-9a-fA-F]/g, '');
      if (!s.length) return [];
      if (s.length % 2) { errors.push('Hex string must have even digits'); return []; }
      const out = [];
      for (let i = 0; i < s.length; i += 2) out.push(parseInt(s.slice(i, i + 2), 16));
      return out;
    };
    const bcdOf = n => (((Math.floor(n / 10)) << 4) | (n % 10)) & 0xff;

    let idx = 0;
    const idToIdx = {};
    def.fields.forEach((f, i) => { if (f.id) idToIdx[f.id] = i; });
    idx = 0;
    for (const f of def.fields) {
      const cur = idx;
      idx++;
      if (f.cond && f.cond.field !== null && f.cond.field !== undefined) {
        const ctrlIdx = idToIdx[f.cond.field];
        const ctrlVal = ctrlIdx !== undefined ? cap[ctrlIdx] : undefined;
        if (ctrlVal !== f.cond.v) continue;
      }
      const val = values[cur];
      switch (f.t) {
        case 'byte': {
          let b = parseByte(val);
          if (b === null) { errors.push(`Field "${f.n}": invalid or missing`); break; }
          cap[cur] = b;
          payload.push(b);
          break;
        }
        case 'enum': {
          let b = null;
          const s = String(val == null ? '' : val).trim();
          if (/^\d+$/.test(s)) {
            const dec = parseInt(s, 10);
            // <select> values are decimal operand keys; also accept hex text
            if (!f.e || f.e[dec] !== undefined) b = dec;
            else if (f.e[parseInt(s, 16)] !== undefined) b = parseInt(s, 16);
            else b = dec;
            b &= 0xff;
          } else if (/^0x[0-9a-f]+$/i.test(s)) {
            b = parseInt(s, 16) & 0xff;
          } else if (f.e) {
            const k = Object.keys(f.e).find(k => String(f.e[k]).toLowerCase() === s.toLowerCase());
            if (k !== undefined) b = Number(k) & 0xff;
          }
          if (b === null) { errors.push(`Field "${f.n}": invalid or missing`); break; }
          cap[cur] = b;
          payload.push(b);
          break;
        }
        case 'u16': {
          const bs = parseHexStr(val);
          if (bs.length !== 2) { errors.push(`Field "${f.n}": need exactly 2 hex bytes`); break; }
          payload.push(bs[0], bs[1]);
          break;
        }
        case 'pa': {
          const m = String(val || '').trim().match(/^(\d)\.?(\d)\.?(\d)\.?(\d)$/);
          let pa;
          if (m) pa = ((+m[1] << 12) | (+m[2] << 8) | (+m[3] << 4) | +m[4]);
          else {
            const bs = parseHexStr(val);
            if (bs.length !== 2) { errors.push(`Field "${f.n}": use a.b.c.d or 2 hex bytes`); break; }
            pa = (bs[0] << 8) | bs[1];
          }
          payload.push((pa >> 8) & 0xff, pa & 0xff);
          break;
        }
        case 'vendor': {
          const bs = parseHexStr(val);
          if (bs.length !== 3) { errors.push(`Field "${f.n}": need 6 hex digits`); break; }
          payload.push(...bs);
          break;
        }
        case 'lang': {
          let code = String(val || '').trim().toLowerCase();
          const named = Object.keys(LANG_NAMES).find(k => LANG_NAMES[k] && LANG_NAMES[k].toLowerCase() === code);
          if (named) code = named;
          if (!/^[a-z]{3}$/.test(code)) { errors.push(`Field "${f.n}": need 3-letter code`); break; }
          for (const ch of code) payload.push(ch.charCodeAt(0));
          break;
        }
        case 'text': {
          const enc = new TextEncoder().encode(String(val || '')).slice(0, f.max || 250);
          payload.push(...enc);
          break;
        }
        case 'hex': {
          payload.push(...parseHexStr(val));
          break;
        }
        case 'bool': {
          payload.push(val ? 1 : 0);
          break;
        }
        case 'bits': {
          let b = 0;
          if (Array.isArray(val)) for (const m of val) b |= Number(m);
          else {
            const bs = parseHexStr(val);
            if (bs.length >= 1) b = bs[0];
          }
          payload.push(b);
          break;
        }
        case 'bcd_time': {
          const m = String(val || '').trim().match(/^(\d{1,2}):(\d{2})(?::(\d{2}))?$/);
          if (!m) { errors.push(`Field "${f.n}": use HH:MM[:SS]`); break; }
          payload.push(bcdOf(+m[1]), bcdOf(+m[2]), bcdOf(m[3] ? +m[3] : 0));
          break;
        }
        case 'bcd_hm': {
          const m = String(val || '').trim().match(/^(\d{1,2}):(\d{2})$/);
          if (!m) { errors.push(`Field "${f.n}": use HH:MM`); break; }
          payload.push(bcdOf(+m[1]), bcdOf(+m[2]));
          break;
        }
        case 'aud_status': {
          const b = parseByte(val);
          if (b === null) { errors.push(`Field "${f.n}": invalid or missing (byte, e.g. 0x32)`); break; }
          payload.push(b);
          break;
        }
        case 'bcd_time2': {
          const parts = String(val || '').trim().split(/[.\s,]+/).filter(Boolean);
          for (const p of parts.slice(0, 2)) payload.push(bcdOf(parseInt(p, 10) || 0));
          break;
        }
      }
    }
    return { bytes: bytes.concat(payload), errors };
  }

  return { hex, hexAll, laName, paStr, parseFrameBytes, decodeBytes, encodeFrameCond, buildDeviceChain };
})();
