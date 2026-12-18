// SPDX-License-Identifier: MIT
// Ported from edid-decode (v4l-utils, https://git.linuxtv.org/v4l-utils.git/tree/utils/edid-decode):
// Copyright 2006-2012 Red Hat, Inc.; Copyright 2018-2024 Cisco Systems, Inc. and/or its affiliates.
// MIT licence: apps/modules/edid-info/assets/licenses/edid-decode.txt. JavaScript port: HDMI Edid Center 2.1.0a by Avalones.
/*
 * edid.js — EDID 1.x parse / encode core.
 *
 * Field semantics transcribed from edid-decode (v4l-utils, git.linuxtv.org)
 * so decoding matches the reference tool. Works in browser and Node.js.
 *
 * Design: the live document is a plain byte array. parseEdid() produces a
 * derived view; editors write edited values back into the byte array and
 * call fixChecksums() before saving.
 */
(function (global) {
'use strict';

const T = global.EDID_TABLES || (typeof require === 'function' ? require('./data-tables.js') : {});

const HEADER = [0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00];
const PAGE = 128;

/* ------------------------------ checksums ------------------------------ */

function blockChecksum(bytes, off, len) {
  let sum = 0;
  for (let i = off; i < off + len - 1; i++) sum = (sum + bytes[i]) & 0xff;
  return (-sum) & 0xff;
}

function fixChecksums(bytes) {
  const n = bytes.length - (bytes.length % PAGE);
  for (let off = 0; off < n; off += PAGE) bytes[off + 127] = blockChecksum(bytes, off, PAGE);
  return bytes;
}

/* --------------------------- manufacturer ID --------------------------- */

function decodeManufacturer(b0, b1) {
  const v = ((b0 & 0xff) << 8) | (b1 & 0xff);
  const c = (i) => String.fromCharCode(((v >> (10 - 5 * i)) & 0x1f) + 64);
  const s = c(0) + c(1) + c(2);
  const ok = /^[A-Z]{3}$/.test(s);
  return { code: s, ok };
}

function encodeManufacturer(str) {
  const s = String(str || 'XXX').toUpperCase().replace(/[^A-Z]/g, 'X').padEnd(3, 'X').slice(0, 3);
  let v = 0;
  for (let i = 0; i < 3; i++) {
    let ch = s.charCodeAt(i) - 64; // 'A' -> 1 .. 'Z' -> 26 (stored as-is)
    if (ch < 1 || ch > 26) ch = 24; // 'X'
    v = (v << 5) | ch;
  }
  return [(v >> 8) & 0xff, v & 0xff];
}

/* ------------------------------ VIC modes ------------------------------ */

function vicMode(vic) {
  const e = T.vic && T.vic[vic];
  if (!e) return null;
  return { vic, name: e[0], refresh: e[1], horFreq: e[2], pixclkKhz: e[3] };
}

function vicName(vic) {
  const m = vicMode(vic);
  return m ? m.name : 'Unknown mode';
}

/* --------------------------- short video desc --------------------------- */
/* Mirrors cta_svd(): bytes with bit6 set (and != 0x01) carry the full VIC
 * code (64..255, no native flag); otherwise bit7 = native, bits6-0 = VIC. */

function decodeSvd(b) {
  /* edid-decode cta_svd(): skip 0x00 AND 0x80 ((svd & 0x7f) == 0) */
  if ((b & 0x7f) === 0) return null;
  if ((b - 1) & 0x40) return { byte: b, vic: b, native: false };
  return { byte: b, vic: b & 0x7f, native: !!(b & 0x80) };
}

function encodeSvd(vic, native) {
  vic = Math.max(0, Math.min(255, vic | 0));
  if (vic >= 64) return vic & 0xff; // native flag not applicable
  return (vic & 0x7f) | (native ? 0x80 : 0);
}

/* --------------------------- standard timings --------------------------- */

const ASPECTS = [
  { code: 0, label13: '16:10', labelOld: '1:1', w: 16, h: 10 },
  { code: 1, label13: '4:3', labelOld: '4:3', w: 4, h: 3 },
  { code: 2, label13: '5:4', labelOld: '5:4', w: 5, h: 4 },
  { code: 3, label13: '16:9', labelOld: '16:9', w: 16, h: 9 },
];

function decodeStandardTiming(b1, b2, claimsOnePointThree) {
  if (b1 === 0x01 && b2 === 0x01) return { empty: true, b1, b2 };
  /* edid-decode: only 0x0101 is the "empty" code; any other b1 <= 1 is invalid */
  const invalid = b1 <= 0x01;
  if (invalid) return { empty: false, nonconformant: b1 === 0, invalid: true, b1, b2 };
  const x = (b1 + 31) * 8;
  const ac = (b2 >> 6) & 0x3;
  const a = ASPECTS[ac];
  let y, rw, rh;
  if (ac === 0 && !claimsOnePointThree) { y = x; rw = 1; rh = 1; }
  else { y = Math.trunc((x * a.h) / a.w); rw = a.w; rh = a.h; }
  return {
    empty: false, b1, b2, x, y,
    aspectCode: ac,
    aspect: claimsOnePointThree ? a.label13 : a.labelOld,
    refresh: 60 + (b2 & 0x3f),
  };
}

function encodeStandardTiming(x, refresh, aspectCode, claimsOnePointThree) {
  const b1 = Math.max(1, Math.min(253, Math.round(x / 8) - 31)) & 0xff;
  const b2 = ((aspectCode & 0x3) << 6) | (Math.max(0, Math.min(63, refresh - 60)) & 0x3f);
  return [b1, b2];
}

/* --------------------------- detailed timings --------------------------- */
/* Mirrors detailed_block(): 18-byte descriptor. */

const SYNC_TYPES = ['Analog composite', 'Bipolar analog composite', 'Digital composite', 'Separate syncs'];
const STEREO_MODES = [
  [0x00, 'None'], [0x20, 'Field sequential L/R'], [0x40, 'Field sequential R/L'],
  [0x21, 'Interleaved right even'], [0x41, 'Interleaved left even'],
  [0x60, 'Four way interleaved'], [0x61, 'Side by side interleaved'],
];

/* flagByte: SPWG panels read the second DTD's sync flags from the first
   DTD's byte 17 (parse-base-block.cpp:1046); undefined means "use x[17]". */
function decodeDetailedTiming(x, flagByte) {
  const fb = flagByte === undefined ? x[17] : flagByte;
  const ha = x[2] + ((x[4] & 0xf0) << 4);
  const hbl = x[3] + ((x[4] & 0x0f) << 8);
  const va = x[5] + ((x[7] & 0xf0) << 4);
  const vbl = x[6] + ((x[7] & 0x0f) << 8);
  const hso = x[8] + ((x[11] & 0xc0) << 2);
  const hspw = x[9] + ((x[11] & 0x30) << 4);
  const vso = (x[10] >> 4) + ((x[11] & 0x0c) << 2);
  const vspw = (x[10] & 0x0f) + ((x[11] & 0x03) << 4);
  const pixclkKhz = (x[0] + (x[1] << 8)) * 10;
  const refresh = pixclkKhz && ha + hbl && va + vbl
    ? Math.round((pixclkKhz * 1000) / ((ha + hbl) * (va + vbl))) : 0;
  const horFreq = pixclkKhz && ha + hbl ? Math.round((pixclkKhz * 1000) / (ha + hbl)) : 0;
  /* edid-decode conventions for interlaced DTDs: the stored vertical active is
     per-field; displayed height is doubled and the refresh is the field rate
     computed with vtotal = va + vbl + 0.5 (half-line per field). */
  const interlaced = !!(fb & 0x80);
  const evenVtotal = interlaced && ha === 1920 && va === 540 && pixclkKhz === 72000 &&
    hso === 32 && hspw === 168 && hbl - hso - hspw === 184 && x[15] === 0 &&
    vso === 23 && vspw === 5 && vbl - vso - vspw === 57 && x[16] === 0;
  /* edid-decode: borders are subtracted from the displayed back porches but
     cancel out of the horizontal total; for interlaced DTDs the vertical
     total also excludes them (print_timings(): vtotal = vact + vfp + vsync +
     vbp + 0.5, with the stored porches already border-free). */
  const hTotal = ha + hbl;
  const vTotal = interlaced
    ? va + vbl - 2 * x[16] + (evenVtotal ? 0 : 0.5)
    : va + vbl;
  /* Unguarded like edid-decode.cpp:674: a degenerate DTD (zero totals) must
     render "inf Hz", not 0 — the renderer's fmtC spells Infinity as "inf". */
  const refreshExact = pixclkKhz ? (pixclkKhz * 1000) / (hTotal * vTotal) : 0;
  let stereo = 'None';
  for (const [code, name] of STEREO_MODES) if ((fb & 0x61) === code) stereo = name;
  return {
    pixelClockKhz: pixclkKhz,
    ha, hbl, va, vbl, hso, hspw, vso, vspw,
    hBorder: x[15], vBorder: x[16],
    widthMm: x[12] + ((x[14] & 0xf0) << 4),
    heightMm: x[13] + ((x[14] & 0x0f) << 8),
    interlaced,
    displayVa: interlaced ? va * 2 : va,
    evenVtotal, refreshExact,
    syncType: (fb & 0x18) >> 3,
    syncPolH: (fb & 0x02) ? '+' : '-',
    syncPolV: (fb & 0x04) ? '+' : '-',
    flagsByte: fb,
    stereo,
    stereoCode: x[17] & 0x61,
    refresh, horFreq,
    raw: Array.from(x.slice(0, 18)),
  };
}

function encodeDetailedTiming(d) {
  const x = new Array(18).fill(0);
  const pc = Math.max(0, Math.round(d.pixelClockKhz / 10));
  x[0] = pc & 0xff; x[1] = (pc >> 8) & 0xff;
  x[2] = d.ha & 0xff;
  x[3] = d.hbl & 0xff;
  x[4] = ((d.ha >> 8) & 0x0f) << 4 | ((d.hbl >> 8) & 0x0f);
  x[5] = d.va & 0xff;
  x[6] = d.vbl & 0xff;
  x[7] = ((d.va >> 8) & 0x0f) << 4 | ((d.vbl >> 8) & 0x0f);
  x[8] = d.hso & 0xff;
  x[9] = d.hspw & 0xff;
  x[10] = ((d.vso & 0x0f) << 4) | (d.vspw & 0x0f);
  x[11] = ((d.hso >> 8) & 0x03) << 6 | ((d.hspw >> 8) & 0x03) << 4
        | ((d.vso >> 4) & 0x03) << 2 | ((d.vspw >> 4) & 0x03);
  x[12] = d.widthMm & 0xff;
  x[13] = d.heightMm & 0xff;
  x[14] = ((d.widthMm >> 8) & 0x0f) << 4 | ((d.heightMm >> 8) & 0x0f);
  x[15] = d.hBorder & 0xff;
  x[16] = d.vBorder & 0xff;
  let stereoCode = 0;
  for (const [code, name] of STEREO_MODES) if (name === d.stereo) stereoCode = code;
  x[17] = (d.interlaced ? 0x80 : 0) | stereoCode
        | ((d.syncType & 0x03) << 3)
        | (d.syncPolV === '+' ? 0x04 : 0)
        | (d.syncPolH === '+' ? 0x02 : 0);
  return x;
}

/* --------------------------- descriptors (18 B) --------------------------- */

const DESC_TYPES = [
  [0x00, 'Empty / unused'],
  [0x10, 'Dummy block'],
  [0xf7, 'Established Timings III'],
  [0xf8, 'CVT 3-byte code'],
  [0xf9, 'Color management'],
  [0xfa, 'More standard timings'],
  [0xfb, 'Color point'],
  [0xfc, 'Display product name (text)'],
  [0xfd, 'Range limits'],
  [0xfe, 'Alphanumeric data string (text)'],
  [0xff, 'Display product serial number (text)'],
];

function extractText(x, off, len) {
  // edid-decode's extract_string(): stop at NUL / 0xff padding; 0x0A ends the
  // string (only spaces may follow, and they are dropped); non-ASCII bytes
  // become '.'; printable ASCII (0x20-0x7e) is appended as-is.
  let s = '';
  let terminated = false;
  let seenNewline = false;
  for (let i = 0; i < len; i++) {
    const c = x[off + i];
    if (seenNewline) {
      if (c !== 0x20) break; // "Non-space after newline"
      continue;              // spaces after a newline are dropped
    }
    if (c === 0x0a) { seenNewline = true; terminated = true; continue; }
    if (c === 0x00 || c === 0xff) break;
    s += (c >= 1 && c < 0x20) || c >= 0x7f ? '.' : String.fromCharCode(c);
  }
  return { text: s, terminated };
}

/* spwg: base-block SPWG context {hasSpwg, slotIndex, prevDtdFlags} or null —
   see parse-base-block.cpp:1046 (DTD flag override), :1158 (SPWG Module
   Revision) and :1359-1391 (0xfe SPWG Descriptor #3/#4 dispatch). */
/* SPWG notebook-panel detection — parse-base-block.cpp:1829: DTDs 1-2
   present, DTDs 3-4 empty but tagged 0xfe, LVDS channels 1-2 and panel
   self-test <= 1 in the fourth descriptor's bytes 13/14. */
function detectSpwg(b) {
  return !!((b[0x36] || b[0x37])
    && (b[0x48] || b[0x49])
    && !b[0x5a] && !b[0x5b] && b[0x5d] === 0xfe
    && !b[0x6c] && !b[0x6d] && b[0x6f] === 0xfe
    && (b[0x79] === 1 || b[0x79] === 2) && b[0x7a] <= 1);
}

function decodeDescriptor(x, spwg, revision) {
  const raw = Array.from(x.slice(0, 18));
  const empty = raw.every((b) => b === 0);
  if (empty) return { kind: 'empty', raw };
  if (x[0] !== 0 || x[1] !== 0) {
    const d = decodeDetailedTiming(x, spwg && spwg.hasSpwg && spwg.slotIndex === 1
      ? spwg.prevDtdFlags : undefined);
    if (spwg && spwg.hasSpwg) {
      d.hasSpwg = true;
      if (spwg.slotIndex === 1) d.spwgModuleRev = x[17];
    }
    return { kind: 'detailedTiming', ...d, raw };
  }
  const tag = x[3];
  const base = { kind: 'unknown', tag, raw };
  if (tag <= 0x0f) return { kind: 'manufacturer', tag, raw };
  switch (tag) {
    case 0x10:
      return { kind: 'dummy', raw };
    case 0xf7: {
      const bits = [];
      for (let i = 0; i < 44; i++) bits.push(!!(x[6 + (i >> 3)] & (1 << (7 - (i & 7)))));
      return { kind: 'established3', bits, raw };
    }
    case 0xf8:
      return { kind: 'cvt', version: x[5], raw };
    case 0xf9: {
      /* edid-decode prints these as (short)(lo | hi << 8) / 100.0 — signed
         16-bit, so values >= 0x8000 are negative. */
      const s16 = (lo, hi) => {
        const v = lo | (hi << 8);
        return v < 0x8000 ? v : v - 0x10000;
      };
      return {
        kind: 'colorMgmt', version: x[5],
        redA3: s16(x[6], x[7]) / 100, redA2: s16(x[8], x[9]) / 100,
        greenA3: s16(x[10], x[11]) / 100, greenA2: s16(x[12], x[13]) / 100,
        blueA3: s16(x[14], x[15]) / 100, blueA2: s16(x[16], x[17]) / 100,
        raw,
      };
    }
    case 0xfa: {
      const timings = [];
      for (let i = 0; i < 6; i++) timings.push(decodeStandardTiming(x[5 + i * 2], x[5 + i * 2 + 1], true));
      return { kind: 'moreStandardTimings', timings, raw };
    }
    case 0xfb: {
      const entries = [];
      const read = (o) => {
        const wx = (x[o + 2] << 2) | ((x[o + 1] >> 2) & 3);
        const wy = (x[o + 3] << 2) | (x[o + 1] & 3);
        const g = x[o + 4];
        return { index: x[o], whiteX: wx, whiteY: wy, gammaByte: g, gamma: g === 0xff ? null : (g + 100) / 100 };
      };
      entries.push(read(5));
      if (x[10] !== 0) entries.push(read(10));
      return { kind: 'colorPoint', entries, raw };
    }
    case 0xfc:
    case 0xff: {
      const { text, terminated } = extractText(x, 5, 13);
      const label = tag === 0xfc ? 'Monitor name' : 'Serial number';
      return { kind: 'text', tag, label, text, terminated, raw };
    }
    case 0xfe: {
      /* SPWG notebook-panel EDIDs put two 0xfe descriptors in slots 3/4:
         #3 = panel maker/manufacturer part numbers, #4 = SMBUS + LVDS +
         self-test info. Without SPWG detection they are plain alphanumeric
         strings (upstream parse-base-block.cpp:1359). */
      if (spwg && spwg.hasSpwg && spwg.slotIndex >= 2) {
        if (spwg.slotIndex === 2) {
          return {
            kind: 'spwg3',
            pcMakerPn: extractText(x, 5, 5).text,
            eedidRevision: x[10],
            mfrPn: extractText(x, 11, 7).text,
            raw,
          };
        }
        return {
          kind: 'spwg4',
          smbus: Array.from(x.slice(5, 13)),
          lvdsChannels: x[13],
          selfTest: !!x[14],
          raw,
        };
      }
      const { text, terminated } = extractText(x, 5, 13);
      return { kind: 'text', tag, label: 'ASCII string', text, terminated, raw };
    }
    case 0xfd: {
      const extFlags = x[4];
      let vMinOff = 0, vMaxOff = 0, hMinOff = 0, hMaxOff = 0;
      /* Upstream gates the extended-range offsets on EDID 1.4+
         (parse-base-block.cpp:694; base.edid_minor = x[0x13], only set
         when x[0x12] == 1). The corpus agrees: an EDID 1.3 sample with
         extFlags 0x08 prints the unextended hMax (ViewSonic 0B95E7ED6E02). */
      if (revision >= 4) {
        if (extFlags & 0x02) { vMaxOff = 255; if (extFlags & 0x01) vMinOff = 255; }
        /* bit 2 (0x04) extends hMin, bit 3 (0x08) extends hMax — nested. */
        if (extFlags & 0x08) { hMaxOff = 255; if (extFlags & 0x04) hMinOff = 255; }
      }
      const rc = x[10];
      const rangeClass = rc === 0 ? 'GTF' : rc === 1 ? 'Bare limits' : rc === 2 ? 'GTF with icing' : rc === 4 ? 'CVT' : 'Invalid';
      const d = {
        kind: 'rangeLimits',
        vMin: x[5] + vMinOff, vMax: x[6] + vMaxOff,
        hMin: x[7] + hMinOff, hMax: x[8] + hMaxOff,
        maxDotClockMhz: x[9] ? x[9] * 10 : 0,
        extFlags, rangeClass, rangeClassCode: rc,
        raw,
      };
      if (rc === 4) {
        d.cvt = {
          version: `${(x[11] & 0xf0) >> 4}.${x[11] & 0x0f}`,
          dotclockCorrection: ((x[12] & 0xfc) >> 2) * 0.25,
          maxHPixels: ((x[12] & 0x03) << 8 | x[13]) * 8,
          aspects: {
            fourByThree: !!(x[14] & 0x80), sixteenByNine: !!(x[14] & 0x40),
            sixteenByTen: !!(x[14] & 0x20), fiveByFour: !!(x[14] & 0x10), fifteenByNine: !!(x[14] & 0x08),
          },
          preferredAspect: ['4:3', '16:9', '16:10', '5:4', '15:9'][(x[15] & 0xe0) >> 5] || '(broken)',
          stdBlanking: !!(x[15] & 0x08), reducedBlanking: !!(x[15] & 0x10),
          scaling: {
            hShrink: !!(x[16] & 0x80), hStretch: !!(x[16] & 0x40),
            vShrink: !!(x[16] & 0x20), vStretch: !!(x[16] & 0x10),
          },
          preferredRefresh: x[17],
        };
      }
      return d;
    }
    default:
      return base;
  }
}

/* ------------------------------ CTA blocks ------------------------------ */

const AUDIO_RATES = [
  [0x40, '192'], [0x20, '176.4'], [0x10, '96'], [0x08, '88.2'],
  [0x04, '48'], [0x02, '44.1'], [0x01, '32'],
];

function decodeAudioEntry(x, i) {
  const format = (x[i] & 0x78) >> 3;
  const extFormat = (x[i + 2] & 0xf8) >> 3;
  const e = {
    byte: i,
    format, formatName: (T.audioFormat || {})[format] || '?',
    extFormat, extFormatName: (T.audioExtFormat || {})[extFormat] || '',
    rates: AUDIO_RATES.map(([m, n]) => ({ mask: m, name: n, on: !!(x[i + 1] & m) })),
    depByte: x[i + 2],
  };
  /* channels (edid-decode cta_audio_block) */
  if (format !== 15) {
    e.channels = (x[i] & 0x07) + 1;
  } else if (extFormat === 11) {
    e.mpegHLevel = x[i] & 0x07; /* MPEG-H 3D: level replaces channel count */
    e.channels = (x[i] & 0x07) + 1;
  } else if (extFormat === 13) {
    /* L-PCM 3D Audio: 11-bit channel count across bytes 0/1 */
    e.channels = (((x[i + 1] & 0x80) >> 3) | ((x[i] & 0x80) >> 4) | (x[i] & 0x07)) + 1;
  } else {
    e.channels = (x[i] & 0x07) + 1;
  }
  /* format-dependent byte 2 (bit order mirrors edid-decode) */
  if (format === 1 || extFormat === 13) {
    e.depths = [
      { mask: 0x04, bits: 24, on: !!(x[i + 2] & 0x04) },
      { mask: 0x02, bits: 20, on: !!(x[i + 2] & 0x02) },
      { mask: 0x01, bits: 16, on: !!(x[i + 2] & 0x01) },
    ];
  } else if (format <= 8) {
    e.bitrateKbs = x[i + 2] * 8;
  } else if (format === 10) {
    e.joc = !!(x[i + 2] & 1);
    e.jocAcmode28 = !!(x[i + 2] & 2);
  } else if (format === 11) {
    /* DTS-HD — reverse engineered (avsforum LG C9 eARC thread, cited by edid-decode) */
    e.dtsX = !!(x[i + 2] & 0x02);
    e.dtsHdMa = !!(x[i + 2] & 0x01); /* edid-decode: "strongly suspect" MA support */
    /* Bit 2: IMAX Enhanced. Not decoded by edid-decode (unassigned in CTA-861);
       convention per HDFury DRHDMI8k — its "DTS:X IMAX" DTS-HDMA mode, and its
       EDIDs carry 0x07 = MA + DTS:X + IMAX. IMAX Enhanced audio requires DTS:X. */
    e.imaxEnhanced = !!(x[i + 2] & 0x04);
    e.depValue = x[i + 2];
  } else if (format === 12) {
    /* MAT (MLP) — Dolby TrueHD signalling */
    e.trueHD = !!(x[i + 2] & 0x01);
    e.hashNotRequired = !!(x[i + 2] & 0x02);
    e.depValue = x[i + 2];
  } else if (format === 14) {
    e.profile = x[i + 2] & 7;
  } else if (format >= 9 && format <= 13) {
    e.depValue = x[i + 2];
  } else if (extFormat === 11 && (x[i + 2] & 1)) {
    e.mpegHLowComplexity = true;
  } else if ((extFormat >= 4 && extFormat <= 6) || extFormat === 8 || extFormat === 10) {
    e.frame1024TL = !!(x[i + 2] & 4);
    e.frame960TL = !!(x[i + 2] & 2);
    e.mpegSurround = !!(x[i + 2] & 1);
    if (extFormat === 6 && (x[i + 2] & 1)) e.systemH22 = true;
  } else if (extFormat === 12 || extFormat === 14) {
    e.depValue = x[i + 2] & 7;
  }
  return e;
}

/* --------------------- Dolby Vision VSVDB (OUI 00-D0-46) --------------------- */
/* Field layout mirrors edid-decode cta_dolby_video()/cta_dolby_audio()
   (parse-cta-block.cpp) — the same layout used by the dvfw.netlify.app
   Dolby VSVDB debug tool. */

const DOLBY_OUI = 0x00d046;

/* SMPTE ST 2084 inverse EOTF: PQ code (0..10000 scale input) -> cd/m^2 */
function pq2nits(pq) {
  const m1 = 2610 / 16384;
  const m2 = 128 * (2523 / 4096);
  const c1 = 3424 / 4096;
  const c2 = 32 * (2413 / 4096);
  const c3 = 32 * (2392 / 4096);
  const e = Math.pow(pq, 1 / m2);
  let v = e - c1;
  if (v < 0) v = 0;
  v /= c2 - c3 * e;
  return Math.pow(v, 1 / m1) * 10000;
}

function decodeDolbyVideo(b, x, off, pl) {
  /* p(i) reads payload byte i; like edid-decode we read the surrounding
     128-byte buffer, clamping anything past its end to 0. */
  const p = (i) => { const v = x[off + i]; return v === undefined ? 0 : v; };
  const version = (p(0) >> 5) & 0x07;
  const dv = {
    version,
    payloadLength: pl,
    yuv422_12bit: !!(p(0) & 0x01),
  };
  if (version === 0) {
    dv.p2160p60 = !!(p(0) & 0x02);
    dv.globalDimming = !!(p(0) & 0x04);
    dv.dmVersion = (p(16) >> 4) + '.' + (p(16) & 0xf);
    const pqMin = (p(14) << 4) | (p(13) >> 4);
    const pqMax = (p(15) << 4) | (p(13) & 0xf);
    dv.targetMinPQ = pqMin;
    /* v0 PQ keeps the /4095 divisor (the corpus build's /4070 dv_pq_div
       applies to v2 only; see the version === 2 branch). */
    dv.targetMinNits = pq2nits(pqMin / 4095);
    dv.targetMaxPQ = pqMax;
    dv.targetMaxNits = Math.trunc(pq2nits(pqMax / 4095));
    dv.rx = ((p(1) >> 4) | (p(2) << 4)) / 4096;
    dv.ry = ((p(1) & 0xf) | (p(3) << 4)) / 4096;
    dv.gx = ((p(4) >> 4) | (p(5) << 4)) / 4096;
    dv.gy = ((p(4) & 0xf) | (p(6) << 4)) / 4096;
    dv.bx = ((p(7) >> 4) | (p(8) << 4)) / 4096;
    dv.by = ((p(7) & 0xf) | (p(9) << 4)) / 4096;
    dv.wx = ((p(10) >> 4) | (p(11) << 4)) / 4096;
    dv.wy = ((p(10) & 0xf) | (p(12) << 4)) / 4096;
  } else if (version === 1) {
    dv.p2160p60 = !!(p(0) & 0x02);
    dv.globalDimming = !!(p(1) & 0x01);
    dv.dmVersion = (((p(0) >> 2) & 0x07) + 2) + '.x';
    dv.colorimetry = (p(2) & 0x01) ? 'P3-D65' : 'ITU-R BT.709';
    dv.lowLatency = (p(3) & 0x01) ? 'Standard + Low Latency' : 'Only Standard';
    const lm = (p(2) >> 1) / 127;
    dv.targetMinLuminance = lm * lm;
    dv.targetMaxLuminance = 100 + (p(1) >> 1) * 50;
    if (pl === 10) {
      dv.rx = p(4) / 256; dv.ry = p(5) / 256;
      dv.gx = p(6) / 256; dv.gy = p(7) / 256;
      dv.bx = p(8) / 256; dv.by = p(9) / 256;
    } else {
      /* packed 7-byte form */
      const xstepR = (0.74609375 - 0.625) / 31;
      const ystepR = (0.37109375 - 0.25) / 31;
      dv.rx = 0.625 + xstepR * (p(6) >> 3);
      dv.ry = 0.25 + ystepR * (((p(6) & 0x7) << 2) | (p(4) & 0x01) | ((p(5) & 0x01) << 1));
      const xstepG = 0.49609375 / 127;
      const ystepG = (0.99609375 - 0.5) / 127;
      dv.gx = xstepG * (p(4) >> 1);
      dv.gy = 0.5 + ystepG * (p(5) >> 1);
      const xstepB = (0.15234375 - 0.125) / 7;
      const ystepB = (0.05859375 - 0.03125) / 7;
      dv.bx = 0.125 + xstepB * (p(3) >> 5);
      dv.by = 0.03125 + ystepB * ((p(3) >> 2) & 0x07);
    }
  } else if (version === 2) {
    dv.backlightControl = !!(p(0) & 0x02);
    dv.globalDimming = !!(p(1) & 0x04);
    dv.dmVersion = (((p(0) >> 2) & 0x07) + 2) + '.x';
    dv.backltMinLuma = 25 + (p(1) & 0x03) * 25;
    dv.interface = ['Low-Latency', 'Low-Latency + Low-Latency-HDMI',
      'Standard + Low-Latency', 'Standard + Low-Latency + Low-Latency-HDMI'][p(2) & 0x03];
    dv.deepColor444 = ['Not supported', '10 bit', '12 bit', 'Reserved'][((p(3) & 0x01) << 1) | (p(4) & 0x01)];
    const pqMin = 20 * (p(1) >> 3);
    const pqMax = 2055 + 65 * (p(2) >> 3);
    dv.targetMinPQ = pqMin;
    /* Corpus build divides v2 PQ by 4070 (= 2055 + 31*65, dv_pq_div from
       edid-decode commit 1cd18f5f "convert Dolby Vision PQ values to
       cd/m^2"); v0 PQ keeps /4095. Verified against 12 corpus points. */
    dv.targetMinNits = pq2nits(pqMin / 4070);
    dv.targetMaxPQ = pqMax;
    dv.targetMaxNits = Math.trunc(pq2nits(pqMax / 4070));
    dv.rx = 0.625 + (p(5) >> 3) / 256;
    dv.ry = 0.25 + (p(6) >> 3) / 256;
    dv.gx = (p(3) >> 1) / 256;
    dv.gy = 0.5 + (p(4) >> 1) / 256;
    dv.bx = 0.125 + (p(5) & 0x07) / 256;
    dv.by = 0.03125 + (p(6) & 0x07) / 256;
  }
  b.dv = dv;
  /* payload hex string, for display/copy ("payload string") */
  let hex = '';
  for (let i = 0; i < pl; i++) hex += (x[off + i] || 0).toString(16).padStart(2, '0');
  b.dvHex = hex;
}

function decodeDolbyAudio(b, x, off, pl) {
  const p = (i) => { const v = x[off + i]; return v === undefined ? 0 : v; };
  b.dv = {
    version: 1 + (p(0) & 0x07),
    payloadLength: pl,
    headphoneOnly: !!(p(0) & 0x80),
    heightZone: !!(p(0) & 0x40),
    surroundZone: !!(p(0) & 0x20),
    centerZone: !!(p(0) & 0x10),
    mat48Only: !!(p(1) & 0x01),
  };
  let hex = '';
  for (let i = 0; i < pl; i++) hex += (x[off + i] || 0).toString(16).padStart(2, '0');
  b.dvHex = hex;
}

/* AMD VSDB (OUI 00-00-1A). The old edid-decode build that produced the
   reference reports parsed it as: bytes 0-1 version major.minor, byte 2 min
   refresh, byte 3 max refresh, byte 4 "Flags 1.x" — all after the 3-byte
   OUI. The current upstream cta_amd() uses a different FreeSync-era layout;
   the reference reports are ground truth. */
function decodeAmdVsdb(b, x, start) {
  const p = start + 4;
  b.amd = {
    len: Math.max(0, b.length - 3),
    versionMajor: x[p] || 0,
    versionMinor: x[p + 1] || 0,
    minRefresh: x[p + 2] || 0,
    maxRefresh: x[p + 3] || 0,
    flags1x: x[p + 4] || 0,
    /* Version-2 fields (old-build layout): present when the block is long
       enough — flags2x at +5, the four luminance bytes at +6..+9. */
    flags2x: x[p + 5] || 0,
    maxLum: x[p + 6] || 0,
    minLum: x[p + 7] || 0,
    maxLumNoLD: x[p + 8] || 0,
    minLumNoLD: x[p + 9] || 0,
  };
}

function decodeCtaBlock(x, start) {
  const hdr = x[start];
  const tag = (hdr & 0xe0) >> 5;
  const length = hdr & 0x1f;
  const b = { tag, extTag: null, length, start, raw: Array.from(x.slice(start, start + 1 + length)) };
  switch (tag) {
    case 1: // audio
      b.type = 'audio';
      b.entries = [];
      /* Upstream cta_audio_block() (parse-cta-block.cpp:471): a payload
         length that is not a multiple of 3 fails with "Broken CTA-861 audio
         block length N" and prints no entries — the block renders as a bare
         header (corpus: VSC328E 1344C80ED616 / 880EF2C937D7, len 16). A
         zero length likewise prints nothing after the header. */
      if (length % 3 === 0) {
        for (let i = 1; i <= length; i += 3) b.entries.push(decodeAudioEntry(x, start + i));
      }
      break;
    case 2: // video data block
      b.type = 'vdb';
      b.svs = [];
      b.svdRaw = [];
      for (let i = 1; i <= length; i++) {
        const byte = x[start + i];
        /* upstream preparse keeps every raw byte (masked) in the global
           SVD list that print_vic_index() indexes; rendering skips zeros */
        let pv = byte;
        if ((pv & 0x7f) <= 64) pv &= 0x7f;
        b.svdRaw.push(pv);
        const svd = decodeSvd(byte);
        if (svd) b.svs.push({ ...svd, name: vicName(svd.vic) });
      }
      break;
    case 3: { // vendor specific
      /* Upstream consumes the OUI bounded by the block length (parse-
         cta-block.cpp:2901: x += min(length, 3)); a zero-length block has
         no OUI bytes — guard instead of reading the following bytes. */
      /* Partial OUIs are built from the bytes that exist (edid-decode.cpp:
         858-866); ouinum stays 0 below length 3 so no vendor matches. */
      const oui = length >= 3
        ? (x[start + 3] << 16) + (x[start + 2] << 8) + x[start + 1]
        : length === 2 ? (x[start + 2] << 8) + x[start + 1] : length === 1 ? x[start + 1] : 0;
      b.oui = oui;
      if (oui === 0x000c03) { b.type = 'hdmiVsdb'; decodeHdmiVsdb(b, x, start); }
      else if (oui === 0x00001a) { b.type = 'amdVsdb'; decodeAmdVsdb(b, x, start); }
      else if (oui === 0xc45dd8) { b.type = 'hfVsdb'; decodeHfScdb(b, x, start + 4); }
      /* Microsoft VSDB (OUI CA-12-5C, Windows MR headsets): no field decode
         needed — msVsdbLines() renders straight from raw. The corpus build
         (older edid-decode) prints Version / "N (name)" use case / Container
         ID; upstream prints the use-case name only. All 22 corpus occurrences
         are version 1 with an 18-byte payload and use case 7. */
      else if (oui === 0xca125c) { b.type = 'msVsdb'; }
      else b.type = 'vendorSpecific';
      break;
    }
    case 4: { // speaker allocation
      b.type = 'sadb';
      const sad = length >= 3 ? (x[start + 3] << 16) | (x[start + 2] << 8) | x[start + 1] : 0;
      b.sad = sad;
      b.speakers = (T.speakerMap || []).map((name, i) => ({ name, on: !!(sad & (1 << i)) }));
      break;
    }
    case 5:
      b.type = 'dtc';
      break;
    case 7: { // extended tags
      /* Upstream only consumes the extended-tag byte when the block has a
         payload (parse-cta-block.cpp:2830: if (extended && length)); a
         zero-length extended block keeps tag 0x07 instead — guard here so
         the following byte is never dispatched on. */
      if (length === 0) { b.type = 'unknownCta'; break; }
      const et = x[start + 1];
      b.extTag = et;
      switch (et) {
        case 0x00: b.type = 'vcdb'; break;
        case 0x01: {
          /* Bound the OUI by the block length like the tag-3 guard above: a
             short block yields a partial OUI instead of reading the NEXT
             block's header as OUI byte 2 (edid-decode.cpp 858-866). */
          const avail = length - 1;
          const oui = avail >= 3
            ? (x[start + 4] << 16) + (x[start + 3] << 8) + x[start + 2]
            : avail === 2 ? (x[start + 3] << 8) + x[start + 2]
            : avail === 1 ? x[start + 2] : 0;
          b.oui = oui;
          if (oui === 0x90848b) {
            b.type = 'hdr10plus';
            /* edid-decode cta_hdr10plus(): fields live in payload byte 0.
               The corpus build prints the RAW payload byte as Application
               Version (e.g. 121); newer edid-decode masks it to x[0]&3.
               Corpus wins - keep the raw byte for the text renderer. The
               editor (app.js hdr10plusEditors) reads raw bytes directly. */
            const p0 = x[start + 5] || 0;
            b.hdr10plus = {
              appVersion: p0,
              fullFramePeakLumIndex: (p0 >> 2) & 0x03,
              peakLumIndex: p0 >> 4,
            };
          } else if (oui === DOLBY_OUI) {
            b.type = 'dolbyVideo';
            decodeDolbyVideo(b, x, start + 5, length - 4);
          } else {
            b.type = 'vsVideo';
          }
          break;
        }
        case 0x05: b.type = 'colorimetry'; break;
        case 0x06: b.type = 'hdrStatic'; break;
        case 0x07: b.type = 'hdrDyn'; break;
        case 0x0d: b.type = 'vfpdb'; break;
        case 0x0e: {
          b.type = 'y420vdb';
          b.svs = [];
          for (let i = 2; i <= length; i++) {
            const svd = decodeSvd(x[start + i]);
            if (svd) b.svs.push({ ...svd, name: vicName(svd.vic) });
          }
          break;
        }
        case 0x0f: {
          /* YCbCr 4:2:0 Capability Map: payload is a bitmap of VDB SVD indices */
          b.type = 'y420cmdb';
          b.mapIdx = [];
          for (let i = 2; i <= length; i++) {
            const v = x[start + i];
            for (let j = 0; j < 8; j++) if (v & (1 << j)) b.mapIdx.push((i - 2) * 8 + j);
          }
          break;
        }
        case 0x11: {
          const oui = (x[start + 4] << 16) + (x[start + 3] << 8) + x[start + 2];
          b.oui = oui;
          if (oui === DOLBY_OUI) {
            b.type = 'dolbyAudio';
            decodeDolbyAudio(b, x, start + 5, length - 4);
          } else {
            b.type = 'vsAudio';
          }
          break;
        }
        case 0x12: b.type = 'hdmiAudio'; break;
        case 0x13: b.type = 'rcdb'; break;
        case 0x14: b.type = 'sldb'; break;
        case 0x20: b.type = 'ifdb'; break;
        case 0x78: b.type = 'hfEeodb'; break;
        case 0x79: b.type = 'hfScdb'; decodeHfScdb(b, x, start + 4); break;
        default: b.type = 'unknownCta';
      }
      break;
    }
    default:
      b.type = 'unknownTag';
  }
  return b;
}

/* HDMI VSDB: x = block start (x[0] = tag/len byte). */
function decodeHdmiVsdb(b, x, s) {
  b.physAddr = [(x[s + 4] >> 4) & 0xf, x[s + 4] & 0xf, (x[s + 5] >> 4) & 0xf, x[s + 5] & 0xf];
  const vf = x[s + 6];
  b.videoFlags = {
    supportsAI: !!(vf & 0x80), dc48bit: !!(vf & 0x40), dc36bit: !!(vf & 0x20),
    dc30bit: !!(vf & 0x10), dcY444: !!(vf & 0x08), dviDual: !!(vf & 0x01),
  };
  b.maxTmdsMhz = x[s + 7] * 5;
  /* The ctypes byte lives at payload offset 4 (x[s+8]); cta_hdmi_block()
     returns before reading it unless the payload length is >= 5, i.e.
     blk.length >= 8 (blk.length counts the 3-byte OUI). Guarding here stops
     short VSDBs from parsing an out-of-bounds byte into latencyPresent /
     extendedPresent and emitting latency or extended-detail lines that the
     reference never prints (the Changhong / Hitachi / HannStar pattern). */
  if (b.length >= 8) {
    const ct = x[s + 8];
    b.contentTypes = {
      graphics: !!(ct & 0x01), photo: !!(ct & 0x02), cinema: !!(ct & 0x04), game: !!(ct & 0x08),
    };
    b.latencyPresent = !!(ct & 0x80);
    b.interlacedLatencyPresent = !!(ct & 0x40);
    b.extendedPresent = !!(ct & 0x20);
    if (b.latencyPresent) {
      b.videoLatency = x[s + 9];
      b.audioLatency = x[s + 10];
      if (b.interlacedLatencyPresent) {
        b.interlacedVideoLatency = x[s + 11];
        b.interlacedAudioLatency = x[s + 12];
      }
    }
  }
  // remaining bytes (extended 3D details etc.) kept as raw
  const extraStart = s + 9 + (b.latencyPresent ? 2 + (b.interlacedLatencyPresent ? 2 : 0) : 0);
  /* The upstream cta_hdmi_block() extended-video walk (parse-cta-block.cpp:
     1078-1268) does no bounds checking: it reads x[b], x[b+1], ... straight
     from the EDID buffer, so a VSDB whose header length stops short of its
     extended data still decodes it from the following bytes (the doubled
     IVM66B6 / 3C288DA7467C pattern). x here is the 128-byte extension slice,
     so keep the full tail from extraStart; the renderer's walk is bounded by
     the lenVic/len3d counters it reads, exactly as upstream is. */
  b.rawExtra = Array.from(x.slice(extraStart));
}

/* HDMI Forum SCDB/VSDB: x points at the SCDB payload (after tag+len+OUI). */
function decodeHfScdb(b, x, s) {
  b.scdbVersion = x[s];
  b.maxTmdsMhz = x[s + 1] * 5;
  b.scsc = !!(x[s + 2] & 0x80);
  b.scdcReadRequest = !!(x[s + 2] & 0x40);
  b.colorBitsIndication = !!(x[s + 2] & 0x10);
  b.scramble340 = !!(x[s + 2] & 0x08);
  b.view3dIndependent = !!(x[s + 2] & 0x04);
  b.view3dDual = !!(x[s + 2] & 0x02);
  b.view3dOsd = !!(x[s + 2] & 0x01);
  b.maxFrlRate = (x[s + 3] & 0xf0) >> 4;
  b.maxFrlRateName = (T.frlRates || [])[b.maxFrlRate] || 'Reserved';
  b.uhdVic = !!(x[s + 3] & 0x08);
  b.dc420_16 = !!(x[s + 3] & 0x04);
  b.dc420_12 = !!(x[s + 3] & 0x02);
  b.dc420_10 = !!(x[s + 3] & 0x01);
  b.mdelta = !!(x[s + 4] & 0x20);
  b.cinemaVrr = !!(x[s + 4] & 0x10);
  b.negativeMvrr = !!(x[s + 4] & 0x08);
  b.fastVactive = !!(x[s + 4] & 0x04);
  b.allm = !!(x[s + 4] & 0x02);
  b.fapaBlanking = !!(x[s + 4] & 0x01);
  if (b.length >= 13) {
    b.vrrMin = x[s + 8] & 0x3f;
    b.vrrMax = ((x[s + 8] & 0xc0) << 2) | x[s + 9];
  }
  if (b.length >= 13) {
    b.dsc12a = !!(x[s + 7] & 0x80);
    b.compressed420 = !!(x[s + 7] & 0x40);
    b.compressedAnyBpp = !!(x[s + 7] & 0x08);
    b.compressed16bpc = !!(x[s + 7] & 0x04);
    b.compressed12bpc = !!(x[s + 7] & 0x02);
    b.compressed10bpc = !!(x[s + 7] & 0x01);
    b.dscMaxSlices = x[s + 8] & 0x0f;
    b.dscMaxSlicesName = (T.dscSlices || [])[b.dscMaxSlices] || '';
    b.dscMaxFrlRate = (x[s + 8] & 0xf0) >> 4;
    b.dscMaxFrlRateName = (T.frlRates || [])[b.dscMaxFrlRate] || '';
    b.maxChunkBytes = x[s + 9] & 0x3f ? 1024 * (1 + (x[s + 9] & 0x3f)) : 0;
  }
  /* Corpus-faithful DSC tail bytes: the old build reads payload bytes 8/9
     with only a "length > 7" gate (parse-cta-block.cpp:1404-1439) — i.e. up
     to two bytes PAST the declared payload, so when a VSDB declares exactly
     8 payload bytes the NEXT block's header byte gets printed as DSC data
     (corpus: Goldstar GSM8184 E297305D9022 renders "DSC Max Slices: up to
     2 slices..." + "DSC Max Fixed Rate Link: Unknown (0x0e)" from the
     following block's 0xE2 header). Keep the raw buffer bytes so the text
     renderer can mirror that. Values equal the declared-slice bytes whenever
     the offset is inside the payload. */
  b.hfDscByte = x[s + 8] || 0;
  b.hfChunkByte = x[s + 9] || 0;
  /* The f3 byte (payload offset 3: FRL, UHD VIC and the 4:2:0 Deep Color
     bits) is read ungated too — ref-src cta_hf_scdb has no length gate
     before x[3] (parse-cta-block.cpp:1331-1364), so a short HF-VSDB decodes
     the next buffer byte's bits (corpus: Samsung SAM7051 01C159674406
     declares a 3-byte payload yet prints "Supports 12-bits/component Deep
     Color 4:2:0 Pixel Encoding" from the following block's header byte). */
  b.hfF3Byte = x[s + 3] || 0;
  /* VRRmax's low byte (payload offset 6) is over-read too: ref-src reads x[6]
     behind only a "length > 5" gate (parse-cta-block.cpp:1388-1396), so a
     6-byte HF-VSDB decodes the NEXT block's header byte as VRRmax's low bits
     (corpus: Samsung SAM7144 21A9B3E4B84E prints "VRRmax: 104 Hz" from the
     following AMD VSDB's 0x68 header; SAM7595 08D15C532BDA prints
     "VRRmax: 227 Hz" the same way). */
  b.hfVrrMaxByte = x[s + 6] || 0;
}

const CTA_BLOCK_NAMES = {
  audio: 'Audio Data Block',
  vdb: 'Video Data Block (VIC)',
  hdmiVsdb: 'Vendor-Specific Data Block (HDMI)',
  amdVsdb: 'Vendor-Specific Data Block (AMD)',
  hfVsdb: 'Vendor-Specific Data Block (HDMI Forum)',
  vendorSpecific: 'Vendor-Specific Data Block',
  sadb: 'Speaker Allocation Data Block',
  dtc: 'VESA DTC Data Block',
  vcdb: 'Video Capability Data Block',
  hdr10plus: 'Vendor-Specific Video (HDR10+)',
  dolbyVideo: 'Vendor-Specific Video Data Block (Dolby)',
  dolbyAudio: 'Vendor-Specific Audio Data Block (Dolby)',
  vsVideo: 'Vendor-Specific Video Data Block',
  colorimetry: 'Colorimetry Data Block',
  hdrStatic: 'HDR Static Metadata Data Block',
  hdrDyn: 'HDR Dynamic Metadata Data Block',
  vfpdb: 'Video Format Preference Data Block',
  y420vdb: 'YCbCr 4:2:0 Video Data Block',
  y420cmdb: 'YCbCr 4:2:0 Capability Map Data Block',
  vsAudio: 'Vendor-Specific Audio Data Block',
  hdmiAudio: 'HDMI Audio Data Block',
  rcdb: 'Room Configuration Data Block',
  sldb: 'Speaker Location Data Block',
  ifdb: 'InfoFrame Data Block',
  hfEeodb: 'HDMI Forum EDID Extension Override Data Block',
  hfScdb: 'HDMI Forum Sink Capability Data Block',
  extReserved: 'Reserved Extended Block',
  unknownTag: 'Unknown Block',
};

/* ------------------------------ DisplayID ------------------------------ */

const DID_BLOCK_NAMES = {
  0: 'Product ID', 1: 'Display Parameters', 2: 'Color Characteristics',
  3: 'Type 1 Detailed Timings', 4: 'Type 2 Detailed Timings',
  5: 'Type 3 Short Timings', 6: 'Type 4 DMT Timings',
  7: 'Type 1 VESA DMT Timings', 8: 'CTA Timings', 9: 'Video Timing Range',
  0xa: 'Product Serial Number', 0xb: 'GP ASCII String',
  0xc: 'Display Device Data', 0xd: 'Interface Power Sequencing',
  0xe: 'Transfer Characteristics', 0xf: 'Display Interface',
  0x10: 'Stereo Display Interface', 0x12: 'Tiled Display Topology',
};

/* DisplayID Type 1/7 detailed timing entry (20 bytes; Type 7 may be larger
   with extension bytes, which are ignored for rendering). Port of upstream
   parse_displayid_type_1_7_timing(): pixel clock = unit * (1 + 24-bit LE),
   unit = 10 kHz for Type 1 (tag 0x03) and 1 kHz for Type 7 (tag 0x22).
   Interlaced entries halve the vertical porches (C unsigned /= 2 → floor). */
function decodeDidTiming1(x, p, unit) {
  const g = (i) => x[p + i] || 0;
  const pixelClockKhz = unit * (1 + (g(0) | (g(1) << 8) | (g(2) << 16)));
  const flags = g(3);
  const aspect = flags & 0xf;
  const stereo = (flags >> 5) & 3;
  const interlaced = !!(flags & 0x10);
  const prefBit = !!(flags & 0x80);
  const ha = 1 + (g(4) | (g(5) << 8));
  const hbl = 1 + (g(6) | (g(7) << 8));
  const hso = 1 + (g(8) | ((g(9) & 0x7f) << 8));
  const hspw = 1 + (g(10) | (g(11) << 8));
  const hpol = !!(g(9) & 0x80);
  const va = 1 + (g(12) | (g(13) << 8));
  const vbl = 1 + (g(14) | (g(15) << 8));
  const vfp = 1 + (g(16) | ((g(17) & 0x7f) << 8));
  const vspw = 1 + (g(18) | (g(19) << 8));
  const vpol = !!(g(17) & 0x80);
  const hbp = hbl - hso - hspw;
  const vbp = vbl - vfp - vspw;
  /* Halved (interlaced) vertical porches, and the vertical total the C code
     computes in print_timings() (vact/2 + halved porches + 0.5). */
  const dVfp = interlaced ? Math.floor(vfp / 2) : vfp;
  const dVspw = interlaced ? Math.floor(vspw / 2) : vspw;
  const dVbp = interlaced ? Math.floor(vbp / 2) : vbp;
  const dispVa = interlaced ? Math.floor(va / 2) : va;
  const hTotal = ha + hbl;
  const vTotal = dispVa + dVfp + dVspw + dVbp + (interlaced ? 0.5 : 0);
  const refreshExact = pixelClockKhz && hTotal && vTotal
    ? (pixelClockKhz * 1000) / (hTotal * vTotal) : 0;
  /* Synthetic DTD flags byte so dtdSync() sees a digital-composite timing
     with the DisplayID polarities. vblOut keeps dtdDetailLines()' back-porch
     formula (vbl - vso - vspw) equal to the C-printed value. */
  const raw = new Array(18).fill(0);
  raw[17] = 0x18 | (hpol ? 0x02 : 0) | (vpol ? 0x04 : 0);
  return {
    pixelClockKhz, aspect, stereo, interlaced, prefBit,
    ha, hbl, va, vbl,
    hso, hspw,
    vso: dVfp, vspw: dVspw,
    vblOut: dVfp + dVspw + dVbp,
    hBorder: 0, vBorder: 0,
    displayVa: dispVa, evenVtotal: false,
    refreshExact,
    horKhz: hTotal ? pixelClockKhz / hTotal : 0,
    mhz: pixelClockKhz / 1000,
    raw,
  };
}

/* Display Information Extension Block (tag 0x40): fixed-layout 128-byte
   block — port of upstream parse-di-ext-block.cpp. Sections: Digital
   Interface x[2..13], Display Device x[0x0e..0x13], Display Capabilities
   x[0x14..0x26], reserved x[0x27..0x50], Transfer Characteristics x[0x51..]. */
function decodeDiExtension(x) {
  const g = (i) => x[i] || 0;
  return {
    version: g(1),
    iface: g(2),
    ifaceVerType: g(3) >> 6,
    ifaceVer: [g(3) & 0x3f, g(4), g(5), g(6)],
    deUse: !!(g(7) & 0x80),
    deHigh: !!(g(7) & 0x40),
    edge: (g(7) >> 4) & 3,
    hdcp: !!(g(7) & 0x08),
    doubleClock: !!(g(7) & 0x04),
    packetized: !!(g(7) & 0x02),
    dataFmt: g(8),
    minPcf: g(9),
    maxPcf: g(10) | (g(11) << 8),
    crossover: g(12) | (g(13) << 8),
    subPixelLayout: g(0x0e),
    subPixelConfig: g(0x0f),
    subPixelShape: g(0x10),
    hPitch: g(0x11),
    vPitch: g(0x12),
    ddFlags: g(0x13),
    caps0: g(0x14),
    caps1: g(0x15),
    vFreq: g(0x16) | (g(0x17) << 8),
    hFreq: g(0x18) | (g(0x19) << 8),
    orient: g(0x1a),
    defDecode: g(0x1b),
    prefDecode: g(0x1c),
    decCaps: g(0x1d) && (g(0x1e) & 0xfc) ? { a: g(0x1d), b: g(0x1e) } : null,
    dither: g(0x1f),
    bitDepth: [g(0x20), g(0x21), g(0x22), g(0x23), g(0x24), g(0x25)],
    aspectModes: g(0x26),
    xfer: g(0x51),
    xferEntries: g(0x51) & 0x3f,
    xferData: Array.from(x.slice(0x52, 0x52 + 45)),
  };
}

/* OUIs with structured parsers in DisplayID vendor-specific blocks (tags
   0x7e/0x7f). Upstream oui.h is not part of the ref-src snapshot; the
   corpus only exercises VESA and Apple. */
const DID_OUI_NAMES = {
  0x3a0292: 'VESA',
  0x0010fa: 'Apple',
};

function decodeDisplayId(x) {
  const version = x[1];
  /* Upstream caps the declared length at 121 (parse-displayid-block.cpp:
     2779) and uses the capped value for the block scan and checksum. */
  const length = Math.min(x[2], 121);
  const ext = {
    kind: 'displayid',
    versionMajor: version >> 4,
    versionMinor: version & 0xf,
    length,
    prodType: x[3],
    extCount: x[4],
    blocks: [],
  };
  let off = 5;
  let remaining = length;
  let filler = null;
  while (remaining > 0) {
    const tag = x[off];
    /* Upstream displayid_block() termination cases (parse-displayid-block.cpp:
       2474-2502): fewer than 3 bytes left, a block that does not fit the
       remaining declared length, or the zero tag/length terminator all end
       the list. The trailing bytes are reported as "Filler:" with a hex dump
       when they are not a clean zero run (the <3 case also requires a
       non-zero tag or second byte). */
    if (remaining < 3) {
      if (tag || (remaining > 1 && x[off + 1])) {
        filler = Array.from(x.slice(off, off + remaining));
      }
      break;
    }
    const len = x[off + 2];
    if (remaining < len + 3) {
      filler = Array.from(x.slice(off, off + remaining));
      break;
    }
    if (tag === 0 && len === 0) {
      if (x.slice(off, off + remaining).some((b) => b !== 0)) {
        filler = Array.from(x.slice(off, off + remaining));
      }
      break;
    }
    const blk = {
      tag, len, start: off,
      name: DID_BLOCK_NAMES[tag] || `Unknown block 0x${tag.toString(16)}`,
      raw: Array.from(x.slice(off, off + 3 + len)),
    };
    if ((tag === 0x03 || tag === 0x22) && len > 0) {
      /* Type 1 (0x03) and Type 7 (0x22) detailed timings: 20-byte entries
         (Type 7 can carry extra extension bytes selected by bits 4-6 of the
         revision/flags byte). */
      const unit = tag === 0x22 ? 1 : 10;
      const sz = tag === 0x22 ? 20 + ((x[off + 1] & 0x70) >> 4) : 20;
      blk.timings = [];
      for (let i = 0; i + sz <= len; i += sz) {
        blk.timings.push(decodeDidTiming1(x, off + 3 + i, unit));
      }
    }
    /* Tiled display topology: tag 0x12 (DisplayID v1) and tag 0x28 (v2) share
       the payload layout — upstream dispatches both to
       parse_displayid_tiled_display_topology() (parse-displayid-block.cpp:
       1771, 1825); only the vendor ID rendering differs (v2 prints hex). */
    if ((tag === 0x12 || tag === 0x28) && len >= 9) {
      const capabilities = x[off + 3];
      blk.tiled = {
        capabilities,
        numHTiles: ((x[off + 4] >> 4) | ((x[off + 6] >> 2) & 0x30)) + 1,
        numVTiles: ((x[off + 4] & 0xf) | (x[off + 6] & 0x30)) + 1,
        tileHLocation: (x[off + 5] >> 4) | (((x[off + 6] >> 2) & 0x3) << 4),
        tileVLocation: (x[off + 5] & 0xf) | ((x[off + 6] & 0x3) << 4),
        tileWidth: (x[off + 7] | (x[off + 8] << 8)) + 1,
        tileHeight: (x[off + 9] | (x[off + 10] << 8)) + 1,
        pixMult: x[off + 11],
        bezelTop: x[off + 12],
        bezelBottom: x[off + 13],
        bezelRight: x[off + 14],
        bezelLeft: x[off + 15],
        vendorId: [x[off + 0x10], x[off + 0x11], x[off + 0x12]],
        productId: x[off + 0x13] | (x[off + 0x14] << 8),
        serial: (x[off + 0x15] | (x[off + 0x16] << 8)
          | (x[off + 0x17] << 16) | (x[off + 0x18] << 24)) >>> 0,
      };
    }
    if (tag === 0x24 && len > 0 && len % 6 === 0) {
      /* Type 9 (Formula-based Timings): 6-byte CVT entries. Upstream
         dispatch (parse-displayid-block.cpp:2701-2707) loops len/6 over
         &x[3 + i*6]. */
      blk.type9 = [];
      for (let i = 0; i + 6 <= len; i += 6) {
        const o = off + 3 + i;
        blk.type9.push({
          flags: x[o],
          hact: 1 + (x[o + 1] | (x[o + 2] << 8)),
          vact: 1 + (x[o + 3] | (x[o + 4] << 8)),
          refresh: 1 + x[o + 5],
        });
      }
    }
    if ((tag === 0x2a || tag === 0x32) && len > 0) {
      /* Type 10 (Formula-based Timings): 6-byte CVT entries plus optional
         extension bytes selected by bits 4-6 of the revision byte; same entry
         layout as Type 9. Upstream dispatch computes sz = 6 + ((rev & 0x70)
         >> 4) and loops len/sz (parse-displayid-block.cpp:1827-1834); the
         corpus reference build maps tag 0x2a here (EF3F6557F80C) and upstream
         also dispatches 0x32. */
      const sz = 6 + ((x[off + 1] & 0x70) >> 4);
      blk.type10 = [];
      for (let i = 0; i + sz <= len; i += sz) {
        const o = off + 3 + i;
        blk.type10.push({
          flags: x[o],
          hact: 1 + (x[o + 1] | (x[o + 2] << 8)),
          vact: 1 + (x[o + 3] | (x[o + 4] << 8)),
          refresh: 1 + x[o + 5],
        });
      }
    }
    if (tag === 0x23 && len > 0) {
      /* Type 8 (Enumerated Timing Codes): revision bit 3 selects 16-bit over
         8-bit codes and bits 6-7 select the code type (0 DMT, 1 VIC,
         2 HDMI VIC) — upstream dispatch (parse-displayid-block.cpp:
         1801-1816). No corpus sample carries this tag yet. */
      const wide = !!(x[off + 1] & 0x08);
      const codes = [];
      if (wide) {
        for (let i = 0; i + 1 < len; i += 2) {
          codes.push(x[off + 3 + i] | (x[off + 4 + i] << 8));
        }
      } else {
        for (let i = 0; i < len; i++) codes.push(x[off + 3 + i]);
      }
      blk.type8 = { wide, type: (x[off + 1] & 0xc0) >> 6, codes };
    }
    if ((tag === 0x10 || tag === 0x27) && len >= 4) {
      /* Stereo Display Interface: payload byte 0 is the descriptor length and
         byte 1 the stereo mode; when flags bit 6 is set, a list of
         (type, count, codes) records follows the descriptor — upstream
         parse_displayid_stereo_display_intf() (parse-displayid-block.cpp:
         827-916); tags 0x10 (v1) and 0x27 (v2) share the layout. */
      const descLen = x[off + 3];
      const flags = x[off + 1];
      const stereo = {
        flags,
        mode: x[off + 4],
        desc: Array.from(x.slice(off + 5, off + 5 + descLen)),
        codes: [],
      };
      if (flags & 0x40) {
        let p = off + 4 + descLen;
        let rem = len - 1 - descLen;
        while (1 + (x[p] & 0x1f) <= rem) {
          const num = x[p] & 0x1f;
          const type = x[p] >> 6;
          for (let i = 1; i <= num; i++) stereo.codes.push({ type, code: x[p + i] });
          rem -= 1 + num;
          p += 1 + num;
        }
      }
      blk.stereo = stereo;
    }
    if (tag === 0x2e && len === 6) {
      /* Brightness Luminance Range: three IEEE 754 half-float fields
         (minimum / max suggested / max boost SDR luminance) — the same
         encoding and "cd/m^2" formatting as the 0x21 luminance fields
         (ieee7542d(), parse-displayid-block.cpp:1099-1109); verified against
         the corpus reference build (AB25EF963CE5, 2AD1C2A9809D). */
      const half = (fp) => {
        const exp = ((fp & 0x7c00) >> 10) - 15;
        const fract = (fp & 0x3ff) | 0x400;
        if (fp === 0x8000) return 'do not use';
        if (fp & 0x8000) return 'reserved';
        return (Math.pow(2, exp) * fract / 1024).toFixed(6) + ' cd/m^2';
      };
      blk.lumRange = {
        min: half(x[off + 3] | (x[off + 4] << 8)),
        maxSuggested: half(x[off + 5] | (x[off + 6] << 8)),
        boost: half(x[off + 7] | (x[off + 8] << 8)),
      };
    }
    if ((tag === 0x7e || tag === 0x7f) && len >= 3) {
      /* Vendor-specific DisplayID block. Upstream reads the OUI
         big-endian and falls back to the reversed value (data_block_oui)
         — the corpus carries both byte orders for Apple (APPAE22:
         fa 10 00, APPAE3A: 00 10 fa). Only 0x7f+Apple and 0x7e+VESA have
         structured parsers (dispatch cases 0x7f|kOUI_Apple and
         0x7e|kOUI_VESA); everything else falls through to the dispatch
         default, which hex-dumps the payload after the OUI
         (parse-displayid-block.cpp:2735). */
      let oui = (x[off + 3] << 16) | (x[off + 4] << 8) | x[off + 5];
      let vendor = DID_OUI_NAMES[oui] || null;
      if (!vendor) {
        const rev = ((oui & 0xff) << 16) | (oui & 0x00ff00) | (oui >> 16);
        if (DID_OUI_NAMES[rev]) {
          oui = rev;
          vendor = DID_OUI_NAMES[rev];
        }
      }
      if (tag === 0x7f && len >= 5 && oui === 0x0010fa) {
        blk.apple = {
          oui,
          type: x[off + 6],
          version: x[off + 7],
          payload: Array.from(x.slice(off + 8, off + 3 + len)),
        };
      } else if (tag === 0x7e && len >= 5 && oui === 0x3a0292) {
        blk.vesa = {
          oui,
          len,
          payload: Array.from(x.slice(off + 6, off + 3 + len)),
        };
      } else {
        blk.vesaOui = {
          tag,
          oui,
          vendor,
          data: Array.from(x.slice(off + 6, off + 3 + len)),
        };
      }
    }
    if (tag === 0x29 && len === 16) {
      /* ContainerID — upstream parse_displayid_ContainerID(): the 16-byte
         UUID is rendered as 8-4-4-4-12 lowercase hex groups. */
      blk.containerId = Array.from(x.slice(off + 3, off + 19));
    }
    if (tag === 0x01 && len >= 12) {
      /* Display Parameters — upstream parse_displayid_parameters(): image
         size in 0.1 mm units, native pixel format, feature flags, gamma,
         aspect ratio and dynamic bpc bytes. */
      blk.params = {
        imgW: x[off + 3] | (x[off + 4] << 8),
        imgH: x[off + 5] | (x[off + 6] << 8),
        w: x[off + 7] | (x[off + 8] << 8),
        h: x[off + 9] | (x[off + 10] << 8),
        flags: x[off + 11],
        gamma: x[off + 12],
        aspect: x[off + 13],
        bpc: x[off + 14],
      };
    }
    if (tag === 0x07) {
      /* Supported Timing Modes Type 1 (VESA DMT): bitmap of DMT ids —
         upstream parse-displayid-block.cpp:2612-2620: bit i (payload byte
         3 + i/8, bit i%8) set -> DMT id i + 1. */
      blk.dmtIds = [];
      const nbits = Math.min(len, 10) * 8;
      for (let i = 0; i < nbits; i++) {
        if (x[off + 3 + (i >> 3)] & (1 << (i & 7))) blk.dmtIds.push(i + 1);
      }
    }
    if (tag === 0x00 || tag === 0x20) {
      /* Product Identification Data Block — upstream
         parse_displayid_product_id(); OUI is big-endian. */
      blk.productId = len >= 12 ? {
        oui: (x[off + 3] << 16) | (x[off + 4] << 8) | x[off + 5],
        code: x[off + 6] | (x[off + 7] << 8),
        serial: (x[off + 8] | (x[off + 9] << 8) | (x[off + 10] << 16)
          | (x[off + 11] << 24)) >>> 0,
        week: x[off + 12],
        year: x[off + 13],
        nameInvalid: (x[off + 14] || 0) > len - 12,
        name: (x[off + 14] || 0) > 0 && (x[off + 14] || 0) <= len - 12
          ? String.fromCharCode(...x.slice(off + 15, off + 15 + x[off + 14]))
          : '',
      } : null;
    }
    if (tag === 0x21) {
      /* Display Parameters Data Block (v2) — upstream
         parse_displayid_parameters_v2(); length must be exactly 29. */
      if (len !== 29) {
        blk.params2 = null; /* wrong length: name line only (fail masked) */
      } else {
        const g = (i) => x[off + i] || 0;
        const fp2d = (fp) => fp / 4096;
        const chroma = (b0, b1, b2) => ({
          x: fp2d(g(b0) | ((g(b1) & 0x0f) << 8)),
          y: fp2d(((g(b1) & 0xf0) >> 4) | (g(b2) << 4)),
        });
        const lum = (fp) => {
          const exp = ((fp & 0x7c00) >> 10) - 15;
          const fract = (fp & 0x3ff) | 0x400;
          if (fp === 0x8000) return 'do not use';
          if (fp & 0x8000) return 'reserved';
          return (Math.pow(2, exp) * fract / 1024).toFixed(6) + ' cd/m^2';
        };
        const hor = g(3) | (g(4) << 8);
        const vert = g(5) | (g(6) << 8);
        const intMm = !!(g(1) & 0x80);
        blk.params2 = {
          blockRev: g(1) & 7,
          intMm,
          /* preparse multiplies the 0.1mm values by 10 when the integer-mm
             bit is set; the renderer divides by 10 again */
          imgW: intMm ? hor * 10 : hor,
          imgH: intMm ? vert * 10 : vert,
          w: g(7) | (g(8) << 8),
          h: g(9) | (g(10) << 8),
          flags: g(11),
          prim1: chroma(0x0c, 0x0d, 0x0e),
          prim2: chroma(0x0f, 0x10, 0x11),
          prim3: chroma(0x12, 0x13, 0x14),
          white: chroma(0x15, 0x16, 0x17),
          lumMaxFull: lum(g(0x18) | (g(0x19) << 8)),
          lumMax10: lum(g(0x1a) | (g(0x1b) << 8)),
          lumMin: lum(g(0x1c) | (g(0x1d) << 8)),
          colorDepth: g(0x1e) & 7,
          tech: (g(0x1e) >> 4) & 7,
          darkTheme: !!(g(0x1e) & 0x80),
          gamma: g(0x1f),
        };
      }
    }
    if (tag === 0x25 && len === 9) {
      /* Dynamic Video Timing Range Limits — upstream
         parse_displayid_dynamic_video_timings_range_limits(): pixel clocks
         are 24-bit LE + 1; refresh bounds depend on the revision bits. */
      const flags = x[off + 1];
      blk.dynRange = {
        minPixclk: 1 + (x[off + 3] | (x[off + 4] << 8) | (x[off + 5] << 16)),
        maxPixclk: 1 + (x[off + 6] | (x[off + 7] << 8) | (x[off + 8] << 16)),
        minRefresh: x[off + 9],
        maxRefresh: (flags & 7)
          ? x[off + 10] + ((x[off + 11] & 3) << 8)
          : x[off + 10],
        seamless: !!(x[off + 11] & 0x80),
      };
    }
    if (tag === 0x2b && len > 0) {
      /* Adaptive Sync — upstream parse_displayid_adaptive_sync(): the
         descriptor size comes from bits 4-6 of the block flags byte. */
      const size = 6 + ((x[off + 1] >> 4) & 7);
      const descs = [];
      for (let i = 0; i + size <= len; i += size) {
        const d = off + 3 + i;
        descs.push({
          flags: x[d],
          maxInc: x[d + 1] / 4,
          minRefresh: x[d + 2],
          maxRefresh: 1 + x[d + 3] + (x[d + 4] & 3) * 256,
          maxDec: x[d + 5] / 4,
        });
      }
      blk.adaptiveSync = { size, descs };
    }
    if (tag === 0x81) {
      /* CTA-861 DisplayID Data Block: CTA data blocks packed into the
         DisplayID payload (upstream parse_displayid_cta_data_block():
         stride = (byte & 0x1f) + 1 over the payload). */
      blk.ctaBlocks = [];
      let p = off + 3;
      const end = p + len;
      while (p < end) {
        const hdrByte = x[p];
        const t = (hdrByte & 0xe0) >> 5;
        const l = hdrByte & 0x1f;
        if (t === 0) {
          blk.ctaBlocks.push({
            tag: 0, type: 'unknownCta', length: l, start: p,
            raw: Array.from(x.slice(p, p + 1 + l)),
          });
        } else if (l !== 0) {
          blk.ctaBlocks.push(decodeCtaBlock(x, p));
        }
        p += l + 1;
      }
    }
    ext.blocks.push(blk);
    remaining -= len + 3;
    off += len + 3;
  }
  if (filler) ext.filler = filler;
  // DisplayID checksum covers the whole structure excluding the magic byte
  const end = Math.min(128, 5 + length);
  ext.checksum = {
    stored: x[127],
    expected: blockChecksum(x, 1, end),
    ok: ((x[127] + sumRange(x, 1, end)) & 0xff) === 0,
  };
  return ext;
}

function sumRange(x, from, to) {
  let s = 0;
  for (let i = from; i < to; i++) s = (s + x[i]) & 0xff;
  return s;
}

/* ------------------------------ whole file ------------------------------ */

const EXT_NAMES = {
  0x02: 'CTA-861 Extension', 0x10: 'VTB Extension', 0x40: 'DI Extension',
  0x50: 'LS Extension', 0x60: 'DPVL Extension', 0x70: 'DisplayID Extension',
  0xf0: 'Block Map', 0xff: 'Manufacturer-specific Extension',
};

function parseEdid(bytes) {
  const b = bytes;
  const warnings = [];
  const model = { bytes: b, length: b.length, warnings };

  if (b.length < PAGE) {
    warnings.push('File is smaller than one 128-byte EDID block.');
    model.headerOk = false;
    return model;
  }
  if (b.length % PAGE !== 0) warnings.push(`Length ${b.length} is not a multiple of 128 bytes.`);

  model.headerOk = HEADER.every((v, i) => b[i] === v);
  if (!model.headerOk) warnings.push('Bad header (first 8 bytes are not 00 FF FF FF FF FF FF 00).');

  model.version = b[0x12];
  model.revision = b[0x13];
  model.isEdid20 = model.version === 2;
  if (model.isEdid20) warnings.push('EDID 2.0 (256-byte structure, deprecated): only the 1.x-compatible fields are decoded; use the Hex/Raw view for full access.');

  const claims14 = model.version === 1 && model.revision >= 4;
  const claims13 = model.version === 1 && model.revision >= 3;
  model.claims = { onePointOne: model.version === 1, onePointTwo: claims13 || (model.version === 1 && model.revision >= 2), onePointThree: claims13, onePointFour: claims14 };
  if (model.version === 1 && model.revision > 4) warnings.push('Revision > 4: assuming 1.4 conformance.');

  /* identification */
  const mfg = decodeManufacturer(b[8], b[9]);
  model.ident = {
    manufBytes: [b[8], b[9]],
    manuf: mfg.code,
    manufOk: mfg.ok,
    productCode: b[0x0a] | (b[0x0b] << 8),
    serial: (b[0x0c] | (b[0x0d] << 8) | (b[0x0e] << 16) | (b[0x0f] << 24)) >>> 0,
    week: b[0x10],
    year: b[0x11] + 1990,
    yearByte: b[0x11],
  };
  if (!mfg.ok) warnings.push(`Manufacturer ID "${mfg.code}" is not well-formed (should be 3 uppercase letters).`);
  if (b[0x10] > 54 && b[0x10] !== 0xff) warnings.push(`Manufacture week ${b[0x10]} is out of range (1-54, or 0xFF for year-only).`);
  if (b[0x11] === 0) warnings.push('Manufacture year byte is 0 (year 1990?).');

  /* basic display parameters */
  const v20 = b[0x14];
  const input = { byte: v20, digital: !!(v20 & 0x80) };
  if (input.digital) {
    const depth = v20 & 0x70;
    input.depthByte = depth;
    input.bitsPerChannel = depth === 0x00 ? null : depth === 0x70 ? 'reserved' : ((depth >> 3) & 0xf) + 4;
    input.interface = v20 & 0x0f;
    input.interfaceName = ['Not defined', 'DVI (DVI 1.0)', 'HDMI-A', 'HDMI-B', 'MDDI', 'DisplayPort'][input.interface] || `Reserved (0x${input.interface.toString(16)})`;
  } else {
    const volt = (v20 & 0x60) >> 5;
    input.voltage = volt;
    input.voltageName = ['0.7/0.3 V', '0.714/0.286 V', '1.0/0.4 V', '0.7/0.7 V'][volt];
    input.blankToBlack = !!(v20 & 0x10);
    input.syncSeparate = !!(v20 & 0x08);
    input.syncComposite = !!(v20 & 0x04);
    input.syncOnGreen = !!(v20 & 0x02);
    input.syncSerration = !!(v20 & 0x01);
  }
  model.input = input;

  model.display = {
    maxImageH: b[0x15],
    maxImageV: b[0x16],
    gammaByte: b[0x17],
    gammaInExtension: b[0x17] === 0xff,
    gamma: b[0x17] === 0xff ? null : (b[0x17] + 100) / 100,
    featuresByte: b[0x18],
  };
  const f = b[0x18];
  model.display.features = {
    dpmsStandby: !!(f & 0x80), dpmsSuspend: !!(f & 0x40), dpmsOff: !!(f & 0x20),
    colorTypeCode: (f & 0x18) >> 3,
    srgb: !!(f & 0x04),
    preferredTiming: !!(f & 0x02),
    continuousFreq: !!(f & 0x01),
  };
  if (input.digital && claims14) {
    model.display.features.ycbcr444 = !!(f & 0x08);
    model.display.features.ycbcr422 = !!(f & 0x10);
  } else {
    model.display.features.colorTypeName = ['Monochrome or grayscale', 'RGB color', 'Non-RGB color', 'Undefined'][model.display.features.colorTypeCode];
  }

  /* chromaticity: 10-bit values split across low-byte pairs and high bytes */
  const lo1 = b[0x19], lo2 = b[0x1a];
  model.display.chroma = {
    red: { x: (b[0x1b] << 2) | (lo1 >> 6), y: (b[0x1c] << 2) | ((lo1 >> 4) & 3) },
    green: { x: (b[0x1d] << 2) | ((lo1 >> 2) & 3), y: (b[0x1e] << 2) | (lo1 & 3) },
    blue: { x: (b[0x1f] << 2) | (lo2 >> 6), y: (b[0x20] << 2) | ((lo2 >> 4) & 3) },
    white: { x: (b[0x21] << 2) | ((lo2 >> 2) & 3), y: (b[0x22] << 2) | (lo2 & 3) },
  };
  for (const k of ['red', 'green', 'blue', 'white']) {
    model.display.chroma[k].xF = model.display.chroma[k].x / 1024;
    model.display.chroma[k].yF = model.display.chroma[k].y / 1024;
  }

  /* established timings — byte 0x23 bits 7-0 (I & II), 0x24 bits 7-0, 0x25 bit 7 */
  model.established = { bytes: [b[0x23], b[0x24], b[0x25]], bits: [] };
  for (let i = 0; i < 17; i++) {
    const byte = i < 8 ? b[0x23] : i < 16 ? b[0x24] : b[0x25];
    model.established.bits.push(!!(byte & (1 << (7 - (i % 8)))));
  }
  model.established.timings = (T.estTimings || []).map((e, i) => ({
    bit: i, x: e[0], y: e[1], refresh: e[2], ratio: `${e[3]}:${e[4]}`,
    horFreq: e[5], pixclkKhz: e[6], interlaced: !!e[7],
    on: model.established.bits[i],
  }));
  if (b[0x25] & 0x07) warnings.push('Reserved bits set in established-timings byte 3 (0x25).');

  /* standard timings */
  model.standardTimings = [];
  for (let i = 0; i < 8; i++) {
    model.standardTimings.push(decodeStandardTiming(b[0x26 + i * 2], b[0x26 + i * 2 + 1], claims13));
  }

  /* descriptors */
  model.descriptors = [];
  const hasSpwg = detectSpwg(b);
  model.hasSpwg = hasSpwg;
  for (let i = 0; i < 4; i++) {
    const slot = b.slice(0x36 + i * 18, 0x36 + i * 18 + 18);
    model.descriptors.push(decodeDescriptor(slot, hasSpwg
      ? { hasSpwg, slotIndex: i, prevDtdFlags: b[0x47] } : null, model.revision));
  }

  /* extensions + checksum */
  model.extCount = b[0x7e];
  model.checksum = {
    stored: b[127],
    expected: blockChecksum(b, 0, PAGE),
    ok: ((b[127] + sumRange(b, 0, 127)) & 0xff) === 0,
  };
  if (!model.checksum.ok) warnings.push(`Base block checksum invalid (stored 0x${b[127].toString(16).padStart(2, '0')}, should be 0x${model.checksum.expected.toString(16).padStart(2, '0')}).`);

  model.extensions = [];
  const numBlocks = Math.floor(b.length / PAGE) - 1;
  if (numBlocks !== model.extCount) {
    warnings.push(`Extension count field says ${model.extCount}, but the file contains ${numBlocks} extension block(s).`);
  }
  for (let i = 1; i <= numBlocks; i++) {
    const off = i * PAGE;
    const x = b.slice(off, off + PAGE);
    const typeByte = x[0];
    const ext = { offset: off, typeByte, typeName: EXT_NAMES[typeByte] || `Unknown extension (0x${typeByte.toString(16).padStart(2, '0')})` };
    ext.checksum = {
      stored: x[127],
      expected: blockChecksum(x, 0, PAGE),
      ok: ((x[127] + sumRange(x, 0, 127)) & 0xff) === 0,
    };
    if (!ext.checksum.ok) warnings.push(`Extension block ${i} (${ext.typeName}) checksum invalid.`);
    if (typeByte === 0x02) {
      ext.revision = x[1];
      ext.dtdOffset = x[2];
      if (ext.dtdOffset > 127) {
        warnings.push(`CTA extension ${i}: DTD offset ${ext.dtdOffset} is out of range (max 127) — file is non-conformant; data blocks are parsed leniently.`);
      }
      ext.nativeDtds = x[3] & 0x0f;
      ext.flags = {
        underscan: !!(x[3] & 0x80), basicAudio: !!(x[3] & 0x40),
        ycbcr444: !!(x[3] & 0x20), ycbcr422: !!(x[3] & 0x10),
      };
      ext.blocks = [];
      /* edid-decode parses CTA data blocks only for extension revision >= 3
         (parse-cta-block.cpp:3280). On revision < 3 the [4, offset) region
         holds legacy 8-byte descriptor slots that were never a real feature,
         so no data blocks are rendered at all — corpus: Samsung SAM08F1
         AE97CAFB96D9 (rev 2, byte-2 offset 142) shows zero data blocks. */
      if (ext.revision >= 3) {
        for (let p = 4; p < ext.dtdOffset; ) {
          const hdrByte = x[p];
          const tag = (hdrByte & 0xe0) >> 5;
          const len = hdrByte & 0x1f;
          if (tag === 0) {
            /* edid-decode: tag 0 is not a valid CTA tag, so the block falls
               through to the unknown default: "Unknown CTA-861 Data Block
               (tag 0x00, length L):" with no content (block_hex_dump is
               opt-in, so no hex line either). Trailing zero bytes before
               the DTD offset are common in the Digital corpus. */
            ext.blocks.push({
              tag: 0, type: 'unknownCta', length: len, start: p,
              raw: Array.from(x.slice(p, p + 1 + len)),
            });
            p += 1 + len;
            if (p > ext.dtdOffset) { warnings.push(`CTA block overruns DTD offset in extension block ${i}.`); break; }
            continue;
          }
          /* Zero-length blocks fall through to the normal path:
             decodeCtaBlock() parses them with an empty payload and the
             type renderers print just the header line — the old build's
             "Empty Data Block with length 0" shape (corpus: LEN62C7
             6D150A990D14, a 0x80 SADB with len 0 printing a bare
             "Speaker Allocation Data Block:" header). */
          ext.blocks.push(decodeCtaBlock(x, p));
          p += len + 1;
          if (p > ext.dtdOffset) { warnings.push(`CTA block overruns DTD offset in extension block ${i}.`); break; }
        }
      }
      /* edid-decode's CTA descriptor-region loop (parse-cta-block.cpp:3295):
         18-byte slots from the DTD offset, stopping at the first all-zero
         slot; slots with x[0]||x[1] are detailed timings, every other
         non-zero slot is a monitor descriptor rendered with the base block's
         dispatch. regionStop is where the loop ended — unused space runs
         from there to byte 127. An offset below 4 skips the region entirely
         (edid-decode breaks out before reaching the loop). */
      ext.regionSlots = [];
      ext.regionStop = ext.dtdOffset;
      if (ext.dtdOffset >= 4) {
        let p = ext.dtdOffset;
        for (; p + 18 <= 127; p += 18) {
          const slot = x.slice(p, p + 18);
          if (slot.every((v) => v === 0)) break;
          ext.regionSlots.push(slot[0] !== 0 || slot[1] !== 0
            ? { type: 'dtd', d: decodeDetailedTiming(slot) }
            : { type: 'desc', d: decodeDescriptor(slot, null, model.revision) });
        }
        ext.regionStop = p;
      }
      ext.dtds = ext.regionSlots.filter((s) => s.type === 'dtd').map((s) => s.d);
    } else if (typeByte === 0x10) {
      /* VESA VTB-EXT (Video Timing Extension Block, tag 0x10; spec
         VESA-EEDID-VTB-EXT-A §2): a 5-byte header — [1] version, [2] w
         detailed-timing count, [3] y CVT 3-byte-code count, [4] s
         standard-timing count — then w 18-byte DTDs, y 3-byte CVT codes and
         s 2-byte standard timings; the remainder is unused space. edid-decode
         renders the DTDs unnumbered ("DTD:") and the CVT codes through
         detailed_cvt_descriptor(). */
      ext.vtb = {
        version: x[1],
        dtds: [],
        cvts: [],
        stds: [],
        unused: Math.max(0, 127 - (5 + x[2] * 18 + x[3] * 3 + x[4] * 2)),
      };
      for (let i = 0; i < x[2]; i++) {
        const p = 5 + i * 18;
        if (p + 18 > 127) break;
        ext.vtb.dtds.push(decodeDetailedTiming(x.slice(p, p + 18)));
      }
      for (let i = 0; i < x[3]; i++) {
        const p = 5 + x[2] * 18 + i * 3;
        if (p + 3 > 127) break;
        ext.vtb.cvts.push(Array.from(x.slice(p, p + 3)));
      }
      for (let i = 0; i < x[4]; i++) {
        const p = 5 + x[2] * 18 + x[3] * 3 + i * 2;
        if (p + 2 > 127) break;
        ext.vtb.stds.push(decodeStandardTiming(x[p], x[p + 1]));
      }
    } else if (typeByte === 0x40) {
      ext.di = decodeDiExtension(x);
    } else if (typeByte === 0x70) {
      Object.assign(ext, decodeDisplayId(x));
    }
    model.extensions.push(ext);
  }

  /* Upstream preparse accumulates every VDB SVD byte of every CTA
     extension into one global list (cta.preparsed_svds[0]);
     print_vic_index() — capability maps, HDMI 3D metadata — indexes it. */
  model.ctaSvdAll = [];
  for (const ext of model.extensions) {
    if (ext.typeByte !== 0x02 || !ext.blocks) continue;
    for (const blk of ext.blocks) {
      if (blk.type === 'vdb' && blk.svdRaw) model.ctaSvdAll.push(...blk.svdRaw);
    }
  }

  return model;
}

/* ------------------------------ exports ------------------------------ */

const api = {
  HEADER, PAGE,
  blockChecksum, fixChecksums, sumRange,
  decodeManufacturer, encodeManufacturer,
  vicMode, vicName, decodeSvd, encodeSvd,
  decodeStandardTiming, encodeStandardTiming, ASPECTS, AUDIO_RATES,
  decodeDetailedTiming, encodeDetailedTiming, SYNC_TYPES, STEREO_MODES,
  decodeDescriptor, DESC_TYPES, extractText,
  decodeCtaBlock, decodeAudioEntry, decodeHdmiVsdb, decodeHfScdb, CTA_BLOCK_NAMES,
  decodeDisplayId, DID_BLOCK_NAMES, EXT_NAMES, decodeDiExtension,
  parseEdid, pq2nits,
};

if (typeof module !== 'undefined' && module.exports) module.exports = api;
global.EdidLib = api;

})(typeof window !== 'undefined' ? window : globalThis);
