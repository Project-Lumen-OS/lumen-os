// SPDX-License-Identifier: MIT
// Ported from edid-decode (v4l-utils, https://git.linuxtv.org/v4l-utils.git/tree/utils/edid-decode):
// Copyright 2006-2012 Red Hat, Inc.; Copyright 2018-2024 Cisco Systems, Inc. and/or its affiliates.
// MIT licence: apps/modules/edid-info/assets/licenses/edid-decode.txt. JavaScript port: HDMI Edid Center 2.1.0a by Avalones.
/*
 * edid-text.js — edid-decode-style text report for EDID binaries.
 *
 * Dual module: the browser loads it from index.html (after js/edid.js) and
 * gets window.EDID_TEXT = { report, OPTS }; the tools/edid-text.js CLI runs
 * it under Node. Decodes with js/edid.js (the same core the HDMI Edid Center app
 * uses) and renders a report in the format of edid-decode, matched
 * line-for-line against edid-decode's own reports.
 *
 * CLI usage (via tools/edid-text.js):
 *   node tools/edid-text.js FILE.bin [FILE2.bin ...]     report(s) to stdout
 *   node tools/edid-text.js --dir DIR [--out OUTDIR]     every .bin under DIR
 *                                                        (recursive), each as
 *                                                        <name>-decode.txt
 *   --imax                                                add a "Supports IMAX
 *                                                        Enhanced (HDFury
 *                                                        convention)" line to
 *                                                        DTS-HD audio entries
 *   --native-dtds                                         print "Native DTDs: N"
 *                                                        (newer edid-decode
 *                                                        wording)
 *
 *
 * Deliberate deviations from edid-decode (kept minimal on purpose):
 *  - First line reads "HDMI Edid Center (hex):" instead of "edid-decode (hex):",
 *    and there is no trailing "edid-decode SHA" line.
 *  - No Warnings/Failures/"EDID conformity" sections: those come from
 *    edid-decode's lint engine, which is out of scope here.
 *  - VIC timing lines in the summary sections (preferred/native lists, 3D
 *    capability lists) show the main timing line only; edid-decode also
 *    prints Hfront/Vfront porch detail lines there (including the "+0.5
 *    Odd/Even Field" interlaced quirk). DTD lines are complete (they carry
 *    their own blanking). The VIC timing lines themselves are exact: they
 *    are computed from edid-decode's internal CTA mode tables, embedded in
 *    js/edid-tables-gen.js (generated from edid-decode's sources).
 *  - Standard timings match edid-decode's DMT table first (find_std_id), so
 *    DMT-backed entries print as "DMT 0xNN" with the exact DMT timings;
 *    non-DMT entries fall back to the calc_gtf_mode() algorithm (GTF), except
 *    EDID 1.0/1.1, which predates GTF and prints an "Unknown :" line instead
 *    (print_standard_timing's else branch). DTD numbering runs through one
 *    continuous counter across the base block and every CTA extension
 *    (edid-decode's base.dtd_cnt). EDID 1.4 files do not get the extra CVT
 *    line.
 *  - CTA byte 3 prints as "Native detailed modes: N" (the wording of the
 *    edid-decode builds that produced the sample set); pass --native-dtds
 *    for the newer build's "Native DTDs: N" wording.
 *  - Known-dummy serial numbers are printed as-is (no lint warnings).
 *  - Non-CTA extension blocks (DisplayID, Block Map, ...) print a heading
 *    and the checksum only; unknown extension tags (0x00 included) print
 *    the heading, a full hex dump of the block and the checksum, like
 *    edid-decode does.
 */
(function (root) {
'use strict';

const isNode = typeof require === 'function' && typeof module !== 'undefined';
const E = isNode ? require('./edid.js') : root.EdidLib;
const tables = isNode ? require('./edid-tables-gen.js') : root.EDID_TABLES_GEN;
const { DMT_TABLE, DMT_BY_ID, EST12, EDE_VIC } = tables;
const T = root.EDID_TABLES;
const fs = isNode ? require('fs') : null;
const path = isNode ? require('path') : null;

const OPTS = { imax: false, nativeDtds: false };

/* ============================== formatting ============================== */

const hx2 = (v) => v.toString(16).padStart(2, '0');

/* edid-decode prints chromaticity values truncated to 4 decimals
   (0.13769... -> "0.1376"), unlike JS toFixed() which rounds. */
const c4 = (v) => (Math.floor(v * 10000 + 1e-9) / 10000).toFixed(4);

/* C printf("%.*f") semantics: correct rounding of the binary double with
   ties-to-even (JS toFixed() breaks ties away from zero, e.g. 65.3125 ->
   "65.313" instead of C's "65.312"). Computes value * 10^digits exactly
   via the double's mantissa/exponent, then rounds half-to-even. */
function fmtC(x, digits) {
  /* C printf() spellings for non-finite doubles: inf / -inf / nan
     (edid-decode prints "inf Hz" for a zero-total degenerate DTD). */
  if (x === Infinity) return 'inf';
  if (x === -Infinity) return '-inf';
  if (Number.isNaN(x)) return 'nan';
  const neg = x < 0;
  const ax = Math.abs(x);
  if (ax === 0) return (neg ? '-' : '') + (0).toFixed(digits);
  const dv = new DataView(new ArrayBuffer(8));
  dv.setFloat64(0, ax);
  const bits = dv.getBigUint64(0);
  const exp = Number((bits >> 52n) & 0x7ffn);
  /* ax = m * 2^e exactly */
  const m = exp === 0 ? bits & 0xfffffffffffffn
    : (bits & 0xfffffffffffffn) | (1n << 52n);
  const e = exp === 0 ? -1074 : exp - 1075;
  /* ax * 10^digits = m * 5^digits * 2^(digits + e) */
  const num = m * (5n ** BigInt(digits));
  const p = digits + e;
  let n;
  if (p >= 0) {
    n = num << BigInt(p); // exact integer; no tie possible
  } else {
    const den = 1n << BigInt(-p);
    const q = num / den, r = num % den;
    if (2n * r > den) n = q + 1n;
    else if (2n * r < den) n = q;
    else n = (q % 2n === 0n) ? q : q + 1n; // tie: round to even
  }
  const s = n.toString().padStart(digits + 1, '0');
  const ip = s.slice(0, s.length - digits);
  const fp = digits ? '.' + s.slice(s.length - digits) : '';
  return (neg ? '-' : '') + ip + fp;
}

function gcd(a, b) { while (b) { const t = a % b; a = b; b = t; } return a || 1; }
/* edid-decode's calc_ratio(): gcd-reduce, then snap 8:5 to 16:10. */
function ratioOf(h, v) {
  const g = gcd(h, v);
  let hr = h / g, vr = v / g;
  if (hr === 8 && vr === 5) { hr = 16; vr = 10; }
  return [hr, vr];
}
/* edid-decode's hex_block(): `step` bytes per line, hex + optional ASCII art. */
function hexBlockLines(prefix, bytes, showAscii, step) {
  const st = step || 16;
  const out = [];
  for (let i = 0; i < bytes.length; i += st) {
    const chunk = bytes.slice(i, i + st);
    /* Pad every line to `step` slots of "XX " (missing slots = 3 spaces) so
       the ASCII column stays aligned on partial lines (corpus: the tail line
       of 034AB2DA46B2's Apple blocks). */
    let hex = '';
    for (let j = 0; j < st; j++) hex += (j < chunk.length ? hx2(chunk[j]) + ' ' : '   ');
    if (!showAscii) { out.push(prefix + hex); continue; }
    const ascii = chunk.map((v) => (v >= 0x20 && v <= 0x7e ? String.fromCharCode(v) : '.')).join('');
    out.push(`${prefix}${hex}'${ascii}'`);
  }
  return out;
}
/* Inline 16-byte hex + ASCII art (edid-decode's hex_block(" ", x + 2, 16)). */
function inlineHexBlock(bytes) {
  const hex = bytes.map(hx2).join(' ');
  const ascii = bytes.map((v) => (v >= 0x20 && v <= 0x7e ? String.fromCharCode(v) : '.')).join('');
  return ` ${hex} '${ascii}'`;
}

function ouiStr(oui) {
  return [hx2((oui >> 16) & 0xff), hx2((oui >> 8) & 0xff), hx2(oui & 0xff)]
    .join('-').toUpperCase();
}

/* 16 bytes per line, one blank line between 128-byte blocks. */
function hexDump(bytes) {
  const lines = [];
  for (let off = 0; off < bytes.length; off += 128) {
    if (off > 0) lines.push('');
    const end = Math.min(off + 128, bytes.length);
    for (let i = off; i < end; i += 16) {
      const row = [];
      for (let j = 0; j < 16; j++) row.push(i + j < end ? hx2(bytes[i + j]) : '  ');
      lines.push(row.join(' '));
    }
  }
  return lines.join('\n');
}

/* Mirrors edid-decode print_timings():
   "%s%s: %5ux%-5s %10.6f Hz %3u:%-3u %8.3f kHz %13.6f MHz%s\n" */
function timingLine(prefix, type, hact, vactStr, refresh, hr, vr, horKhz, mhz, suffix) {
  return prefix + type + ': '
    + String(hact).padStart(5) + 'x' + String(vactStr).padEnd(5) + ' '
    + fmtC(refresh, 6).padStart(10) + ' Hz '
    + String(hr).padStart(3) + ':' + String(vr).padEnd(3) + ' '
    + fmtC(horKhz, 3).padStart(8) + ' kHz '
    + fmtC(mhz, 6).padStart(13) + ' MHz'
    + (suffix ? ' (' + suffix + ')' : '');
}

/* GTF blanking — port of upstream calc-gtf-cvt.cpp calc_gtf_mode()
   (gtf_ip_vert_freq path, margins_rqd = false, defaults C=40 M=600 K=128 J=20). */
function calcGtfMode(hPixels, vLines, refresh, interlaced) {
  const CELL_GRAN = 8.0, GTF_MIN_PORCH = 1.0, GTF_V_SYNC_RQD = 3.0;
  const GTF_H_SYNC_PERC = 8.0, GTF_MIN_VSYNC_BP = 550.0;
  const C_PRIME = ((40 - 20) * 128 / 256.0) + 20;   // = 30
  const M_PRIME = 128 / 256.0 * 600;                // = 300
  const hPixelsRnd = Math.round(hPixels / CELL_GRAN) * CELL_GRAN;
  const vLinesRnd = interlaced ? Math.round(vLines / 2.0) : vLines;
  const interlace = interlaced ? 0.5 : 0;
  const vFieldRate = interlaced ? refresh * 2 : refresh;
  const hPeriodEst = ((1.0 / vFieldRate) - GTF_MIN_VSYNC_BP / 1e6)
    / (vLinesRnd + GTF_MIN_PORCH + interlace) * 1e6;
  const vSyncBp = Math.round(GTF_MIN_VSYNC_BP / hPeriodEst);
  const totalV = vLinesRnd + vSyncBp + interlace + GTF_MIN_PORCH;
  const vFieldEst = 1.0 / hPeriodEst / totalV * 1e6;
  const hPeriod = hPeriodEst / (vFieldRate / vFieldEst);
  const duty = C_PRIME - (M_PRIME * hPeriod / 1000.0);
  const hBlank = Math.round(hPixelsRnd * duty / (100.0 - duty) / (2 * CELL_GRAN)) * 2 * CELL_GRAN;
  const totalPixels = hPixelsRnd + hBlank;
  const pixelFreq = totalPixels / hPeriod;                    // MHz
  const hSync = Math.round(GTF_H_SYNC_PERC / 100.0 * totalPixels / CELL_GRAN) * CELL_GRAN;
  const hfp = hBlank / 2.0 - hSync;
  const hbp = hfp + hSync;
  const vfp = GTF_MIN_PORCH, vsync = GTF_V_SYNC_RQD, vbp = vSyncBp - GTF_V_SYNC_RQD;
  const pixclkKhz = Math.round(1000.0 * pixelFreq);
  const htotal = hPixelsRnd + hfp + hSync + hbp;
  const vtotal = vLines + vfp + vsync + vbp + (interlaced ? 0.5 : 0);
  return {
    hact: hPixelsRnd, vact: vLines,
    refresh: pixclkKhz * 1000.0 / (htotal * vtotal),
    horKhz: pixclkKhz / htotal,
    mhz: pixclkKhz / 1000.0,
  };
}

/* ---- CVT timing math ---- */

/* Port of upstream calc-gtf-cvt.cpp calc_cvt_mode(). CVT 3-byte codes and
   VTB-EXT blocks only reach the RB_NONE (0) and RB_CVT_V1 (1) paths; the
   RB v2/v3 clamps are kept for completeness. Returns raw timing fields
   (hfp/hsync/hbp/vfp/vsync/vbp/pixclkKhz/borders/polarities). */
const RB_ALT = 0x80;
const RB_NONE = 0;
const RB_CVT_V1 = 1;
const RB_CVT_V2 = 2;
const RB_CVT_V3 = 3;
const CVT_MIN_VSYNC_BP = 550.0;
const CVT_MIN_V_PORCH = 3;
const CVT_MIN_V_BPORCH = 7;
const CVT_FIXED_V_BPORCH = 6;
const CVT_C_PRIME = 30.0;
const CVT_M_PRIME = 300.0;
const CVT_RB_MIN_VBLANK = 460.0;
const CVT_RB_ALT_MIN_VBLANK = 300.0;

function calcCvtMode(hPixels, vLines, ipFreqRqd, rb, intRqd, marginsRqd,
                     alt, rbHBlank, rbVBlank) {
  const CELL_GRAN = 8.0;
  const MARGIN_PERC = 1.8;
  const t = { hact: hPixels, vact: vLines, interlaced: !!intRqd };

  if (rb === RB_CVT_V3) {
    if (rbVBlank < CVT_RB_ALT_MIN_VBLANK) rbVBlank = CVT_RB_ALT_MIN_VBLANK;
    else if (rbVBlank > CVT_RB_ALT_MIN_VBLANK + 140 && rbVBlank < CVT_RB_MIN_VBLANK)
      rbVBlank = CVT_RB_MIN_VBLANK;
    else if (rbVBlank > CVT_RB_MIN_VBLANK + 460) rbVBlank = CVT_RB_MIN_VBLANK + 460;
  }

  const cellGran = rb === RB_CVT_V2 ? 1 : CELL_GRAN;
  const hPixelsRnd = Math.floor(hPixels / cellGran) * cellGran;
  const vLinesRnd = intRqd ? Math.floor(vLines / 2.0) : vLines;
  const horMargin = marginsRqd
    ? Math.floor((hPixelsRnd * MARGIN_PERC / 100.0) / cellGran) * cellGran : 0;
  const vertMargin = marginsRqd ? Math.floor(MARGIN_PERC / 100.0 * vLinesRnd) : 0;
  const interlace = intRqd ? 0.5 : 0;
  const totalActivePixels = hPixelsRnd + horMargin * 2;
  const vFieldRateRqd = intRqd ? ipFreqRqd * 2 : ipFreqRqd;
  const clockStep = rb >= RB_CVT_V2 ? 0.001 : 0.25;
  let hBlank = (rb === RB_CVT_V1 || (rb === RB_CVT_V3 && alt)) ? 160 : 80;
  const rbVFporch = rb === RB_CVT_V1 ? 3 : 1;
  const refreshMultiplier = (rb === RB_CVT_V2 && alt) ? 1000.0 / 1001.0 : 1;
  const rbMinVblank = rb === RB_CVT_V3 ? rbVBlank : CVT_RB_MIN_VBLANK;
  let hSync = 32;

  let vSync, pixelFreq, vBlank, vSyncBp;

  if (rb === RB_CVT_V3 && rbHBlank) {
    hBlank = rbHBlank & ~7;
    if (hBlank < 80) hBlank = 80;
    else if (hBlank > 200) hBlank = 200;
  }

  /* VSync width is determined from the aspect ratio */
  if ((t.vact * 4 / 3) === t.hact) vSync = 4;
  else if ((t.vact * 16 / 9) === t.hact) vSync = 5;
  else if ((t.vact * 16 / 10) === t.hact) vSync = 6;
  else if (!(t.vact % 4) && ((t.vact * 5 / 4) === t.hact)) vSync = 7;
  else if ((t.vact * 15 / 9) === t.hact) vSync = 7;
  else vSync = 10;

  if (rb >= RB_CVT_V2) vSync = 8;

  if (rb === RB_NONE) {
    const hPeriodEst = ((1.0 / vFieldRateRqd) - CVT_MIN_VSYNC_BP / 1000000.0) /
      (vLinesRnd + vertMargin * 2 + CVT_MIN_V_PORCH + interlace) * 1000000.0;
    vSyncBp = Math.floor(CVT_MIN_VSYNC_BP / hPeriodEst) + 1;
    if (vSyncBp < vSync + CVT_MIN_V_BPORCH) vSyncBp = vSync + CVT_MIN_V_BPORCH;
    vBlank = vSyncBp + CVT_MIN_V_PORCH;
    let idealDutyCycle = CVT_C_PRIME - (CVT_M_PRIME * hPeriodEst / 1000.0);
    if (idealDutyCycle < 20) idealDutyCycle = 20;
    hBlank = Math.floor(totalActivePixels * idealDutyCycle /
      (100.0 - idealDutyCycle) / (2 * CELL_GRAN)) * 2 * CELL_GRAN;
    const totalPixels = totalActivePixels + hBlank;
    hSync = Math.floor(totalPixels * 0.08 / CELL_GRAN) * CELL_GRAN;
    pixelFreq = Math.floor((totalPixels / hPeriodEst) / clockStep) * clockStep;
  } else {
    const hPeriodEst = ((1000000.0 / vFieldRateRqd) - rbMinVblank) /
      (vLinesRnd + vertMargin * 2);
    const vbiLines = Math.floor(rbMinVblank / hPeriodEst) + 1;
    const rbVBporch = rb === RB_CVT_V1 ? CVT_MIN_V_BPORCH : CVT_FIXED_V_BPORCH;
    const rbMinVbi = rbVFporch + vSync + rbVBporch;
    vBlank = vbiLines < rbMinVbi ? rbMinVbi : vbiLines;
    const totalVLines = vBlank + vLinesRnd + vertMargin * 2 + interlace;
    if (rb === RB_CVT_V1) vSyncBp = vBlank - rbVFporch;
    else vSyncBp = vSync + rbVBporch;
    const totalPixels = hBlank + totalActivePixels;
    const freq = vFieldRateRqd * totalVLines * totalPixels * refreshMultiplier;
    pixelFreq = rb === RB_CVT_V3
      ? Math.ceil((freq / 1000000.0) / clockStep) * clockStep
      : Math.floor((freq / 1000000.0) / clockStep) * clockStep;
  }

  t.vbp = vSyncBp - vSync;
  t.vsync = vSync;
  t.vfp = vBlank - t.vbp - t.vsync;
  t.pixclkKhz = Math.round(1000.0 * pixelFreq);
  t.hsync = hSync;
  t.hfp = rb >= RB_CVT_V2 ? 8 : (hBlank / 2.0) - t.hsync;
  t.hbp = hBlank - t.hfp - t.hsync;
  t.hborder = horMargin;
  t.vborder = vertMargin;
  t.rb = rb;
  if (alt && (rb === RB_CVT_V2 || rb === RB_CVT_V3)) t.rb |= RB_ALT;
  t.posPolH = !!t.rb;
  t.posPolV = !t.rb;
  const [hr, vr] = ratioOf(t.hact, t.vact);
  t.hratio = hr;
  t.vratio = vr;
  return t;
}

/* edid_cvt_mode(): compute the timing for one requested refresh into t
   (hact/vact/aspect/rb in), preserving the aspect ratios. */
function edidCvtMode(refresh, t) {
  const hratio = t.hratio, vratio = t.vratio;
  Object.assign(t, calcCvtMode(t.hact, t.vact, refresh, t.rb & ~RB_ALT,
    !!t.interlaced, false, !!(t.rb & RB_ALT), 0, 0));
  t.hratio = hratio;
  t.vratio = vratio;
}

/* CVT 3-byte code entry — detailed_cvt_descriptor()
   (parse-base-block.cpp:418): bytes 0-1 encode vact = ((x0 | ((x1 & 0xf0)
   << 4)) + 1) * 2, bits [1:2] of byte 1 select the aspect (0: 4:3, 4: 16:9,
   8: 16:10, 12: 15:9), and byte 2's bits 0-4 select the supported vertical
   rates (0x10: 50 Hz, 0x08: 60, 0x04: 75, 0x02: 85, 0x01: 60 Hz reduced
   blanking) with bits [5:6] the preferred-rate index (index 1 plus the RB
   bit becomes 4). Each supported rate prints one "CVT:" line via
   print_timings (detailed=false — no porch lines); the preferred rate gets
   the "(preferred vertical rate)" suffix, RB lines "(RB, ...)". Empty
   entries are skipped unless first (the 0xf8 base descriptor passes !i). */
function cvtDescriptorLines(x, first) {
  if (!first && x[0] === 0 && x[1] === 0 && x[2] === 0) return [];
  let vact = (x[0] | ((x[1] & 0xf0) << 4)) + 1;
  vact *= 2;
  const aspect = { 0: [4, 3], 4: [16, 9], 8: [16, 10], 12: [15, 9] }[x[1] & 0x0c] || [4, 3];
  const t = {
    hact: 8 * Math.floor(((vact * aspect[0]) / aspect[1]) / 8),
    vact,
    hratio: aspect[0],
    vratio: aspect[1],
    interlaced: false,
    rb: RB_NONE,
  };
  let preferred = (x[2] & 0x60) >> 5;
  if (preferred === 1 && (x[2] & 0x01)) preferred = 4;
  const L = [];
  const rates = [
    [0x10, 50, RB_NONE, 0],
    [0x08, 60, RB_NONE, 1],
    [0x04, 75, RB_NONE, 2],
    [0x02, 85, RB_NONE, 3],
    [0x01, 60, RB_CVT_V1, 4],
  ];
  for (const [bit, refresh, rb, prefIdx] of rates) {
    if (!(x[2] & bit)) continue;
    const timing = { ...t, rb };
    edidCvtMode(refresh, timing);
    const htotal = timing.hact + timing.hfp + timing.hsync + timing.hbp +
      2 * timing.hborder;
    const vtotal = timing.vact + timing.vfp + timing.vsync + timing.vbp +
      2 * timing.vborder;
    const parts = [];
    if (timing.rb) parts.push('RB');
    if (preferred === prefIdx) parts.push('preferred vertical rate');
    L.push(timingLine('    ', 'CVT', timing.hact, String(timing.vact),
      timing.pixclkKhz * 1000.0 / (htotal * vtotal),
      timing.hratio, timing.vratio,
      timing.pixclkKhz / htotal, timing.pixclkKhz / 1000.0,
      parts.join(', ')));
  }
  return L;
}

/* edid-decode detailed_timings(): sync type, polarity and flag string from
   the DTD flags byte (x[17]), bits 4-3 selecting the sync scheme:
     0: analog composite, 1: bipolar analog composite — the polarity bits
        are ignored (printed N/N); bits 2-1 select sync-on-green/serrate.
     2: digital composite — H polarity from bit 1, no V polarity printed,
        bit 2 adds "serrate".
     3: separate syncs — H/V polarity from bits 1/2; on SPWG panels bit 0
        marks "DE timing only" (SPWG flag-override not modeled here). */
function dtdSync(d) {
  /* The effective flags byte: SPWG panels read the second DTD's flags from
     the first DTD's byte 17 (decodeDetailedTiming stores the result in
     d.flagsByte); everything else falls back to the slot's own byte 17. */
  const flags = d.flagsByte !== undefined ? d.flagsByte : (d.raw ? d.raw[17] : 0);
  const type = (flags & 0x18) >> 3;
  let flagsStr = '', hpol = false, vpol = false, showVpol = true;
  if (type <= 1) {
    flagsStr = type === 0 ? 'analog composite' : 'bipolar analog composite';
    const sog = (flags & 0x06) >> 1;
    if (sog === 0) flagsStr += ', sync-on-green';
    else if (sog === 2) flagsStr += ', serrate, sync-on-green';
    else if (sog === 3) flagsStr += ', serrate';
  } else if (type === 2) {
    hpol = !!(flags & 0x02);
    showVpol = false;
    flagsStr = 'digital composite';
    if (flags & 0x04) flagsStr += ', serrate';
  } else {
    hpol = !!(flags & 0x02);
    vpol = !!(flags & 0x04);
    /* Separate syncs on an SPWG panel: bit 0 marks DE-only timing
       (parse-base-block.cpp:1088). */
    if (d.hasSpwg && (flags & 0x01)) flagsStr = 'DE timing only';
  }
  /* edid-decode's second flag switch (flags & 0x61, bits 0/5/6): 3D
     field-sequential and interleaved formats, appended after the sync-scheme
     string via add_str (", " separator, or the whole string when still
     empty). */
  const threeD = {
    0x20: 'field sequential L/R',
    0x40: 'field sequential R/L',
    0x21: 'interleaved right even',
    0x41: 'interleaved left even',
    0x60: 'four way interleaved',
    0x61: 'side by side interleaved',
  }[flags & 0x61];
  if (threeD) flagsStr = flagsStr ? flagsStr + ', ' + threeD : threeD;
  return { hpol, vpol, showVpol, flagsStr };
}

/* Hfront/Vfront detail lines for a DTD (print_detailed_timing). Indent =
   strlen(prefix) + 2 + strlen(type) + 6, as in edid-decode. The back
   porches exclude the borders (hbp = blanking - 2*border - sync - front). */
function dtdDetailLines(prefix, type, d) {
  const ind = ' '.repeat(prefix.length + 2 + type.length + 6);
  const hbp = d.hbl - 2 * d.hBorder - d.hso - d.hspw;
  const vbp = d.vbl - 2 * d.vBorder - d.vso - d.vspw;
  const s = dtdSync(d);
  const out = [];
  out.push(ind + 'Hfront ' + String(d.hso).padStart(4)
    + ' Hsync ' + String(d.hspw).padStart(3)
    + ' Hback ' + String(hbp).padStart(4)
    + ' Hpol ' + (s.hpol ? 'P' : 'N')
    + (d.hBorder ? ' Hborder ' + d.hBorder : ''));
  const vLine = ind + 'Vfront ' + String(d.vso).padStart(4)
    + ' Vsync ' + String(d.vspw).padStart(3)
    + ' Vback ' + String(vbp).padStart(4)
    + (s.showVpol ? ' Vpol ' + (s.vpol ? 'P' : 'N') : '')
    + (d.vBorder ? ' Vborder ' + d.vBorder : '');
  if (d.interlaced && !d.evenVtotal) {
    out.push(vLine + ' Vfront +0.5 Odd Field');
    out.push(vLine + ' Vback  +0.5 Even Field');
  } else {
    out.push(vLine + (d.evenVtotal ? ' Both Fields' : ''));
  }
  return out;
}

/* ---- VIC lines ---- */

/* VIC lines are computed from edid-decode's internal CTA mode tables
   (EDE_VIC in edid-tables-gen.js), exactly like print_timings(): the NTSC
   family (VIC 1-15) has non-integer refresh rates that js/data-tables.js
   rounds to 60, so the app table cannot be used for the refresh value. */
function vicInfo(vic) {
  const e = EDE_VIC[vic];
  if (!e) return null;
  const [hact, vact, hr, vr, pixclkKhz, hfp, hsync, hbp, int1, vfp, vsync, vbp, evenVt] = e;
  const htotal = hact + hfp + hsync + hbp;
  const vactF = int1 ? vact / 2 : vact;
  let vtotal = vactF + vfp + vsync + vbp;
  if (evenVt) vtotal = vactF + vfp + vsync + vbp;
  else if (int1) vtotal += 0.5;
  return {
    type: 'VIC' + String(vic).padStart(4),
    hact, vactStr: vact + (int1 ? 'i' : ''),
    interlaced: !!int1,
    vact,
    hr, vr,
    refresh: pixclkKhz * 1000 / (htotal * vtotal),
    horKhz: pixclkKhz / htotal,
    mhz: pixclkKhz / 1000,
  };
}

/* A standard timing whose raw 2-byte ID matches a DMT entry prints the DMT
   timings verbatim (find_std_id -> print_timings), including RB suffixes. */
function dmtTimings(row) {
  const [dmtId, hact, vact, hr, vr, pixclkKhz, rb, int1, hfp, hsync, hbp,
    vfp, vsync, vbp, hborder, vborder, evenVt] = row;
  const htotal = hact + hfp + hsync + hbp + 2 * hborder;
  const vactF = int1 ? vact / 2 : vact;
  let vtotal = vactF + vfp + vsync + vbp + 2 * vborder;
  if (evenVt) vtotal = vactF + vfp + vsync + vbp;
  else if (int1) vtotal += 0.5;
  const rbNames = { 1: 'RB', 2: 'RBv2', 3: 'RBv3', 4: 'RB' };
  return {
    type: 'DMT 0x' + hx2(dmtId),
    hact, vactStr: vact + (int1 ? 'i' : ''),
    hr, vr,
    refresh: pixclkKhz * 1000 / (htotal * vtotal),
    horKhz: pixclkKhz / htotal,
    mhz: pixclkKhz / 1000,
    suffix: rb ? (rbNames[rb] || 'RB') : '',
  };
}

/* Renders ONE standard-timing entry exactly like edid-decode's
   print_standard_timing(): a raw 2-byte ID matching the DMT table prints the
   DMT timings verbatim; otherwise EDID 1.0/1.1 (minor < 2) has no computable
   mode and prints "Unknown : %5ux%-5u %3u.000 Hz %3u:%u", else a GTF line.
   Returns null for the entries print_standard_timing skips (0x0101 and the
   other b1 <= 1 invalid codes). Shared by the base-block "Standard Timings:"
   loop and the 0xfa "Standard Timing Identifications" descriptor. */
function stdTimingLine(st, version, revision, prefix) {
  if (st.empty || st.invalid || st.nonconformant) return null;
  const dmt = DMT_TABLE[(st.b1 << 8) | st.b2];
  if (dmt) {
    const v = dmtTimings(dmt);
    return timingLine(prefix, v.type, v.hact, v.vactStr, v.refresh,
      v.hr, v.vr, v.horKhz, v.mhz, v.suffix);
  }
  if (version === 1 && revision < 2) {
    let hr, vr;
    if (st.aspectCode === 1) { hr = 4; vr = 3; }
    else if (st.aspectCode === 2) { hr = 5; vr = 4; }
    else if (st.aspectCode === 3) { hr = 16; vr = 9; }
    else { hr = 1; vr = 1; }
    return `${prefix}Unknown : ${String(st.x).padStart(5)}x${String(st.y).padEnd(5)} `
      + `${String(st.refresh).padStart(3)}.000 Hz ${String(hr).padStart(3)}:${vr}`;
  }
  const g = calcGtfMode(st.x, st.y, st.refresh, false);
  let [hr, vr] = (st.aspect || '').split(':').map(Number);
  if (!hr) [hr, vr] = ratioOf(st.x, st.y);
  return timingLine(prefix, 'GTF     ', g.hact, String(g.vact), g.refresh,
    hr, vr, g.horKhz, g.mhz, '');
}

function vicLine(prefix, vic, suffix) {
  const v = vicInfo(vic);
  if (!v) return prefix + 'Unknown (VIC' + String(vic).padStart(4) + ')';
  return timingLine(prefix, v.type, v.hact, v.vactStr, v.refresh,
    v.hr, v.vr, v.horKhz, v.mhz, suffix || '');
}

/* established_timings3_dmt_ids (parse-base-block.cpp:282-333): the 44 DMT
   ids of the descriptor 0xf7 bitmap, MSB-first across bytes x[6..11]. */
const ET3_DMT_IDS = [
  0x01, 0x02, 0x03, 0x07, 0x0e, 0x0c, 0x13, 0x15,
  0x16, 0x17, 0x18, 0x19, 0x20, 0x21, 0x23, 0x25,
  0x27, 0x2e, 0x2f, 0x30, 0x31, 0x29, 0x2a, 0x2b,
  0x2c, 0x39, 0x3a, 0x3b, 0x3c, 0x33, 0x34, 0x35,
  0x36, 0x37, 0x3e, 0x3f, 0x41, 0x42, 0x44, 0x45,
  0x46, 0x47, 0x49, 0x4a,
];

/* print_vic_index(): resolve an SVD index against the file-wide preparsed
   SVD list and print its VIC line (parse-cta-block.cpp:775-801). */
function vicIndexLine(prefix, svdAll, idx, suffix) {
  if (!svdAll || idx >= svdAll.length) {
    return prefix + 'SVD Index ' + (idx + 1) + ' is out of range'
      + (suffix ? ' (' + suffix + ')' : '');
  }
  const vic = svdAll[idx];
  const v = vicInfo(vic);
  if (!v) {
    return prefix + 'Unknown (VIC' + String(vic).padStart(4)
      + (suffix ? ', ' + suffix : '') + ')';
  }
  return timingLine(prefix, v.type, v.hact, v.vactStr, v.refresh,
    v.hr, v.vr, v.horKhz, v.mhz, suffix || '');
}

/* ---- DTD line ---- */

function dtdLine(prefix, type, d) {
  const [hr, vr] = ratioOf(d.ha, d.displayVa);
  const refresh = d.refreshExact || d.refresh;
  const vactStr = d.interlaced ? d.displayVa + 'i' : String(d.displayVa);
  /* edid-decode: add_str(s, flags) then the image size, joined with ", " —
     e.g. "(analog composite, serrate, sync-on-green, 338 mm x 271 mm)". */
  const parts = [];
  const s = dtdSync(d);
  if (s.flagsStr) parts.push(s.flagsStr);
  if (d.widthMm || d.heightMm) parts.push(d.widthMm + ' mm x ' + d.heightMm + ' mm');
  /* Full-precision pixclk/htotal like edid-decode's (double) cast — not the
     Hz-rounded model value, which loses the sub-Hz precision printf keeps.
     edid-decode.cpp:644 guards the horizontal frequency: htotal == 0 prints
     0.000 kHz (the refresh rate above it is deliberately unguarded → inf). */
  const htotal = d.ha + d.hbl;
  const horKhz = htotal ? d.pixelClockKhz / htotal : 0;
  return timingLine(prefix, type, d.ha, vactStr, refresh, hr, vr,
    horKhz, d.pixelClockKhz / 1000, parts.join(', '));
}

/* edid-decode's detailed_timings() invalid-DTD branch: a slot whose pixel
 * clock is below 10 MHz (pixclk_khz < 10000) is not a usable timing — it
 * prints "Detailed mode: " followed by the 18-byte hex + ASCII dump and no
 * timing lines (then returns). The caller still counts the slot toward the
 * DTD number, because base.dtd_cnt++ runs before this check. */
function dtdEntryLines(prefix, dtdNo, d, totalDtds) {
  if (d.pixelClockKhz < 10000) {
    const hex = d.raw.map(hx2).join(' ');
    const ascii = d.raw.map((v) => (v >= 0x20 && v <= 0x7e ? String.fromCharCode(v) : '.')).join('');
    return [`${prefix}Detailed mode: ${hex} '${ascii}'`];
  }
  /* edid-decode dtd_type() (edid-decode.cpp:395): the number is right-aligned
     to the digit width of cta.preparsed_total_dtds — the total detailed-timing
     slots in the base block plus every CTA extension, preparsed before any
     printing. A 10+ DTD EDID therefore prints "DTD  1:" … "DTD 10:". The
     porch indent in dtdDetailLines follows type.length automatically.
     dtdNo may also be a pre-built type string — VTB-EXT blocks print
     unnumbered "DTD:" entries. */
  const type = typeof dtdNo === 'string' ? dtdNo
    : 'DTD ' + String(dtdNo).padStart(String(totalDtds || dtdNo).length);
  const lines = [dtdLine(prefix, type, d), ...dtdDetailLines(prefix, type, d)];
  /* SPWG Module Revision (parse-base-block.cpp:1158): printed after the
     second DTD's porch lines when the base block is an SPWG panel. */
  if (d.spwgModuleRev !== undefined) {
    lines.push(prefix + 'SPWG Module Revision: ' + d.spwgModuleRev);
  }
  /* edid-decode print_timings() returns ok=false when any video-timing
     component is zero (hact, hbl, hfp, hsync, vact, vbl, vfp-unless-interlaced
     or even-vtotal, vsync — edid-decode.cpp:657). detailed_timings then dumps
     the raw 18 bytes via hex_block at prefix + 15 spaces, right after the
     porch lines (the ok=true block_hex_dump path is not emitted by the
     reference builds we compare against). */
  if (!d.ha || !d.hbl || !d.hso || !d.hspw || !d.displayVa || !d.vbl ||
      (!d.vso && !d.interlaced && !d.evenVtotal) || !d.vspw) {
    const hex = d.raw.map(hx2).join(' ');
    const ascii = d.raw.map((v) => (v >= 0x20 && v <= 0x7e ? String.fromCharCode(v) : '.')).join('');
    lines.push(`${prefix}${' '.repeat(15)}${hex} '${ascii}'`);
  }
  return lines;
}

/* One monitor-descriptor entry, rendered exactly like the base block's
   descriptor loop: text strings, range limits (GTF/Bare/Secondary/CVT),
   dummy, empty, established III, standard timing identifications (0xfa),
   color management (0xf9), and the default manufacturer-specified/unknown
   case with inline hex + ASCII. Detailed timings are handled separately by
   dtdEntryLines. Also used for the CTA extension's descriptor region
   (edid-decode detailed_block(), parse-base-block.cpp:1215). */
function monitorDescriptorLines(d, model) {
  const L = [];
  if (d.kind === 'spwg3') {
    /* SPWG Descriptor #3 (parse-base-block.cpp:1370): five-byte PC maker
       part number, supplier EEDID revision and manufacturer part number. */
    L.push('    SPWG Descriptor #3:');
    L.push(`      SPWG PC Maker P/N: '${d.pcMakerPn}'`);
    L.push(`      SPWG LCD Supplier EEDID Revision: ${d.eedidRevision}`);
    L.push(`      SPWG Manufacturer P/N: '${d.mfrPn}'`);
  } else if (d.kind === 'spwg4') {
    /* SPWG Descriptor #4 (parse-base-block.cpp:1380): SMBUS values, LVDS
       channel count and panel self-test presence. */
    L.push('    SPWG Descriptor #4:');
    L.push('      SMBUS Values: ' + d.smbus.map((v) => '0x' + hx2(v)).join(' '));
    L.push(`      LVDS Channels: ${d.lvdsChannels}`);
    L.push('      Panel Self Test ' + (d.selfTest ? '' : 'Not ') + 'Present');
  } else if (d.kind === 'text') {
    const label = d.tag === 0xfc ? 'Display Product Name'
      : d.tag === 0xff ? 'Display Product Serial Number' : 'Alphanumeric Data String';
    L.push(`    ${label}: '${d.text}'`);
  } else if (d.kind === 'rangeLimits') {
    /* Range-class names follow the reference artifact build, which labels
       class 0x01 "Bare Limits" (ref-src says "Range Limits Only" — a known
       build divergence; the artifact is ground truth). */
    const rcNames = { 0: 'GTF', 1: 'Bare Limits', 2: 'Secondary GTF', 4: 'CVT' };
    const rc = rcNames[d.rangeClassCode] || `Unknown (0x${hx2(d.rangeClassCode)})`;
    L.push('    Display Range Limits:');
    let s = `      Monitor ranges (${rc}): ${d.vMin}-${d.vMax} Hz V, ${d.hMin}-${d.hMax} kHz H`;
    if (d.maxDotClockMhz) s += `, max dotclock ${d.maxDotClockMhz} MHz`;
    L.push(s);
    /* Secondary GTF curve (range class 0x02): printed when bytes 12-17
       are non-zero (edid-decode: "Zeroed Secondary Curve Block" otherwise,
       which prints nothing here since lint output is omitted). */
    if (d.rangeClassCode === 2 && d.raw && d.raw.slice(12, 18).some((v) => v !== 0)) {
      L.push('      GTF Secondary Curve Block:');
      L.push(`        Start frequency: ${d.raw[12] * 2} kHz`);
      L.push(`        C: ${(d.raw[13] / 2).toFixed(1)}%`);
      L.push(`        M: ${((d.raw[15] << 8) | d.raw[14])}%/kHz`);
      L.push(`        K: ${d.raw[16]}`);
      L.push(`        J: ${(d.raw[17] / 2).toFixed(1)}%`);
    }
    /* CVT range-limits sub-block (range class 0x04). Mirrors edid-decode's
       detailed_display_range_limits() CVT branch (parse-base-block.cpp:794).
       warn()/fail() lint lines are omitted by cmp-batch normalization, so only
       the informational lines are rendered here. */
    if (d.rangeClassCode === 4 && d.raw) {
      const r = d.raw;
      L.push(`      CVT version ${(r[11] & 0xf0) >> 4}.${r[11] & 0x0f}`);
      if (r[12] & 0xfc) {
        const rawOffset = (r[12] & 0xfc) >> 2;
        L.push(`      Real max dotclock: ${((r[9] * 10) - (rawOffset * 0.25)).toFixed(2)} MHz`);
      }
      const maxHPixels = (((r[12] & 0x03) << 8) | r[13]) * 8;
      if (maxHPixels) L.push(`      Max active pixels per line: ${maxHPixels}`);
      L.push('      Supported aspect ratios:' +
        (r[14] & 0x80 ? ' 4:3' : '') + (r[14] & 0x40 ? ' 16:9' : '') +
        (r[14] & 0x20 ? ' 16:10' : '') + (r[14] & 0x10 ? ' 5:4' : '') +
        (r[14] & 0x08 ? ' 15:9' : ''));
      const paCode = (r[15] & 0xe0) >> 5;
      const paNames = ['4:3', '16:9', '16:10', '5:4', '15:9'];
      const paStr = paNames[paCode] || ('Unknown (0x' + paCode.toString(16).padStart(2, '0') + ')');
      L.push(`      Preferred aspect ratio: ${paStr}`);
      if (r[15] & 0x08) L.push('      Supports CVT standard blanking');
      if (r[15] & 0x10) L.push('      Supports CVT reduced blanking');
      if (r[16] & 0xf0) {
        L.push('      Supported display scaling:');
        if (r[16] & 0x80) L.push('        Horizontal shrink');
        if (r[16] & 0x40) L.push('        Horizontal stretch');
        if (r[16] & 0x20) L.push('        Vertical shrink');
        if (r[16] & 0x10) L.push('        Vertical stretch');
      }
      if (r[17]) L.push(`      Preferred vertical refresh: ${r[17]} Hz`);
    }
  } else if (d.kind === 'dummy') {
    L.push('    Dummy Descriptor:');
  } else if (d.kind === 'empty') {
    L.push('    Empty Descriptor');
  } else if (d.kind === 'established3') {
    /* edid-decode case 0xf7 (parse-base-block.cpp:1267-1281): the name —
       block_hex_dump is a no-op in this build — then one timing line per
       set bit of the 44-entry DMT bitmap (bytes x[6..11], MSB-first). */
    L.push('    Established timings III:');
    for (let i = 0; i < 44; i++) {
      if (!d.bits[i]) continue;
      const row = DMT_BY_ID[ET3_DMT_IDS[i]];
      if (!row) continue;
      const v = dmtTimings(row);
      L.push(timingLine('      ', 'DMT 0x' + hx2(ET3_DMT_IDS[i]), v.hact,
        v.vactStr, v.refresh, v.hr, v.vr, v.horKhz, v.mhz, v.suffix));
    }
  } else if (d.kind === 'moreStandardTimings') {
    /* edid-decode case 0xfa (parse-base-block.cpp:1307). The current source
       also block_hex_dumps the descriptor, but the build that produced the
       EDID-master reports did not — intentionally omitted to keep report
       comparison clean. Timing entries render via stdTimingLine, the same
       helper the base block uses. */
    L.push('    Standard Timing Identifications:');
    for (const st of d.timings) {
      const line = stdTimingLine(st, model.version, model.revision, '      ');
      if (line !== null) L.push(line);
    }
  } else if (d.kind === 'colorMgmt') {
    /* edid-decode case 0xf9 (parse-base-block.cpp:1295). The current source
       also block_hex_dumps the descriptor, but the build that produced the
       EDID-master reports did not — intentionally omitted. Label column is
       8 chars wide so the colons align; values are signed 16-bit / 100. */
    L.push('    Display Color Management Data:');
    L.push(`      Version : ${d.version}`);
    L.push(`      Red a3  : ${d.redA3.toFixed(2)}`);
    L.push(`      Red a2  : ${d.redA2.toFixed(2)}`);
    L.push(`      Green a3: ${d.greenA3.toFixed(2)}`);
    L.push(`      Green a2: ${d.greenA2.toFixed(2)}`);
    L.push(`      Blue a3 : ${d.blueA3.toFixed(2)}`);
    L.push(`      Blue a2 : ${d.blueA2.toFixed(2)}`);
  } else {
    /* edid-decode's default case for monitor descriptors: type byte
       <= 0x0f is "Manufacturer-Specified", anything else is "Unknown" —
       printed as one line with the 16 data bytes + ASCII art. Exception:
       type 0x0e is the EPI Descriptor (ref-src parse-base-block.cpp:1252-1255
       dispatches it to detailed_epi() before the default; corpus
       CGT0008/FF8D84072F57). block_hex_dump is a no-op in the corpus build,
       so no hex dump follows the name; fail() lines are masked. */
    const tag = d.tag !== undefined ? d.tag : d.raw[3];
    if (tag === 0x0e) {
      const x = d.raw;
      L.push('    EPI Descriptor:');
      let v = x[5] & 0x07;
      L.push(`      Bits per pixel: ${18 + v * 6}`);
      v = (x[5] & 0x18) >> 3;
      L.push(`      Pixels per clock: ${1 << v}`);
      v = (x[5] & 0x60) >> 5;
      L.push(`      Data color mapping: ${v ? 'non-' : ''}conventional`);
      v = x[6] & 0x0f;
      const EPI_IF = ['LVDS TFT', 'monoSTN 4/8 Bit', 'colorSTN 8/16 Bit',
        '18 Bit TFT', '24 Bit TFT', 'TMDS'];
      L.push(`      Interface type: ${v < EPI_IF.length ? EPI_IF[v] : `Unknown (0x${hx2(v)})`}`);
      L.push(`      DE polarity: DE ${x[6] & 0x10 ? 'low' : 'high'} active`);
      L.push(`      FPSCLK polarity: FPSCLK ${x[6] & 0x20 ? '' : 'not '}inverted`);
      L.push(`      Vertical display mode: ${x[7] & 0x01 ? 'Up/Down reverse mode' : 'normal'}`);
      L.push(`      Horizontal display mode: ${x[7] & 0x02 ? 'Left/Right reverse mode' : 'normal'}`);
      const epiDelay = (byte, mask, shift) => {
        const val = shift === undefined ? (byte & mask) : ((byte & mask) >> shift);
        return val ? `${val * 10} ms` : 'VGA controller default';
      };
      L.push(`      Total power on sequencing delay: ${epiDelay(x[8], 0x0f)}`);
      L.push(`      Total power off sequencing delay: ${epiDelay(x[8], 0xf0, 4)}`);
      L.push(`      Contrast power on sequencing delay: ${epiDelay(x[9], 0x0f)}`);
      L.push(`      Contrast power off sequencing delay: ${epiDelay(x[9], 0xf0, 4)}`);
      let s = (x[10] & 0x80) ? '' : ' (ignored)';
      L.push(`      Backlight brightness control: ${x[10] & 0x2f} steps${s}`);
      L.push(`      Backlight enable at boot: ${x[10] & 0x40 ? 'off' : 'on'}${s}`);
      L.push(`      Backlight control enable: ${x[10] & 0x80 ? 'enabled' : 'disabled'}`);
      s = (x[11] & 0x80) ? '' : ' (ignored)';
      L.push(`      Contrast voltable control: ${x[11] & 0x2f} steps${s}`);
      L.push(`      Contrast control enable: ${x[11] & 0x80 ? 'enabled' : 'disabled'}`);
      L.push(`      EPI Version: ${(x[17] & 0xf0) >> 4}.${x[17] & 0x0f}`);
    } else {
      const kind = tag <= 0x0f ? 'Manufacturer-Specified' : 'Unknown';
      L.push(`    ${kind} Display Descriptor (0x${hx2(tag)}):` +
        inlineHexBlock(d.raw.slice(2, 18)));
    }
  }
  return L;
}

/* ============================== base block ============================== */

function baseBlockLines(model, totalDtds) {
  const b = model.bytes;
  const L = [];
  const isEdid14 = model.version === 1 && model.revision >= 4;
  L.push('Block 0, Base EDID:');
  L.push(`  EDID Structure Version & Revision: ${model.version}.${model.revision}`);
  L.push('  Vendor & Product Identification:');
  L.push(`    Manufacturer: ${model.ident.manuf}`);
  L.push(`    Model: ${model.ident.productCode}`);
  /* edid-decode only prints the serial number when it is non-zero. */
  if (model.ident.serial !== 0) {
    /* edid-decode: printf("    Serial Number: %u (0x%08x)\n", sn, sn) */
    L.push(`    Serial Number: ${model.ident.serial} (0x${model.ident.serial.toString(16).padStart(8, '0')})`);
  }
  const wk = model.ident.week, yr = model.ident.year;
  if (wk === 0xff) L.push(`    Model year: ${yr}`);
  else if (wk) L.push(`    Made in: week ${wk} of ${yr}`);
  else L.push(`    Made in: ${yr}`);

  L.push('  Basic Display Parameters & Features:');
  const inp = model.input;
  if (inp.digital) {
    L.push('    Digital display');
    if (isEdid14) {
      const depth = inp.depthByte;
      if (depth === 0x00) L.push('    Color depth is undefined');
      else if (depth !== 0x70) L.push(`    Bits per primary color channel: ${inp.bitsPerChannel}`);
      const ifaces = ['Digital interface is not defined', 'DVI interface', 'HDMI-a interface',
        'HDMI-b interface', 'MDDI interface', 'DisplayPort interface'];
      L.push('    ' + (ifaces[inp.interface] || `Unknown interface: 0x${hx2(inp.interface)}`));
    } else if (model.revision >= 2) {
      /* edid-decode parse_base_block(): for EDID 1.2/1.3 digital displays,
         bit 0 of the input byte is "DFP 1.x compatible TMDS". */
      if (b[0x14] & 0x01) L.push('    DFP 1.x compatible TMDS');
    }
  } else {
    const volts = ['0.700 : 0.300 : 1.000 V p-p', '0.714 : 0.286 : 1.000 V p-p',
      '1.000 : 0.400 : 1.400 V p-p', '0.700 : 0.000 : 0.700 V p-p'];
    L.push('    Analog display');
    L.push(`    Signal Level Standard: ${volts[inp.voltage]}`);
    L.push(inp.blankToBlack ? '    Blank-to-black setup/pedestal' : '    Blank level equals black level');
    const sync = b[0x14] & 0x0f;
    if (sync) {
      L.push('    Sync:' + (sync & 8 ? ' Separate' : '') + (sync & 4 ? ' Composite' : '')
        + (sync & 2 ? ' SyncOnGreen' : '') + (sync & 1 ? ' Serration' : ''));
    }
  }
  if (model.display.maxImageH && model.display.maxImageV) {
    L.push(`    Maximum image size: ${model.display.maxImageH} cm x ${model.display.maxImageV} cm`);
  } else if (isEdid14 && (model.display.maxImageH || model.display.maxImageV)) {
    if (model.display.maxImageH) {
      L.push(`    Aspect ratio: ${((model.display.maxImageH + 99) / 100).toFixed(2)} (landscape)`);
    } else {
      L.push(`    Aspect ratio: ${(100 / (model.display.maxImageV + 99)).toFixed(2)} (portrait)`);
    }
  } else {
    L.push('    Image size is variable');
  }
  if (model.display.gammaInExtension) L.push('    Gamma is defined in an extension block');
  else L.push(`    Gamma: ${model.display.gamma.toFixed(2)}`);
  const f = model.display.features;
  if (model.display.featuresByte & 0xe0) {
    let s = '    DPMS levels:';
    if (f.dpmsStandby) s += ' Standby';
    if (f.dpmsSuspend) s += ' Suspend';
    if (f.dpmsOff) s += ' Off';
    L.push(s);
  }
  if (!inp.digital || !isEdid14) {
    const names = ['Monochrome or grayscale display', 'RGB color display',
      'Non-RGB color display', 'Undefined display color type'];
    L.push('    ' + names[f.colorTypeCode]);
  } else {
    let s = '    Supported color formats: RGB 4:4:4';
    if (f.ycbcr444) s += ', YCrCb 4:4:4';
    if (f.ycbcr422) s += ', YCrCb 4:2:2';
    L.push(s);
  }
  if (f.srgb) L.push('    Default (sRGB) color space is primary color space');
  if (isEdid14) {
    L.push(`    First detailed timing ${f.preferredTiming ? 'includes' : 'does not include'}`
      + ' the native pixel format and preferred refresh rate');
  } else if (f.preferredTiming) {
    L.push('    First detailed timing is the preferred timing');
  }
  if (f.continuousFreq) {
    L.push(isEdid14 ? '    Display supports continuous frequencies'
      : '    Supports GTF timings within operating range');
  }

  L.push('  Color Characteristics:');
  const ch = model.display.chroma;
  L.push(`    Red  : ${c4(ch.red.xF)}, ${c4(ch.red.yF)}`);
  L.push(`    Green: ${c4(ch.green.xF)}, ${c4(ch.green.yF)}`);
  L.push(`    Blue : ${c4(ch.blue.xF)}, ${c4(ch.blue.yF)}`);
  L.push(`    White: ${c4(ch.white.xF)}, ${c4(ch.white.yF)}`);

  /* Established Timings I & II: edid-decode maps the bits of bytes
     0x23-0x25 through its own 17-entry table (established_timings12).
     DMT-mapped bits print the DMT entry verbatim ("DMT 0x%02x"); the rest
     print kernel-style timings with a fixed 8-character label. A DMT id
     missing from the table prints nothing (edid-decode: print_timings(NULL)). */
  const b23 = model.bytes[0x23] || 0, b24 = model.bytes[0x24] || 0, b25 = model.bytes[0x25] || 0;
  if (!(b23 || b24 || b25)) {
    L.push('  Established Timings I & II: none');
  } else {
    L.push('  Established Timings I & II:');
    for (let i = 0; i < EST12.length; i++) {
      const byteNo = 0x23 + Math.floor(i / 8);
      const byteVal = byteNo === 0x23 ? b23 : byteNo === 0x24 ? b24 : b25;
      if (!(byteVal & (1 << (7 - (i % 8))))) continue;
      const [dmtId, row, typeLabel] = EST12[i];
      let v, type;
      if (dmtId) {
        const dmtRow = DMT_BY_ID[dmtId];
        if (!dmtRow) continue;
        v = dmtTimings(dmtRow);
        type = 'DMT 0x' + hx2(dmtId);
      } else {
        v = dmtTimings([0].concat(row));
        type = typeLabel.padEnd(8);
      }
      L.push(timingLine('    ', type, v.hact, v.vactStr, v.refresh,
        v.hr, v.vr, v.horKhz, v.mhz, v.suffix));
    }
  }

  const stdLines = [];
  let hasInvalidStd = false;
  for (const st of model.standardTimings) {
    /* hasInvalidStd tracks rejected codes so a region holding any non-0x0101
       entry still prints the bare "Standard Timings:" header (see below);
       rendering itself lives in stdTimingLine, shared with the 0xfa
       "Standard Timing Identifications" descriptor. */
    if (st.invalid) hasInvalidStd = true;
    const line = stdTimingLine(st, model.version, model.revision, '    ');
    if (line !== null) stdLines.push(line);
  }
  if (!stdLines.length) {
    /* edid-decode prints the bare "Standard Timings:" header once the region
       holds any non-0x0101 entry — including one it rejects as invalid
       (0x0000 -> "Use 0x0101 as the invalid Standard Timings code"). Only a
       fully unused region (every slot 0x0101) prints "none". */
    L.push(hasInvalidStd ? '  Standard Timings:' : '  Standard Timings: none');
  } else {
    L.push('  Standard Timings:');
    L.push(...stdLines);
  }

  L.push('  Detailed Timing Descriptors:');
  let dtdCnt = 0;
  for (const d of model.descriptors) {
    if (d.kind === 'detailedTiming') {
      dtdCnt++;
      L.push(...dtdEntryLines('    ', dtdCnt, d, totalDtds));
    } else {
      L.push(...monitorDescriptorLines(d, model));
    }
  }

  const extCount = b[0x7e];
  if (extCount) L.push(`  Extension blocks: ${extCount}`);
  L.push(`Checksum: 0x${hx2(b[0x7f])}${checksumSuffix(b, 0, 0)}`);
  return L;
}

/* edid-decode do_checksum() suffix: the caller prints "Checksum: 0xNN"; this
   appends " (should be 0xMM)" when the block's checksum byte (offset 127) is
   wrong -- MM = (-sum of the other 127 bytes) & 0xff -- then the optional
   unused-space note with the reference's byte/bytes pluralization. */
function checksumSuffix(bytes, blockStart, unusedBytes) {
  const check = bytes[blockStart + 127];
  let sum = 0;
  for (let i = 0; i < 127; i++) sum = (sum + bytes[blockStart + i]) & 0xff;
  let s = '';
  if (((check + sum) & 0xff) !== 0) s += ` (should be 0x${hx2((-sum) & 0xff)})`;
  /* The old build prints this count with C's %u, so a negative unused count
     (byte-2 offset past byte 127) wraps to its unsigned 32-bit value. */
  const uCount = unusedBytes >>> 0;
  if (uCount) s += `  Unused space in Extension Block: ${uCount} byte${uCount > 1 ? 's' : ''}`;
  return s;
}

/* ============================ CTA extension ============================ */

const COLORIMETRY2 = [
  'Gamut Boundary Description Metadata Profile P0',
  /* The corpus build spells the reserved entries out in full; the newer
     upstream "Reserved F41/F42/F43" names never appear in the corpus. */
  'Reserved Gamut Boundary Description Metadata Profile P1',
  'Reserved Gamut Boundary Description Metadata Profile P2',
  'Reserved Gamut Boundary Description Metadata Profile P3',
  'Default', 'sRGB', 'ICtCp', 'ST2113RGB',
];

function audioEntryLines(e) {
  const L = [];
  /* Format 0: the reference prints the header only and skips all fields
     (corpus + cta_audio_block: printf("    Reserved (0x00)"); continue;).
     Emitting the field lines here shifts every later line in the block. */
  if (e.format === 0) return ['    Reserved (0x00)'];
  const name = e.format === 15
    /* Corpus build prints unrecognized extended audio formats as
       "Unknown Audio Ext Format (0xNN):" (hex, zero-padded) - it has no
       "Extended format N" wording. */
    ? (e.extFormatName || `Unknown Audio Ext Format (0x${hx2(e.extFormat)})`)
    : e.formatName;
  L.push(`    ${name}:`);
  if (e.format === 15 && e.extFormat === 11) {
    /* MPEG-H 3D Audio: the 3-bit field is the LEVEL, not a channel count
       (edid-decode cta_audio_block: ext_format == 11 prints the level line
       and no "Max channels" line at all). */
    const lv = e.mpegHLevel || 0;
    const lvNames = ['Unspecified', 'Level 1', 'Level 2', 'Level 3', 'Level 4', 'Level 5'];
    L.push(lv < lvNames.length
      ? `      MPEG-H 3D Audio Level: ${lvNames[lv]}`
      : `      MPEG-H 3D Audio Level: Unknown MPEG-H 3D Audio Level (0x${hx2(lv)})`);
  } else {
    L.push(`      Max channels: ${e.channels}`);
  }
  let rates = '';
  for (const r of e.rates) if (r.on) rates += ' ' + r.name;
  L.push('      Supported sample rates (kHz):' + rates);
  if (e.depths) {
    let s = '';
    for (const d of e.depths) if (d.on) s += ' ' + d.bits;
    L.push('      Supported sample sizes (bits):' + s);
  }
  if (e.bitrateKbs !== undefined) L.push(`      Maximum bit rate: ${e.bitrateKbs} kb/s`);
  if (e.format === 10) {
    if (e.joc) L.push('      Supports Joint Object Coding');
    if (e.jocAcmode28) L.push('      Supports Joint Object Coding with ACMOD28');
  }
  if (e.format === 11) {
    if (e.dtsX) L.push('      Supports DTS:X');
    if (OPTS.imax && e.imaxEnhanced) L.push('      Supports IMAX Enhanced (HDFury convention)');
    L.push(`      Audio Format Code dependent value: 0x${hx2(e.depValue)}`);
  }
  if (e.format === 12) {
    if (e.trueHD) {
      L.push('      Supports Dolby TrueHD, object audio PCM and channel-based PCM');
      L.push(e.hashNotRequired
        ? '      Hash calculation not required for object audio PCM or channel-based PCM'
        : '      Hash calculation required for object audio PCM or channel-based PCM');
    } else {
      L.push('      Supports only Dolby TrueHD');
    }
  }
  if (e.format === 14) L.push(`      Profile: ${e.profile}`);
  if ((e.format === 9 || e.format === 13) && e.depValue !== undefined) {
    L.push(`      Audio Format Code dependent value: 0x${hx2(e.depValue)}`);
  }
  if (e.frame1024TL !== undefined) {
    let s = '      AAC audio frame lengths:';
    if (e.frame1024TL) s += ' 1024_TL';
    if (e.frame960TL) s += ' 960_TL';
    L.push(s);
  }
  if (e.mpegSurround) L.push('      Supports implicitly and explicitly signaled MPEG Surround data');
  if (e.systemH22) L.push('      Supports 22.2ch System H');
  if (e.mpegHLowComplexity) L.push('      Supports MPEG-H 3D Audio Low Complexity Profile');
  if (e.format === 15 && (e.extFormat === 12 || e.extFormat === 14) && e.depValue !== undefined) {
    L.push(`      Audio Format Code dependent value: ${e.depValue}`);
  }
  return L;
}

/* HDMI VSDB: edid_hdmi_mode_map[] = { 95, 94, 93, 98 } (HDMI VIC n -> CTA VIC). */
const HDMI_MODE_MAP = [95, 94, 93, 98];

/* AMD VSDB (OUI 00-00-1A) — the old build's cta_amd(): version major.minor,
   min/max refresh rates, "Flags 1.x"/"Flags 2.x" and the luminance block,
   all after the OUI. The current upstream parser uses a different layout;
   the reference reports are ground truth. Corpus-wide (8000 files, no
   exceptions): with payload length >= 10 the two luminance lines always
   print, and bytes 8-9 become "(without local dimming)" lines when
   Flags 2.x bit 2 is set, else an "Unknown: 0xNN 0xMM" line. */
function amdVsdbLines(blk) {
  const L = [];
  L.push(`  Vendor-Specific Data Block (AMD), OUI ${ouiStr(blk.oui)}:`);
  const a = blk.amd;
  if (a.len < 5) {
    L.push(`    Data block is truncated (length = ${a.len})`);
    return L;
  }
  L.push(`    Version: ${a.versionMajor}.${a.versionMinor}`);
  L.push(`    Minimum Refresh Rate: ${a.minRefresh} Hz`);
  L.push(`    Maximum Refresh Rate: ${a.maxRefresh} Hz`);
  /* The old build appends " (MCCS)" when Flags 1.x >= 2 (any bit above bit
     0). Corpus-wide exact: 0x00/0x01 never carry it, every value >= 0x02 does. */
  L.push(`    Flags 1.x: 0x${hx2(a.flags1x)}${(a.flags1x & 0xfe) !== 0 ? ' (MCCS)' : ''}`);
  if (a.len >= 6) L.push(`    Flags 2.x: 0x${hx2(a.flags2x)}`);
  if (a.len >= 10) {
    /* Luminance scaling matches the HDR static metadata lines:
       cd/m^2 = 50 * 2^(byte / 32); min = max * (byte/255)^2 / 100. */
    const maxNits = 50 * Math.pow(2, a.maxLum / 32);
    const minNits = maxNits * Math.pow(a.minLum / 255, 2) / 100;
    L.push(`    Maximum luminance: ${a.maxLum} (${maxNits.toFixed(3)} cd/m^2)`);
    L.push(`    Minimum luminance: ${a.minLum} (${minNits.toFixed(3)} cd/m^2)`);
    if (a.flags2x & 0x04) {
      const maxNoLDNits = 50 * Math.pow(2, a.maxLumNoLD / 32);
      const minNoLDNits = maxNoLDNits * Math.pow(a.minLumNoLD / 255, 2) / 100;
      L.push(`    Maximum luminance (without local dimming): ${a.maxLumNoLD} (${maxNoLDNits.toFixed(3)} cd/m^2)`);
      L.push(`    Minimum luminance (without local dimming): ${a.minLumNoLD} (${minNoLDNits.toFixed(3)} cd/m^2)`);
    } else {
      L.push(`    Unknown: 0x${hx2(a.maxLumNoLD)} 0x${hx2(a.minLumNoLD)}`);
    }
  }
  return L;
}

function hdmiVsdbLines(blk, svdAll) {
  const L = [];
  L.push(`  Vendor-Specific Data Block (HDMI), OUI ${ouiStr(blk.oui)}:`);
  /* The reference (cta_hdmi_block, parse-cta-block.cpp:1016-1019) returns
     before the SPA when the payload is empty — payload length is
     blk.length - 3, so a bare-OUI VSDB (blk.length == 3) prints only its
     header (corpus: Acer ACR0335 0A949814993B plus its sibling family;
     their masked Failures tails confirm "Empty Data Block with length 0."). */
  if (blk.length >= 4) {
    const p = blk.physAddr;
    /* edid-decode cta_hdmi_block (parse-cta-block.cpp:1020) prints each
       nibble with %x, so a 0xF nibble is "f" not "15" (corpus: Philips
       PHLD273 B9A5C657597E renders "f.f.f.f"). Nibbles 0-9 are unchanged. */
    L.push(`    Source physical address: ${p.map((n) => n.toString(16)).join('.')}`);
  }
  /* Length-gated to mirror edid-decode's cta_hdmi_block(): blk.length counts
     the data bytes after the tag/len byte, the first 3 of which are the OUI,
     so the reference payload length is blk.length - 3. edid-decode returns
     early before video flags unless payload >= 3 (blk.length >= 6), before
     TMDS unless payload >= 4 (blk.length >= 7), and before content types
     unless payload >= 5 (blk.length >= 8). Short VSDBs (e.g. a bare physical
     address) therefore emit neither the flag lines nor a TMDS clock, matching
     the reference instead of reading past the block into adjacent bytes. */
  if (blk.length >= 6) {
    const vf = blk.videoFlags;
    if (vf.supportsAI) L.push('    Supports_AI');
    if (vf.dc48bit) L.push('    DC_48bit');
    if (vf.dc36bit) L.push('    DC_36bit');
    if (vf.dc30bit) L.push('    DC_30bit');
    if (vf.dcY444) L.push('    DC_Y444');
    if (vf.dviDual) L.push('    DVI_Dual');
  }
  if (blk.length >= 7) L.push(`    Maximum TMDS clock: ${blk.maxTmdsMhz} MHz`);
  if (blk.length >= 8) {
    const ct = blk.contentTypes;
    if (ct.graphics || ct.photo || ct.cinema || ct.game) {
      L.push('    Supported Content Types:');
      if (ct.graphics) L.push('      Graphics');
      if (ct.photo) L.push('      Photo');
      if (ct.cinema) L.push('      Cinema');
      if (ct.game) L.push('      Game');
    }
  }
  const lat2s = (v, isVideo) => (!v ? 'Unknown'
    : v === 0xff ? (isVideo ? 'Video not supported' : 'Audio not supported')
      : `${2 * (v - 1)} ms`);
  if (blk.latencyPresent) {
    L.push(`    Video latency: ${lat2s(blk.videoLatency, true)}`);
    L.push(`    Audio latency: ${lat2s(blk.audioLatency, false)}`);
    if (blk.interlacedLatencyPresent) {
      L.push(`    Interlaced video latency: ${lat2s(blk.interlacedVideoLatency, true)}`);
      L.push(`    Interlaced audio latency: ${lat2s(blk.interlacedAudioLatency, false)}`);
    }
  }
  if (!blk.extendedPresent) return L;

  L.push('    Extended HDMI video details:');
  const r = blk.rawExtra || [];
  const eb = r[0] || 0;
  if (eb & 0x80) L.push('      3D present');
  let formats = false, mask = false;
  if ((eb & 0x60) === 0x20) { L.push('      All advertised VICs are 3D-capable'); formats = true; }
  if ((eb & 0x60) === 0x40) { L.push('      3D-capable-VIC mask present'); formats = true; mask = true; }
  switch (eb & 0x18) {
    case 0x08: L.push('      Base EDID image size is aspect ratio'); break;
    case 0x10: L.push('      Base EDID image size is in units of 1 cm'); break;
    case 0x18: L.push('      Base EDID image size is in units of 5 cm'); break;
  }
  let bi = 1;
  const lenVic = ((r[bi] || 0) & 0xe0) >> 5;
  let len3d = (r[bi] || 0) & 0x1f;
  bi++;
  if (lenVic) {
    L.push('      HDMI VICs:');
    for (let i = 0; i < lenVic; i++) {
      const hv = r[bi + i] || 0;
      const v = hv && hv <= HDMI_MODE_MAP.length ? vicInfo(HDMI_MODE_MAP[hv - 1]) : null;
      L.push(v ? timingLine('        ', 'HDMI VIC ' + hv, v.hact, v.vactStr, v.refresh,
        v.hr, v.vr, v.horKhz, v.mhz, '')
        : `         Unknown (HDMI VIC ${hv})`);
    }
    bi += lenVic;
  }
  if (!len3d) return L;
  if (formats) {
    const b1 = r[bi] || 0, b2 = r[bi + 1] || 0;
    if (b1 & 0x80) L.push('      3D: Side-by-side (half, quincunx)');
    if (b1 & 0x01) L.push('      3D: Side-by-side (half, horizontal)');
    if (b2 & 0x40) L.push('      3D: Top-and-bottom');
    if (b2 & 0x20) L.push('      3D: L + depth + gfx + gfx-depth');
    if (b2 & 0x10) L.push('      3D: L + depth');
    if (b2 & 0x08) L.push('      3D: Side-by-side (full)');
    if (b2 & 0x04) L.push('      3D: Line-alternative');
    if (b2 & 0x02) L.push('      3D: Field-alternative');
    if (b2 & 0x01) L.push('      3D: Frame-packing');
    bi += 2;
    len3d -= 2;
  }
  if (mask) {
    L.push('      3D VIC indices that support these capabilities:');
    const m0 = r[bi] || 0, m1 = r[bi + 1] || 0;
    for (let i = 0; i < 8; i++) if (m1 & (1 << i)) L.push(vicIndexLine('        ', svdAll, i, ''));
    for (let i = 0; i < 8; i++) if (m0 & (1 << i)) L.push(vicIndexLine('        ', svdAll, i + 8, ''));
    bi += 2;
    len3d -= 2;
  }
  if (!len3d) return L;
  L.push('      3D VIC indices with specific capabilities:');
  const end = bi + len3d;
  const detNames = ['any subsampling', 'horizontal', 'not in use', 'not in use', 'not in use',
    'not in use', 'all quincunx combinations', 'quincunx odd/left, odd/right',
    'quincunx odd/left, even/right', 'quincunx even/left, odd/right',
    'quincunx even/left, even/right'];
  while (bi < end) {
    const byte = r[bi] || 0;
    const idx = byte >> 4;
    const cap = byte & 0x0f;
    let s;
    switch (cap) {
      case 0: s = 'frame packing'; break;
      case 1: s = 'field alternative'; break;
      case 2: s = 'line alternative'; break;
      case 3: s = 'side-by-side (full)'; break;
      case 4: s = 'L + depth'; break;
      case 5: s = 'L + depth + gfx + gfx-depth'; break;
      case 6: s = 'top-and-bottom'; break;
      case 8: {
        s = 'side-by-side';
        const det = ((r[bi + 1] || 0) >> 4) & 0xf;
        s += detNames[det] !== undefined ? ', ' + detNames[det] : ', reserved';
        break;
      }
      default: s = `unknown (0x${hx2(cap)})`; break;
    }
    L.push(vicIndexLine('        ', svdAll, idx, s));
    if (cap >= 8) bi++;
    bi++;
  }
  return L;
}

function hfVsdbLines(blk, header) {
  const L = [];
  /* header override: the ext-tag 0x79 form (hfScdb) prints
     "HDMI Forum Sink Capability Data Block:" instead of the OUI-based
     "Vendor-Specific Data Block (HDMI Forum), OUI ..." (corpus Vizio
     VIZ0004/224CE941E05B; ref-src parse-cta-block.cpp:2877/3013). Both forms
     share the same SCDB payload layout at raw.slice(4). */
  L.push(header || `  Vendor-Specific Data Block (HDMI Forum), OUI ${ouiStr(blk.oui)}:`);
  const p = (blk.raw || []).slice(4);   // payload after tag+len+OUI
  const len = p.length;
  L.push(`    Version: ${p[0] || 0}`);
  const rate = (p[1] || 0) * 5;
  if (rate) L.push(`    Maximum TMDS Character Rate: ${rate} MHz`);
  const f2 = p[2] || 0;
  if (f2 & 0x80) L.push('    SCDC Present');
  if (f2 & 0x40) L.push('    SCDC Read Request Capable');
  if (f2 & 0x20) L.push('    Supports Cable Status');
  if (f2 & 0x10) L.push('    Supports Color Content Bits Per Component Indication');
  if (f2 & 0x08) L.push('    Supports scrambling for <= 340 Mcsc');
  if (f2 & 0x04) L.push('    Supports 3D Independent View signaling');
  if (f2 & 0x02) L.push('    Supports 3D Dual View signaling');
  if (f2 & 0x01) L.push('    Supports 3D OSD Disparity signaling');
  /* f3 comes from the ungated buffer byte (blk.hfF3Byte), not the declared
     slice: the old build reads payload offset 3 with no length gate, so a
     3-byte-payload HF-VSDB still decodes the following buffer byte (corpus:
     Samsung SAM7051 01C159674406). Falls back to the declared slice. */
  const f3 = blk.hfF3Byte !== undefined ? blk.hfF3Byte : (p[3] || 0);
  const frlNames = T.frlRates || [];
  if (f3 & 0xf0) {
    const frl = f3 >> 4;
    L.push('    Max Fixed Rate Link: '
      + (frl < frlNames.length ? frlNames[frl] : `Unknown (0x${hx2(frl)})`));
  }
  if (f3 & 0x08) L.push('    Supports UHD VIC');
  if (f3 & 0x04) L.push('    Supports 16-bits/component Deep Color 4:2:0 Pixel Encoding');
  if (f3 & 0x02) L.push('    Supports 12-bits/component Deep Color 4:2:0 Pixel Encoding');
  if (f3 & 0x01) L.push('    Supports 10-bits/component Deep Color 4:2:0 Pixel Encoding');
  if (len <= 4) return L;
  const f4 = p[4] || 0;
  if (f4 & 0x80) L.push('    Supports FAPA End Extended');
  /* QMS (Quick Media Switching) — rendered per the current edid-decode ref-src
     (parse-cta-block.cpp:1372 "Supports QMS", :1412/:1414 TFRmax/TFRmin). The
     older corpus build predates QMS and never printed these (0 matches across
     the corpus trees), so this is gate-safe. QMS = "VRR with M_CONST"
     (HDMI Forum 2.1 §7.6). */
  if (f4 & 0x40) L.push('    Supports QMS');
  if (f4 & 0x20) L.push('    Supports Mdelta');
  if (f4 & 0x10) L.push('    Supports media rates below VRRmin (CinemaVRR)');
  if (f4 & 0x08) L.push('    Supports negative Mvrr values');
  if (f4 & 0x04) L.push('    Supports Fast Vactive');
  if (f4 & 0x02) L.push('    Supports Auto Low-Latency Mode');
  if (f4 & 0x01) L.push('    Supports a FAPA in blanking after first active video line');
  if (len <= 5) return L;
  /* the corpus build prints each VRR line only when the value is nonzero
     ("VRRmin: 0 Hz" occurs nowhere in the corpus) */
  const vrrMin = p[5] & 0x3f;
  /* VRRmax's low byte comes from the ungated buffer byte (blk.hfVrrMaxByte):
     the old build reads payload offset 6 behind only a "length > 5" gate, so
     a 6-byte HF-VSDB pulls the following block's header into VRRmax (corpus:
     Samsung SAM7144 21A9B3E4B84E "VRRmax: 104 Hz"). */
  const vrrMax = ((p[5] || 0) & 0xc0) << 2 |
    (blk.hfVrrMaxByte !== undefined ? blk.hfVrrMaxByte : (p[6] || 0));
  if (vrrMin) L.push(`    VRRmin: ${vrrMin} Hz`);
  if (vrrMax) L.push(`    VRRmax: ${vrrMax} Hz`);
  if (len <= 7) return L;
  const f7 = p[7] || 0;
  if (f7 & 0x80) L.push('    Supports VESA DSC 1.2a compression');
  if (f7 & 0x40) L.push('    Supports Compressed Video Transport for 4:2:0 Pixel Encoding');
  if (f7 & 0x20) L.push('    Supports QMS TFRmax');
  if (f7 & 0x10) L.push('    Supports QMS TFRmin');
  if (f7 & 0x08) L.push('    Supports Compressed Video Transport at any valid 1/16th bit bpp');
  if (f7 & 0x04) L.push('    Supports 16 bpc Compressed Video Transport');
  if (f7 & 0x02) L.push('    Supports 12 bpc Compressed Video Transport');
  if (f7 & 0x01) L.push('    Supports 10 bpc Compressed Video Transport');
  /* DSC tail bytes come from the buffer (blk.hfDscByte/hfChunkByte), not the
     declared slice: the corpus build reads payload offsets 8/9 ungated past
     the declared length (see decodeHfScdb). */
  const f8 = blk.hfDscByte !== undefined ? blk.hfDscByte : (p[8] || 0);
  const sliceNames = T.dscSlices || [];
  if (f8 & 0x0f) {
    const slices = f8 & 0x0f;
    L.push('    DSC Max Slices: ' + (slices < sliceNames.length
      ? sliceNames[slices]
      : `Unknown (${slices}), interpreted as: ${sliceNames[7]}`));
  }
  if (f8 & 0xf0) {
    const frl = f8 >> 4;
    L.push('    DSC Max Fixed Rate Link: '
      + (frl < frlNames.length ? frlNames[frl] : `Unknown (0x${hx2(frl)})`));
  }
  const c9 = blk.hfChunkByte !== undefined ? blk.hfChunkByte : (p[9] || 0);
  if (c9 && (c9 & 0x3f)) {
    L.push(`    Maximum number of bytes in a line of chunks: ${1024 * (1 + (c9 & 0x3f))}`);
  }
  return L;
}

function dolbyVideoLines(blk) {
  const dv = blk.dv;
  const L = [];
  /* C printf("%.8f") rounds half-to-even (glibc default); JS toFixed()
     rounds half away from zero. The Dolby-video chromaticity primaries are
     n/4096 (exact in binary), so an 8-decimal tie is exact and detectable:
     616/4096 = 0.150390625 -> ref "0.15039062", toFixed "0.15039063"
     (Vizio VIZ1018 48E059063C2E / C6C255CDA44C). Round the scaled integer
     half-to-even, then format as integer/1e8 to avoid toFixed. */
  const c8 = (n) => {
    const s = n * 1e8;
    const f = Math.floor(s);
    const frac = s - f;
    const r = frac > 0.5 ? f + 1 : frac < 0.5 ? f : (f % 2 === 0 ? f : f + 1);
    const t = String(r).padStart(9, '0');
    return t.slice(0, -8) + '.' + t.slice(-8);
  };
  L.push(`  Vendor-Specific Video Data Block (Dolby), OUI ${ouiStr(blk.oui)}:`);
  L.push(`    Version: ${dv.version} (${dv.payloadLength + 5} bytes)`);
  if (dv.yuv422_12bit) L.push('    Supports YUV422 12 bit');
  if (dv.version === 0) {
    if (dv.p2160p60) L.push('    Supports 2160p60');
    if (dv.globalDimming) L.push('    Supports global dimming');
    L.push(`    DM Version: ${dv.dmVersion}`);
    L.push(`    Target Min PQ: ${dv.targetMinPQ} (${dv.targetMinNits.toFixed(8)} cd/m^2)`);
    L.push(`    Target Max PQ: ${dv.targetMaxPQ} (${Math.trunc(dv.targetMaxNits)} cd/m^2)`);
    L.push(`    Rx, Ry: ${c8(dv.rx)}, ${c8(dv.ry)}`);
    L.push(`    Gx, Gy: ${c8(dv.gx)}, ${c8(dv.gy)}`);
    L.push(`    Bx, By: ${c8(dv.bx)}, ${c8(dv.by)}`);
    L.push(`    Wx, Wy: ${c8(dv.wx)}, ${c8(dv.wy)}`);
  } else if (dv.version === 1) {
    if (dv.p2160p60) L.push('    Supports 2160p60');
    if (dv.globalDimming) L.push('    Supports global dimming');
    L.push(`    DM Version: ${dv.dmVersion}`);
    L.push(`    Colorimetry: ${dv.colorimetry}`);
    L.push(`    Low Latency: ${dv.lowLatency}`);
    L.push(`    Target Min Luminance: ${dv.targetMinLuminance.toFixed(8)} cd/m^2`);
    L.push(`    Target Max Luminance: ${dv.targetMaxLuminance} cd/m^2`);
    const uniq = dv.payloadLength !== 10;
    L.push(`    ${uniq ? 'Unique ' : ''}Rx, Ry: ${c8(dv.rx)}, ${c8(dv.ry)}`);
    L.push(`    ${uniq ? 'Unique ' : ''}Gx, Gy: ${c8(dv.gx)}, ${c8(dv.gy)}`);
    L.push(`    ${uniq ? 'Unique ' : ''}Bx, By: ${c8(dv.bx)}, ${c8(dv.by)}`);
  } else {
    if (dv.backlightControl) L.push('    Supports Backlight Control');
    if (dv.globalDimming) L.push('    Supports global dimming');
    L.push(`    DM Version: ${dv.dmVersion}`);
    L.push(`    Backlt Min Luma: ${dv.backltMinLuma} cd/m^2`);
    L.push(`    Interface: ${dv.interface}`);
    L.push(`    Supports 10b 12b 444: ${dv.deepColor444}`);
    L.push(`    Target Min PQ v2: ${dv.targetMinPQ} (${dv.targetMinNits.toFixed(8)} cd/m^2)`);
    L.push(`    Target Max PQ v2: ${dv.targetMaxPQ} (${Math.trunc(dv.targetMaxNits)} cd/m^2)`);
    L.push(`    Unique Rx, Ry: ${c8(dv.rx)}, ${c8(dv.ry)}`);
    L.push(`    Unique Gx, Gy: ${c8(dv.gx)}, ${c8(dv.gy)}`);
    L.push(`    Unique Bx, By: ${c8(dv.bx)}, ${c8(dv.by)}`);
  }
  return L;
}

function dolbyAudioLines(blk) {
  const dv = blk.dv;
  const L = [];
  L.push(`  Vendor-Specific Audio Data Block (Dolby), OUI ${ouiStr(blk.oui)}:`);
  L.push(`    Version: ${dv.version} (${dv.payloadLength + 5} bytes)`);
  if (dv.headphoneOnly) L.push('    Headphone playback only');
  if (dv.heightZone) L.push('    Height speaker zone present');
  if (dv.surroundZone) L.push('    Surround speaker zone present');
  if (dv.centerZone) L.push('    Center speaker zone present');
  if (dv.mat48Only) {
    L.push('    Supports Dolby MAT PCM decoding at 48 kHz only, does not support TrueHD');
  }
  return L;
}

/* OUIs oui_name() knows but edid-decode has no dedicated parser for: the
   name gets "(Vendor)" and the payload still hex-dumps (dodefault). */
const CTA_OUI_NAMES = {
  0x00044b: 'NVIDIA',
  0x0014b9: 'MSTAR',
  0x00e047: 'InFocus',
  0x000c6e: 'ASUS',
};

/* Microsoft VSDB (OUI CA-12-5C) primary use case names — upstream
   display_use_case() table (parse-cta-block.cpp:1745-1765). The corpus build
   prints "N (name)"; newer upstream prints the bare name. Unknown values fall
   back to "Unknown" where upstream's display_use_case() would fail(). */
const MS_USE_CASES = {
  1: 'Test equipment',
  2: 'Generic display',
  3: 'Television display',
  4: 'Desktop productivity display',
  5: 'Desktop gaming display',
  6: 'Presentation display',
  7: 'Virtual reality headset',
  8: 'Augmented reality',
  16: 'Video wall display',
  17: 'Medical imaging display',
  18: 'Dedicated gaming display',
  19: 'Dedicated video monitor display',
  20: 'Accessory display',
};

/* Container ID = the raw 16 payload bytes hex-formatted 4-2-2-2-6 with no
   byte swap (containerid2s(), edid-decode.cpp:812-823). The version > 2
   Desktop/Third-Party Usage lines follow upstream cta_microsoft()
   (parse-cta-block.cpp:1771-1779); the corpus never exercises them (all 22
   occurrences are version 1, 18-byte payload, use case 7). */
function msVsdbLines(blk) {
  const L = [`  Vendor-Specific Data Block (Microsoft), OUI ${ouiStr(blk.oui)}:`];
  const p = blk.raw.slice(4); /* tag/len byte + 3-byte OUI */
  const version = p[0] || 0;
  L.push(`    Version: ${version}`);
  if (version > 2) {
    L.push(`    Desktop Usage: ${((p[1] || 0) >> 6) & 1}`);
    L.push(`    Third-Party Usage: ${((p[1] || 0) >> 5) & 1}`);
  }
  const uc = (p[1] || 0) & 0x1f;
  L.push(`    Display Product Primary Use Case: ${uc} (${MS_USE_CASES[uc] || 'Unknown'})`);
  const g = [];
  for (let i = 2; i < 18; i++) g.push((p[i] || 0).toString(16).padStart(2, '0'));
  L.push(`    Container ID: ${g.slice(0, 4).join('')}-${g.slice(4, 6).join('')}-${g.slice(6, 8).join('')}-${g.slice(8, 10).join('')}-${g.slice(10, 16).join('')}`);
  return L;
}

function ctaBlockLines(blk, svdAll) {
  const L = [];
  switch (blk.type) {
    case 'vdb':
      L.push('  Video Data Block:');
      for (const s of blk.svs) L.push(vicLine('    ', s.vic, s.native ? 'native' : ''));
      break;
    case 'audio':
      L.push('  Audio Data Block:');
      for (const e of blk.entries) L.push(...audioEntryLines(e));
      break;
    case 'sadb': {
      L.push('  Speaker Allocation Data Block:');
      /* T.speakerMap follows CTA-861-G Table 69 / the older corpus build:
         BL/BR at bit 3, "RLC/RRC - Rear Left/Right of Center (Deprecated)"
         at bit 6, LS/RS at bit 11; the map ends at bit 19 (G reserves bits
         20-23). This intentionally diverges from the newer upstream
         cta_speaker_map (ref-src parse-cta-block.cpp:1932), which regressed
         bits 3/6 to LS/RS / BL/BR — see DECODER_DIFF_TABLE §9.6. The corpus
         prints plain map names; the upstream "(Deprecated, use the RCDB)"
         runtime suffix never occurs here. */
      const map = T.speakerMap || [];
      for (let i = 0; i < map.length; i++) {
        if ((blk.sad >> i) & 1) {
          /* No suffix: the corpus build prints the plain map name and
             "(Deprecated, use the RCDB)" never occurs in it. */
          L.push('    ' + map[i]);
        }
      }
      break;
    }
    case 'vcdb': {
      L.push('  Video Capability Data Block:');
      /* Empty VCDB — a tag-7 block of length 1 (header + ext-tag 0x00 only,
         no capability byte) — renders as a bare header in the corpus build,
         which reports "Empty Data Block with length 0." rather than the five
         capability fields (corpus: GDH0030 6875BA8C6BAC / 1CD33CC3A2B3).
         Guard on the capability byte's presence so a zero-payload block never
         prints the field lines. */
      if (blk.raw.length >= 3) {
        const d = blk.raw[2] || 0;
        L.push('    YCbCr quantization: ' + ((d & 0x80) ? 'Selectable (via AVI YQ)' : 'No Data'));
        L.push('    RGB quantization: ' + ((d & 0x40) ? 'Selectable (via AVI Q)' : 'No Data'));
        const both = 'Supports both over- and underscan';
        const ptStr = ['No Data', 'Always Overscanned', 'Always Underscanned', both];
        const itStr = ['IT video formats not supported', 'Always Overscanned', 'Always Underscanned', both];
        const ceStr = ['CE video formats not supported', 'Always Overscanned', 'Always Underscanned', both];
        L.push('    PT scan behavior: ' + ptStr[(d >> 4) & 3]);
        L.push('    IT scan behavior: ' + itStr[(d >> 2) & 3]);
        L.push('    CE scan behavior: ' + ceStr[d & 3]);
      }
      break;
    }
    case 'hdmiVsdb':
      L.push(...hdmiVsdbLines(blk, svdAll));
      break;
    case 'amdVsdb':
      L.push(...amdVsdbLines(blk));
      break;
    case 'hfVsdb':
      L.push(...hfVsdbLines(blk));
      break;
    case 'hfScdb':
      /* ext-tag 0x79 form of the HDMI Forum SCDB (CTA-861-F): same SCDB
         payload as the OUI-based hfVsdb, different header (corpus Vizio
         VIZ0004/224CE941E05B). */
      L.push(...hfVsdbLines(blk, '  HDMI Forum Sink Capability Data Block:'));
      break;
    case 'ifdb': {
      /* InfoFrame Data Block (ext tag 0x20; ref-src cta_ifdb
         parse-cta-block.cpp:2578-2626). blk.raw = [header, extTag, payload];
         cta_ifdb's x = payload after the ext tag = raw.slice(2). The corpus
         build's block_hex_dump is a no-op and fail() lines are masked.
         (corpus TCL0000/244BA92885CD) */
      const p = blk.raw.slice(2);
      const length = p.length;
      L.push('  InfoFrame Data Block:');
      if (length < 2) break;   /* fail("Empty Data Block") - masked */
      const lenHdr = p[0] >> 5;
      /* if (p[0] & 0x1f) fail("Bits F14-F10 ...") - masked */
      L.push(`    VSIFs: ${p[1]}`);
      if (length < lenHdr + 2) break;
      let rem = length - lenHdr - 2;
      let i = lenHdr + 2;
      const IF_TYPES = [null, 'Vendor-Specific', 'Auxiliary Video Information',
        'Source Product Description', 'Audio', 'MPEG Source', 'NTSC VBI',
        'Dynamic Range and Mastering'];
      while (rem > 0) {
        const payloadLen = p[i] >> 5;
        const type = p[i] & 0x1f;
        if (payloadLen) break;   /* fail("Payload size must be 0") - masked */
        const name = (type < IF_TYPES.length && IF_TYPES[type])
          ? IF_TYPES[type] : 'Unknown';
        if (type === 1) {
          if (rem < 4) break;   /* fail("Remaining length < 4") - masked */
          /* oui = p[i+3]<<16 | p[i+2]<<8 | p[i+1]; ouitohex prints MSB-first */
          L.push(`    ${name} InfoFrame (${type}), OUI `
            + `${hx2(p[i + 3])}-${hx2(p[i + 2])}-${hx2(p[i + 1])}`);
          i += 4;
          rem -= 4;
        } else {
          L.push(`    ${name} InfoFrame (${type})`);
          i += 1;
          rem -= 1;
        }
      }
      break;
    }
    case 'hdmiAudio': {
      /* HDMI Audio Data Block (ext tag 0x12; ref-src cta_hdmi_audio_block
         parse-cta-block.cpp:2752-2820). blk.raw = [header, extTag, payload];
         cta_hdmi_audio_block's x = payload after the ext tag = raw.slice(2).
         The corpus build is OLDER than ref-src here:
           - prints "Supports MS NonMixed" for x[0]&4 even when the Max
             Stream Count bits are 0 (ref-src fails/masks that case);
           - audio descriptors use the one-line "Linear PCM, max channels N"
             form, not ref-src's two-line "Linear PCM:" + "Max channels: N".
         Speaker allocation uses the HDMI-specific cta_hdmi_speaker_map
         (:2725-2750), which differs from the standard T.speakerMap at
         entries 6/19/20. Unknown formats use audio_format()'s utohex
         fallback ("Unknown Audio Format (0xNN)", edid-decode.cpp:825).
         (corpus TCL5655/1723FF2DC6D1) */
      const p = blk.raw.slice(2);
      const length = p.length;
      L.push('  HDMI Audio Data Block:');
      if (length < 2) break;   /* fail("Empty Data Block") - masked */
      if (p[0] & 3) L.push(`    Max Stream Count: ${(p[0] & 3) + 1}`);
      if (p[0] & 4) L.push('    Supports MS NonMixed');
      const numDescs = p[1] & 7;
      if (numDescs === 0) break;
      /* warn("Support for HDMI 3D Audio is deprecated...") - masked */
      const AF = T.audioFormat || {};
      const fmtName = (f) => (f >= 1 && f <= 14 && AF[f])
        ? AF[f] : `Unknown Audio Format (0x${hx2(f)})`;
      const HDMI_SPEAKERS = [
        'FL/FR - Front Left/Right', 'LFE1 - Low Frequency Effects 1',
        'FC - Front Center', 'BL/BR - Back Left/Right', 'BC - Back Center',
        'FLc/FRc - Front Left/Right of Center', 'Reserved',
        'FLw/FRw - Front Left/Right Wide', 'TpFL/TpFR - Top Front Left/Right',
        'TpC - Top Center', 'TpFC - Top Front Center',
        'LS/RS - Left/Right Surround', 'LFE2 - Low Frequency Effects 2',
        'TpBC - Top Back Center', 'SiL/SiR - Side Left/Right',
        'TpSiL/TpSiR - Top Side Left/Right', 'TpBL/TpBR - Top Back Left/Right',
        'BtFC - Bottom Front Center', 'BtFL/BtFR - Bottom Front Left/Right',
        'TpLS/TpRS - Top Left/Right Surround',
        'LSd/RSd - Left/Right Surround Direct',
      ];
      let rem = length - 2;
      let i = 2;
      while (rem >= 4) {
        if (rem > 4) {
          const format = p[i] & 0xf;
          L.push(`    ${fmtName(format)}, max channels ${(p[i + 1] & 0x1f) + 1}`);
          let rates = '';
          if (p[i + 2] & 0x40) rates += ' 192';
          if (p[i + 2] & 0x20) rates += ' 176.4';
          if (p[i + 2] & 0x10) rates += ' 96';
          if (p[i + 2] & 0x08) rates += ' 88.2';
          if (p[i + 2] & 0x04) rates += ' 48';
          if (p[i + 2] & 0x02) rates += ' 44.1';
          if (p[i + 2] & 0x01) rates += ' 32';
          L.push('      Supported sample rates (kHz):' + rates);
          if (format === 1) {
            let sizes = '';
            if (p[i + 3] & 0x04) sizes += ' 24';
            if (p[i + 3] & 0x02) sizes += ' 20';
            if (p[i + 3] & 0x01) sizes += ' 16';
            L.push('      Supported sample sizes (bits):' + sizes);
          }
        } else {
          const sad = (p[i + 2] << 16) | (p[i + 1] << 8) | p[i];
          const alloc = p[i + 3] >> 4;
          if (alloc === 1) L.push('    Speaker Allocation for 10.2 channels:');
          else if (alloc === 2) L.push('    Speaker Allocation for 22.2 channels:');
          else if (alloc === 3) L.push('    Speaker Allocation for 30.2 channels:');
          else {
            L.push(`    Unknown Speaker Allocation (0x${hx2(alloc)})`);
            break;   /* ref-src returns here */
          }
          for (let s = 0; s < HDMI_SPEAKERS.length; s++) {
            if ((sad >> s) & 1) L.push(`      ${HDMI_SPEAKERS[s]}`);
          }
        }
        rem -= 4;
        i += 4;
      }
      break;
    }
    case 'msVsdb':
      L.push(...msVsdbLines(blk));
      break;
    case 'colorimetry': {
      L.push('  Colorimetry Data Block:');
      const b0 = blk.raw[2] || 0, b1 = blk.raw[3] || 0;
      for (let i = 0; i < 8; i++) if (b0 & (1 << i)) L.push('    ' + T.colorimetry[i]);
      for (let i = 0; i < 8; i++) if (b1 & (1 << i)) L.push('    ' + COLORIMETRY2[i]);
      break;
    }
    case 'hdrStatic': {
      L.push('  HDR Static Metadata Data Block:');
      const eotf = blk.raw[2] || 0, types = blk.raw[3] || 0;
      /* edid-decode receives the payload after the extension tag byte; the
         luminance lines are printed only when the block carries them. */
      const payloadLen = Math.max(0, blk.raw.length - 2);
      L.push('    Electro optical transfer functions:');
      for (let i = 0; i < 6; i++) {
        if (eotf & (1 << i)) {
          L.push('      ' + (i < T.eotf.length ? T.eotf[i] : `Unknown (${i})`));
        }
      }
      L.push('    Supported static metadata descriptors:');
      /* edid-decode numbers these 1-based: bit i prints as "type i + 1". */
      for (let i = 0; i < 8; i++) if (types & (1 << i)) L.push(`      Static metadata type ${i + 1}`);
      if (payloadLen >= 3) {
        const maxV = blk.raw[4] || 0;
        const maxNits = 50 * Math.pow(2, maxV / 32);
        L.push(`    Desired content max luminance: ${maxV} (${maxNits.toFixed(3)} cd/m^2)`);
      }
      if (payloadLen >= 4) {
        const fagV = blk.raw[5] || 0;
        L.push(`    Desired content max frame-average luminance: ${fagV}`
          + ` (${(50 * Math.pow(2, fagV / 32)).toFixed(3)} cd/m^2)`);
      }
      if (payloadLen >= 5) {
        const maxV = blk.raw[4] || 0, minV = blk.raw[6] || 0;
        const maxNits = 50 * Math.pow(2, maxV / 32);
        const minNits = maxNits * Math.pow(minV / 255, 2) / 100;
        L.push(`    Desired content min luminance: ${minV} (${minNits.toFixed(3)} cd/m^2)`);
      }
      break;
    }
    case 'hdrDyn': {
      /* Upstream cta_hdr_dyn_metadata_block (parse-cta-block.cpp:2529-
         2565): after the ext-tag byte the payload is a sequence of records
         [type_len][type_lo][type_hi][data...]; the walk runs while the
         remaining length is >= 3 and a record that does not fit ends it.
         Types 1/4 print a Version line; type 2 adds the SL-HDR capability
         bits. Corpus: Philips PHL01EA 03A4224323A6 / 33E63239606B. */
      L.push('  HDR Dynamic Metadata Data Block:');
      const data = blk.raw.slice(2);
      let off = 0;
      let rem = data.length;
      while (rem >= 3) {
        const typeLen = data[off];
        const type = data[off + 1] | (data[off + 2] << 8);
        if (rem < typeLen + 1) break;
        L.push(`    HDR Dynamic Metadata Type ${type}`);
        if (type === 1 || type === 4) {
          if (typeLen > 2) L.push(`      Version: ${data[off + 3] & 0x0f}`);
        } else if (type === 2 && typeLen > 2) {
          const version = data[off + 3] & 0x0f;
          L.push(`      Version: ${version}`);
          if (version >= 1) {
            if (data[off + 3] & 0x10) L.push('      Supports SL-HDR1 (ETSI TS 103 433-1)');
            if (data[off + 3] & 0x20) L.push('      Supports SL-HDR2 (ETSI TS 103 433-2)');
            if (data[off + 3] & 0x40) L.push('      Supports SL-HDR3 (ETSI TS 103 433-3)');
          }
        }
        rem -= typeLen + 1;
        off += typeLen + 1;
      }
      break;
    }
    case 'hdr10plus': {
      L.push(`  Vendor-Specific Video Data Block (HDR10+), OUI ${ouiStr(blk.oui)}:`);
      const h = blk.hdr10plus;
      L.push(`    Application Version: ${h.appVersion}`);
      /* The corpus build's cta_hdr10plus prints only the Application
         Version line; the Full Frame / Peak Luminance Index lines were
         added by a newer edid-decode (ref-src parse-cta-block.cpp:1789-
         1790) and never appear in any corpus report. */
      break;
    }
    case 'dolbyVideo':
      L.push(...dolbyVideoLines(blk));
      break;
    case 'dolbyAudio':
      L.push(...dolbyAudioLines(blk));
      break;
    case 'y420cmdb': {
      /* Upstream cta_y420cmdb (parse-cta-block.cpp:803-840): zero-length
         data means "All VDB SVDs", an all-zero map is "Empty Capability
         Map", otherwise every set bit is a print_vic_index() into the
         file-wide preparsed SVD list. */
      L.push('  YCbCr 4:2:0 Capability Map Data Block:');
      const dataLen = blk.length - 1; /* header length minus the ext tag */
      if (dataLen <= 0) {
        L.push('    All VDB SVDs');
        break;
      }
      if (blk.raw.slice(2, 2 + dataLen).every((v) => v === 0)) {
        L.push('    Empty Capability Map');
        break;
      }
      for (const idx of blk.mapIdx) L.push(vicIndexLine('    ', svdAll, idx, ''));
      break;
    }
    case 'y420vdb':
      L.push('  YCbCr 4:2:0 Video Data Block:');
      for (const s of blk.svs) L.push(vicLine('    ', s.vic, s.native ? 'native' : ''));
      break;
    case 'vfpdb': {
      /* Upstream cta_vfpdb (parse-cta-block.cpp:906-926): every payload byte
         is a VIC, printed as one full VIC timing line right after the block
         header (corpus: Philips PHL0000 2E1586318014, payload 61 5d 5f 10 ->
         VIC 97/93/95/16). Zero-payload blocks print the header only (the
         fail() is masked by cmp-batch). */
      L.push('  Video Format Preference Data Block:');
      for (const vic of blk.raw.slice(2)) L.push(vicLine('    ', vic, ''));
      break;
    }
    case 'hfEeodb':
      /* Upstream cta_hf_eeodb (parse-cta-block.cpp:1291-1298): payload byte
         0 is the extension block count. Its fail() lines (length != 1,
         count <= 1) are masked by cmp-batch, so only the count prints. */
      L.push('  HDMI Forum EDID Extension Override Data Block:');
      L.push(`    EDID Extension Block Count: ${blk.raw[2] || 0}`);
      break;
    case 'unknownCta':
    case 'unknownTag': {
      /* Upstream picks the category name by tag range and prefixes
         "extended " for tag-7 blocks (parse-cta-block.cpp:2880-2891);
         dodefault then hex-dumps the post-header payload unconditionally
         (3019-3022). Zero-length blocks dump nothing, which is why the
         tag-0x00 corpus shape matched without a dump before. */
      const isExt = blk.extTag !== null && blk.extTag !== undefined;
      const full = isExt ? 0x700 | blk.extTag : blk.tag;
      const payLen = blk.length - (isExt ? 1 : 0);
      /* The corpus build names CTA tag 0x06 "Video Format Data Block"
         (HPN4032/6637A1C79222); zero-length blocks print the header only. */
      if (!isExt && blk.tag === 0x06) {
        L.push('  Video Format Data Block:');
        if (payLen > 0) L.push(...hexBlockLines('    ', blk.raw.slice(1), true));
        break;
      }
      /* Extended tag 0x04 = "Reserved for HDMI Video Data Block" (ref-src
         parse-cta-block.cpp:2854; corpus RTK0057/31C6FB0C8EA5). Named blocks
         print just the name + colon, then the post-ext-tag payload hex dump. */
      if (isExt && blk.extTag === 0x04) {
        L.push('  Reserved for HDMI Video Data Block:');
        if (payLen > 0) L.push(...hexBlockLines('    ', blk.raw.slice(2), true));
        break;
      }
      let cat;
      if (full < 0x700) cat = 'Unknown CTA-861 Data Block';
      else if (full < 0x70d) cat = 'Unknown CTA-861 Video-Related Data Block';
      else if (full < 0x720) cat = 'Unknown CTA-861 Audio-Related Data Block';
      else if (full < 0x778) cat = 'Unknown CTA-861 Data Block';
      else if (full < 0x780) cat = 'Unknown CTA-861 HDMI-Related Data Block';
      else cat = 'Unknown CTA-861 Data Block';
      L.push(`  ${cat} (${isExt ? 'extended ' : ''}tag 0x${hx2(full & 0xff)}, length ${payLen}):`);
      if (payLen > 0) L.push(...hexBlockLines('    ', blk.raw.slice(isExt ? 2 : 1), true));
      break;
    }
    default: {
      /* VSDB-style blocks (tags 0x03/0x701/0x711) without a dedicated
         parser: the name comes from data_block_oui() — a known OUI gets
         "(Vendor)", reversed OUIs are matched too — and the payload after
         the OUI is hex-dumped with ASCII (dodefault,
         parse-cta-block.cpp:3019-3022). */
      const VSDB_NAMES = {
        vendorSpecific: 'Vendor-Specific Data Block',
        vsVideo: 'Vendor-Specific Video Data Block',
        vsAudio: 'Vendor-Specific Audio Data Block',
      };
      if (blk.type === 'vendorSpecific' && blk.oui === 0x0010fa) {
        /* Apple CTA VSDB: named header + payload-only hex dump with ASCII
           (corpus: E7F2A4085BD6). */
        L.push(`  Vendor-Specific Data Block (Apple), OUI ${ouiStr(blk.oui)}:`);
        L.push(...hexBlockLines('    ', blk.raw.slice(4), true));
        return L;
      }
      if (blk.type in VSDB_NAMES) {
        let oui = blk.oui;
        let vendor = CTA_OUI_NAMES[oui] || null;
        if (!vendor) {
          const rev = ((oui & 0xff) << 16) | (oui & 0x00ff00) | (oui >> 16);
          if (CTA_OUI_NAMES[rev]) { oui = rev; vendor = CTA_OUI_NAMES[rev]; }
        }
        L.push('  ' + VSDB_NAMES[blk.type] + (vendor ? ` (${vendor})` : '')
          + `, OUI ${ouiStr(oui)}:`);
        L.push(...hexBlockLines('    ', blk.raw.slice(blk.type === 'vendorSpecific' ? 4 : 5), true));
        return L;
      }
      const name = E.CTA_BLOCK_NAMES[blk.type] || 'Unknown Block';
      L.push('  ' + name + (blk.oui !== undefined ? `, OUI ${ouiStr(blk.oui)}` : '') + ':');
      L.push('    ' + blk.raw.map(hx2).join(' '));
    }
  }
  return L;
}

function ctaExtensionLines(model, extIdx, dtdOffset, totalDtds) {
  const ext = model.extensions[extIdx];
  const blockNo = extIdx + 1;
  const base = blockNo * 128;
  const b = model.bytes;
  const L = [];
  L.push(`Block ${blockNo}, CTA-861 Extension Block:`);
  L.push(`  Revision: ${ext.revision}`);
  /* Old-build "8-byte timing descriptors" note (parse-cta-block.cpp:3211):
     a CTA revision < 3 extension whose byte-2 offset leaves (offset-4)/8
     leftover 8-byte descriptor slots prints the count (then fails, masked).
     Revision-3 extensions never hit this. */
  if (ext.revision < 3 && ext.dtdOffset >= 4
      && Math.floor((ext.dtdOffset - 4) / 8) !== 0) {
    L.push(`  8-byte timing descriptors: ${Math.floor((ext.dtdOffset - 4) / 8)}`);
  }
  const byte3 = b[base + 3];
  /* Corpus rule (LEN9156/079F801041ED, BOE0A31/B0BAFCF5AD55,
     AYANEO/AYA010A/27A33ACE9DF3, GAOMON/GAM1560/7CD6A8ECCF27): when the
     DTD offset (byte 2) is 0 the old build prints nothing beyond the
     Revision line and a bare Checksum -- no byte-3 flag lines, no
     native-modes count and no unused-space note -- even when byte 3 has
     flags set (AYA010A byte 3 = 0xf2) or native modes > 0. */
  if (ext.revision >= 2 && ext.dtdOffset > 0) {
    if (byte3 & 0x80) L.push('  Underscans IT Video Formats by default');
    if (byte3 & 0x40) L.push('  Basic audio support');
    if (byte3 & 0x20) L.push('  Supports YCbCr 4:4:4');
    if (byte3 & 0x10) L.push('  Supports YCbCr 4:2:2');
    /* edid-decode renamed this line to "Native DTDs" in newer builds
       (SHA b32589c51481, 2026-07-16); the sample set mostly predates that. */
    L.push(`  ${OPTS.nativeDtds ? 'Native DTDs' : 'Native detailed modes'}: ${byte3 & 0x0f}`);
  }
  for (const blk of (ext.blocks || [])) L.push(...ctaBlockLines(blk, model.ctaSvdAll));
  /* CTA DTDs continue the base block's DTD numbering and get their own
     section header (only when the extension actually carries DTDs).
     dtdOffset is the running DTD count from all preceding blocks — edid-decode
     keeps one continuous base.dtd_cnt across base + every CTA extension, so
     a second CTA block continues where the first ended (not restarts). */
  let dtdNo = (dtdOffset === undefined)
    ? model.descriptors.filter((d) => d.kind === 'detailedTiming').length
    : dtdOffset;
  /* edid-decode's CTA descriptor region (parse-cta-block.cpp:3292): the
     slots between the DTD offset and the first all-zero slot, in order.
     Detailed timings keep the continuous DTD numbering; monitor descriptors
     use the base block's dispatch. The section header prints once before
     the first parsed slot — even when that slot is not a DTD. Unused space
     runs from the loop's stop position to byte 127. */
  const region = ext.regionSlots || [];
  if (region.length) {
    L.push('  Detailed Timing Descriptors:');
    for (const s of region) {
      if (s.type === 'dtd') {
        dtdNo++;
        L.push(...dtdEntryLines('    ', dtdNo, s.d, totalDtds));
      } else {
        L.push(...monitorDescriptorLines(s.d, model));
      }
    }
  }
  /* dtdOffset == 0 -> no DTD region was parsed, so the old build reports no
     unused space either (same corpus samples as above). A byte-2 offset past
     byte 127 leaves regionStop > 127, so the unused count goes negative and
     the old build prints it wrapped as unsigned 32-bit (corpus: SAM08F1
     AE97CAFB96D9 -> "4294967281 bytes"); checksumSuffix() does the wrap. */
  const unused = ext.dtdOffset > 0
    ? 127 - (ext.regionStop !== undefined ? ext.regionStop : ext.dtdOffset)
    : 0;
  L.push(`Checksum: 0x${hx2(b[base + 127])}${checksumSuffix(b, base, unused)}`);
  return L;
}

/* edid-decode's block_name() (edid-decode.cpp). */
const BLOCK_NAMES = {
  0x02: 'CTA-861 Extension Block',
  0x10: 'Video Timing Extension Block',
  0x20: 'EDID 2.0 Extension Block',
  0x40: 'Display Information Extension Block',
  0x50: 'Localized String Extension Block',
  0x60: 'Microdisplay Interface Extension Block',
  0x70: 'DisplayID Extension Block',
  0xf0: 'Block Map Extension Block',
  0xff: 'Manufacturer-Specific Extension Block',
};

/* ================= Display Information Extension (0x40) ================= */

/* Port of upstream parse-di-ext-block.cpp. The reference build's section
   heading keeps its typos ("Capabities", "convertred") — artifacts are
   ground truth. block_hex_dump() lines are opt-in upstream and absent from
   the reports, so they are not rendered. */
const DI_IFACES = {
  0x00: 'Analog Video Input',
  0x01: 'DVI',
  0x02: 'DVI Single Link',
  0x03: 'DVI Dual Link - High Resolution',
  0x04: 'DVI Dual Link - High Color',
  0x05: 'DVI - Consumer Electronics',
  0x06: 'Plug & Display',
  0x07: 'DFP',
  0x08: 'Open LDI - Single Link',
  0x09: 'Open LDI - Dual Link',
  0x0a: 'Open LDI - Consumer Electronics',
};
const DI_DATA_FMTS = {
  0x15: '8-Bit Over 8-Bit RGB',
  0x19: '12-Bit Over 12-Bit RGB',
  0x24: '24-Bit MSB-Aligned RGB (Single Link)',
  0x48: '48-Bit MSB-Aligned RGB (Dual Link - High Resolution)',
  0x49: '48-Bit MSB-Aligned RGB (Dual Link - High Color)',
};
const DI_SUBPIXEL_LAYOUTS = ['Not defined', 'RGB', 'BGR',
  'Quad Pixel - G at bottom left & top right', 'Quad Pixel - G at bottom right & top left'];
const DI_SUBPIXEL_CONFIGS = ['Not defined', 'Delta (Tri-ad)', 'Stripe', 'Stripe Offset', 'Quad Pixel'];
const DI_SUBPIXEL_SHAPES = ['Not defined', 'Round', 'Square', 'Rectangular', 'Oval', 'Elliptical'];
const DI_STEREO_MODES_DI = ['No direct stereo', 'Field seq. stereo via stereo sync signal',
  'auto-stereoscopic, column interleave', 'auto-stereoscopic, line interleave'];
const DI_FRC_MODES = ['Not supported', 'Vertical is converted to a single frequency',
  'Horizontal is convertred to a single frequency',
  'Both Vertical & Horizontal are converted to single frequencies'];
const DI_DEF_DECODES = ['Not defined', 'BGR', 'Y/C (S-Video) NTSC', 'Y/C (S-Video) PAL',
  'Y/C (S-Video) SECAM', 'YCrCb 4:4:4 per SMPTE 293M & 294M', 'YCrCb 4:2:2 per SMPTE 293M & 294M',
  'YCrCb 4:2:0 per SMPTE 293M & 294M', 'YCrCb per SMPTE 260M (Legacy HDTV)',
  'YPbPr per SMPTE 240M (Legacy HDTV)', 'YCrCb per SMPTE 274M (Modern HDTV)',
  'YPbPr per SMPTE 274M (Modern HDTV)', 'Y B-Y R-Y BetaCam (Sony)',
  'Y B-Y R-Y M-2 (Matsushita)', 'Monochrome'];
const DI_PREF_DECODES = ['Uses Default Decoding', 'BGR', 'Y/C (S-Video)', 'Yxx (SMPTE 2xxM)', 'Monochrome'];
const DI_DEC_CAPS_A = ['BGR', 'Y/C (S-Video) NTSC', 'Y/C (S-Video) PAL', 'Y/C (S-Video) SECAM',
  'YCrCb 4:4:4 per SMPTE 293M & 294M', 'YCrCb 4:2:2 per SMPTE 293M & 294M',
  'YCrCb 4:2:0 per SMPTE 293M & 294M', 'YCrCb per SMPTE 260M (Legacy HDTV)'];
const DI_DEC_CAPS_B = ['YPbPr per SMPTE 240M (Legacy HDTV)', 'YCrCb per SMPTE 274M (Modern HDTV)',
  'YPbPr per SMPTE 274M (Modern HDTV)', 'Y B-Y R-Y BetaCam (Sony)',
  'Y B-Y R-Y M-2 (Matsushita)', 'Monochrome'];
const DI_BITDEPTH_NAMES = ['Blue', 'Green', 'Red', 'Cb/Pb', 'Y', 'Cr/Pr'];
const DI_VIEW_DIRECTIONS = ['Not specified', 'Direct', 'Reflected', 'Direct & Reflected'];
const DI_PHYS_IMPL = ['Not specified', 'Large Image device for group viewing',
  'Desktop or personal display', 'Eyepiece type personal display'];
const DI_ORIENT_TYPES = ['Not defined', 'Fixed Orientation', 'Pivots: Default Orientation',
  'Pivots: Current Orientation (requires multiple EDID Extension Tables)'];
const DI_SCAN_DIRS = ['Not defined',
  'Fast Scan is on the Major (Long) Axis and Slow Scan is on the Minor Axis',
  'Fast Scan is on the Minor (Short) Axis and Slow Scan is on the Major Axis', 'Reserved'];
const DI_ZERO_PIXELS = ['Upper Left', 'Upper Right', 'Lower Left', 'Lower Right'];
const DI_EDGES = ['Not specified', 'Use rising edge of shift clock',
  'Use falling edge of shift clock', 'Use both edges of shift clock'];

function diExtensionLines(model, extIdx) {
  const d = model.extensions[extIdx].di;
  const L = [`Block ${extIdx + 1}, Display Information Extension Block:`];
  L.push(`  Version: ${d.version}`);

  /* ---- Digital Interface ---- */
  L.push('  Digital Interface:');
  L.push('    Supported Digital Interface: '
    + (DI_IFACES[d.iface] !== undefined ? DI_IFACES[d.iface] : `Unknown (0x${hx2(d.iface)})`));
  if (d.iface !== 0x00) {
    if (d.ifaceVerType === 1) {
      L.push(`    Version: ${d.ifaceVer[0]}.${d.ifaceVer[1]}`);
      L.push(`    Release: ${d.ifaceVer[2]}.${d.ifaceVer[3]}`);
    } else if (d.ifaceVerType === 2) {
      L.push(`    Letter Designation: ${String.fromCharCode(d.ifaceVer[1])}`);
    } else if (d.ifaceVerType === 3) {
      L.push(`    Date Code: Year ${1990 + d.ifaceVer[1]} Week ${d.ifaceVer[2]} Day ${d.ifaceVer[3]}`);
    }
    L.push('    Data Enable Signal Usage ' + (d.deUse ? '' : 'Not ') + 'Available');
    if (d.deUse) L.push('    Data Enable Signal ' + (d.deHigh ? 'High' : 'Low'));
    L.push('    Edge of Shift Clock: ' + DI_EDGES[d.edge]);
    L.push('    HDCP is ' + (d.hdcp ? '' : 'not ') + 'supported');
    L.push('    Digital Receivers ' + (d.doubleClock ? '' : 'do not ') + 'support Double Clocking of Input Data');
    L.push('    Packetized Digital Video is ' + (d.packetized ? '' : 'not ') + 'supported');
    L.push('    Data Formats: '
      + (DI_DATA_FMTS[d.dataFmt] !== undefined ? DI_DATA_FMTS[d.dataFmt] : `Unknown (0x${hx2(d.dataFmt)})`));
    if (d.minPcf) L.push(`    Minimum Pixel Clock Frequency Per Link: ${d.minPcf} MHz`);
    if (d.maxPcf) L.push(`    Maximum Pixel Clock Frequency Per Link: ${d.maxPcf} MHz`);
    if (d.crossover === 0xffff) L.push('    Crossover Frequency: None - Single Link');
    else if (d.crossover) L.push(`    Crossover Frequency: ${d.crossover} MHz`);
  }

  /* ---- Display Device ---- */
  L.push('  Display Device:');
  L.push('    Sub-Pixel Layout: '
    + (DI_SUBPIXEL_LAYOUTS[d.subPixelLayout] || `Unknown (0x${hx2(d.subPixelLayout)})`));
  L.push('    Sub-Pixel Configuration: '
    + (DI_SUBPIXEL_CONFIGS[d.subPixelConfig] || `Unknown (0x${hx2(d.subPixelConfig)})`));
  L.push('    Sub-Pixel Shape: '
    + (DI_SUBPIXEL_SHAPES[d.subPixelShape] || `Unknown (0x${hx2(d.subPixelShape)})`));
  if (d.hPitch) L.push(`    Horizontal Dot/Pixel Pitch: ${(d.hPitch / 100).toFixed(2)} mm`);
  if (d.vPitch) L.push(`    Vertical Dot/Pixel Pitch: ${(d.vPitch / 100).toFixed(2)} mm`);
  L.push('    Display Device ' + (d.ddFlags & 0x80 ? 'has' : 'does not have') + ' a Fixed Pixel Format');
  L.push('    View Direction: ' + DI_VIEW_DIRECTIONS[(d.ddFlags & 0x60) >> 5]);
  L.push('    Display Device uses ' + (d.ddFlags & 0x10 ? '' : 'non-') + 'transparent background');
  L.push('    Physical Implementation: ' + DI_PHYS_IMPL[(d.ddFlags & 0x0c) >> 2]);
  L.push('    Monitor/display does ' + (d.ddFlags & 0x02 ? '' : 'not ') + 'support DDC/CI');

  /* ---- Display Capabilities & Feature Support Set ---- */
  L.push('  Display Capabities & Feature Support Set:');
  L.push('    Legacy Modes: ' + (d.caps0 & 0x80 ? 'All' : 'Not all')
    + ' VGA/DOS Legacy Timing Modes are supported');
  const stereoCode = (d.caps0 & 0x70) >> 4;
  L.push('    Stereo Video: '
    + (DI_STEREO_MODES_DI[stereoCode] || `Unknown (0x${stereoCode.toString(16).padStart(2, '0')})`));
  L.push('    Scaler On Board: ' + (d.caps0 & 0x08 ? 'Yes' : 'No'));
  L.push('    Image Centering: ' + (d.caps0 & 0x04 ? 'Yes' : 'No'));
  L.push('    Conditional Update: ' + (d.caps0 & 0x02 ? 'Yes' : 'No'));
  L.push('    Interlaced Video: ' + (d.caps0 & 0x01 ? 'Yes' : 'No'));
  L.push('    Frame Lock: ' + (d.caps1 & 0x80 ? 'Yes' : 'No'));
  L.push('    Frame Rate Conversion: ' + DI_FRC_MODES[(d.caps1 & 0x60) >> 5]);
  const freqLine = (v) => (!v ? 'Not available' : v === 0xffff ? 'Reserved' : `${(v / 100).toFixed(2)} kHz`);
  L.push('    Vertical Frequency: ' + freqLine(d.vFreq));
  L.push('    Horizontal Frequency: ' + freqLine(d.hFreq));
  L.push('    Display/Scan Orientation Definition Type: ' + DI_ORIENT_TYPES[(d.orient & 0xc0) >> 6]);
  L.push('    Screen Orientation: ' + (d.orient & 0x20 ? 'Portrait' : 'Landscape'));
  L.push('    Zero Pixel Location: ' + DI_ZERO_PIXELS[(d.orient & 0x18) >> 3]);
  L.push('    Scan Direction: ' + DI_SCAN_DIRS[(d.orient & 0x06) >> 1]);
  L.push('    Standalone Projector: ' + (d.orient & 0x01 ? 'Yes' : 'No'));
  L.push('    Default Color/Luminance Decoding: '
    + (DI_DEF_DECODES[d.defDecode] || `Unknown (0x${hx2(d.defDecode)})`));
  L.push('    Preferred Color/Luminance Decoder: '
    + (DI_PREF_DECODES[d.prefDecode] || `Unknown (0x${hx2(d.prefDecode)})`));
  if (d.decCaps) {
    L.push('    Color/Luminance Decoding Capabilities:');
    const bitsA = [0x80, 0x40, 0x20, 0x10, 0x08, 0x04, 0x02, 0x01];
    for (let i = 0; i < 8; i++) {
      L.push(`      ${DI_DEC_CAPS_A[i]}: ${d.decCaps.a & bitsA[i] ? 'Yes' : 'No'}`);
    }
    const bitsB = [0x80, 0x40, 0x20, 0x10, 0x08, 0x04];
    for (let i = 0; i < 6; i++) {
      L.push(`      ${DI_DEC_CAPS_B[i]}: ${d.decCaps.b & bitsB[i] ? 'Yes' : 'No'}`);
    }
  } else {
    L.push('    Color/Luminance Decoding Capabilities: None');
  }
  L.push('    Dithering: ' + (d.dither & 0x80 ? 'Yes' : 'No'));
  for (let i = 0; i < 6; i++) {
    const v = d.bitDepth[i];
    const s = !v ? 'No Information' : v <= 16 ? String(v) : `Reserved (0x${hx2(v)})`;
    L.push(`    Supported Color Bit-Depth of Sub-Channel ${i < 3 ? i : i - 3} (${DI_BITDEPTH_NAMES[i]}): ${s}`);
  }
  if (!d.aspectModes) {
    L.push('    Aspect Ratio Conversion Modes: None');
  } else {
    L.push('    Aspect Ratio Conversion Modes:');
    L.push('      Full Mode: ' + (d.aspectModes & 0x80 ? 'Yes' : 'No'));
    L.push('      Zoom Mode: ' + (d.aspectModes & 0x40 ? 'Yes' : 'No'));
    L.push('      Squeeze (Side Bars/Letterbox) Mode: ' + (d.aspectModes & 0x20 ? 'Yes' : 'No'));
    L.push('      Variable (Expand/Shrink) Mode: ' + (d.aspectModes & 0x10 ? 'Yes' : 'No'));
  }

  /* ---- Display Transfer Characteristics - Gamma ---- */
  L.push('  Display Transfer Characteristics - Gamma:');
  const xferType = (d.xfer & 0xc0) >> 6;
  const n = d.xferEntries;
  if (xferType === 0) {
    L.push('    No Display Transfer Characteristics');
  } else if (xferType === 1) {
    const cnt = Math.min(n, 45);
    L.push(`    White Curve (${cnt} entries):`);
    L.push(...hexBlockLines('      ', d.xferData.slice(0, cnt), false, 15));
  } else if (xferType === 2) {
    const cnt = Math.min(n, 15);
    const chNames = ['Blue', 'Green', 'Red'];
    for (let ch = 0; ch < 3; ch++) {
      L.push(`    Sub-Channel ${ch} (${chNames[ch]}) Curve with ${cnt} entries:`);
      L.push(...hexBlockLines('      ', d.xferData.slice(15 * ch, 15 * ch + cnt), false, 16));
    }
  }
  return L;
}

/* ========================= DisplayID extension (0x70) ========================= */

/* Product type tables — upstream parse_displayid_block() product_type(). */
const DID_PRODUCT_TYPE_V1 = [
  'Extension Section',
  'Test Structure; test equipment only',
  'Display panel or other transducer, LCD or PDP module, etc.',
  'Standalone display device',
  'Television receiver',
  'Repeater/translator',
  'DIRECT DRIVE monitor',
];
const DID_PRODUCT_TYPE_V2 = [
  'Same primary use case as the base section',
  'Test Structure; test equipment only',
  'None of the listed primary use cases; generic display',
  'Television (TV) display',
  'Desktop productivity display',
  'Desktop gaming display',
  'Presentation display',
  'Head-mounted Virtual Reality (VR) display',
  'Head-mounted Augmented Reality (AR) display',
];

/* Block name table — upstream displayid_block() switch. */
const DID_DISPLAY_NAMES = {
  0x00: 'Product Identification Data Block (0x00)',
  0x01: 'Display Parameters Data Block (0x01)',
  0x02: 'Color Characteristics Data Block',
  0x03: 'Video Timing Modes Type 1 - Detailed Timings Data Block',
  0x04: 'Video Timing Modes Type 2 - Detailed Timings Data Block',
  0x05: 'Video Timing Modes Type 3 - Short Timings Data Block',
  0x06: 'Video Timing Modes Type 4 - DMT Timings Data Block',
  0x07: 'Supported Timing Modes Type 1 - VESA DMT Timings Data Block',
  0x08: 'Supported Timing Modes Type 2 - CTA-861 Timings Data Block',
  0x09: 'Video Timing Range Data Block',
  0x0a: 'Product Serial Number Data Block',
  0x0b: 'GP ASCII String Data Block',
  0x0c: 'Display Device Data Data Block',
  0x0d: 'Interface Power Sequencing Data Block',
  0x0e: 'Transfer Characteristics Data Block',
  0x0f: 'Display Interface Data Block',
  0x10: 'Stereo Display Interface Data Block (0x10)',
  0x11: 'Video Timing Modes Type 5 - Short Timings Data Block',
  0x12: 'Tiled Display Topology Data Block (0x12)',
  0x13: 'Video Timing Modes Type 6 - Detailed Timings Data Block',
  0x20: 'Product Identification Data Block (0x20)',
  0x21: 'Display Parameters Data Block (0x21)',
  0x22: 'Video Timing Modes Type 7 - Detailed Timings Data Block',
  0x23: 'Video Timing Modes Type 8 - Enumerated Timing Codes Data Block',
  0x24: 'Video Timing Modes Type 9 - Formula-based Timings Data Block',
  0x25: 'Dynamic Video Timing Range Limits Data Block',
  0x26: 'Display Interface Features Data Block',
  0x27: 'Stereo Display Interface Data Block (0x27)',
  0x28: 'Tiled Display Topology Data Block (0x28)',
  0x29: 'ContainerID Data Block',
  /* Tag 0x2a: the corpus reference build names and parses it as Type 10
     (verified on Samsung SAM75C2 EF3F6557F80C — "Video Timing Modes Type 10
     - Formula-based Timings Data Block:" plus CVT lines). The earlier
     "deliberately absent" note tracked an older reference build that printed
     the generic unknown-block line; it no longer applies. The CTA
     extended-tag 0x2a "DisplayID Type X Video Timing Data Block" is a
     separate context (the CTA et-switch), handled elsewhere. */
  0x2a: 'Video Timing Modes Type 10 - Formula-based Timings Data Block',
  0x2b: 'Adaptive Sync Data Block',
  /* Tag 0x2c (ARVR_HMD): the corpus reference build names it (verified on
     AUOA3B2 AB25EF963CE5 — "ARVR_HMD Data Block:" with a zero-length
     payload). Like upstream's stub-era ARVR parsers it carries no rich field
     decoding yet, so the generic hex dump follows the name line. */
  0x2c: 'ARVR_HMD Data Block',
  0x2d: 'ARVR_Layer Data Block',
  /* Tag 0x2e: the corpus reference build names and parses it (verified on
     AB25EF963CE5 / 2AD1C2A9809D — three half-float SDR luminance fields). */
  0x2e: 'Brightness Luminance Range Data Block',
  /* Tag 0x32: upstream's Type 10 dispatch (parse-displayid-block.cpp:1652,
     1827-1834); no corpus sample carries it yet. */
  0x32: 'Video Timing Modes Type 10 - Formula-based Timings Data Block',
  0x7e: 'Vendor-Specific Data Block (0x7e)',
  0x7f: 'Vendor-Specific Data Block (0x7f)',
  0x81: 'CTA-861 DisplayID Data Block',
};

const DID_ASPECT_NAMES = ['1:1', '5:4', '4:3', '15:9', '16:9', '16:10', '64:27', '256:135', 'undefined'];
const DID_ASPECT_RATIOS = [[1, 1], [5, 4], [4, 3], [15, 9], [16, 9], [16, 10], [64, 27], [256, 135], [0, 0]];
const DID_STEREO_NAMES = ['no 3D stereo', '3D stereo', '3D stereo depends on user action', 'reserved'];

/* Type 1/7 timing entry: print_timings("    ", &t, "DTD", flags, true) via
   parse_displayid_type_1_7_timing(). The aspect comes from the entry's field
   (not calc_ratio), and bit 7 means "preferred" below block rev 2 and
   "YCbCr 4:2:0" from rev 2 on. */
function didTimingLines(t, blockRev) {
  const aspectName = t.aspect <= 8 ? DID_ASPECT_NAMES[t.aspect] : 'reserved';
  const [hr, vr] = t.aspect <= 8 ? DID_ASPECT_RATIOS[t.aspect] : [0, 0];
  let suffix = 'aspect ' + aspectName + ', ' + (DID_STEREO_NAMES[t.stereo] || 'reserved');
  if (blockRev >= 2 && t.prefBit) suffix += ', YCbCr 4:2:0';
  if (blockRev < 2 && t.prefBit) suffix += ', preferred';
  const vactStr = String(t.displayVa) + (t.interlaced ? 'i' : '');
  const L = [timingLine('    ', 'DTD', t.ha, vactStr, t.refreshExact, hr, vr,
    t.horKhz, t.mhz, suffix)];
  L.push(...dtdDetailLines('    ', 'DTD', {
    hbl: t.hbl, hBorder: 0, hso: t.hso, hspw: t.hspw,
    vbl: t.vblOut, vBorder: 0, vso: t.vso, vspw: t.vspw,
    interlaced: t.interlaced, evenVtotal: false, raw: t.raw,
  }));
  return L;
}

/* DisplayID tag 0x26 (Display Interface Features) flag tables and the
   print_flags() helper (parse-displayid-block.cpp:18-45, 1429-1465). */
const DID_BPC444 = ['6', '8', '10', '12', '14', '16', null, null];
const DID_BPC4XX = ['8', '10', '12', '14', '16', null, null, null];
const DID_AUDIORATES = ['32', '44.1', '48', null, null, null, null, null];
const DID_COLORSPACE_EOTF_COMBINATIONS = ['sRGB', 'BT.601', 'BT.709/BT.1886',
  'Adobe RGB', 'DCI-P3', 'BT.2020', 'BT.2020/SMPTE ST 2084', null];
const DID_COLORSPACE_EOTF_RESERVED = [null, null, null, null, null, null, null, null];
const DID_COLORSPACES = ['Undefined', 'sRGB', 'BT.601', 'BT.709', 'Adobe RGB',
  'DCI-P3', 'BT.2020', 'Custom'];
const DID_EOTFS = ['Undefined', 'sRGB', 'BT.601', 'BT.1886', 'Adobe RGB',
  'DCI-P3', 'BT.2020', 'Gamma function', 'SMPTE ST 2084', 'Hybrid Log', 'Custom'];

/* Interface Type names for DisplayID tag 0x0f (parse-displayid-block.cpp:
   830-851). Index 0 (Analog) uses a sub-switch on the low nibble, so its
   table entry is unused. */
const DID_INTF_TYPES = ['Reserved', 'LVDS', 'TMDS', 'RSDS', 'DVI-D',
  'DVI-I, analog', 'DVI-I, digital', 'HDMI-A', 'HDMI-B', 'MDDI',
  'DisplayPort', 'Proprietary Digital Interface'];

/* C printf("%.4f", n / 4096.0) for the 12-bit DisplayID chromaticity
   coordinates: n/4096 is exact in binary, so only exact halves at the 5th
   decimal (n ≡ 128 mod 256) are ties — those round to even, matching
   printf; JS toFixed() would pick the larger instead. */
function didChroma4(n12) {
  const s = (n12 * 10000) / 4096;
  const fl = Math.floor(s);
  const frac = s - fl;
  const r = frac > 0.5 ? fl + 1 : frac < 0.5 ? fl : (fl % 2 === 0 ? fl : fl + 1);
  return `${Math.floor(r / 10000)}.${String(r % 10000).padStart(4, '0')}`;
}

/* print_flags(label, flagByte, flags, reverse): a zero value prints nothing;
   otherwise "label: " followed by the names of the set bits joined with ", ".
   With reverse the bit (7 - i) selects flags[i]; a NULL entry prints
   "Undefined (i)". Returns the single output line, or nothing. */
function didPrintFlags(label, flagByte, flags, reverse) {
  if (!flagByte) return [];
  const parts = [];
  for (let i = 0; i < 8; i++) {
    if (flagByte & (1 << (reverse ? 7 - i : i))) {
      parts.push(flags[i] ? flags[i] : `Undefined (${i})`);
    }
  }
  return [`${label}: ${parts.join(', ')}`];
}

function displayIdBlockLines(blk, svdAll) {
  const L = [];
  const blockRev = (blk.raw[1] || 0) & 7;
  const known = DID_DISPLAY_NAMES[blk.tag];
  if ((blk.tag === 0x03 || blk.tag === 0x22) && blk.timings) {
    L.push('  ' + known + ':');
    if (blk.tag === 0x22 && blockRev >= 1 && ((blk.raw[1] || 0) & 0x08)) {
      /* Upstream dispatch (parse-displayid-block.cpp:1795-1796): rev 1+
         Type 7 blocks with flags bit 3 set announce DSC pass-through before
         their timings (verified on 532FB0079A76, rev byte 0x09). */
      L.push('    These timings support DSC pass-through');
    }
    for (const t of blk.timings) L.push(...didTimingLines(t, blockRev));
    return L;
  }
  if (blk.tag === 0x24 && blk.type9) {
    /* Type 9 Formula-based Timings — upstream
       parse_displayid_type_9_timing() (parse-displayid-block.cpp:1333-1376):
       6-byte entries printed as CVT lines with an "aspect H:V, <stereo>"
       suffix and the RB label (RBv2 for the corpus Dell blocks). */
    L.push('  ' + known + ':');
    for (const e of blk.type9) {
      const rbRaw = e.flags & 0x07;
      const stereo = ['no 3D stereo', '3D stereo',
        '3D stereo depends on user action', 'reserved'][(e.flags >> 5) & 3];
      const t = {
        hact: e.hact, vact: e.vact, interlaced: false,
        rb: rbRaw === 1 ? RB_CVT_V1 : rbRaw === 2 ? RB_CVT_V2 : RB_NONE,
      };
      const [hr, vr] = ratioOf(e.hact, e.vact);
      t.hratio = hr;
      t.vratio = vr;
      edidCvtMode(e.refresh, t);
      const htotal = t.hact + t.hfp + t.hsync + t.hbp + 2 * t.hborder;
      const vtotal = t.vact + t.vfp + t.vsync + t.vbp + 2 * t.vborder;
      const parts = [];
      const rbLabel = rbRaw === 1 ? 'RB' : rbRaw === 2 ? 'RBv2' : '';
      if (rbLabel) parts.push(rbLabel);
      parts.push(`aspect ${hr}:${vr}, ${stereo}`);
      if (e.flags & 0x10) parts.push('refresh rate * (1000/1001) supported');
      L.push(timingLine('    ', 'CVT', t.hact, String(t.vact),
        t.pixclkKhz * 1000.0 / (htotal * vtotal),
        hr, vr,
        t.pixclkKhz / htotal, t.pixclkKhz / 1000.0,
        parts.join(', ')));
    }
    return L;
  }
  if ((blk.tag === 0x2a || blk.tag === 0x32) && blk.type10) {
    /* Type 10 Formula-based Timings — upstream
       parse_displayid_type_10_timing() (parse-displayid-block.cpp:1373-1427):
       the same 6-byte CVT entry layout as Type 9, plus RB v3 and the
       0x10/0x80 flag suffixes ("refresh rate * (1000/1001) supported" for
       RBv2, "hblank is 160 pixels" for RBv3, "YCbCr 4:2:0" for bit 7). The
       corpus reference build maps tag 0x2a here (verified on EF3F6557F80C). */
    L.push('  ' + known + ':');
    for (const e of blk.type10) {
      const rbRaw = e.flags & 0x07;
      const stereo = DID_STEREO_NAMES[(e.flags >> 5) & 3] || 'reserved';
      const t = {
        hact: e.hact, vact: e.vact, interlaced: false,
        rb: rbRaw === 1 ? RB_CVT_V1 : rbRaw === 2 ? RB_CVT_V2
          : rbRaw === 3 ? RB_CVT_V3 : RB_NONE,
      };
      const [hr, vr] = ratioOf(e.hact, e.vact);
      t.hratio = hr;
      t.vratio = vr;
      edidCvtMode(e.refresh, t);
      const htotal = t.hact + t.hfp + t.hsync + t.hbp + 2 * t.hborder;
      const vtotal = t.vact + t.vfp + t.vsync + t.vbp + 2 * t.vborder;
      const parts = [];
      const rbLabel = rbRaw === 1 ? 'RB' : rbRaw === 2 ? 'RBv2'
        : rbRaw === 3 ? 'RBv3' : '';
      if (rbLabel) parts.push(rbLabel);
      parts.push(`aspect ${hr}:${vr}, ${stereo}`);
      if (e.flags & 0x10) {
        if (rbRaw === 2) parts.push('refresh rate * (1000/1001) supported');
        else if (rbRaw === 3) parts.push('hblank is 160 pixels');
      }
      if (e.flags & 0x80) parts.push('YCbCr 4:2:0');
      L.push(timingLine('    ', 'CVT', t.hact, String(t.vact),
        t.pixclkKhz * 1000.0 / (htotal * vtotal),
        hr, vr,
        t.pixclkKhz / htotal, t.pixclkKhz / 1000.0,
        parts.join(', ')));
    }
    return L;
  }
  if (blk.tag === 0x23 && blk.type8) {
    /* Type 8 Enumerated Timing Codes — upstream dispatch
       (parse-displayid-block.cpp:1801-1816): revision bit 3 selects 16-bit
       over 8-bit codes and bits 6-7 select the code type. No corpus sample
       carries this tag yet; the lines reuse the DMT/VIC/HDMI VIC helpers of
       the CTA renderers (unknown DMT ids are skipped, as in the 0x07 block). */
    L.push('  ' + known + ':');
    for (const c of blk.type8.codes) {
      if (blk.type8.type === 0) {
        const row = DMT_BY_ID[c];
        if (!row) continue;
        const v = dmtTimings(row);
        L.push(timingLine('    ', v.type, v.hact, v.vactStr, v.refresh,
          v.hr, v.vr, v.horKhz, v.mhz, v.suffix));
      } else if (blk.type8.type === 1) {
        L.push(vicLine('    ', c));
      } else if (blk.type8.type === 2) {
        const v = c && c <= HDMI_MODE_MAP.length ? vicInfo(HDMI_MODE_MAP[c - 1]) : null;
        L.push(v ? timingLine('    ', 'HDMI VIC ' + c, v.hact, v.vactStr, v.refresh,
          v.hr, v.vr, v.horKhz, v.mhz, '')
          : `    Unknown (HDMI VIC ${c})`);
      }
    }
    return L;
  }
  if ((blk.tag === 0x10 || blk.tag === 0x27) && blk.stereo) {
    /* Stereo Display Interface — upstream
       parse_displayid_stereo_display_intf() (parse-displayid-block.cpp:
       827-916). Tags 0x10 (v1) and 0x27 (v2) share the layout; the usage
       line comes from flags bits 6-7 and the mode from payload byte 1. */
    const s = blk.stereo;
    L.push('  ' + known + ':');
    const usage = ['Timings that explicitly report 3D capability',
      'Timings that explicitly report 3D capability & Timing Codes listed here',
      'All listed timings',
      'Only Timings Codes listed here'][(s.flags >> 6) & 3];
    if (usage) L.push('    ' + usage);
    switch (s.mode) {
      case 0x00:
        L.push(`    Field Sequential Stereo (L/R Polarity: ${(s.desc[0] & 1) ? '0/1' : '1/0'})`);
        break;
      case 0x01:
        L.push(`    Side-by-side Stereo (Left Half = ${(s.desc[0] & 1) ? 'Right' : 'Left'} Eye View)`);
        break;
      case 0x02: {
        L.push('    Pixel Interleaved Stereo:');
        for (let y = 0; y < 8; y++) {
          const v = s.desc[y] || 0;
          let row = '      ';
          for (let b = 7; b >= 0; b--) row += (v & (1 << b)) ? 'L' : 'R';
          L.push(row);
        }
        break;
      }
      case 0x03: {
        L.push('    Dual Interface, Left and Right Separate');
        L.push(`      Carries the ${(s.desc[0] & 1) ? 'Right' : 'Left'}-eye view`);
        const mir = ['No mirroring', 'Left/Right mirroring', 'Top/Bottom mirroring', 'Reserved'];
        L.push('      ' + (mir[(s.desc[0] >> 1) & 3] || 'Reserved'));
        break;
      }
      case 0x04:
        L.push(`    Multi-View: ${s.desc[0] || 0} views, Interleaving Method Code: ${s.desc[1] || 0}`);
        break;
      case 0x05:
        L.push(`    Stacked Frame Stereo (Top Half = ${(s.desc[0] & 1) ? 'Right' : 'Left'} Eye View)`);
        break;
      case 0xff:
        L.push('    Proprietary');
        break;
      default:
        L.push('    Reserved');
        break;
    }
    for (const c of s.codes) {
      if (c.type === 0) {
        const row = DMT_BY_ID[c.code];
        if (!row) continue;
        const v = dmtTimings(row);
        L.push(timingLine('    ', v.type, v.hact, v.vactStr, v.refresh,
          v.hr, v.vr, v.horKhz, v.mhz, v.suffix));
      } else if (c.type === 1) {
        L.push(vicLine('    ', c.code));
      } else if (c.type === 2) {
        const v = c.code && c.code <= HDMI_MODE_MAP.length
          ? vicInfo(HDMI_MODE_MAP[c.code - 1]) : null;
        L.push(v ? timingLine('    ', 'HDMI VIC ' + c.code, v.hact, v.vactStr, v.refresh,
          v.hr, v.vr, v.horKhz, v.mhz, '')
          : `    Unknown (HDMI VIC ${c.code})`);
      }
    }
    return L;
  }
  if (blk.tag === 0x2e && blk.lumRange) {
    /* Brightness Luminance Range — three IEEE 754 half-float fields printed
       like the 0x21 luminance values; verified against the corpus reference
       build (AB25EF963CE5, 2AD1C2A9809D). */
    const r = blk.lumRange;
    L.push('  ' + known + ':');
    L.push(`    Minimum SDR Luminance (Full Coverage): ${r.min}`);
    L.push(`    Maximum Suggested SDR Luminance (Full Coverage): ${r.maxSuggested}`);
    L.push(`    Maximum Boost SDR Luminance: ${r.boost}`);
    return L;
  }
  if (blk.tag === 0x0a || blk.tag === 0x0b) {
    L.push('  ' + known + ':');
    L.push(`    Text: '${E.extractText(blk.raw, 3, blk.len).text}'`);
    return L;
  }
  if (blk.tag === 0x7f && blk.apple && blk.apple.oui === 0x0010fa) {
    /* Apple vendor-specific block — upstream parse_displayid_apple(): the
       header carries "(0x7f) (Apple), OUI 00-10-FA", then a Type/Version
       line (type 1 is named) and a hex dump of the payload after them. */
    const a = blk.apple;
    L.push('  Vendor-Specific Data Block (0x7f) (Apple), OUI ' + ouiStr(a.oui) + ':');
    L.push('    Type: ' + (a.type === 1
      ? `BLC Info/Corrections, Version: ${a.version}`
      : `${a.type}, Version: ${a.version}`));
    L.push(...hexBlockLines('    ', a.payload, true));
    return L;
  }
  if (blk.tag === 0x25 && blk.dynRange) {
    const d = blk.dynRange;
    L.push('  ' + known + ':');
    L.push(`    Minimum Pixel Clock: ${d.minPixclk} kHz`);
    L.push(`    Maximum Pixel Clock: ${d.maxPixclk} kHz`);
    L.push(`    Minimum Vertical Refresh Rate: ${d.minRefresh} Hz`);
    L.push(`    Maximum Vertical Refresh Rate: ${d.maxRefresh} Hz`);
    L.push(`    Seamless Dynamic Video Timing Support: ${d.seamless ? 'Yes' : 'No'}`);
    return L;
  }
  if (blk.tag === 0x26) {
    /* Display Interface Features Data Block — upstream
       parse_displayid_interface_features() (parse-displayid-block.cpp:
       1467-1522). The first length gate (min 9, max 118) hex-dumps the
       payload and returns on failure; its fail() line is masked, so a
       len < 9 block ends up as just the name + payload hex (the same
       shape the generic fallback would produce). */
    L.push('  ' + known + ':');
    const x = blk.raw;
    const len = x[2];
    if (len < 9 || len > 118) {
      if (len > 0) L.push(...hexBlockLines('    ', x.slice(3), true));
      return L;
    }
    if (len > 0) L.push(...didPrintFlags('    Supported bpc for RGB encoding', x[3], DID_BPC444));
    if (len > 1) L.push(...didPrintFlags('    Supported bpc for YCbCr 4:4:4 encoding', x[4], DID_BPC444));
    if (len > 2) L.push(...didPrintFlags('    Supported bpc for YCbCr 4:2:2 encoding', x[5], DID_BPC4XX));
    if (len > 3) L.push(...didPrintFlags('    Supported bpc for YCbCr 4:2:0 encoding', x[6], DID_BPC4XX));
    if (len > 4 && x[7]) L.push(`    Minimum pixel rate at which YCbCr 4:2:0 encoding is supported: ${(74.25 * x[7]).toFixed(3)} MHz`);
    if (len > 5) L.push(...didPrintFlags('    Supported audio capability and features (kHz)', x[8], DID_AUDIORATES, true));
    if (len > 6) L.push(...didPrintFlags('    Supported color space and EOTF standard combination 1', x[9], DID_COLORSPACE_EOTF_COMBINATIONS));
    if (len > 7) L.push(...didPrintFlags('    Supported color space and EOTF standard combination 2', x[10], DID_COLORSPACE_EOTF_RESERVED));
    let i = 0;
    if (len > 8 && x[11]) {
      let combos = '    Supported color space and EOTF additional combinations:';
      let broke = false;
      for (i = 0; i < x[11]; i++) {
        if (i > 6) {
          L.push(combos);
          L.push(`    Number of additional color space and EOTF combinations (${x[11]}) is greater than allowed (7).`);
          broke = true;
          break;
        }
        if (i + 10 > len) {
          L.push(combos);
          L.push(`    Number of additional color space and EOTF combinations (${x[11]}) is too many to fit in block (${len - 9}).`);
          broke = true;
          break;
        }
        let colorspace = 'Out of range';
        let eotf = 'Out of range';
        const ci = (x[12 + i] >> 4) & 0xf;
        const ei = x[12 + i] & 0xf;
        if (ci < DID_COLORSPACES.length) colorspace = DID_COLORSPACES[ci];
        if (ei < DID_EOTFS.length) eotf = DID_EOTFS[ei];
        if (i > 0) combos += ', ';
        combos += (colorspace === eotf) ? colorspace : `${colorspace}/${eotf}`;
      }
      if (!broke) L.push(combos);
    }
    /* Final gate check(x, 9 + i, 9 + i, 9 + i): the fail line is masked;
       only the trailing-byte hex dump (when len > 9 + i) is visible. */
    if (len > 9 + i) L.push(...hexBlockLines('    ', x.slice(3 + 9 + i), true));
    return L;
  }
  if (blk.tag === 0x02) {
    /* Color Characteristics Data Block — upstream
       parse_displayid_color_characteristics() (parse-displayid-block.cpp:
       225-264; corpus LEN65ED D13065B7CBED). x = the whole block: x[1]
       carries the CIE year (bit 7) and the transfer-characteristics
       identifier (bits 3-6); x[3] (payload[0]) carries temporal/spatial
       (bit 7), the primary count (bits 4-6) and the white-point count
       (bits 0-3). Each point is 3 bytes packing two 12-bit coordinates
       (/4096). With no primaries a std_colorspace_ids name replaces them
       and consumes one extra byte. The revision check only warns (masked). */
    L.push('  ' + known + ':');
    const x = blk.raw;
    const xferId = (x[1] >> 3) & 0x0f;
    const numWhite = x[3] & 0x0f;
    const numPrim = (x[3] >> 4) & 0x07;
    L.push(`    Uses ${(x[3] & 0x80) ? 'temporal' : 'spatial'} color`);
    L.push(`    Uses ${(x[1] & 0x80) ? 1976 : 1931} CIE (x, y) coordinates`);
    if (xferId) L.push(`    Associated with Transfer Characteristics Data Block with Identifier ${xferId}`);
    let off = 4;
    if (!numPrim) {
      const spaces = ['sRGB', 'BT.601', 'BT.709', 'Adobe RGB', 'DCI-P3',
        'NTSC', 'EBU', 'Adobe Wide Gamut RGB', 'DICOM'];
      L.push('    Uses color space ' + (x[4] < spaces.length ? spaces[x[4]] : 'Reserved'));
      off++;
    }
    for (let i = 0; i < numPrim; i++) {
      const idx = off + 3 * i;
      if (idx + 2 >= x.length) break;
      L.push(`    Primary #${i}: (${didChroma4(x[idx] | ((x[idx + 1] & 0x0f) << 8))}, `
        + `${didChroma4(((x[idx + 1] & 0xf0) >> 4) | (x[idx + 2] << 4))})`);
    }
    off += 3 * numPrim;
    for (let i = 0; i < numWhite; i++) {
      const idx = off + 3 * i;
      if (idx + 2 >= x.length) break;
      L.push(`    White point #${i}: (${didChroma4(x[idx] | ((x[idx + 1] & 0x0f) << 8))}, `
        + `${didChroma4(((x[idx + 1] & 0xf0) >> 4) | (x[idx + 2] << 4))})`);
    }
    return L;
  }
  if (blk.tag === 0x0f) {
    /* Display Interface Data Block — upstream parse_displayid_display_intf()
       (parse-displayid-block.cpp:821-901; corpus LEN65ED D13065B7CBED).
       check_displayid_datablock_length(x, 10, 10): any length other than 10
       fails (masked) and hex-dumps the payload — the same shape as the
       generic fallback, so only len === 10 is decoded here. The revision
       check only warns (masked). x = the whole block: x[0] tag, x[1]
       revision, x[2] length, x[3..] payload. */
    L.push('  ' + known + ':');
    const x = blk.raw;
    if (blk.len !== 10) {
      if (blk.len > 0) L.push(...hexBlockLines('    ', x.slice(3), true));
      return L;
    }
    const itype = x[3] >> 4;
    const inib = x[3] & 0xf;
    let itypeName;
    if (itype === 0) {
      itypeName = ['Analog 15HD/VGA', 'Analog VESA NAVI-V (15HD)', 'Analog VESA NAVI-D'][inib] || 'Reserved';
    } else {
      itypeName = DID_INTF_TYPES[itype] || 'Reserved';
    }
    L.push('    Interface Type: ' + itypeName);
    if (itype) L.push('    Number of Links: ' + inib);
    L.push(`    Interface Standard Version: ${x[4] >> 4}.${x[4] & 0xf}`);
    L.push(...didPrintFlags('    Supported bpc for RGB encoding', x[5], DID_BPC444));
    L.push(...didPrintFlags('    Supported bpc for YCbCr 4:4:4 encoding', x[6], DID_BPC444));
    L.push(...didPrintFlags('    Supported bpc for YCbCr 4:2:2 encoding', x[7], DID_BPC4XX));
    const cp = x[8] & 0xf;
    const cpName = ['None', 'HDCP ', 'DTCP ', 'DPCP '][cp] || 'Reserved ';
    L.push('    Supported Content Protection: ' + cpName + (cp ? `${x[9] >> 4}.${x[9] & 0xf}` : ''));
    const ssV = ((x[0x0a] & 0xf) / 10).toFixed(1);
    const ssName = ['None', `Down Spread ${ssV}%`, `Center Spread ${ssV}%`, 'Reserved'][x[0x0a] >> 6] || 'Reserved';
    L.push('    Spread Spectrum: ' + ssName);
    if (itype === 1) {
      /* LVDS extras (parse-displayid-block.cpp:878-891). */
      L.push(`    LVDS Color Mapping: ${(x[0x0b] & 0x10) ? '6 bit compatible' : 'normal'} mode`);
      if (x[0x0b] & 0x08) L.push('    LVDS supports 2.8V');
      if (x[0x0b] & 0x04) L.push('    LVDS supports 12V');
      if (x[0x0b] & 0x02) L.push('    LVDS supports 5V');
      if (x[0x0b] & 0x01) L.push('    LVDS supports 3.3V');
      L.push(`    LVDS ${(x[0x0c] & 0x04) ? 'Fixed' : 'DE'} Mode`);
      if (x[0x0c] & 0x04) L.push(`    LVDS ${(x[0x0c] & 0x02) ? 'Low' : 'High'} Signal Level`);
      else L.push(`    LVDS DE Polarity Active ${(x[0x0c] & 0x02) ? 'Low' : 'High'}`);
      L.push(`    LVDS Shift Clock Data Strobe at ${(x[0x0c] & 0x01) ? 'Rising' : 'Falling'} Edge`);
    } else if (itype === 0x0b) {
      /* Proprietary Digital Interface extras (parse-displayid-block.cpp:892-899). */
      L.push(`    PDI ${(x[0x0b] & 0x04) ? 'Fixed' : 'DE'} Mode`);
      if (x[0x0b] & 0x04) L.push(`    PDI ${(x[0x0b] & 0x02) ? 'Low' : 'High'} Signal Level`);
      else L.push(`    PDI DE Polarity Active ${(x[0x0b] & 0x02) ? 'Low' : 'High'}`);
      L.push(`    PDI Shift Clock Data Strobe at ${(x[0x0b] & 0x01) ? 'Rising' : 'Falling'} Edge`);
    }
    return L;
  }
  if (blk.tag === 0x2b && blk.adaptiveSync) {
    /* Descriptor flag bit 4 (0x10) selects "Supports Seamless Transition",
       printed between the V-Total line and the 'Max Single Frame Duration
       Increase' line. The corpus build DOES emit it for descriptors that set
       the bit (TMA2031 4E5062FFC12C: desc#1 flags 0x37 prints it, desc#2
       flags 0x27 does not) — the earlier "never prints" note was a wrong
       generalisation from samples whose descriptors never set bit 4. */
    L.push('  ' + known + ':');
    let n = 1;
    for (const d of blk.adaptiveSync.descs) {
      L.push(`    Descriptor #${n++}:`);
      L.push('      ' + ((d.flags & 1) ? '' : 'Non-') + 'Native Panel Range');
      const v = (d.flags >> 2) & 3;
      if (v === 0) L.push('      Fixed Average V-Total');
      else if (v === 1) L.push('      Fixed Average V-Total and Adaptive V-Total');
      else L.push(`      Reserved ${v}`);
      if (d.flags & 0x10)
        L.push('      Supports Seamless Transition');
      if (d.flags & 0x02)
        L.push("      'Max Single Frame Duration Increase' field value without jitter impact");
      if (d.flags & 0x20)
        L.push("      'Max Single Frame Duration Decrease' field value without jitter impact");
      L.push(`      Max Duration Increase: ${d.maxInc.toFixed(2)} ms`);
      L.push(`      Max Duration Decrease: ${d.maxDec.toFixed(2)} ms`);
      L.push(`      Min Refresh Rate: ${d.minRefresh} Hz`);
      L.push(`      Max Refresh Rate: ${d.maxRefresh} Hz`);
    }
    return L;
  }
  if (blk.tag === 0x81 && blk.ctaBlocks) {
    /* CTA-861 DisplayID Data Block: the payload is a packed sequence of CTA
       data blocks, rendered with the CTA block renderer (1B091220693E). */
    L.push('  ' + known + ':');
    for (const cb of blk.ctaBlocks) L.push(...ctaBlockLines(cb, svdAll));
    return L;
  }
  if (blk.tag === 0x07 && blk.dmtIds) {
    /* Supported Timing Modes Type 1 (VESA DMT): one timing line per set
       bitmap bit — upstream parse-displayid-block.cpp:2612-2620. */
    L.push('  ' + known + ':');
    for (const id of blk.dmtIds) {
      const row = DMT_BY_ID[id];
      if (!row) continue;
      const v = dmtTimings(row);
      L.push(timingLine('    ', 'DMT 0x' + hx2(id), v.hact, v.vactStr, v.refresh,
        v.hr, v.vr, v.horKhz, v.mhz, v.suffix));
    }
    return L;
  }
  if ((blk.tag === 0x00 || blk.tag === 0x20) && blk.productId) {
    /* Product Identification Data Block — upstream
       parse_displayid_product_id() (spill :93-133). Tag 0x00 with a zero
       OUI prints no name line (data_block_oui ignorezeros); tag 0x20
       always prints it. */
    const p = blk.productId;
    if (blk.tag === 0x20 || p.oui) {
      L.push(`  ${known}, OUI ${ouiStr(p.oui)}:`);
    }
    if (p.nameInvalid) return L;
    L.push(`    Product Code: ${p.code}`);
    if (p.serial) L.push(`    Serial Number: ${p.serial}`);
    const year = 2000 + p.year;
    const ym = (p.week === 0xff ? 'Model Year' : 'Year of Manufacture') + `: ${year}`;
    L.push('    ' + (p.week && p.week <= 0x36 ? ym + `, Week ${p.week}` : ym));
    if (p.name) L.push(`    Product ID: ${p.name}`);
    return L;
  }
  if (blk.tag === 0x21) {
    /* Display Parameters Data Block (v2) — upstream
       parse_displayid_parameters_v2() (spill :1207-1321). */
    L.push('  ' + known + ':');
    if (!blk.params2) return L; /* wrong length: the fail line is masked */
    const p = blk.params2;
    const mmW = p.intMm ? String(Math.round(p.imgW / 10)) : (p.imgW / 10).toFixed(1);
    const mmH = p.intMm ? String(Math.round(p.imgH / 10)) : (p.imgH / 10).toFixed(1);
    L.push(`    Image size: ${mmW} mm x ${mmH} mm`);
    L.push(`    Display native pixel format: ${p.w}x${p.h}`);
    const scanNames = ['Left to Right, Top to Bottom', 'Right to Left, Top to Bottom',
      'Top to Bottom, Right to Left', 'Bottom to Top, Right to Left',
      'Right to Left, Bottom to Top', 'Left to Right, Bottom to Top',
      'Bottom to Top, Left to Right', 'Top to Bottom, Left to Right'];
    L.push('    Scan Orientation: ' + scanNames[p.flags & 7]);
    const lumInfo = (p.flags >> 3) & 3;
    L.push('    Luminance Information: ' + (lumInfo === 0 ? 'Minimum guaranteed value'
      : lumInfo === 1 ? 'Guidance for the Source device' : 'Reserved'));
    L.push('    Color Information: CIE ' + ((p.flags & 0x40) ? 1976 : 1931));
    L.push('    Audio Speaker Information: ' + ((p.flags & 0x80) ? 'not integrated' : 'integrated'));
    L.push('    Native Color Chromaticity:');
    /* The reference prints these with printf("%.6f"), whose glibc default
       rounding is half-to-even; JS toFixed rounds half away from zero. The
       chroma values are raw/4096 (exact binary), so a 6-decimal tie is exact
       and detectable: 160/4096 = 0.0390625 -> ref "0.039062", toFixed
       "0.039063" (AUO 2AD1C2A9809D / 717AA265EADF). Round the scaled integer
       half-to-even, then format it as integer/1e6 to avoid toFixed entirely. */
    const c6 = (n) => {
      const s = n * 1e6;
      const f = Math.floor(s);
      const frac = s - f;
      const r = frac > 0.5 ? f + 1 : frac < 0.5 ? f : (f % 2 === 0 ? f : f + 1);
      const t = String(r).padStart(7, '0');
      return t.slice(0, -6) + '.' + t.slice(-6);
    };
    L.push(`      Primary #1:  (${c6(p.prim1.x)}, ${c6(p.prim1.y)})`);
    L.push(`      Primary #2:  (${c6(p.prim2.x)}, ${c6(p.prim2.y)})`);
    L.push(`      Primary #3:  (${c6(p.prim3.x)}, ${c6(p.prim3.y)})`);
    L.push(`      White Point: (${c6(p.white.x)}, ${c6(p.white.y)})`);
    L.push(`    Native Maximum Luminance (Full Coverage): ${p.lumMaxFull}`);
    L.push(`    Native Maximum Luminance (10% Rectangular Coverage): ${p.lumMax10}`);
    L.push(`    Native Minimum Luminance: ${p.lumMin}`);
    /* The corpus build's nat_col_depth table starts at "6" (no "Not
       defined" placeholder) and indexes the raw field value directly, so
       it prints one step above current upstream for the same byte: field
       value 2 → "10 bpc", value 3 → "12 bpc" (verified across all 196
       corpus samples carrying this block). */
    const depthNames = ['6', '8', '10', '12', '16'];
    L.push('    Native Color Depth: ' + (p.colorDepth === 0 ? 'Not defined'
      : depthNames[p.colorDepth] ? depthNames[p.colorDepth] + ' bpc' : 'Reserved'));
    const techNames = ['Not Specified', 'Active Matrix LCD', 'Organic LED'];
    L.push('    Display Device Technology: ' + (techNames[p.tech] || 'Reserved'));
    if (p.blockRev) {
      L.push('    Display Device Theme Preference: '
        + (p.darkTheme ? 'Dark Theme Preferred' : 'No Preference'));
    }
    if (p.gamma !== 0xff) {
      L.push(`    Native Gamma EOTF: ${((100 + p.gamma) / 100).toFixed(2)}`);
    }
    return L;
  }
  if ((blk.tag === 0x12 || blk.tag === 0x28) && blk.tiled) {
    /* Tiled display topology — upstream
       parse_displayid_tiled_display_topology(); tag 0x12 (DisplayID v1)
       prints the vendor ID as three ASCII characters, tag 0x28 (v2) as
       three hex bytes ("XX-XX-XX", parse-displayid-block.cpp:1021-1026). */
    const t = blk.tiled;
    L.push('  ' + known + ':');
    L.push('    Capabilities:');
    const onlyTile = ['Undefined', 'Image is displayed at the Tile Location',
      'Image is scaled to fit the entire tiled display', 'Image is cloned to all other tiles'];
    L.push('      Behavior if it is the only tile: '
      + (onlyTile[t.capabilities & 7] || 'Reserved'));
    const fewerTiles = ['Undefined', 'Image is displayed at the Tile Location'];
    L.push('      Behavior if more than one tile and fewer than total number of tiles: '
      + (fewerTiles[(t.capabilities >> 3) & 3] || 'Reserved'));
    L.push('    Tiled display consists of '
      + (t.capabilities & 0x80
        ? 'a single physical display enclosure'
        : 'multiple physical display enclosures'));
    L.push(`    Num horizontal tiles: ${t.numHTiles} Num vertical tiles: ${t.numVTiles}`);
    L.push(`    Tile location: ${t.tileHLocation}, ${t.tileVLocation}`);
    L.push(`    Tile resolution: ${t.tileWidth}x${t.tileHeight}`);
    if (t.capabilities & 0x40) {
      if (t.pixMult) {
        L.push(`    Top bezel size: ${fmtC(t.pixMult * t.bezelTop / 10, 1)} pixels`);
        L.push(`    Bottom bezel size: ${fmtC(t.pixMult * t.bezelBottom / 10, 1)} pixels`);
        L.push(`    Right bezel size: ${fmtC(t.pixMult * t.bezelRight / 10, 1)} pixels`);
        L.push(`    Left bezel size: ${fmtC(t.pixMult * t.bezelLeft / 10, 1)} pixels`);
      }
      L.push(`    Tile resolution: ${t.tileWidth}x${t.tileHeight}`);
    }
    L.push('    Tiled Display Manufacturer/Vendor ID: '
      + (blk.tag === 0x28
        ? t.vendorId.map((c) => c.toString(16).padStart(2, '0').toUpperCase()).join('-')
        : t.vendorId.map((c) => String.fromCharCode(c)).join('')));
    L.push(`    Tiled Display Product ID Code: ${t.productId}`);
    if (t.serial) L.push(`    Tiled Display Serial Number: ${t.serial}`);
    return L;
  }
  if (blk.tag === 0x29 && blk.containerId) {
    /* ContainerID — containerid2s(): 8-4-4-4-12 lowercase hex groups of the
       16 data bytes, in file order. */
    L.push('  ' + known + ':');
    const h = blk.containerId.map((b) => b.toString(16).padStart(2, '0')).join('');
    L.push('    Container ID: ' + h.slice(0, 8) + '-' + h.slice(8, 12)
      + '-' + h.slice(12, 16) + '-' + h.slice(16, 20) + '-' + h.slice(20));
    return L;
  }
  if (blk.tag === 0x01 && blk.params) {
    /* Display Parameters — upstream parse_displayid_parameters(): image size
       (0.1 mm units), native pixel format, feature flag bits, gamma (0xff =
       absent), aspect ratio and dynamic bpc nibbles. */
    const p = blk.params;
    L.push('  ' + known + ':');
    L.push(`    Image size: ${(p.imgW / 10).toFixed(1)} mm x ${(p.imgH / 10).toFixed(1)} mm`);
    L.push(`    Display native pixel format: ${p.w}x${p.h}`);
    const FEATURE_FLAGS = [
      'De-interlacing',
      'Support ACP, ISRC1, or ISRC2packets',
      'Fixed pixel format',
      'Fixed timing',
      'Power management (DPM)',
      'Audio input override',
      'Separate audio inputs provided',
      'Audio support on video interface',
    ];
    if (p.flags) {
      L.push('    Feature support flags:');
      for (let i = 0; i < 8; i++) {
        if (p.flags & (1 << i)) L.push('      ' + FEATURE_FLAGS[i]);
      }
    }
    if (p.gamma !== 0xff) L.push(`    Gamma: ${((p.gamma + 100) / 100).toFixed(2)}`);
    L.push(`    Aspect ratio: ${((p.aspect + 100) / 100).toFixed(2)}`);
    L.push(`    Dynamic bpc native: ${(p.bpc & 0xf) + 1}`);
    L.push(`    Dynamic bpc overall: ${((p.bpc >> 4) & 0xf) + 1}`);
    return L;
  }
  if (blk.tag === 0x7e && blk.vesa) {
    /* VESA vendor-specific DisplayID block — upstream parse_displayid_vesa():
       data structure type, colorspace/EOTF handling, adjacent-panel overlap
       and Multi-SST operation; DSC bpp line only when len >= 7. */
    const v = blk.vesa;
    const p = v.payload;
    L.push('  Vendor-Specific Data Block (0x7e) (VESA), OUI ' + ouiStr(v.oui) + ':');
    const dst = p[0] & 7;
    L.push('    Data Structure Type: '
      + (dst === 0 ? 'eDP' : dst === 1 ? 'DP' : `Reserved (${dst})`));
    L.push('    Default Colorspace and EOTF Handling: '
      + (p[0] & 0x80
        ? 'Native as specified in the Display Parameters DB'
        : 'sRGB'));
    L.push(`    Number of Pixels in Hor Pix Cnt Overlapping an Adjacent Panel: ${p[1] & 0xf}`);
    const mst = (p[1] >> 5) & 3;
    L.push('    Multi-SST Operation: ' + (mst === 0 ? 'Not Supported'
      : mst === 1 ? 'Two Streams (number of links shall be 2 or 4)'
      : mst === 2 ? 'Four Streams (number of links shall be 4)'
      : 'Reserved'));
    if (v.len >= 7) {
      const bpp = (p[2] & 0x3f) + (p[3] & 0x0f) / 16.0;
      L.push(`    Pass through timing's target DSC bits per pixel: ${bpp.toFixed(4)}`);
    }
    return L;
  }
  if (blk.vesaOui) {
    /* Vendor-specific block with a non-structured OUI (e.g. Apple's OUI in
       a 0x7e block, or a zero OUI): upstream prints the name via
       data_block_oui(), then the dispatch default hex-dumps the payload
       after the OUI (parse-displayid-block.cpp:2554-2567, 2735). */
    const v = blk.vesaOui;
    L.push('  Vendor-Specific Data Block (0x' + hx2(v.tag) + ')'
      + (v.vendor ? ` (${v.vendor}), OUI ${ouiStr(v.oui)}:` : `, OUI ${ouiStr(v.oui)}:`));
    if (v.data.length) L.push(...hexBlockLines('    ', v.data, true));
    return L;
  }
  /* Known types without a parser here yet, and unknown tags: the reference
     prints the name (unknown tags carry "(0xNN, length L)") followed by the
     payload hex dump (hex_block is unconditional; only block_hex_dump is
     opt-in). */
  L.push('  ' + (known || `Unknown DisplayID Data Block (0x${hx2(blk.tag)}, length ${blk.len})`) + ':');
  L.push(...hexBlockLines('    ', blk.raw.slice(3), true));
  return L;
}

/* The first DisplayID extension in file order is the "base block": only it
   prints the product-type line (upstream dispid.is_base_block). */
function isFirstDidExtension(model, extIdx) {
  for (let i = 0; i < extIdx; i++) {
    if (model.bytes[(i + 1) * 128] === 0x70) return false;
  }
  return true;
}

function displayIdExtensionLines(model, extIdx, isFirstDid) {
  const b = model.bytes;
  const base = (extIdx + 1) * 128;
  const ext = model.extensions[extIdx];
  const L = [`Block ${extIdx + 1}, DisplayID Extension Block:`];
  L.push(`  Version: ${ext.versionMajor}.${ext.versionMinor}`);
  L.push(`  Extension Count: ${ext.extCount}`);
  if (isFirstDid) {
    const isV2 = ext.versionMajor >= 2;
    const heading = isV2 ? 'Display Product Primary Use Case' : 'Display Product Type';
    const table = isV2 ? DID_PRODUCT_TYPE_V2 : DID_PRODUCT_TYPE_V1;
    const pt = ext.prodType;
    L.push(pt < table.length ? `  ${heading}: ${table[pt]}` : `  Unknown ${heading} (0x${hx2(pt)})`);
  }
  for (const blk of ext.blocks || []) L.push(...displayIdBlockLines(blk, model.ctaSvdAll));
  /* Upstream displayid_block() prints "Filler:" plus a hex dump of the
     trailing bytes when they don't form a clean zero terminator
     (parse-displayid-block.cpp:2474-2502). */
  if (ext.filler) {
    L.push('  Filler:');
    L.push(...hexBlockLines('    ', ext.filler, true));
  }
  /* Inner DisplayID checksum: do_checksum("  ", x + 1, length + 5, length +
     4) — the stored byte sits at x[5 + length] and the sum covers
     x[1 .. 5 + length). Trailing unused space is NOT reported here: the
     inner do_checksum() call passes unused_bytes = 0; it belongs to the
     outer block checksum line (otherExtensionLines, edid-decode.cpp:1382). */
  const end = 5 + ext.length;
  const stored = b[base + end] || 0;
  let sum = 0;
  for (let i = 1; i < end; i++) sum += b[base + i] || 0;
  let line = `  Checksum: 0x${hx2(stored)}`;
  if (((stored + sum) & 0xff) !== 0) line += ` (should be 0x${hx2((-sum) & 0xff)})`;
  L.push(line);
  return L;
}

/* VTB-EXT block (tag 0x10). edid-decode's parse_vtb_ext_block() definition is
   missing from the ref-src snapshot, so this mirrors the reference reports
   (ground truth) plus the VESA VTB-EXT-A layout: DTDs print unnumbered
   ("DTD:" — print_timings type "DTD", so the porch indent is 15), CVT codes
   go through cvtDescriptorLines with the 0xf8 first-entry rule, and standard
   timings reuse the base block's stdTimingLine. Sections print only when the
   header counts are non-zero. */
function vtbExtensionLines(model, extIdx) {
  const b = model.bytes;
  const base = (extIdx + 1) * 128;
  const v = model.extensions[extIdx].vtb;
  const L = [`Block ${extIdx + 1}, Video Timing Extension Block:`];
  L.push(`  Version: ${v.version}`);
  if (v.dtds.length) {
    L.push('  Detailed Timing Descriptors:');
    for (const d of v.dtds) L.push(...dtdEntryLines('    ', 'DTD', d));
  }
  if (v.cvts.length) {
    L.push('  Coordinated Video Timings:');
    for (let i = 0; i < v.cvts.length; i++) {
      L.push(...cvtDescriptorLines(v.cvts[i], i === 0));
    }
  }
  if (v.stds.length) {
    L.push('  Standard Timings:');
    for (const st of v.stds) {
      const line = stdTimingLine(st, model.version, model.revision, '    ');
      if (line !== null) L.push(line);
    }
  }
  L.push(`Checksum: 0x${hx2(b[base + 127])}${checksumSuffix(b, base, v.unused)}`);
  return L;
}

function otherExtensionLines(model, extIdx) {
  const b = model.bytes;
  const typeByte = b[(extIdx + 1) * 128];
  const base = (extIdx + 1) * 128;
  if (typeByte === 0x10) return vtbExtensionLines(model, extIdx);
  if (typeByte === 0x40) {
    const L = diExtensionLines(model, extIdx);
    L.push(`Checksum: 0x${hx2(b[base + 127])}${checksumSuffix(b, base, 0)}`);
    return L;
  }
  if (typeByte === 0x70) {
    const L = displayIdExtensionLines(model, extIdx, isFirstDidExtension(model, extIdx));
    /* trailing unused space belongs to the OUTER checksum line (upstream
       computes it after the inner parse: 0x7f - (1 + length + 5)) */
    const unused = 0x7f - (1 + (model.extensions[extIdx].length || 0) + 5);
    L.push(`Checksum: 0x${hx2(b[base + 127])}${checksumSuffix(b, base, unused > 0 ? unused : 0)}`);
    return L;
  }
  const L = [];
  if (typeByte === 0xf0) {
    /* edid-decode parse_block_map(): list every non-zero tag byte as
       "  Block %3u: <name>" (number right-aligned to 3 digits); the offset is
       1 in block 1 and 128 in later block-map blocks. */
    L.push(`Block ${extIdx + 1}, Block Map Extension Block:`);
    const offset = extIdx === 0 ? 1 : 128;
    for (let i = 1; i < 127; i++) {
      const tag = b[base + i];
      if (tag) {
        const name = BLOCK_NAMES[tag] || `Unknown EDID Extension Block 0x${hx2(tag)}`;
        L.push(`  Block ${String(offset + i).padStart(3)}: ${name}`);
      }
    }
  } else {
    const known = BLOCK_NAMES[typeByte];
    if (known) {
      L.push(`Block ${extIdx + 1}, ${known}:`);
    } else {
      L.push(`Block ${extIdx + 1}, Unknown EDID Extension Block 0x${hx2(typeByte)}:`);
    }
    /* edid-decode parse_extension(): tags without a dedicated parser fall
       through to default: hex_block() + fail("Unknown Extension Block.").
       That covers 0x00 as well as known names like 0xff (Manufacturer-
       Specific); 0x20's dedicated case prints only the fail line, and
       0x40/0x50/0x70 have dedicated parsers (not implemented here — header
       only for now). */
    const dedicated = { 0x20: 1, 0x40: 1, 0x50: 1, 0x70: 1 };
    if (!dedicated[typeByte]) {
      L.push(...hexBlockLines('  ', b.slice(base, base + 128), true));
    }
  }
  L.push(`Checksum: 0x${hx2(b[base + 127])}${checksumSuffix(b, base, 0)}`);
  return L;
}

/* =========================== summary sections =========================== */

function summaryLines(model) {
  const L = [];
  const b = model.bytes;
  const isEdid14 = model.version === 1 && model.revision >= 4;
  const f = model.display.features;
  const baseDtds = model.descriptors.filter((d) => d.kind === 'detailedTiming');
  const preferredValid = baseDtds.length > 0 && (isEdid14 || !!f.preferredTiming);
  const preferred = preferredValid ? baseDtds[0] : null;
  const preferredIsAlsoNative = !!f.preferredTiming;

  const extTypeAt = (i) => b[(i + 1) * 128];
  const hasCta = model.extensions.some((e, i) => extTypeAt(i) === 0x02);

  let firstVdb = null;
  const nativeSvds = [];
  for (const e of model.extensions) {
    for (const blk of (e.blocks || [])) {
      if (blk.type === 'vdb') {
        if (!firstVdb) firstVdb = blk;
        for (const s of blk.svs) if (s.native) nativeSvds.push(s.vic);
      }
    }
  }

  /* Preferred timings */
  if (preferred) {
    L.push('', '----------------', '');
    L.push('Preferred Video Timing if only Block 0 is parsed:');
    L.push(dtdLine('  ', 'DTD   1', preferred));
    L.push(...dtdDetailLines('  ', 'DTD   1', preferred));
  }
  if (hasCta) {
    const combined = [];
    if (preferred) combined.push({ kind: 'dtd' });
    if (firstVdb && firstVdb.svs.length) combined.push({ kind: 'vic', vic: firstVdb.svs[0].vic });
    if (combined.length) {
      L.push('', '----------------', '');
      L.push(`Preferred Video Timing${combined.length > 1 ? 's' : ''}`
        + ' if Block 0 and CTA-861 Blocks are parsed:');
      for (const c of combined) {
        if (c.kind === 'dtd') {
          L.push(dtdLine('  ', 'DTD   1', preferred));
          L.push(...dtdDetailLines('  ', 'DTD   1', preferred));
        } else {
          L.push(vicLine('  ', c.vic, ''));
        }
      }
    }
  }

  /* Native resolutions */
  const ctaNatives = [];
  if (hasCta) {
    const ctaIdx = model.extensions.findIndex((e, i) => extTypeAt(i) === 0x02);
    if (ctaIdx >= 0) {
      const nativeDtds = b[(ctaIdx + 1) * 128 + 3] & 0x0f;
      for (let i = 0; i < nativeDtds && i < baseDtds.length; i++) {
        const d = baseDtds[i];
        ctaNatives.push({ h: d.ha, v: d.displayVa, interlaced: d.interlaced });
      }
    }
    for (const vic of nativeSvds) {
      const v = vicInfo(vic);
      if (v) ctaNatives.push({ h: v.hact, v: v.vact, interlaced: v.interlaced });
    }
  }

  const mismatch = preferred
    ? ctaNatives.some((n) => n.h !== preferred.ha || n.v !== preferred.displayVa)
    : false;

  if (!preferred && !ctaNatives.length) {
    L.push('', '----------------', '');
    L.push('No Native Video Resolution was defined.');
    return L;
  }

  if (preferred && !mismatch) {
    L.push('', '----------------', '');
    L.push('Native Video Resolution:');
    L.push(`  ${preferred.ha}x${preferred.displayVa}${preferred.interlaced ? 'i' : ''}`);
    return L;
  }

  if (preferred && preferredIsAlsoNative) {
    L.push('', '----------------', '');
    L.push('Native Video Resolution if only Block 0 is parsed:');
    L.push(`  ${preferred.ha}x${preferred.displayVa}${preferred.interlaced ? 'i' : ''}`);
  }
  if (ctaNatives.length) {
    const prog = [], inter = [];
    for (const n of ctaNatives) {
      const arr = n.interlaced ? inter : prog;
      if (!arr.some((r) => r.h === n.h && r.v === n.v)) arr.push({ h: n.h, v: n.v });
    }
    prog.sort((a, c) => a.h - c.h || a.v - c.v);
    inter.sort((a, c) => a.h - c.h || a.v - c.v);
    L.push('', '----------------', '');
    L.push(`Native Video Resolution${prog.length + inter.length > 1 ? 's' : ''}`
      + ' if Block 0 and CTA-861 Blocks are parsed:');
    for (const r of prog) L.push(`  ${r.h}x${r.v}`);
    for (const r of inter) L.push(`  ${r.h}x${r.v}i`);
  }
  return L;
}

/* ================================ report ================================ */

function report(bytes) {
  const model = E.parseEdid(bytes);
  const out = [];
  out.push('HDMI Edid Center (hex):');
  out.push('');
  out.push(hexDump(bytes));
  if (!model.ident) {
    out.push('');
    out.push('Could not parse: ' + (model.warnings.join('; ') || 'unrecognized data.'));
    return out.join('\n') + '\n';
  }
  out.push('');
  out.push('----------------');
  out.push('');
  /* One continuous DTD counter across base + CTA extensions (edid-decode
     base.dtd_cnt); unknown/other extensions contribute nothing. The same
     total (base slots + every CTA extension's DTDs) also sets the DTD
     number's right-alignment width — edid-decode's cta.preparsed_total_dtds. */
  let dtdCum = model.descriptors.filter((d) => d.kind === 'detailedTiming').length;
  const totalDtds = dtdCum + model.extensions.reduce(
    (n, e, i) => n + (model.bytes[(i + 1) * 128] === 0x02 ? (e.dtds || []).length : 0),
    0);
  out.push(...baseBlockLines(model, totalDtds));
  for (let i = 0; i < model.extensions.length; i++) {
    out.push('');
    out.push('----------------');
    out.push('');
    if (model.bytes[(i + 1) * 128] === 0x02) {
      out.push(...ctaExtensionLines(model, i, dtdCum, totalDtds));
      dtdCum += (model.extensions[i].dtds || []).length;
    } else {
      out.push(...otherExtensionLines(model, i));
    }
  }
  out.push(...summaryLines(model));
  return out.join('\n') + '\n';
}

/* ================================= CLI ================================= */

function usage() {
  console.log([
    'Usage: edid-text.js [options] FILE.bin [FILE2.bin ...]',
    '       edid-text.js --dir DIR [--out OUTDIR]',
    '',
    'Options:',
    '  --imax          add "Supports IMAX Enhanced (HDFury convention)" to DTS-HD entries',
    '  --native-dtds   print "Native DTDs: N" (newer edid-decode wording) instead of',
    '                  "Native detailed modes: N" (the sample-set wording)',
    '  --dir DIR       process every .bin under DIR (recursively)',
    '  --out OUTDIR    batch output directory (default: next to each input)',
    '',
    'Batch mode writes <name>-decode.txt for each input.',
  ].join('\n'));
}

function walkBins(dir, acc) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name);
    if (e.isDirectory()) walkBins(p, acc);
    else if (/\.bin$/i.test(e.name)) acc.push(p);
  }
  return acc;
}

function main() {
  const args = process.argv.slice(2);
  let dir = null, outDir = null;
  const files = [];
  for (let i = 0; i < args.length; i++) {
    const a = args[i];
    if (a === '--imax') OPTS.imax = true;
    else if (a === '--native-dtds') OPTS.nativeDtds = true;
    else if (a === '--dir') dir = args[++i];
    else if (a === '--out') outDir = args[++i];
    else if (a === '-h' || a === '--help') { usage(); return; }
    else files.push(a);
  }

  if (dir) {
    const bins = walkBins(dir, []).sort();
    if (!bins.length) { console.error('No .bin files found under ' + dir); process.exitCode = 1; return; }
    for (const file of bins) {
      const text = report(Array.from(fs.readFileSync(file)));
      const outPath = path.join(outDir || path.dirname(file),
        path.basename(file, path.extname(file)) + '-decode.txt');
      fs.mkdirSync(path.dirname(outPath), { recursive: true });
      fs.writeFileSync(outPath, text);
      console.log(outPath);
    }
    return;
  }

  if (!files.length) { usage(); process.exitCode = 1; return; }
  const chunks = [];
  for (const file of files) chunks.push(report(Array.from(fs.readFileSync(file))));
  process.stdout.write(chunks.join('\n'));
}

const API = { report, OPTS, main };

if (isNode) {
  if (typeof module !== 'undefined' && module.exports) module.exports = API;
  if (require.main === module) main();
}
root.EDID_TEXT = API;

})(typeof window !== 'undefined' ? window : globalThis);
