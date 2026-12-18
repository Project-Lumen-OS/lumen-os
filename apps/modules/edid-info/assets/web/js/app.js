// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Author: HDMI Edid Center 2.1.0a by Avalones
/*
 * app.js — HDMI Edid Center UI.
 * Mobile-first editor for binary EDID files. All edits write directly into
 * the live byte array; checksums are recomputed before save.
 */
(function () {
'use strict';

/* Project version — single source of truth for the UI. Mirrored in the
   index.html #app-version chip, README.md and server.py (VERSION). */
const APP_VERSION = '2.1.0a';

const E = window.EdidLib;
const T = window.EDID_TABLES;

/* Built-in sample (EDID 1.4 + CTA-861), filled by build-sample.py */
const SAMPLE_HEX = '00 ff ff ff ff ff ff 00 32 ad 34 12 cd ab 00 00 2a 22 01 04 a2 3c 22 78 e6 ee 91 a3 54 4c 99 26 0f 50 54 00 00 00 d1 c0 81 c0 01 01 01 01 00 00 00 00 00 00 00 00 02 3a 80 18 71 38 2d 40 2c 2c 55 00 08 22 21 00 00 00 01 1d 00 72 51 d0 1e 20 6e 28 55 00 08 22 21 00 00 00 00 00 00 fc 00 45 44 49 44 20 53 54 55 44 49 4f 0a 00 00 00 00 fd 00 18 3c 0f 46 22 00 00 00 00 00 00 00 00 01 cc 02 03 35 40 43 90 60 04 26 0f 04 07 09 02 07 83 0f 00 00 e3 05 ff 80 e6 06 02 80 8a 8a 00 68 03 0c 00 11 11 78 78 00 6d d8 5d c4 01 78 88 38 06 00 00 80 00 00 c8 e7 00 30 f2 70 5a 80 70 60 8a d0 90 e1 10 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 0e';

const state = {
  bytes: null,
  model: null,
  name: 'untitled.bin',
  dirty: false,
  server: false,
  dirHandle: null,
  dirFiles: [],
};

/* ============================ DOM helpers ============================ */

function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'text') el.textContent = v;
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat(Infinity)) {
    if (kid === null || kid === undefined || kid === false) continue;
    el.appendChild(typeof kid === 'string' ? document.createTextNode(kid) : kid);
  }
  return el;
}
function clear(el) { while (el.firstChild) el.removeChild(el.firstChild); }
function $(id) { return document.getElementById(id); }

let toastTimer = null;
function toast(msg, isErr) {
  const t = $('toast');
  t.textContent = msg;
  t.className = isErr ? 'err' : '';
  t.classList.remove('hidden');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.add('hidden'), 3200);
}

/* ============================ byte accessors ============================ */

const b8 = (i) => state.bytes[i];
const setB8 = (i, v) => { state.bytes[i] = v & 0xff; };
const u16le = (i) => state.bytes[i] | (state.bytes[i + 1] << 8);
const setU16le = (i, v) => { setB8(i, v); setB8(i + 1, v >> 8); };
const u32le = (i) => (state.bytes[i] | (state.bytes[i + 1] << 8) | (state.bytes[i + 2] << 16) | (state.bytes[i + 3] << 24)) >>> 0;
const setU32le = (i, v) => { setU16le(i, v); setU16le(i + 2, v >>> 16); };

function touch() { state.dirty = true; updateChips(); }

function reparse() { state.model = E.parseEdid(state.bytes); }

/* ============================ field widgets ============================ */

function fieldBox(labelText, ctl, hint) {
  const f = h('div', { class: 'f' });
  f.appendChild(h('label', { text: labelText }));
  f.appendChild(ctl);
  if (hint) f.appendChild(h('span', { class: 'val', text: hint }));
  return f;
}

function numInput(get, set, opts = {}) {
  const inp = h('input', {
    type: 'number',
    min: opts.min, max: opts.max, step: opts.step !== undefined ? opts.step : 1,
    value: get(),
  });
  if (opts.width) inp.style.width = opts.width;
  const hintEl = opts.hint ? h('span', { class: 'val' }) : null;
  const apply = () => {
    let v = parseFloat(inp.value);
    if (isNaN(v)) return;
    if (opts.min !== undefined) v = Math.max(opts.min, v);
    if (opts.max !== undefined) v = Math.min(opts.max, v);
    set(v);
    if (hintEl) hintEl.textContent = opts.hint(v);
    touch();
    if (opts.after) opts.after();
  };
  inp.addEventListener('input', apply);
  inp.addEventListener('change', () => { inp.value = get(); if (opts.after) opts.after(); });
  if (hintEl) { const wrap = h('div', { class: 'row' }, inp, hintEl); return { el: wrap, inp, hintEl }; }
  return { el: inp, inp };
}

function selInput(get, set, options, opts = {}) {
  const sel = h('select', {});
  for (const [value, label] of options) {
    const o = h('option', { value: String(value), text: label });
    if (String(get()) === String(value)) o.selected = true;
    sel.appendChild(o);
  }
  sel.addEventListener('change', () => { set(parseFloat(sel.value)); touch(); if (opts.after) opts.after(); });
  return { el: sel, sel };
}

function checkInput(labelText, get, set, sub) {
  const inp = h('input', { type: 'checkbox' });
  inp.checked = !!get();
  inp.addEventListener('change', () => { set(inp.checked); touch(); });
  const lab = h('label', { class: 'check' }, inp,
    h('span', {}, labelText, sub ? h('span', { class: 'sub', text: sub }) : null));
  return { el: lab, inp };
}

function textInput(get, set, opts = {}) {
  const inp = h('input', { type: 'text', value: get() });
  if (opts.maxlength) inp.maxLength = opts.maxlength;
  inp.addEventListener('input', () => { set(inp.value); touch(); if (opts.after) opts.after(); });
  return { el: inp, inp };
}

/* ============================ top-level ============================ */

function loadBytes(bytes, name) {
  state.bytes = Uint8Array.from(bytes);
  state.name = name || state.name;
  state.dirty = false;
  reparse();
  renderAll();
  updateFileMeta();
}

function outputBytes() {
  const out = Uint8Array.from(state.bytes);
  E.fixChecksums(out);
  return out;
}

function renderAll() {
  renderOverview();
  renderDisplay();
  renderTimings();
  renderCta();
  renderVendor();
  renderExt();
  renderHex();
  updateChips();
  updateFileMeta();
}

/* ============================ chips / meta ============================ */

function updateChips() {
  const chip = $('chk-chip');
  if (!state.model) { chip.textContent = 'checksum: —'; chip.className = 'chip'; return; }
  let bad = 0, n = 0;
  for (let off = 0; off + 128 <= state.bytes.length; off += 128) {
    n++;
    const want = E.blockChecksum(state.bytes, off, 128);
    if (state.bytes[off + 127] !== want) bad++;
  }
  if (bad === 0) { chip.textContent = `checksums: OK (${n} block${n > 1 ? 's' : ''})`; chip.className = 'chip ok'; }
  else { chip.textContent = `checksums: ${bad}/${n} invalid`; chip.className = 'chip bad'; }
  $('dirty-chip').className = 'chip' + (state.dirty ? ' edit hidden' : ' hidden');
  if (state.dirty) $('dirty-chip').className = 'chip edit';
}

function updateFileMeta() {
  const m = state.model;
  const el = $('filemeta');
  if (!m) { el.textContent = ''; return; }
  let s = `${state.name} · ${state.bytes.length} bytes · EDID ${m.version}.${m.revision}`;
  if (m.ident) s += ` · ${m.ident.manuf} · product 0x${m.ident.productCode.toString(16).padStart(4, '0')}`;
  s += ` · ${m.extensions.length} extension${m.extensions.length === 1 ? '' : 's'}`;
  el.textContent = s;
}

/* ============================ tabs ============================ */

document.querySelectorAll('#tabs .tab').forEach((btn) => {
  btn.addEventListener('click', () => {
    document.querySelectorAll('#tabs .tab').forEach((b) => b.classList.remove('active'));
    document.querySelectorAll('.tabpane').forEach((p) => p.classList.remove('active'));
    btn.classList.add('active');
    $('tab-' + btn.dataset.tab).classList.add('active');
    if (btn.dataset.tab === 'hex') fillRawEditor();
  });
});

/* ============================ Overview ============================ */

/* edid-decode convention: interlaced DTDs are displayed at doubled height, e.g. 1920x1080i */
function dtdRes(d) {
  const va = d.displayVa != null ? d.displayVa : d.va;
  return `${d.ha}×${va}${d.interlaced ? 'i' : ''}`;
}

function preferredTimingText(m) {
  for (const d of m.descriptors) {
    if (d.kind === 'detailedTiming' && d.pixelClockKhz) {
      return `${dtdRes(d)}@${d.refresh} Hz (${(d.pixelClockKhz / 1000).toFixed(3)} MHz)`;
    }
  }
  for (const ext of m.extensions) {
    for (const d of ext.dtds || []) {
      if (d.pixelClockKhz) return `${dtdRes(d)}@${d.refresh} Hz (${(d.pixelClockKhz / 1000).toFixed(3)} MHz)`;
    }
  }
  return '—';
}

function ctaInfo(m) {
  for (const ext of m.extensions) {
    if (ext.revision !== undefined && (ext.blocks || ext.dtds)) {
      const info = { ext };
      for (const b of ext.blocks || []) {
        if (b.type === 'hdmiVsdb') info.maxTmds = b.maxTmdsMhz;
        if (b.type === 'audio' || b.type === 'hdmiAudio') info.audio = true;
        if (b.type === 'hdrStatic') info.hdr = true;
        if (b.type === 'colorimetry') info.colorimetry = true;
      }
      return info;
    }
  }
  return null;
}

function summarize(m) {
  if (!m) return '';
  const L = [];
  L.push(`EDID version: ${m.version}.${m.revision}${m.isEdid20 ? ' (2.0 structure — partial decode)' : ''}`);
  if (m.ident) {
    L.push(`Manufacturer: ${m.ident.manuf}  Model: 0x${m.ident.productCode.toString(16).padStart(4, '0')}  Serial: ${m.ident.serial}`);
    L.push(`Made in week ${m.ident.week} of ${m.ident.year}`);
  }
  if (m.input) {
    if (m.input.digital) L.push(`Digital display, ${m.input.interfaceName}${m.input.bitsPerChannel ? `, ${m.input.bitsPerChannel} bits/channel` : ''}`);
    else L.push(`Analog display, ${m.input.voltageName}, sync: ${[m.input.syncSeparate && 'separate', m.input.syncComposite && 'composite', m.input.syncOnGreen && 'SoG', m.input.syncSerration && 'serration'].filter(Boolean).join('+') || 'none'}`);
  }
  if (m.display) {
    L.push(`Max image size: ${m.display.maxImageH} × ${m.display.maxImageV} cm`);
    L.push(`Gamma: ${m.display.gammaInExtension ? 'defined in extension' : m.display.gamma.toFixed(2)}`);
    const f = m.display.features;
    const dpms = [f.dpmsStandby && 'standby', f.dpmsSuspend && 'suspend', f.dpmsOff && 'off'].filter(Boolean);
    if (dpms.length) L.push(`DPMS levels: ${dpms.join(', ')}`);
    if (f.srgb) L.push('Default (sRGB) color space is primary color space');
    if (f.preferredTiming) L.push('First detailed timing is the preferred timing');
    if (f.continuousFreq) L.push(m.claims.onePointFour ? 'Display is continuous frequency' : 'Supports GTF within range');
    const c = m.display.chroma;
    L.push(`Chromaticity  R 0.${Math.round(c.red.xF * 1e4)},0.${Math.round(c.red.yF * 1e4)}  G 0.${Math.round(c.green.xF * 1e4)},0.${Math.round(c.green.yF * 1e4)}  B 0.${Math.round(c.blue.xF * 1e4)},0.${Math.round(c.blue.yF * 1e4)}  W 0.${Math.round(c.white.xF * 1e4)},0.${Math.round(c.white.yF * 1e4)}`);
  }
  if (m.established) {
    const on = m.established.timings.filter((t) => t.on);
    if (on.length) L.push('Established timings: ' + on.map((t) => `${t.x}x${t.y}@${t.refresh}${t.interlaced ? 'i' : ''}`).join(', '));
  }
  const std = (m.standardTimings || []).filter((s) => !s.empty && !s.nonconformant && s.x);
  if (std.length) L.push('Standard timings: ' + std.map((s) => `${s.x}x${s.y}@${s.refresh}`).join(', '));
  for (const d of m.descriptors || []) {
    if (d.kind === 'detailedTiming' && d.pixelClockKhz) L.push(`Detailed mode: ${(d.pixelClockKhz / 1000).toFixed(3)} MHz  ${dtdRes(d)}@${d.refresh}Hz  ${d.widthMm}x${d.heightMm}mm`);
    else if (d.kind === 'text') L.push(`${d.label}: ${d.text}`);
    else if (d.kind === 'rangeLimits') L.push(`Ranges (${d.rangeClass}): ${d.vMin}-${d.vMax} Hz V, ${d.hMin}-${d.hMax} kHz H${d.maxDotClockMhz ? `, max dotclock ${d.maxDotClockMhz} MHz` : ''}`);
  }
  L.push(`Extension count: ${m.extCount}`);
  for (const ext of m.extensions) {
    L.push(`— ${ext.typeName} [checksum ${ext.checksum.ok ? 'ok' : 'INVALID'}]`);
    if (ext.blocks) for (const b of ext.blocks) {
      let extra = '';
      if (b.type === 'vdb' || b.type === 'y420vdb') extra = ' ' + b.svs.map((s) => `VIC${s.vic}${s.native ? '(n)' : ''}`).join(' ');
      if (b.type === 'hdmiVsdb') extra = ` phys ${b.physAddr.join('.')} maxTMDs ${b.maxTmdsMhz}MHz`;
      if (b.type === 'audio') extra = ' ' + b.entries.map((e) => e.formatName).join(', ');
      if (b.type === 'dolbyVideo' && b.dv) extra = ` v${b.dv.version} DM ${b.dv.dmVersion}`;
      if (b.type === 'dolbyAudio' && b.dv) extra = ` v${b.dv.version}`;
      L.push(`    ${E.CTA_BLOCK_NAMES[b.type] || 'block'}${extra}`);
    }
    if (ext.kind === 'displayid') {
      L.push(`    DisplayID v${ext.versionMajor}.${ext.versionMinor}, ${ext.blocks.length} data block(s): ` + ext.blocks.map((b) => b.name).join(', '));
    }
    for (const d of ext.dtds || []) L.push(`    DTD: ${(d.pixelClockKhz / 1000).toFixed(3)} MHz ${dtdRes(d)}@${d.refresh}Hz`);
  }
  L.push(`Base checksum: 0x${m.checksum.stored.toString(16).padStart(2, '0')} ${m.checksum.ok ? '(valid)' : '(invalid — should be 0x' + m.checksum.expected.toString(16).padStart(2, '0') + ')'}`);
  return L.join('\n');
}

function renderOverview() {
  const pane = $('tab-overview');
  clear(pane);
  const m = state.model;
  if (!m) {
    pane.appendChild(h('div', { class: 'empty' },
      h('div', { class: 'big' }, '📺'),
      h('div', {}, 'Open an EDID .bin file, pick one from the server folder, or load the sample.'),
      h('div', { class: 'hint' }, 'Works offline; run server.py to read/write files directly from a folder.')));
    return;
  }
  if (m.warnings.length) {
    for (const w of m.warnings) pane.appendChild(h('div', { class: 'warnbox', text: '⚠ ' + w }));
  } else {
    pane.appendChild(h('div', { class: 'okbox', text: '✓ Structure looks conformant (see checksum chip for block checksums).' }));
  }

  const ci = ctaInfo(m);
  const cards = [];
  const card = (k, v, mono) => cards.push(h('div', { class: 'sumcard' }, h('div', { class: 'k', text: k }), h('div', { class: 'v' + (mono ? ' mono' : ''), text: v })));
  if (m.ident) {
    card('Manufacturer', m.ident.manuf + (m.ident.manufOk ? '' : ' (?)'));
    card('Product code', '0x' + m.ident.productCode.toString(16).padStart(4, '0').toUpperCase() + ` (${m.ident.productCode})`, true);
    card('Serial number', String(m.ident.serial), true);
    card('Manufactured', `week ${m.ident.week}, ${m.ident.year}`);
  }
  card('EDID version', `${m.version}.${m.revision}`, true);
  if (m.input) card('Input', m.input.digital ? `Digital · ${m.input.interfaceName}` : `Analog · ${m.input.voltageName}`);
  if (m.display) {
    card('Max image size', `${m.display.maxImageH} × ${m.display.maxImageV} cm`);
    card('Gamma', m.display.gammaInExtension ? 'in extension' : m.display.gamma.toFixed(2));
  }
  card('Preferred timing', preferredTimingText(m));
  if (ci) {
    if (ci.maxTmds) card('Max TMDS clock', ci.maxTmds + ' MHz', true);
    if (ci.audio) card('Audio', 'present', false);
    if (ci.hdr) card('HDR static metadata', 'present', false);
  }
  card('Extensions', String(m.extensions.length), true);
  card('Checksum', m.checksum.ok ? 'valid' : 'INVALID', true);
  pane.appendChild(h('div', { class: 'card' }, h('h2', { text: 'Summary' }), h('div', { class: 'sumgrid' }, cards)));

  pane.appendChild(h('div', { class: 'card' },
    h('h2', { text: 'Decoded text (edid-decode style)' }),
    h('pre', { class: 'summary', text: summarize(m) })));
}

/* ============================ Display tab ============================ */

function renderDisplay() {
  const pane = $('tab-display');
  clear(pane);
  const m = state.model;
  if (!m || !m.ident) { pane.appendChild(h('div', { class: 'empty' }, 'No EDID loaded.')); return; }

  /* --- identification --- */
  const ident = h('div', { class: 'card' }, h('h2', { text: 'Identification' }));
  const g1 = h('div', { class: 'grid two' });
  const mfgInp = textInput(() => m.ident.manuf, (v) => {
    const [hi, lo] = E.encodeManufacturer(v);
    setB8(8, hi); setB8(9, lo);
  }, { maxlength: 3 });
  mfgInp.inp.style.textTransform = 'uppercase';
  g1.appendChild(fieldBox('Manufacturer (3 letters)', mfgInp.el, 'PNP ID, bytes 8-9'));

  g1.appendChild(fieldBox('Product code (hex)', numInput(
    () => m.ident.productCode, (v) => setU16le(0x0a, v | 0), { min: 0, max: 65535, step: 1, hint: (v) => 'dec ' + (v | 0) },
  ).el, 'bytes 10-11, little endian'));

  g1.appendChild(fieldBox('Serial number', numInput(
    () => m.ident.serial, (v) => setU32le(0x0c, v >>> 0), { min: 0, max: 4294967295, step: 1, hint: (v) => '0x' + (v >>> 0).toString(16).padStart(8, '0') },
  ).el, 'bytes 12-15 (EDID 1.3+)'));

  g1.appendChild(fieldBox('Manufacture week', numInput(
    () => m.ident.week, (v) => setB8(0x10, v | 0), { min: 0, max: 255, hint: (v) => (v === 255 ? 'year only (1.4)' : v > 54 ? 'out of range!' : 'valid 1-54') },
  ).el, 'byte 16'));

  g1.appendChild(fieldBox('Manufacture year', numInput(
    () => m.ident.year, (v) => setB8(0x11, (v | 0) - 1990), { min: 1990, max: 2245, hint: (v) => 'byte 17 = ' + ((v | 0) - 1990) },
  ).el, 'stored as year − 1990'));

  g1.appendChild(fieldBox('EDID version', selInput(
    () => m.version, (v) => { setB8(0x12, v | 0); touch(); reparse(); renderAll(); },
    [[1, '1.x'], [2, '2.0 (256-byte, deprecated)']],
  ).el, 'byte 18'));

  g1.appendChild(fieldBox('EDID revision', numInput(
    () => m.revision, (v) => setB8(0x13, v | 0), { min: 0, max: 255, hint: (v) => (m.version === 1 && v > 4 ? 'assumed 1.4' : '') },
  ).el, 'byte 19'));

  g1.appendChild(fieldBox('Extension count', numInput(
    () => m.extCount, (v) => setB8(0x7e, v | 0), { min: 0, max: 255 },
  ).el, 'byte 0x7E'));
  ident.appendChild(g1);
  pane.appendChild(ident);

  /* --- video input definition --- */
  const vin = h('div', { class: 'card' }, h('h2', { text: 'Video input definition (byte 0x14)' }));
  const rad = h('div', { class: 'radiorow' });
  const digC = checkInput('Digital', () => m.input.digital, (on) => { setB8(0x14, (b8(0x14) & 0x7f) | (on ? 0x80 : 0)); touch(); reparse(); renderAll(); });
  const anaC = checkInput('Analog', () => !m.input.digital, (on) => { setB8(0x14, b8(0x14) & (on ? 0x7f : 0x80)); touch(); reparse(); renderAll(); });
  rad.appendChild(digC.el); rad.appendChild(anaC.el);
  vin.appendChild(rad);

  const g2 = h('div', { class: 'grid two' });
  if (m.input.digital) {
    g2.appendChild(fieldBox('Color depth per primary', selInput(
      () => m.input.depthByte, (v) => { setB8(0x14, (b8(0x14) & 0x8f) | v); touch(); },
      [[0x00, 'Undefined'], [0x10, '6 bit'], [0x18, '7 bit'], [0x20, '8 bit'], [0x28, '9 bit'], [0x30, '10 bit'], [0x38, '11 bit'], [0x40, '12 bit'], [0x50, '14 bit'], [0x60, '16 bit'], [0x70, 'Reserved (non-conformant)']],
    ).el, 'bits 6-4: depth = ((byte & 0x70) >> 3) + 4'));
    g2.appendChild(fieldBox('Digital interface', selInput(
      () => m.input.interface, (v) => { setB8(0x14, (b8(0x14) & 0xf0) | v); touch(); },
      [[0, 'Not defined'], [1, 'DVI (DVI 1.0)'], [2, 'HDMI-A'], [3, 'HDMI-B'], [4, 'MDDI'], [5, 'DisplayPort'], [6, 'Reserved 6'], [7, 'Reserved 7']],
    ).el, 'bits 3-0'));
  } else {
    g2.appendChild(fieldBox('Input voltage level', selInput(
      () => m.input.voltage, (v) => { setB8(0x14, (b8(0x14) & 0x9f) | (v << 5)); touch(); },
      [[0, '0.7 / 0.3 V'], [1, '0.714 / 0.286 V'], [2, '1.0 / 0.4 V'], [3, '0.7 / 0.7 V']],
    ).el, 'bits 6-5'));
    g2.appendChild(checkInput('Blank-to-black setup / pedestal', () => m.input.blankToBlack, (on) => setB8(0x14, on ? b8(0x14) | 0x10 : b8(0x14) & ~0x10)).el);
    const syncGrid = h('div', { class: 'grid two' });
    syncGrid.appendChild(checkInput('Separate syncs', () => m.input.syncSeparate, (on) => setB8(0x14, on ? b8(0x14) | 0x08 : b8(0x14) & ~0x08)).el);
    syncGrid.appendChild(checkInput('Composite sync', () => m.input.syncComposite, (on) => setB8(0x14, on ? b8(0x14) | 0x04 : b8(0x14) & ~0x04)).el);
    syncGrid.appendChild(checkInput('Sync on green', () => m.input.syncOnGreen, (on) => setB8(0x14, on ? b8(0x14) | 0x02 : b8(0x14) & ~0x02)).el);
    syncGrid.appendChild(checkInput('Serration on V sync', () => m.input.syncSerration, (on) => setB8(0x14, on ? b8(0x14) | 0x01 : b8(0x14) & ~0x01)).el);
    g2.appendChild(h('div', {}, h('label', { class: 'hint', text: 'Sync types (bits 3-0)' }), syncGrid));
  }
  vin.appendChild(g2);
  pane.appendChild(vin);

  /* --- display parameters --- */
  const disp = h('div', { class: 'card' }, h('h2', { text: 'Display parameters' }));
  const g3 = h('div', { class: 'grid two' });
  g3.appendChild(fieldBox('Max horizontal image (cm)', numInput(
    () => m.display.maxImageH, (v) => setB8(0x15, v | 0), { min: 0, max: 255 },
  ).el, 'byte 21; 1.4: one zero ⇒ aspect-ratio mode'));
  g3.appendChild(fieldBox('Max vertical image (cm)', numInput(
    () => m.display.maxImageV, (v) => setB8(0x16, v | 0), { min: 0, max: 255 },
  ).el, 'byte 22'));
  const gammaChk = checkInput('Gamma defined in extension (0xFF)', () => m.display.gammaInExtension, (on) => { setB8(0x17, on ? 0xff : 120); touch(); reparse(); renderAll(); });
  g3.appendChild(gammaChk.el);
  if (!m.display.gammaInExtension) {
    g3.appendChild(fieldBox('Gamma', numInput(
      () => m.display.gamma, (v) => setB8(0x17, Math.round((v - 1) * 100)), { min: 1, max: 3.5, step: 0.01, hint: (v) => 'byte 23 = ' + Math.round((v - 1) * 100) },
    ).el, 'gamma = (byte + 100) / 100'));
  }
  disp.appendChild(g3);

  /* features byte */
  const feat = m.display.features;
  const fgrid = h('div', { class: 'grid two' });
  fgrid.appendChild(checkInput('DPMS: Standby', () => feat.dpmsStandby, (on) => setB8(0x18, on ? b8(0x18) | 0x80 : b8(0x18) & ~0x80)).el);
  fgrid.appendChild(checkInput('DPMS: Suspend', () => feat.dpmsSuspend, (on) => setB8(0x18, on ? b8(0x18) | 0x40 : b8(0x18) & ~0x40)).el);
  fgrid.appendChild(checkInput('DPMS: Off (disable)', () => feat.dpmsOff, (on) => setB8(0x18, on ? b8(0x18) | 0x20 : b8(0x18) & ~0x20)).el);
  fgrid.appendChild(checkInput('Default (sRGB) color space', () => feat.srgb, (on) => setB8(0x18, on ? b8(0x18) | 0x04 : b8(0x18) & ~0x04)).el);
  fgrid.appendChild(checkInput('Preferred timing', () => feat.preferredTiming, (on) => setB8(0x18, on ? b8(0x18) | 0x02 : b8(0x18) & ~0x02),
    m.claims.onePointFour ? '1.4: first DTD = native format & preferred refresh' : 'first detailed timing is preferred').el);
  fgrid.appendChild(checkInput(m.claims.onePointFour ? 'Continuous frequency' : 'GTF within range', () => feat.continuousFreq, (on) => setB8(0x18, on ? b8(0x18) | 0x01 : b8(0x18) & ~0x01)).el);
  if (m.input.digital && m.claims.onePointFour) {
    fgrid.appendChild(checkInput('YCrCb 4:4:4', () => feat.ycbcr444, (on) => setB8(0x18, on ? b8(0x18) | 0x08 : b8(0x18) & ~0x08)).el);
    fgrid.appendChild(checkInput('YCrCb 4:2:2', () => feat.ycbcr422, (on) => setB8(0x18, on ? b8(0x18) | 0x10 : b8(0x18) & ~0x10)).el);
  } else {
    fgrid.appendChild(fieldBox('Color type (bits 4-3)', selInput(
      () => feat.colorTypeCode, (v) => { setB8(0x18, (b8(0x18) & 0xe7) | (v << 3)); touch(); },
      [[0, 'Monochrome or grayscale'], [1, 'RGB color display'], [2, 'Non-RGB color display'], [3, 'Undefined color type']],
    ).el, 'RGB 4:4:4 always assumed for digital 1.4+'));
  }
  disp.appendChild(h('h3', { text: 'Features (byte 0x18)' }));
  disp.appendChild(fgrid);

  /* chromaticity */
  disp.appendChild(h('h3', { text: 'Chromaticity (10-bit values, bytes 0x19-0x22)' }));
  const tbl = h('table', { class: 'tbl' });
  tbl.appendChild(h('tr', {}, h('th', { text: '' }), h('th', { text: 'x (0-1023)' }), h('th', { text: 'y (0-1023)' }), h('th', { text: 'x,y' })));
  const chromaBytes = {
    red: { x: 0x1b, y: 0x1c, loShift: 6 }, green: { x: 0x1d, y: 0x1e, loShift: 2 },
    blue: { x: 0x1f, y: 0x20, loShift: 6 }, white: { x: 0x21, y: 0x22, loShift: 2 },
  };
  function setChromaLo(loIdx, shift, val) {
    const cur = b8(loIdx);
    setB8(loIdx, (cur & ~(3 << shift)) | ((val & 3) << shift));
  }
  for (const color of ['red', 'green', 'blue', 'white']) {
    const cb = chromaBytes[color];
    const loIdx = color === 'red' || color === 'green' ? 0x19 : 0x1a;
    const tr = h('tr');
    tr.appendChild(h('td', { text: color[0].toUpperCase() + color.slice(1) }));
    for (const axis of ['x', 'y']) {
      const td = h('td');
      const wrap = numInput(
        () => m.display.chroma[color][axis],
        (v) => {
          const val = v | 0;
          setB8(cb[axis], val >> 2);
          const shift = axis === 'x' ? cb.loShift : cb.loShift - 2;
          setChromaLo(loIdx, shift, val);
          touch();
        },
        { min: 0, max: 1023, step: 1 },
      );
      td.appendChild(wrap.el);
      tr.appendChild(td);
    }
    const c = m.display.chroma[color];
    tr.appendChild(h('td', { class: 'val', text: `0.${Math.round(c.xF * 1e4)}, 0.${Math.round(c.yF * 1e4)}` }));
    tbl.appendChild(tr);
  }
  disp.appendChild(tbl);
  pane.appendChild(disp);

  /* established timings */
  const est = h('div', { class: 'card' }, h('h2', { text: 'Established timings (bytes 0x23-0x25)' }));
  const eg = h('div', { class: 'grid two' });
  for (const t of m.established.timings) {
    eg.appendChild(checkInput(`${t.x}×${t.y}${t.interlaced ? 'i' : ''} @ ${t.refresh} Hz`, () => m.established.timings[t.bit].on, (on) => {
      const byteIdx = t.bit < 16 ? 0x23 : 0x24;
      const bit = 7 - (t.bit & 7);
      setB8(byteIdx, on ? b8(byteIdx) | (1 << bit) : b8(byteIdx) & ~(1 << bit));
      touch();
    }, `${t.ratio} · ${t.horFreq} Hz · ${(t.pixclkKhz / 1000).toFixed(3)} MHz`).el);
  }
  est.appendChild(eg);
  est.appendChild(h('p', { class: 'hint', text: 'Bits 24-31 (low bits of byte 0x25) are reserved — keep them 0.' }));
  pane.appendChild(est);
}

/* ============================ Timings & Descriptors ============================ */

const DTD_FIELD_DEFS = [
  ['ha', 'H active'], ['hbl', 'H blanking'], ['va', 'V active'], ['vbl', 'V blanking'],
  ['hso', 'H sync offset'], ['hspw', 'H sync pulse'], ['vso', 'V sync offset'], ['vspw', 'V sync pulse'],
  ['hBorder', 'H border'], ['vBorder', 'V border'], ['widthMm', 'Image width (mm)'], ['heightMm', 'Image height (mm)'],
];

function dtdEditor(getDtd, setDtd) {
  const wrap = h('div', {});
  const g = h('div', { class: 'grid two' });
  const clock = numInput(
    () => +(getDtd().pixelClockKhz / 1000).toFixed(3),
    (v) => { const d = getDtd(); d.pixelClockKhz = Math.round(v * 1000); setDtd(d); },
    { min: 0, max: 6553.5, step: 0.001, hint: (v) => 'byte 0-1 = ' + Math.round(v * 100) },
  );
  g.appendChild(fieldBox('Pixel clock (MHz)', clock.el, 'LE 16-bit × 10 kHz'));
  for (const [key, label] of DTD_FIELD_DEFS) {
    g.appendChild(fieldBox(label, numInput(
      () => getDtd()[key],
      (v) => { const d = getDtd(); d[key] = v | 0; setDtd(d); },
      { min: 0, max: key.includes('Mm') || key.includes('Border') ? 255 : 4095 },
    ).el));
  }
  const syncSel = selInput(() => getDtd().syncType, (v) => { const d = getDtd(); d.syncType = v | 0; setDtd(d); },
    E.SYNC_TYPES.map((s, i) => [i, s]));
  g.appendChild(fieldBox('Sync type (bits 4-3)', syncSel.el));
  const stereoSel = selInput(() => getDtd().stereo, (v) => { const d = getDtd(); d.stereo = v; setDtd(d); },
    E.STEREO_MODES.map(([code, name]) => [name, name]));
  g.appendChild(fieldBox('Stereo', stereoSel.el));
  const phSel = selInput(() => getDtd().syncPolH, (v) => { const d = getDtd(); d.syncPolH = v; setDtd(d); }, [['+', '+'], ['-', '−']]);
  g.appendChild(fieldBox('H sync polarity', phSel.el));
  const pvSel = selInput(() => getDtd().syncPolV, (v) => { const d = getDtd(); d.syncPolV = v; setDtd(d); }, [['+', '+'], ['-', '−']]);
  g.appendChild(fieldBox('V sync polarity', pvSel.el));
  const il = checkInput('Interlaced', () => getDtd().interlaced, (on) => { const d = getDtd(); d.interlaced = on; setDtd(d); });
  g.appendChild(il.el);

  const derived = h('div', { class: 'val' });
  const updateDerived = () => {
    const d = getDtd();
    derived.textContent = d.pixelClockKhz && d.ha && d.hbl && d.va && d.vbl
      ? `→ ${dtdRes(d)} @ ${d.refresh} Hz · line freq ${(d.horFreq / 1000).toFixed(2)} kHz`
      : '→ (enter active/blanking to compute refresh)';
  };
  updateDerived();
  const origSet = setDtd;
  setDtd = (d) => { origSet(d); updateDerived(); };

  wrap.appendChild(g);
  wrap.appendChild(derived);
  return wrap;
}

function stdTimingRow(getSt, setSt, claims13) {
  const row = h('div', { class: 'row' });
  const emptyC = checkInput('empty', () => getSt().empty, (on) => {
    setSt({ ...getSt(), empty: on, b1: on ? 1 : 0x26, b2: on ? 1 : 0 });
  });
  row.appendChild(emptyC.el);
  if (!getSt().empty && !getSt().nonconformant) {
    const asp = selInput(() => getSt().aspectCode, (v) => setSt({ ...getSt(), aspectCode: v }),
      E.ASPECTS.map((a, i) => [i, claims13 ? a.label13 : a.labelOld]));
    row.appendChild(asp.el);
    row.appendChild(numInput(() => getSt().x, (v) => setSt({ ...getSt(), x: Math.round(v / 8) * 8 }), { min: 8, max: 2032, step: 8, width: '84px' }).el);
    row.appendChild(numInput(() => getSt().refresh, (v) => setSt({ ...getSt(), refresh: v | 0 }), { min: 50, max: 123, width: '70px' }).el);
    row.appendChild(h('span', { class: 'hint', text: `→ ${getSt().y}` }));
  }
  return row;
}

function rangeLimitsEditor(raw, commit) {
  const wrap = h('div', {});
  const g = h('div', { class: 'grid two' });
  const fld = (idx, label, hint) => g.appendChild(fieldBox(label, numInput(
    () => raw[idx], (v) => { raw[idx] = v | 0; commit(); }, { min: 0, max: 255, hint },
  ).el));
  fld(5, 'Min vertical (Hz)');
  fld(6, 'Max vertical (Hz)');
  fld(7, 'Min horizontal (kHz)');
  fld(8, 'Max horizontal (kHz)');
  fld(9, 'Max dot clock (×10 MHz)', (v) => (v ? v * 10 + ' MHz' : 'undefined'));
  g.appendChild(fieldBox('Range class', selInput(() => raw[10], (v) => { raw[10] = v; commit(); renderTimings(); },
    [[0, 'GTF (default)'], [1, 'Bare limits'], [2, 'GTF with icing (secondary curve)'], [4, 'CVT']],
  ).el, 'byte 10; 1.3+ required for bare/CVT'));
  const fx = checkInput('Ext: max V +255 Hz', () => !!(raw[4] & 0x02), (on) => { raw[4] = on ? raw[4] | 0x02 : raw[4] & ~0x02; commit(); });
  g.appendChild(fx.el);
  const fx2 = checkInput('Ext: min V +255 Hz', () => !!(raw[4] & 0x01), (on) => { raw[4] = on ? raw[4] | 0x01 : raw[4] & ~0x01; commit(); });
  g.appendChild(fx2.el);
  const fx3 = checkInput('Ext: max H +255 kHz', () => !!(raw[4] & 0x04), (on) => { raw[4] = on ? raw[4] | 0x04 : raw[4] & ~0x04; commit(); });
  g.appendChild(fx3.el);
  const fx4 = checkInput('Ext: min H +255 kHz', () => !!(raw[4] & 0x03), (on) => { raw[4] = on ? raw[4] | 0x03 : raw[4] & ~0x03; commit(); });
  g.appendChild(fx4.el);
  wrap.appendChild(g);
  wrap.appendChild(h('p', { class: 'hint', text: 'Extension flags apply to EDID 1.4 and shift the stored min/max values.' }));
  return wrap;
}

function colorPointEditor(raw, commit) {
  const wrap = h('div', {});
  const entry = (o) => {
    const g = h('div', { class: 'grid two' });
    const wx = (raw[o + 2] << 2) | ((raw[o + 1] >> 2) & 3);
    const wy = (raw[o + 3] << 2) | (raw[o + 1] & 3);
    g.appendChild(fieldBox('Index', numInput(() => raw[o], (v) => { raw[o] = v | 0; commit(); }, { min: 0, max: 255 }).el));
    g.appendChild(fieldBox('White x (0-1023)', numInput(() => wx, (v) => {
      raw[o + 1] = (raw[o + 1] & 0x3) | ((v & 3) << 2); raw[o + 2] = v >> 2; commit();
    }, { min: 0, max: 1023 }).el));
    g.appendChild(fieldBox('White y (0-1023)', numInput(() => wy, (v) => {
      raw[o + 1] = (raw[o + 1] & 0xc) | (v & 3); raw[o + 3] = v >> 2; commit();
    }, { min: 0, max: 1023 }).el));
    g.appendChild(fieldBox('Gamma', numInput(() => raw[o + 4] === 0xff ? 2.5 : (raw[o + 4] + 100) / 100,
      (v) => { raw[o + 4] = Math.round((v - 1) * 100); commit(); }, { min: 1, max: 3.5, step: 0.01 }).el, '0xFF = in extension'));
    return g;
  };
  wrap.appendChild(entry(5));
  if (raw[10] !== 0) wrap.appendChild(entry(10));
  return wrap;
}

function established3Editor(raw, commit) {
  const wrap = h('div', { class: 'grid two' });
  (T.estTimings3 || []).forEach((e, i) => {
    const on = !!(raw[6 + (i >> 3)] & (1 << (7 - (i & 7))));
    wrap.appendChild(checkInput(`${e[0]}×${e[1]} @ ${e[2]} Hz`, () => on, (v) => {
      const bi = 6 + (i >> 3), bit = 1 << (7 - (i & 7));
      raw[bi] = v ? raw[bi] | bit : raw[bi] & ~bit;
      commit();
    }, `${e[3]}:${e[4]}${e[7] ? ' RB' : ''}`).el);
  });
  return wrap;
}

function textDescriptorEditor(raw, commit) {
  const wrap = h('div', {});
  let text = '';
  for (let i = 5; i < 18; i++) {
    if (raw[i] === 0x0a) break;
    if (raw[i] === 0) break;
    text += String.fromCharCode(raw[i]);
  }
  const terminated = raw.includes(0x0a, 5);
  const inp = textInput(() => text.slice(0, 13), (v) => {
    const s = v.slice(0, 13);
    for (let i = 5; i < 18; i++) raw[i] = 0;
    for (let i = 0; i < s.length; i++) raw[5 + i] = s.charCodeAt(i) & 0x7f;
    if (s.length < 13) raw[5 + s.length] = 0x0a;
    commit();
    statusEl.textContent = (5 + s.length < 13 || s.length === 0) ? 'terminated with LF ✓' : 'no room for LF terminator ⚠';
  }, { maxlength: 13 });
  const statusEl = h('span', { class: 'hint', text: terminated ? 'terminated with LF ✓' : 'missing LF terminator ⚠' });
  wrap.appendChild(inp.el);
  wrap.appendChild(statusEl);
  return wrap;
}

function renderTimings() {
  const pane = $('tab-timings');
  clear(pane);
  const m = state.model;
  if (!m) { pane.appendChild(h('div', { class: 'empty' }, 'No EDID loaded.')); return; }

  /* standard timings */
  const stdCard = h('div', { class: 'card' }, h('h2', { text: 'Standard timings (8 slots, bytes 0x26-0x35)' }));
  m.standardTimings.forEach((st, i) => {
    const row = h('div', { class: 'blockcard' },
      h('div', { class: 'bhead' }, h('span', { class: 'btitle', text: `Slot ${i + 1}` }),
        st.empty ? h('span', { class: 'badge gray', text: 'empty' })
          : st.nonconformant ? h('span', { class: 'badge', text: 'non-conformant' })
          : h('span', { class: 'badge', text: `${st.x}×${st.y} @ ${st.refresh} Hz (${st.aspect})` })));
    row.appendChild(stdTimingRow(
      () => m.standardTimings[i],
      (ns) => {
        if (ns.empty) { setB8(0x26 + i * 2, 1); setB8(0x26 + i * 2 + 1, 1); }
        else {
          const x = ns.x || 800, refresh = ns.refresh || 60;
          const aspectCode = ns.aspectCode !== undefined ? ns.aspectCode : 1;
          const [b1, b2] = E.encodeStandardTiming(x, refresh, aspectCode, m.claims.onePointThree);
          setB8(0x26 + i * 2, b1); setB8(0x26 + i * 2 + 1, b2);
        }
        touch(); renderTimings();
      },
      m.claims.onePointThree,
    ));
    stdCard.appendChild(row);
  });
  pane.appendChild(stdCard);

  /* descriptor slots */
  const descCard = h('div', { class: 'card' },
    h('h2', { text: 'Descriptor slots (4 × 18 bytes, 0x36-0x7D)' }),
    h('p', { class: 'hint', text: 'Each slot is either a detailed timing or a monitor descriptor (text, range limits, …).' }));

  const typeOptions = [
    ['empty', 'Empty / unused'],
    ['detailedTiming', 'Detailed timing'],
    ['text:fc', 'Monitor name (text)'],
    ['text:fe', 'ASCII string (text)'],
    ['text:ff', 'Serial number (text)'],
    ['range', 'Range limits'],
    ['est3', 'Established Timings III'],
    ['cp', 'Color point'],
    ['mst', 'More standard timings'],
    ['cvt', 'CVT 3-byte code'],
    ['cm', 'Color management'],
    ['dummy', 'Dummy block'],
  ];

  m.descriptors.forEach((d, i) => {
    const off = 0x36 + i * 18;
    let current = 'detailedTiming';
    if (d.kind === 'empty') current = 'empty';
    else if (d.kind === 'text') current = 'text:' + d.tag.toString(16);
    else if (d.kind === 'rangeLimits') current = 'range';
    else if (d.kind === 'established3') current = 'est3';
    else if (d.kind === 'colorPoint') current = 'cp';
    else if (d.kind === 'moreStandardTimings') current = 'mst';
    else if (d.kind === 'cvt') current = 'cvt';
    else if (d.kind === 'colorMgmt') current = 'cm';
    else if (d.kind === 'dummy') current = 'dummy';
    else if (d.kind === 'manufacturer') current = 'mfg';

    const card = h('div', { class: 'blockcard' });
    const head = h('div', { class: 'bhead' }, h('span', { class: 'btitle', text: `Slot ${i + 1}` }));
    const sel = h('select', {});
    if (current === 'mfg') sel.appendChild(h('option', { value: 'mfg', text: 'Manufacturer data (tag 0x' + d.tag.toString(16) + ')' }));
    for (const [v, label] of typeOptions) sel.appendChild(h('option', { value: v, text: label }));
    sel.value = current;
    sel.addEventListener('change', () => {
      state.bytes.fill(0, off, off + 18);
      const v = sel.value;
      if (v.startsWith('text:')) state.bytes[off + 3] = parseInt(v.slice(5), 16);
      else if (v === 'range') state.bytes[off + 3] = 0xfd;
      else if (v === 'est3') state.bytes[off + 3] = 0xf7;
      else if (v === 'cp') state.bytes[off + 3] = 0xfb;
      else if (v === 'mst') state.bytes[off + 3] = 0xfa;
      else if (v === 'cvt') { state.bytes[off + 3] = 0xf8; state.bytes[off + 5] = 1; }
      else if (v === 'cm') state.bytes[off + 3] = 0xf9;
      else if (v === 'dummy') state.bytes[off + 3] = 0x10;
      touch(); reparse(); renderTimings();
    });
    head.appendChild(sel);
    card.appendChild(head);

    const raw18 = () => Array.from(state.bytes.slice(off, off + 18));
    const write18 = (arr) => { for (let k = 0; k < 18; k++) setB8(off + k, arr[k]); };
    const commit = () => { touch(); reparse(); renderTimings(); };

    if (d.kind === 'detailedTiming' || current === 'empty' || current === 'detailedTiming') {
      card.appendChild(dtdEditor(
        () => E.decodeDetailedTiming(raw18()),
        (dd) => write18(E.encodeDetailedTiming(dd)),
      ));
    } else if (d.kind === 'text') {
      card.appendChild(textDescriptorEditor(raw18(), commit));
    } else if (d.kind === 'rangeLimits') {
      card.appendChild(rangeLimitsEditor(raw18(), commit));
    } else if (d.kind === 'established3') {
      card.appendChild(established3Editor(raw18(), commit));
    } else if (d.kind === 'colorPoint') {
      card.appendChild(colorPointEditor(raw18(), commit));
    } else if (d.kind === 'moreStandardTimings') {
      for (let k = 0; k < 6; k++) {
        const st = E.decodeStandardTiming(raw18()[5 + k * 2], raw18()[5 + k * 2 + 1], true);
        card.appendChild(stdTimingRow(() => st, (ns) => {
          const r = raw18();
          if (ns.empty) { r[5 + k * 2] = 1; r[5 + k * 2 + 1] = 1; }
          else { const [b1, b2] = E.encodeStandardTiming(ns.x, ns.refresh, ns.aspectCode, true); r[5 + k * 2] = b1; r[5 + k * 2 + 1] = b2; }
          write18(r); commit();
        }, true));
      }
    } else {
      card.appendChild(h('p', { class: 'hint', text: 'Edit the raw bytes of this descriptor below.' }));
    }
    card.appendChild(h('div', { class: 'rawhex', text: raw18().map((b) => b.toString(16).padStart(2, '0')).join(' ') }));
    descCard.appendChild(card);
  });
  pane.appendChild(descCard);
}

/* ============================ CTA extension ============================ */

function findCta() {
  if (!state.model) return null;
  return state.model.extensions.find((e) => e.typeByte === 0x02) || null;
}

function ctaWork() {
  const ext = findCta();
  if (!ext) return null;
  const base = ext.offset;
  const work = {
    ext, base,
    rev: b8(base + 1),
    dtdOff: b8(base + 2),
    flags: b8(base + 3),
    blocks: [],
    dtds: [],
  };
  for (const blk of ext.blocks || []) {
    work.blocks.push({
      type: blk.type, extTag: blk.extTag, oui: blk.oui,
      bytes: Uint8Array.from(state.bytes.slice(base + blk.start, base + blk.start + 1 + blk.length)),
    });
  }
  for (let p = ext.dtdOffset; p + 18 <= 127; p += 18) {
    if (state.bytes[base + p] || state.bytes[base + p + 1] || state.bytes[base + p + 2]) {
      work.dtds.push(Uint8Array.from(state.bytes.slice(base + p, base + p + 18)));
    }
  }
  return work;
}

function commitCta(work, fullRender) {
  const { base } = work;
  // lay out: header(4) + blocks + zero pad + dtds + zero fill
  let dataLen = 0;
  for (const b of work.blocks) dataLen += b.bytes.length + 1;
  let dtdOff = Math.max(4, work.dtdOff);
  if (dtdOff < 4 + dataLen) dtdOff = 4 + dataLen;
  state.bytes.fill(0, base, base + 128);
  setB8(base + 0, 0x02);
  setB8(base + 1, work.rev);
  setB8(base + 2, dtdOff);
  setB8(base + 3, work.flags);
  let p = 4;
  for (const b of work.blocks) {
    for (let i = 0; i < b.bytes.length; i++) setB8(base + p + i, b.bytes[i]);
    p += b.bytes.length + 1;
  }
  let dp = dtdOff;
  for (const d of work.dtds) {
    for (let i = 0; i < 18; i++) setB8(base + dp + i, d[i]);
    dp += 18;
  }
  work.dtdOff = dtdOff;
  setB8(base + 127, E.blockChecksum(state.bytes, base, 128));
  touch();
  reparse();
  if (fullRender) { renderCta(); renderVendor(); }
  else updateChips();
}

function addCtaBlock(work, kind) {
  let bytes;
  switch (kind) {
    case 'vdb': bytes = Uint8Array.from([(2 << 5) | 3, 0x81, 0x82, 0x83]); break; // VIC 1,2,3 native
    case 'audio': bytes = Uint8Array.from([(1 << 5) | 3, 0x09, 0x04, 0x07]); break; // LPCM 2ch 48k 16/20/24-bit
    case 'sadb': bytes = Uint8Array.from([(4 << 5) | 3, 0x03, 0, 0]); break; // FL/FR
    case 'hdmiVsdb': {
      bytes = new Uint8Array(13);
      bytes[0] = (3 << 5) | 12; bytes[1] = 0x03; bytes[2] = 0x0c; bytes[3] = 0x00;
      bytes[4] = 0x11; // phys 1.1
      bytes[6] = 0x10; // DC 30bit
      bytes[7] = 68; // 340 MHz
      bytes[8] = 0x00;
      break;
    }
    case 'hfScdb': {
      bytes = new Uint8Array(12);
      bytes[0] = (3 << 5) | 11; bytes[1] = 0xd8; bytes[2] = 0x5d; bytes[3] = 0xc4;
      bytes[4] = 1; // version
      bytes[5] = 68; // TMDS 340
      bytes[7] = 0x00;
      break;
    }
    case 'colorimetry': bytes = Uint8Array.from([(7 << 5) | 3, 0x05, 0xff, 0x80]); break;
    case 'hdrStatic': bytes = Uint8Array.from([(7 << 5) | 6, 0x06, 0x04, 0x80, 64, 64, 0]); break;
    default: return null;
  }
  work.blocks.push({ type: kind, bytes });
}

function blockEditor(work, idx) {
  const blk = work.blocks[idx];
  const bytes = blk.bytes;
  const tag = (bytes[0] & 0xe0) >> 5;
  const length = bytes[0] & 0x1f;
  const name = E.CTA_BLOCK_NAMES[blk.type] || 'Block';
  const card = h('div', { class: 'blockcard' });
  const commit = (full) => commitCta(work, full);

  const head = h('div', { class: 'bhead' },
    h('span', { class: 'btitle', text: name }),
    h('span', { class: 'badge', text: `tag ${tag}${blk.extTag !== null && blk.extTag !== undefined ? '/' + blk.extTag : ''}` }),
    h('span', { class: 'badge gray', text: length + ' B' }),
    h('button', { class: 'btn ghost mini', text: '↑', onclick: () => { if (idx > 0) { [work.blocks[idx - 1], work.blocks[idx]] = [work.blocks[idx], work.blocks[idx - 1]]; commit(true); } } }),
    h('button', { class: 'btn ghost mini', text: '↓', onclick: () => { if (idx < work.blocks.length - 1) { [work.blocks[idx + 1], work.blocks[idx]] = [work.blocks[idx], work.blocks[idx + 1]]; commit(true); } } }),
    h('button', { class: 'btn warn mini', text: 'Remove', onclick: () => { work.blocks.splice(idx, 1); commit(true); } }),
  );
  card.appendChild(head);

  const grid = h('div', { class: 'grid two' });
  const numF = (idx2, label, get, set, opts) => grid.appendChild(fieldBox(label, numInput(get, set, opts).el));
  const chk = (label, get, set, sub) => grid.appendChild(checkInput(label, get, (v) => { set(v); commit(false); }, sub).el);

  if (blk.type === 'vdb' || blk.type === 'y420vdb') {
    clear(head.querySelector('.btitle'));
    head.querySelector('.btitle').textContent = name;
    const tbl = h('table', { class: 'tbl' });
    tbl.appendChild(h('tr', {}, h('th', { text: 'Native' }), h('th', { text: 'VIC' }), h('th', { text: 'Mode' }), h('th', {})));
    const count = length - 1;
    for (let i = 0; i < count; i++) {
      const bi = 1 + i;
      const svd = E.decodeSvd(bytes[bi]) || { vic: 0, native: false };
      const tr = h('tr');
      const natC = h('input', { type: 'checkbox' });
      natC.checked = svd.native;
      natC.disabled = svd.vic >= 64;
      natC.addEventListener('change', () => {
        bytes[bi] = E.encodeSvd(svd.vic, natC.checked); commit(false);
      });
      tr.appendChild(h('td', {}, natC));
      const vicSel = h('select', {});
      const vicOpts = [];
      for (let v = 1; v <= 127; v++) vicOpts.push([v, E.vicName(v)]);
      for (let v = 193; v <= 219; v++) vicOpts.push([v, E.vicName(v)]);
      for (const [v, label] of vicOpts) vicSel.appendChild(h('option', { value: v, text: `VIC ${v}: ${label}` }));
      vicSel.value = String(Math.min(255, svd.vic));
      if (!vicOpts.some(([v]) => v === svd.vic)) {
        vicSel.appendChild(h('option', { value: svd.vic, text: `VIC ${svd.vic}: custom` }));
        vicSel.value = String(svd.vic);
      }
      vicSel.addEventListener('change', () => {
        bytes[bi] = E.encodeSvd(parseInt(vicSel.value, 10), natC.checked); commit(false);
      });
      tr.appendChild(h('td', {}, vicSel));
      tr.appendChild(h('td', { text: E.vicName(svd.vic) }));
      tr.appendChild(h('td', {}, h('button', {
        class: 'btn warn mini', text: '✕',
        onclick: () => {
          const nb = Uint8Array.from([...bytes.slice(0, bi), ...bytes.slice(bi + 1)]);
          nb[0] = (tag << 5) | (nb.length - 1);
          work.blocks[idx].bytes = nb;
          commit(true);
        },
      })));
      tbl.appendChild(tr);
    }
    card.appendChild(tbl);
    card.appendChild(h('button', {
      class: 'btn mini', text: '+ Add VIC',
      onclick: () => { work.blocks[idx].bytes = Uint8Array.from([...bytes, E.encodeSvd(1, false)]); commit(true); },
    }));
  } else if (blk.type === 'audio') {
    const count = Math.floor(length / 3);
    const tbl = h('table', { class: 'tbl' });
    tbl.appendChild(h('tr', {},
      h('th', { text: 'Format' }),
      h('th', { text: 'Ch / level' }),
      h('th', { text: 'Sample rates (kHz)' }),
      h('th', { text: 'Depth / bitrate / capability' }),
      h('th', {})));
    const audioFormats = [];
    for (let f = 0; f <= 15; f++) audioFormats.push([f, (T.audioFormat || {})[f] || ('format ' + f)]);
    const extFormats = Object.keys(T.audioExtFormat || {}).map(Number).sort((a, b) => a - b)
      .map((f) => [f, T.audioExtFormat[String(f)]]);
    const cbStyle = 'display:inline-flex;align-items:center;gap:3px;font-size:0.75rem;white-space:nowrap;';
    const mkCb = (checked, onChange) => {
      const cb = h('input', { type: 'checkbox' });
      cb.checked = checked;
      cb.addEventListener('change', () => onChange(cb.checked));
      return cb;
    };
    const cbLabel = (text, checked, onChange) => h('label', { style: cbStyle },
      mkCb(checked, onChange), document.createTextNode(text));
    for (let i = 0; i < count; i++) {
      const bi = 1 + i * 3;
      const e = E.decodeAudioEntry(bytes, bi);
      const tr = h('tr');
      const fmt = e.format;
      const ext = e.extFormat;

      /* format (+ extended format when 15) */
      const fmtCell = h('td');
      const fmtSel = h('select', {});
      for (const [f, label] of audioFormats) fmtSel.appendChild(h('option', { value: f, text: label }));
      fmtSel.value = String(fmt);
      fmtSel.addEventListener('change', () => {
        const f = parseInt(fmtSel.value, 10);
        bytes[bi] = (bytes[bi] & 0x87) | (f << 3);
        if (f !== 15) bytes[bi + 2] &= 0x07; /* clear extended-format bits */
        commit(true);
      });
      fmtCell.appendChild(fmtSel);
      if (fmt === 15) {
        const extSel = h('select', {});
        for (const [f, label] of extFormats) extSel.appendChild(h('option', { value: f, text: label }));
        extSel.value = String(ext);
        extSel.addEventListener('change', () => {
          const f = parseInt(extSel.value, 10);
          bytes[bi + 2] = (bytes[bi + 2] & 0x07) | (f << 3);
          commit(true);
        });
        fmtCell.appendChild(h('br'));
        fmtCell.appendChild(extSel);
      }
      tr.appendChild(fmtCell);

      /* channels / MPEG-H 3D level */
      const chTd = h('td');
      if (fmt === 15 && ext === 11) {
        chTd.appendChild(numInput(() => bytes[bi] & 7,
          (v) => { bytes[bi] = (bytes[bi] & 0xf8) | (v & 7); commit(false); },
          { min: 0, max: 5, width: '58px' }).el);
        chTd.appendChild(h('span', { class: 'hint', text: ' level' }));
      } else if (fmt === 15 && ext === 13) {
        /* L-PCM 3D Audio: 11-bit channel count across bytes 0/1 */
        chTd.appendChild(numInput(
          () => (((bytes[bi + 1] & 0x80) >> 3) | ((bytes[bi] & 0x80) >> 4) | (bytes[bi] & 0x07)) + 1,
          (v) => {
            const r = Math.max(0, Math.min(2047, Math.round(v) - 1));
            bytes[bi] = (bytes[bi] & 0x78) | (r & 7) | ((r & 8) ? 0x80 : 0);
            bytes[bi + 1] = (r & 0x100) ? (bytes[bi + 1] | 0x80) : (bytes[bi + 1] & 0x7f);
            commit(false);
          },
          { min: 1, max: 2048, width: '70px' }).el);
      } else {
        chTd.appendChild(numInput(() => (bytes[bi] & 0x07) + 1,
          (v) => { bytes[bi] = (bytes[bi] & 0xf8) | ((v - 1) & 7); commit(false); },
          { min: 1, max: 8, width: '58px' }).el);
      }
      tr.appendChild(chTd);

      /* sample rates — checkboxes with visible kHz labels */
      const rateTd = h('td');
      const rateGrid = h('div', { style: 'display:flex;flex-wrap:wrap;gap:2px 10px;' });
      for (const [mask, rname] of E.AUDIO_RATES) {
        rateGrid.appendChild(cbLabel(rname, !!(bytes[bi + 1] & mask),
          (on) => { bytes[bi + 1] = on ? bytes[bi + 1] | mask : bytes[bi + 1] & ~mask; commit(false); }));
      }
      rateTd.appendChild(rateGrid);
      tr.appendChild(rateTd);

      /* depth / bitrate / format-specific capability (edid-decode cta_audio_block) */
      const capTd = h('td');
      const depHex = () => {
        const ti = h('input', { type: 'text', size: 4, style: 'font-family:var(--mono);width:46px;' });
        ti.value = bytes[bi + 2].toString(16).padStart(2, '0');
        ti.addEventListener('change', () => {
          const arr = parseHex(ti.value);
          if (arr && arr.length === 1) { bytes[bi + 2] = arr[0]; commit(true); }
          else ti.value = bytes[bi + 2].toString(16).padStart(2, '0');
        });
        return ti;
      };
      if (fmt === 1 || (fmt === 15 && ext === 13)) {
        const dGrid = h('div', { style: 'display:flex;gap:10px;align-items:center;' });
        for (const [mask, bits] of [[0x04, 24], [0x02, 20], [0x01, 16]]) {
          dGrid.appendChild(cbLabel(String(bits), !!(bytes[bi + 2] & mask),
            (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | mask : bytes[bi + 2] & ~mask; commit(false); }));
        }
        dGrid.appendChild(h('span', { class: 'hint', text: 'bit depths' }));
        capTd.appendChild(dGrid);
      } else if (fmt >= 2 && fmt <= 8) {
        capTd.appendChild(numInput(() => bytes[bi + 2] * 8,
          (v) => { bytes[bi + 2] = Math.round(v / 8) & 0xff; commit(false); },
          { min: 0, max: 2040, step: 8, width: '80px' }).el);
        capTd.appendChild(h('span', { class: 'hint', text: ' kb/s max' }));
      } else if (fmt === 10) {
        capTd.appendChild(cbLabel('Joint Object Coding', !!(bytes[bi + 2] & 1),
          (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | 1 : bytes[bi + 2] & ~1; commit(false); }));
        capTd.appendChild(h('br'));
        capTd.appendChild(cbLabel('JOC with ACMOD28', !!(bytes[bi + 2] & 2),
          (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | 2 : bytes[bi + 2] & ~2; commit(false); }));
      } else if (fmt === 11) {
        /* DTS-HD — bits per edid-decode (reverse-engineered, avsforum LG C9 eARC thread) */
        const depInp = depHex();
        const setByte = (v) => {
          bytes[bi + 2] = v;
          depInp.value = v.toString(16).padStart(2, '0');
          commit(false);
        };
        capTd.appendChild(cbLabel('DTS:X', !!(bytes[bi + 2] & 2),
          (on) => setByte(on ? bytes[bi + 2] | 2 : bytes[bi + 2] & ~2)));
        capTd.appendChild(h('br'));
        capTd.appendChild(cbLabel('IMAX Enhanced', !!(bytes[bi + 2] & 4),
          (on) => setByte(on ? bytes[bi + 2] | 4 : bytes[bi + 2] & ~4)));
        capTd.appendChild(h('br'));
        capTd.appendChild(cbLabel('DTS-HD MA (assumed)', !!(bytes[bi + 2] & 1),
          (on) => setByte(on ? bytes[bi + 2] | 1 : bytes[bi + 2] & ~1)));
        capTd.appendChild(h('br'));
        capTd.appendChild(h('span', { class: 'hint', text: 'dep. byte 0x' }));
        capTd.appendChild(depInp);
      } else if (fmt === 12) {
        /* MAT (MLP) — Dolby TrueHD signalling */
        capTd.appendChild(cbLabel('TrueHD + object/channel PCM', !!(bytes[bi + 2] & 1),
          (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | 1 : bytes[bi + 2] & ~1; commit(true); }));
        capTd.appendChild(h('br'));
        capTd.appendChild(h('span', { class: 'hint', text: (bytes[bi + 2] & 1)
          ? ((bytes[bi + 2] & 2) ? 'hash calculation not required' : 'hash calculation required')
          : 'TrueHD only' }));
      } else if (fmt === 14) {
        capTd.appendChild(numInput(() => bytes[bi + 2] & 7,
          (v) => { bytes[bi + 2] = (bytes[bi + 2] & 0xf8) | (v & 7); commit(false); },
          { min: 0, max: 7, width: '58px' }).el);
        capTd.appendChild(h('span', { class: 'hint', text: ' profile' }));
      } else if (fmt === 15 && ext === 11) {
        capTd.appendChild(cbLabel('MPEG-H Low Complexity Profile', !!(bytes[bi + 2] & 1),
          (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | 1 : bytes[bi + 2] & ~1; commit(false); }));
      } else if (fmt === 15 && (ext === 12 || ext === 14)) {
        capTd.appendChild(numInput(() => bytes[bi + 2] & 7,
          (v) => { bytes[bi + 2] = (bytes[bi + 2] & 0xf8) | (v & 7); commit(false); },
          { min: 0, max: 7, width: '58px' }).el);
        capTd.appendChild(h('span', { class: 'hint', text: ' dep. value' }));
      } else if (fmt === 15 && ((ext >= 4 && ext <= 6) || ext === 8 || ext === 10)) {
        capTd.appendChild(cbLabel('1024_TL', !!(bytes[bi + 2] & 4),
          (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | 4 : bytes[bi + 2] & ~4; commit(false); }));
        capTd.appendChild(h('br'));
        capTd.appendChild(cbLabel('960_TL', !!(bytes[bi + 2] & 2),
          (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | 2 : bytes[bi + 2] & ~2; commit(false); }));
        capTd.appendChild(h('br'));
        capTd.appendChild(cbLabel(ext === 6 ? 'MPEG Surround / 22.2ch System H' : 'MPEG Surround',
          !!(bytes[bi + 2] & 1),
          (on) => { bytes[bi + 2] = on ? bytes[bi + 2] | 1 : bytes[bi + 2] & ~1; commit(false); }));
      } else {
        capTd.appendChild(h('span', { class: 'hint', text: 'dep. byte 0x' }));
        capTd.appendChild(depHex());
      }
      tr.appendChild(capTd);

      tr.appendChild(h('td', {}, h('button', {
        class: 'btn warn mini', text: '✕',
        onclick: () => {
          const nb = Uint8Array.from([...bytes.slice(0, bi), ...bytes.slice(bi + 3)]);
          nb[0] = (tag << 5) | (nb.length - 1);
          work.blocks[idx].bytes = nb;
          commit(true);
        },
      })));
      tbl.appendChild(tr);
    }
    card.appendChild(tbl);
    card.appendChild(h('button', {
      class: 'btn mini', text: '+ Add audio format',
      onclick: () => {
        const nb = Uint8Array.from([...bytes, 0x09, 0x04, 0x07]);
        nb[0] = (tag << 5) | (nb.length - 1);
        work.blocks[idx].bytes = nb;
        commit(true);
      },
    }));
  } else if (blk.type === 'sadb') {
    const sad = length >= 3 ? bytes[1] | (bytes[2] << 8) | (bytes[3] << 16) : 0;
    const sg = h('div', { class: 'grid two' });
    (T.speakerMap || []).forEach((sname, i) => {
      sg.appendChild(checkInput(sname, () => !!(sad & (1 << i)), (on) => {
        let v = bytes[1] | (bytes[2] << 8) | (bytes[3] << 16);
        v = on ? v | (1 << i) : v & ~(1 << i);
        bytes[1] = v & 0xff; bytes[2] = (v >> 8) & 0xff; bytes[3] = (v >> 16) & 0xff;
        commit(false);
      }).el);
    });
    card.appendChild(sg);
  } else if (blk.type === 'hdmiVsdb') {
    // physical address
    const pa = h('div', { class: 'row' });
    for (let k = 0; k < 4; k++) {
      const get = () => (k < 2 ? (bytes[4] >> (4 - k * 4)) & 0xf : (bytes[5] >> (4 - (k - 2) * 4)) & 0xf);
      pa.appendChild(numInput(get, (v) => {
        v = v | 0 & 0xf;
        if (k < 2) bytes[4] = (bytes[4] & ~(0xf << (4 - k * 4))) | (v << (4 - k * 4));
        else bytes[5] = (bytes[5] & ~(0xf << (4 - (k - 2) * 4))) | (v << (4 - (k - 2) * 4));
        commit(false);
      }, { min: 0, max: 15, width: '54px' }).el);
      if (k < 3) pa.appendChild(h('span', { text: '.' }));
    }
    grid.appendChild(fieldBox('Source physical address', pa, 'HDMI VSDB bytes 4-5'));
    const vf = bytes[6];
    chk('Supports_AI', () => vf & 0x80, (on) => { bytes[6] = on ? vf | 0x80 : vf & ~0x80; });
    chk('DC 48bit', () => vf & 0x40, (on) => { bytes[6] = on ? vf | 0x40 : vf & ~0x40; });
    chk('DC 36bit', () => vf & 0x20, (on) => { bytes[6] = on ? vf | 0x20 : vf & ~0x20; });
    chk('DC 30bit', () => vf & 0x10, (on) => { bytes[6] = on ? vf | 0x10 : vf & ~0x10; });
    chk('DC_Y444', () => vf & 0x08, (on) => { bytes[6] = on ? vf | 0x08 : vf & ~0x08; });
    chk('DVI_Dual', () => vf & 0x01, (on) => { bytes[6] = on ? vf | 0x01 : vf & ~0x01; });
    numF(7, 'Max TMDS clock (MHz)', () => bytes[7] * 5, (v) => { bytes[7] = Math.round(v / 5) & 0xff; }, { min: 0, max: 1275, step: 5, hint: (v) => 'byte = ' + Math.round(v / 5) });
    const ct = bytes[8];
    chk('Content type: Graphics', () => ct & 0x01, (on) => { bytes[8] = on ? ct | 0x01 : ct & ~0x01; });
    chk('Content type: Photo', () => ct & 0x02, (on) => { bytes[8] = on ? ct | 0x02 : ct & ~0x02; });
    chk('Content type: Cinema', () => ct & 0x04, (on) => { bytes[8] = on ? ct | 0x04 : ct & ~0x04; });
    chk('Content type: Game', () => ct & 0x08, (on) => { bytes[8] = on ? ct | 0x08 : ct & ~0x08; });
    chk('Latency fields present', () => ct & 0x80, (on) => { bytes[8] = on ? ct | 0x80 : ct & ~0x80; });
    chk('Interlaced latency present', () => ct & 0x40, (on) => { bytes[8] = on ? ct | 0x40 : ct & ~0x40; });
    chk('Extended video details present', () => ct & 0x20, (on) => { bytes[8] = on ? ct | 0x20 : ct & ~0x20; });
    if (ct & 0x80) {
      numF(9, 'Video latency (ms)', () => bytes[9], (v) => { bytes[9] = v | 0; }, { min: 0, max: 255 });
      numF(10, 'Audio latency (ms)', () => bytes[10], (v) => { bytes[10] = v | 0; }, { min: 0, max: 255 });
    }
    if (ct & 0x40) {
      numF(11, 'Interlaced video latency', () => bytes[11], (v) => { bytes[11] = v | 0; }, { min: 0, max: 255 });
      numF(12, 'Interlaced audio latency', () => bytes[12], (v) => { bytes[12] = v | 0; }, { min: 0, max: 255 });
    }
    card.appendChild(grid);
  } else if (blk.type === 'hfVsdb' || blk.type === 'hfScdb') {
    const s = blk.type === 'hfVsdb' ? 4 : 4; // payload starts after tag+len+OUI
    numF(s, 'SCDB version', () => bytes[s], (v) => { bytes[s] = v | 0; }, { min: 0, max: 255 });
    numF(s + 1, 'Max TMDS Character Rate (MHz)', () => bytes[s + 1] * 5, (v) => { bytes[s + 1] = Math.round(v / 5) & 0xff; }, { min: 0, max: 1275, step: 5 });
    const f2 = bytes[s + 2];
    chk('SCDC present', () => f2 & 0x80, (on) => { bytes[s + 2] = on ? f2 | 0x80 : f2 & ~0x80; });
    chk('SCDC read request capable', () => f2 & 0x40, (on) => { bytes[s + 2] = on ? f2 | 0x40 : f2 & ~0x40; });
    chk('Color content bits indication', () => f2 & 0x10, (on) => { bytes[s + 2] = on ? f2 | 0x10 : f2 & ~0x10; });
    chk('Scrambling ≤ 340 Mcsc', () => f2 & 0x08, (on) => { bytes[s + 2] = on ? f2 | 0x08 : f2 & ~0x08; });
    chk('3D independent view', () => f2 & 0x04, (on) => { bytes[s + 2] = on ? f2 | 0x04 : f2 & ~0x04; });
    chk('3D dual view', () => f2 & 0x02, (on) => { bytes[s + 2] = on ? f2 | 0x02 : f2 & ~0x02; });
    chk('3D OSD disparity', () => f2 & 0x01, (on) => { bytes[s + 2] = on ? f2 | 0x01 : f2 & ~0x01; });
    grid.appendChild(fieldBox('Max FRL rate', selInput(() => (bytes[s + 3] & 0xf0) >> 4, (v) => { bytes[s + 3] = (bytes[s + 3] & 0x0f) | (v << 4); commit(false); },
      (T.frlRates || []).map((r, i) => [i, r])).el));
    chk('Supports UHD VIC', () => bytes[s + 3] & 0x08, (on) => { bytes[s + 3] = on ? bytes[s + 3] | 0x08 : bytes[s + 3] & ~0x08; });
    chk('DC 4:2:0 16-bpc', () => bytes[s + 3] & 0x04, (on) => { bytes[s + 3] = on ? bytes[s + 3] | 0x04 : bytes[s + 3] & ~0x04; });
    chk('DC 4:2:0 12-bpc', () => bytes[s + 3] & 0x02, (on) => { bytes[s + 3] = on ? bytes[s + 3] | 0x02 : bytes[s + 3] & ~0x02; });
    chk('DC 4:2:0 10-bpc', () => bytes[s + 3] & 0x01, (on) => { bytes[s + 3] = on ? bytes[s + 3] | 0x01 : bytes[s + 3] & ~0x01; });
    const f4 = bytes[s + 4];
    chk('Mdelta', () => f4 & 0x20, (on) => { bytes[s + 4] = on ? f4 | 0x20 : f4 & ~0x20; });
    chk('Cinema VRR (media rates < VRRmin)', () => f4 & 0x10, (on) => { bytes[s + 4] = on ? f4 | 0x10 : f4 & ~0x10; });
    chk('Negative Mvrr', () => f4 & 0x08, (on) => { bytes[s + 4] = on ? f4 | 0x08 : f4 & ~0x08; });
    chk('Fast Vactive', () => f4 & 0x04, (on) => { bytes[s + 4] = on ? f4 | 0x04 : f4 & ~0x04; });
    chk('Auto Low-Latency Mode (ALLM)', () => f4 & 0x02, (on) => { bytes[s + 4] = on ? f4 | 0x02 : f4 & ~0x02; });
    chk('FAPA in blanking', () => f4 & 0x01, (on) => { bytes[s + 4] = on ? f4 | 0x01 : f4 & ~0x01; });
    if (bytes.length >= s + 10) {
      numF(s + 8, 'VRR min (Hz)', () => bytes[s + 8] & 0x3f, (v) => { bytes[s + 8] = (bytes[s + 8] & 0xc0) | (v & 0x3f); }, { min: 0, max: 63 });
      numF(s + 8, 'VRR max (Hz)', () => ((bytes[s + 8] & 0xc0) << 2) | bytes[s + 9], (v) => {
        bytes[s + 8] = (bytes[s + 8] & 0x3f) | ((v >> 2) & 0xc0); bytes[s + 9] = (bytes[s + 9] & 0xc0) | (v & 0x3f);
      }, { min: 0, max: 511 });
    }
    if (bytes.length >= s + 10) {
      const f7 = bytes[s + 7];
      chk('DSC 1.2a compression', () => f7 & 0x80, (on) => { bytes[s + 7] = on ? f7 | 0x80 : f7 & ~0x80; });
      chk('Compressed video 4:2:0', () => f7 & 0x40, (on) => { bytes[s + 7] = on ? f7 | 0x40 : f7 & ~0x40; });
      chk('Compressed video any 1/16 bpp', () => f7 & 0x08, (on) => { bytes[s + 7] = on ? f7 | 0x08 : f7 & ~0x08; });
      chk('Compressed 16 bpc', () => f7 & 0x04, (on) => { bytes[s + 7] = on ? f7 | 0x04 : f7 & ~0x04; });
      chk('Compressed 12 bpc', () => f7 & 0x02, (on) => { bytes[s + 7] = on ? f7 | 0x02 : f7 & ~0x02; });
      chk('Compressed 10 bpc', () => f7 & 0x01, (on) => { bytes[s + 7] = on ? f7 | 0x01 : f7 & ~0x01; });
    }
    card.appendChild(grid);
  } else if (blk.type === 'colorimetry') {
    (T.colorimetry || []).forEach((cname, i) => {
      chk(cname, () => bytes[2] & (1 << i), (on) => { bytes[2] = on ? bytes[2] | (1 << i) : bytes[2] & ~(1 << i); });
    });
    if (length >= 3) {
      chk('DCI-P3', () => bytes[3] & 0x80, (on) => { bytes[3] = on ? bytes[3] | 0x80 : bytes[3] & ~0x80; });
      chk('ICtCp', () => bytes[3] & 0x40, (on) => { bytes[3] = on ? bytes[3] | 0x40 : bytes[3] & ~0x40; });
    }
    card.appendChild(grid);
  } else if (blk.type === 'hdrStatic') {
    (T.eotf || []).forEach((ename, i) => {
      chk(ename, () => bytes[2] & (1 << i), (on) => { bytes[2] = on ? bytes[2] | (1 << i) : bytes[2] & ~(1 << i); });
    });
    for (let i = 0; i < 8; i++) {
      chk(`Static metadata type ${i + 1}`, () => bytes[3] & (1 << i), (on) => { bytes[3] = on ? bytes[3] | (1 << i) : bytes[3] & ~(1 << i); });
    }
    if (length >= 4) numF(4, 'Desired max luminance', () => bytes[4], (v) => { bytes[4] = v | 0; }, { min: 0, max: 255, hint: (v) => (50 * Math.pow(2, v / 32)).toFixed(1) + ' cd/m²' });
    if (length >= 5) numF(5, 'Max frame-average luminance', () => bytes[5], (v) => { bytes[5] = v | 0; }, { min: 0, max: 255, hint: (v) => (50 * Math.pow(2, v / 32)).toFixed(1) + ' cd/m²' });
    if (length >= 6) numF(6, 'Desired min luminance', () => bytes[6], (v) => { bytes[6] = v | 0; }, { min: 0, max: 255 });
    card.appendChild(grid);
  } else if (blk.type === 'vcdb') {
    const d = bytes[2];
    grid.appendChild(fieldBox('YCbCr quantization', selInput(() => (d >> 7) & 1, (v) => { bytes[2] = (bytes[2] & 0x7f) | (v << 7); commit(false); }, [[0, 'No data'], [1, 'Selectable (via AVI YQ)']]).el));
    grid.appendChild(fieldBox('RGB quantization', selInput(() => (d >> 6) & 1, (v) => { bytes[2] = (bytes[2] & 0xbf) | (v << 6); commit(false); }, [[0, 'No data'], [1, 'Selectable (via AVI Q)']]).el));
    const scanOpts = [[0, 'No data'], [1, 'Always overscanned'], [2, 'Always underscanned'], [3, 'Support both']];
    grid.appendChild(fieldBox('PT scan behaviour', selInput(() => (d >> 4) & 3, (v) => { bytes[2] = (bytes[2] & ~0x30) | (v << 4); commit(false); }, scanOpts).el));
    grid.appendChild(fieldBox('IT scan behaviour', selInput(() => (d >> 2) & 3, (v) => { bytes[2] = (bytes[2] & ~0x0c) | (v << 2); commit(false); }, scanOpts).el));
    grid.appendChild(fieldBox('CE scan behaviour', selInput(() => d & 3, (v) => { bytes[2] = (bytes[2] & ~0x03) | v; commit(false); }, scanOpts).el));
    card.appendChild(grid);
  } else if (blk.type === 'hfEeodb') {
    numF(2, 'EDID extension block count', () => bytes[2], (v) => { bytes[2] = v | 0; }, { min: 0, max: 255 });
    card.appendChild(grid);
  } else {
    // read-only decode summary + raw edit
    const dec = h('div', { class: 'rawhex' });
    dec.textContent = describeCtaBlockRaw(blk, bytes, length);
    card.appendChild(dec);
  }

  // raw editor for every block
  const rawTa = h('textarea', { rows: 2, spellcheck: false, style: 'font-family:var(--mono);font-size:0.75rem;' });
  rawTa.value = Array.from(bytes).map((b) => b.toString(16).padStart(2, '0')).join(' ');
  rawTa.addEventListener('change', () => {
    const arr = parseHex(rawTa.value);
    if (!arr || arr.length !== bytes.length) { toast('Raw block must keep the same length (' + bytes.length + ' bytes). Use add/remove for structural changes.', true); return; }
    work.blocks[idx].bytes = Uint8Array.from(arr);
    commit(false);
    toast('Block bytes updated');
  });
  card.appendChild(h('p', { class: 'hint', text: 'Raw block bytes (same length only):' }));
  card.appendChild(rawTa);
  return card;
}

function describeCtaBlockRaw(blk, bytes, length) {
  switch (blk.type) {
    case 'dtc': return 'VESA DTC data block (raw).';
    case 'hdrDyn': {
      const types = [];
      let p = 2;
      while (p < length) { const tl = bytes[p]; if (tl < 1) break; types.push(bytes[p + 1] | (bytes[p + 2] << 8)); p += tl + 1; }
      return 'HDR dynamic metadata types: ' + (types.join(', ') || 'none');
    }
    case 'ifdb': return `InfoFrame data block: ${length >= 2 ? bytes[2] : 0} VSIF(s).`;
    case 'hdmiAudio': return 'HDMI Audio data block (see raw).';
    case 'rcdb': return 'Room configuration data block (see raw).';
    case 'sldb': return 'Speaker location data block (see raw).';
    case 'vfpdb': return 'Video format preference data block (see raw).';
    case 'y420cmdb': return 'YCbCr 4:2:0 capability map (see raw).';
    case 'vsVideo': return `Vendor-specific video block, OUI 0x${(blk.oui || 0).toString(16).padStart(6, '0')}.`;
    case 'dolbyVideo': {
      const dv = blk.dv;
      if (!dv) return 'Dolby Vision VSVDB (see raw).';
      const parts = [`Dolby Vision VSVDB v${dv.version} (${dv.payloadLength}-byte payload)`];
      if (dv.yuv422_12bit) parts.push('YUV422 12-bit');
      if (dv.version === 2) {
        if (dv.backlightControl) parts.push('backlight control');
        if (dv.globalDimming) parts.push('global dimming');
        parts.push(`DM ${dv.dmVersion}`, `backlit min luma ${dv.backltMinLuma} cd/m²`, dv.interface,
          `10b/12b/444: ${dv.deepColor444}`,
          `target min PQ ${dv.targetMinPQ} (${dv.targetMinNits.toFixed(2)} cd/m²)`,
          `target max PQ ${dv.targetMaxPQ} (${dv.targetMaxNits} cd/m²)`);
      } else if (dv.version === 1) {
        if (dv.p2160p60) parts.push('2160p60');
        if (dv.globalDimming) parts.push('global dimming');
        parts.push(`DM ${dv.dmVersion}`, dv.colorimetry, dv.lowLatency,
          `target min lum ${dv.targetMinLuminance.toFixed(4)} cd/m²`,
          `target max lum ${dv.targetMaxLuminance} cd/m²`);
      } else {
        if (dv.p2160p60) parts.push('2160p60');
        if (dv.globalDimming) parts.push('global dimming');
        parts.push(`DM ${dv.dmVersion}`,
          `target min PQ ${dv.targetMinPQ} (${dv.targetMinNits.toFixed(2)} cd/m²)`,
          `target max PQ ${dv.targetMaxPQ} (${dv.targetMaxNits} cd/m²)`);
      }
      return parts.join(' · ');
    }
    case 'dolbyAudio': {
      const dv = blk.dv;
      if (!dv) return 'Dolby audio VSVDB (see raw).';
      const parts = [`Dolby audio VSVDB v${dv.version}`];
      if (dv.headphoneOnly) parts.push('headphone playback only');
      if (dv.centerZone) parts.push('center zone');
      if (dv.surroundZone) parts.push('surround zone');
      if (dv.heightZone) parts.push('height zone');
      if (dv.mat48Only) parts.push('Dolby MAT 48 kHz only, no TrueHD');
      return parts.join(' · ');
    }
    case 'hdr10plus': return `HDR10+ data block, app version ${length >= 3 ? bytes[2] : '?'}.`;
    case 'vendorSpecific': return `Vendor-specific block, OUI 0x${(blk.oui || 0).toString(16).padStart(6, '0')}.`;
    case 'extReserved': return 'Reserved extended block (see raw).';
    default: return 'Unknown block (see raw).';
  }
}

/* ============================ Vendor Specific tab ============================ */

const VENDOR_BLOCK_TYPES = ['hdmiVsdb', 'hfVsdb', 'vendorSpecific', 'hdr10plus', 'dolbyVideo', 'vsVideo', 'dolbyAudio', 'vsAudio'];

function ouiText(oui) {
  return [(oui >> 16) & 0xff, (oui >> 8) & 0xff, oui & 0xff]
    .map((b) => b.toString(16).padStart(2, '0').toUpperCase()).join('-');
}

function hexStr(u8) {
  return Array.from(u8).map((b) => b.toString(16).padStart(2, '0')).join(' ');
}

/* dvfw.netlify.app-style byte breakdown: Byte | Hex | Binary | Meaning */
function dvByteBreakdown(pay, version, payloadLen) {
  const rows = [];
  const at = (i) => (i < payloadLen ? (pay[i] || 0) : 0);
  const bit = (i, n) => (at(i) >> n) & 1;
  const val = (i, hi, lo) => (at(i) >> lo) & ((1 << (hi - lo + 1)) - 1);
  const add = (i, meaning) => rows.push([
    i,
    at(i).toString(16).padStart(2, '0').toUpperCase(),
    (at(i) & 0xff).toString(2).padStart(8, '0'),
    meaning,
  ]);

  let m0 = `bits 7-5: version = ${val(0, 7, 5)} · bits 4-2: DM version low = ${val(0, 4, 2)} (DM ${val(0, 4, 2) + 2}.x)`;
  if (version === 2) m0 += ` · bit 1: ${bit(0, 1) ? 'supports' : 'no'} backlight control`;
  else m0 += ` · bit 1: ${bit(0, 1) ? 'supports' : 'no'} 2160p60`;
  m0 += ` · bit 0: ${bit(0, 0) ? 'supports' : 'no'} YUV422 12 bit`;
  add(0, m0);

  if (version === 0) {
    add(1, `bits 7-4: Rx[11:8] = ${val(1, 7, 4)} · bits 3-0: Ry[11:8] = ${val(1, 3, 0)}`);
    add(2, `Rx low part = ${at(2)} (Rx = (byte1>>4 | byte2<<4)/4096)`);
    add(3, `Ry low part = ${at(3)} (Ry = (byte1&0xf | byte3<<4)/4096)`);
    add(4, `bits 7-4: Gx[11:8] = ${val(4, 7, 4)} · bits 3-0: Gy[11:8] = ${val(4, 3, 0)}`);
    add(5, `Gx low part = ${at(5)}`);
    add(6, `Gy low part = ${at(6)}`);
    add(7, `bits 7-4: Bx[11:8] = ${val(7, 7, 4)} · bits 3-0: By[11:8] = ${val(7, 3, 0)}`);
    add(8, `Bx low part = ${at(8)}`);
    add(9, `By low part = ${at(9)}`);
    add(10, `bits 7-4: Wx[11:8] = ${val(10, 7, 4)} · bits 3-0: Wy[11:8] = ${val(10, 3, 0)}`);
    add(11, `Wx low part = ${at(11)}`);
    add(12, `Wy low part = ${at(12)}`);
    add(13, `bits 7-4: target min PQ[11:8] · bits 3-0: target max PQ[3:0]`);
    add(14, `target min PQ high = ${at(14)} (min PQ = byte14<<4 | byte13>>4)`);
    add(15, `target max PQ high = ${at(15)} (max PQ = byte15<<4 | byte13&0xf)`);
    add(16, `DM version: major = ${val(16, 7, 4)}, minor = ${val(16, 3, 0)}`);
    for (let i = 17; i < payloadLen; i++) add(i, 'reserved');
  } else if (version === 1) {
    add(1, `bits 7-1: target max luminance raw = ${val(1, 7, 1)} (${100 + 50 * val(1, 7, 1)} cd/m²) · bit 0: ${bit(1, 0) ? 'supports' : 'no'} global dimming`);
    add(2, `bits 7-1: target min luminance raw = ${val(2, 7, 1)} (${Math.pow(val(2, 7, 1) / 127, 2).toFixed(8)} cd/m²) · bit 0: colorimetry = ${bit(2, 0) ? 'P3-D65' : 'ITU-R BT.709'}`);
    add(3, `bits 7-5: Bx raw = ${val(3, 7, 5)} · bits 4-2: By raw = ${val(3, 4, 2)} · bit 1: reserved · bit 0: ${bit(3, 0) ? 'Standard + Low Latency' : 'Only Standard'}`);
    if (payloadLen === 10) {
      add(4, `Rx = ${at(4)}/256 = ${(at(4) / 256).toFixed(8)}`);
      add(5, `Ry = ${at(5)}/256 = ${(at(5) / 256).toFixed(8)}`);
      add(6, `Gx = ${at(6)}/256 = ${(at(6) / 256).toFixed(8)}`);
      add(7, `Gy = ${at(7)}/256 = ${(at(7) / 256).toFixed(8)}`);
      add(8, `Bx = ${at(8)}/256 = ${(at(8) / 256).toFixed(8)}`);
      add(9, `By = ${at(9)}/256 = ${(at(9) / 256).toFixed(8)}`);
    } else {
      add(4, `bits 7-1: Gx raw = ${val(4, 7, 1)} · bit 0: Ry bit 0 = ${bit(4, 0)}`);
      add(5, `bits 7-1: Gy raw = ${val(5, 7, 1)} · bit 0: Ry bit 1 = ${bit(5, 0)}`);
      add(6, `bits 7-3: Rx raw = ${val(6, 7, 3)} (5-bit, Rx = 0.625 + step·raw) · bits 2-0: Ry[4:2] = ${val(6, 2, 0)}`);
    }
  } else if (version === 2) {
    add(1, `bits 7-3: target min PQ raw = ${val(1, 7, 3)} (PQ = ${20 * val(1, 7, 3)}) · bit 2: ${bit(1, 2) ? 'supports' : 'no'} global dimming · bits 1-0: backlit min luma raw = ${val(1, 1, 0)} (${25 + 25 * val(1, 1, 0)} cd/m²)`);
    add(2, `bits 7-3: target max PQ raw = ${val(2, 7, 3)} (PQ = ${2055 + 65 * val(2, 7, 3)}) · bit 2: reserved · bits 1-0: interface = ${val(2, 1, 0)} (${['Low-Latency', 'Low-Latency + Low-Latency-HDMI', 'Standard + Low-Latency', 'Standard + Low-Latency + Low-Latency-HDMI'][val(2, 1, 0)]})`);
    add(3, `bits 7-1: Gx raw = ${val(3, 7, 1)} (Gx = ${(val(3, 7, 1) / 256).toFixed(8)}) · bit 0: deep color switch upper = ${bit(3, 0)}`);
    add(4, `bits 7-1: Gy raw = ${val(4, 7, 1)} (Gy = ${(0.5 + val(4, 7, 1) / 256).toFixed(8)}) · bit 0: deep color switch lower = ${bit(4, 0)}`);
    add(5, `bits 7-3: Rx raw = ${val(5, 7, 3)} (Rx = ${(0.625 + val(5, 7, 3) / 256).toFixed(8)}) · bits 2-0: Bx fine = ${val(5, 2, 0)} (Bx = ${(0.125 + val(5, 2, 0) / 256).toFixed(8)})`);
    add(6, `bits 7-3: Ry raw = ${val(6, 7, 3)} (Ry = ${(0.25 + val(6, 7, 3) / 256).toFixed(8)}) · bits 2-0: By fine = ${val(6, 2, 0)} (By = ${(0.03125 + val(6, 2, 0) / 256).toFixed(8)})`);
  } else {
    for (let i = 1; i < payloadLen; i++) add(i, 'unknown version — raw');
  }

  const tbl = h('table', { class: 'tbl' });
  tbl.appendChild(h('tr', {},
    h('th', { text: 'Byte' }), h('th', { text: 'Hex' }), h('th', { text: 'Binary' }), h('th', { text: 'Meaning' })));
  for (const [i, hx, bn, mean] of rows) {
    tbl.appendChild(h('tr', {},
      h('td', { text: String(i) }),
      h('td', { style: 'font-family:var(--mono)', text: hx }),
      h('td', { style: 'font-family:var(--mono)', text: bn }),
      h('td', { text: mean })));
  }
  return tbl;
}

/* editable decoded-field grid for a Dolby Vision VSVDB block */
function dvFieldEditors(work, idx, refresh, version) {
  const grid = h('div', { class: 'grid two' });
  const getP = (k) => (work.blocks[idx].bytes[5 + k] || 0);
  const setBits = (k, hi, lo, v) => {
    const mask = ((1 << (hi - lo + 1)) - 1) << lo;
    const nb = Uint8Array.from(work.blocks[idx].bytes);
    if (5 + k >= nb.length) return;
    nb[5 + k] = (nb[5 + k] & ~mask) | ((v << lo) & mask);
    work.blocks[idx].bytes = nb;
    commitCta(work, false);
    refresh();
  };
  const setBit = (k, n, on) => setBits(k, n, n, on ? 1 : 0);
  const num = (label, get, set, opts) => grid.appendChild(fieldBox(label, numInput(get, set, opts).el));
  const chk = (label, get, set) => grid.appendChild(checkInput(label, get, set).el);
  const sel = (label, get, set, options) => grid.appendChild(fieldBox(label, selInput(get, set, options).el));
  const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));

  sel('Version', () => getP(0) >> 5, (v) => {
    const mask = 0x1f;
    const nb = Uint8Array.from(work.blocks[idx].bytes);
    nb[5] = (nb[5] & mask) | ((v & 7) << 5);
    work.blocks[idx].bytes = nb;
    commitCta(work, false);
    renderVendor(); /* rebuild the field set for the new version */
  }, [[0, 'Version 0'], [1, 'Version 1'], [2, 'Version 2']]);
  chk('Supports YUV422 12 bit', () => getP(0) & 1, (on) => setBit(0, 0, on));

  if (version === 0) {
    chk('Supports 2160p60', () => getP(0) & 2, (on) => setBit(0, 1, on));
    chk('Supports global dimming', () => getP(0) & 4, (on) => setBit(0, 2, on));
    sel('DM Version major', () => getP(16) >> 4, (v) => setBits(16, 7, 4, v),
      Array.from({ length: 16 }, (_, i) => [i, String(i)]));
    sel('DM Version minor', () => getP(16) & 0xf, (v) => setBits(16, 3, 0, v),
      Array.from({ length: 16 }, (_, i) => [i, String(i)]));
    num('Target Min PQ', () => (getP(14) << 4) | (getP(13) >> 4),
      (v) => { const r = clamp(Math.round(v), 0, 4095); setBits(14, 7, 0, r >> 4); setBits(13, 7, 4, r & 0xf); },
      { min: 0, max: 4095, hint: (v) => E.pq2nits(v / 4095).toFixed(8) + ' cd/m²' });
    num('Target Max PQ', () => (getP(15) << 4) | (getP(13) & 0xf),
      (v) => { const r = clamp(Math.round(v), 0, 4095); setBits(15, 7, 0, r >> 4); setBits(13, 3, 0, r & 0xf); },
      { min: 0, max: 4095, hint: (v) => Math.trunc(E.pq2nits(v / 4095)) + ' cd/m²' });
    /* 12-bit chromaticity pairs: high nibble + low byte */
    const chroma12 = (label, hx, hy, bh, bl) => {
      num(label + ' x', () => ((getP(bh) >> 4) | (getP(bl) << 4)) / 4096,
        (v) => { const r = clamp(Math.round(v * 4096), 0, 4095); setBits(bh, 7, 4, r >> 8); setBits(bl, 7, 0, r & 0xff); },
        { min: 0, max: 2, step: 1 / 4096 });
      num(label + ' y', () => ((getP(bh) & 0xf) | (getP(bl + 1) << 4)) / 4096,
        (v) => { const r = clamp(Math.round(v * 4096), 0, 4095); setBits(bh, 3, 0, r >> 8); setBits(bl + 1, 7, 0, r & 0xff); },
        { min: 0, max: 2, step: 1 / 4096 });
    };
    chroma12('Rx, Ry', 1, 2, 1, 2);
    chroma12('Gx, Gy', 4, 5, 4, 5);
    chroma12('Bx, By', 7, 8, 7, 8);
    chroma12('Wx, Wy', 10, 11, 10, 11);
  } else if (version === 1) {
    chk('Supports 2160p60', () => getP(0) & 2, (on) => setBit(0, 1, on));
    chk('Supports global dimming', () => getP(1) & 1, (on) => setBit(1, 0, on));
    sel('DM Version', () => ((getP(0) >> 2) & 7) + 2, (v) => setBits(0, 4, 2, v - 2),
      Array.from({ length: 8 }, (_, i) => [i + 2, (i + 2) + '.x']));
    sel('Colorimetry', () => getP(2) & 1, (v) => setBit(2, 0, v === 1),
      [[0, 'ITU-R BT.709'], [1, 'P3-D65']]);
    sel('Low Latency', () => getP(3) & 1, (v) => setBit(3, 0, v === 1),
      [[0, 'Only Standard'], [1, 'Standard + Low Latency']]);
    num('Target Min Luminance', () => getP(2) >> 1,
      (v) => setBits(2, 7, 1, clamp(Math.round(v), 0, 127)),
      { min: 0, max: 127, hint: (v) => Math.pow(v / 127, 2).toFixed(8) + ' cd/m²' });
    num('Target Max Luminance', () => getP(1) >> 1,
      (v) => setBits(1, 7, 1, clamp(Math.round(v), 0, 127)),
      { min: 0, max: 127, hint: (v) => (100 + 50 * v) + ' cd/m²' });
    if ((work.blocks[idx].bytes.length - 4) === 10) {
      /* direct 1/256 form */
      const chroma8 = (label, k) => {
        num(label, () => getP(k) / 256,
          (v) => setBits(k, 7, 0, clamp(Math.round(v * 256), 0, 255)),
          { min: 0, max: 2, step: 1 / 256 });
      };
      chroma8('Rx', 4); chroma8('Ry', 5);
      chroma8('Gx', 6); chroma8('Gy', 7);
      chroma8('Bx', 8); chroma8('By', 9);
    } else {
      /* packed 7-byte form — inverse of edid-decode's unpacking */
      const xstepR = (0.74609375 - 0.625) / 31;
      const ystepR = (0.37109375 - 0.25) / 31;
      const xstepG = 0.49609375 / 127;
      const ystepG = (0.99609375 - 0.5) / 127;
      const xstepB = (0.15234375 - 0.125) / 7;
      const ystepB = (0.05859375 - 0.03125) / 7;
      num('Rx', () => 0.625 + xstepR * (getP(6) >> 3),
        (v) => setBits(6, 7, 3, clamp(Math.round((v - 0.625) / xstepR), 0, 31)),
        { min: 0, max: 2, step: 1 / 256 });
      num('Ry', () => 0.25 + ystepR * (((getP(6) & 7) << 2) | (getP(4) & 1) | ((getP(5) & 1) << 1)),
        (v) => {
          const r = clamp(Math.round((v - 0.25) / ystepR), 0, 31);
          setBits(6, 2, 0, r >> 2); setBit(4, 0, r & 1); setBit(5, 0, (r >> 1) & 1);
        },
        { min: 0, max: 2, step: 1 / 256 });
      num('Gx', () => xstepG * (getP(4) >> 1),
        (v) => setBits(4, 7, 1, clamp(Math.round(v / xstepG), 0, 127)),
        { min: 0, max: 2, step: 1 / 256 });
      num('Gy', () => 0.5 + ystepG * (getP(5) >> 1),
        (v) => setBits(5, 7, 1, clamp(Math.round((v - 0.5) / ystepG), 0, 127)),
        { min: 0, max: 2, step: 1 / 256 });
      num('Bx', () => 0.125 + xstepB * (getP(3) >> 5),
        (v) => setBits(3, 7, 5, clamp(Math.round((v - 0.125) / xstepB), 0, 7)),
        { min: 0, max: 2, step: 1 / 256 });
      num('By', () => 0.03125 + ystepB * ((getP(3) >> 2) & 7),
        (v) => setBits(3, 4, 2, clamp(Math.round((v - 0.03125) / ystepB), 0, 7)),
        { min: 0, max: 2, step: 1 / 256 });
    }
  } else if (version === 2) {
    chk('Supports Backlight Control', () => getP(0) & 2, (on) => setBit(0, 1, on));
    chk('Supports global dimming', () => getP(1) & 4, (on) => setBit(1, 2, on));
    sel('DM Version', () => ((getP(0) >> 2) & 7) + 2, (v) => setBits(0, 4, 2, v - 2),
      Array.from({ length: 8 }, (_, i) => [i + 2, (i + 2) + '.x']));
    sel('Backlt Min Luma', () => 25 + (getP(1) & 3) * 25, (v) => setBits(1, 1, 0, (v - 25) / 25),
      [[25, '25 cd/m²'], [50, '50 cd/m²'], [75, '75 cd/m²'], [100, '100 cd/m²']]);
    sel('Interface', () => getP(2) & 3, (v) => setBits(2, 1, 0, v),
      [[0, 'Low-Latency'], [1, 'Low-Latency + Low-Latency-HDMI'],
       [2, 'Standard + Low-Latency'], [3, 'Standard + Low-Latency + Low-Latency-HDMI']]);
    sel('Supports 10b 12b 444', () => ((getP(3) & 1) << 1) | (getP(4) & 1),
      (v) => { setBit(3, 0, (v >> 1) & 1); setBit(4, 0, v & 1); },
      [[0, 'Not supported'], [1, '10 bit'], [2, '12 bit'], [3, 'Reserved']]);
    num('Target Min PQ v2', () => 20 * (getP(1) >> 3),
      (v) => setBits(1, 7, 3, clamp(Math.round(v / 20), 0, 31)),
      { min: 0, max: 620, step: 20, hint: (v) => E.pq2nits((20 * Math.round(v / 20)) / 4070).toFixed(8) + ' cd/m²' });
    num('Target Max PQ v2', () => 2055 + 65 * (getP(2) >> 3),
      (v) => setBits(2, 7, 3, clamp(Math.round((v - 2055) / 65), 0, 31)),
      { min: 2055, max: 4090, step: 65, hint: (v) => { const pq = 2055 + 65 * clamp(Math.round((v - 2055) / 65), 0, 31); return pq + ' (' + Math.trunc(E.pq2nits(pq / 4070)) + ' cd/m²)'; } });
    num('Rx', () => 0.625 + (getP(5) >> 3) / 256,
      (v) => setBits(5, 7, 3, clamp(Math.round((v - 0.625) * 256), 0, 7)),
      { min: 0, max: 2, step: 1 / 256 });
    num('Ry', () => 0.25 + (getP(6) >> 3) / 256,
      (v) => setBits(6, 7, 3, clamp(Math.round((v - 0.25) * 256), 0, 7)),
      { min: 0, max: 2, step: 1 / 256 });
    num('Gx', () => (getP(3) >> 1) / 256,
      (v) => setBits(3, 7, 1, clamp(Math.round(v * 256), 0, 127)),
      { min: 0, max: 2, step: 1 / 256 });
    num('Gy', () => 0.5 + (getP(4) >> 1) / 256,
      (v) => setBits(4, 7, 1, clamp(Math.round((v - 0.5) * 256), 0, 127)),
      { min: 0, max: 2, step: 1 / 256 });
    num('Bx', () => 0.125 + (getP(5) & 7) / 256,
      (v) => setBits(5, 2, 0, clamp(Math.round((v - 0.125) * 256), 0, 7)),
      { min: 0, max: 2, step: 1 / 256 });
    num('By', () => 0.03125 + (getP(6) & 7) / 256,
      (v) => setBits(6, 2, 0, clamp(Math.round((v - 0.03125) * 256), 0, 7)),
      { min: 0, max: 2, step: 1 / 256 });
  }
  return grid;
}

/* editable decoded-field grid for an HDR10+ block (edid-decode cta_hdr10plus) */
function hdr10plusEditors(work, idx, refresh) {
  const grid = h('div', { class: 'grid two' });
  const getP0 = () => (work.blocks[idx].bytes[5] || 0);
  const setP0 = (fn) => {
    const nb = Uint8Array.from(work.blocks[idx].bytes);
    if (nb.length <= 5) return;
    fn(nb);
    work.blocks[idx].bytes = nb;
    commitCta(work, false);
    refresh();
  };
  const sel = (label, get, set, options) => grid.appendChild(fieldBox(label, selInput(get, set, options).el));
  sel('Application Version', () => getP0() & 3, (v) => setP0((nb) => { nb[5] = (nb[5] & ~3) | (v & 3); }),
    [[0, '0'], [1, '1'], [2, '2'], [3, '3']]);
  sel('Full Frame Peak Luminance Index', () => (getP0() >> 2) & 3,
    (v) => setP0((nb) => { nb[5] = (nb[5] & ~0x0c) | ((v & 3) << 2); }),
    [[0, '0'], [1, '1'], [2, '2'], [3, '3']]);
  sel('Peak Luminance Index', () => getP0() >> 4,
    (v) => setP0((nb) => { nb[5] = (nb[5] & 0x0f) | ((v & 15) << 4); }),
    Array.from({ length: 16 }, (_, i) => [i, String(i)]));
  return grid;
}

/* editable decoded-field grid for a Dolby audio VSVDB block (edid-decode cta_dolby_audio) */
function dolbyAudioEditors(work, idx, refresh) {
  const grid = h('div', { class: 'grid two' });
  const getP = (k) => (work.blocks[idx].bytes[5 + k] || 0);
  const setP = (fn) => {
    const nb = Uint8Array.from(work.blocks[idx].bytes);
    fn(nb);
    work.blocks[idx].bytes = nb;
    commitCta(work, false);
    refresh();
  };
  const sel = (label, get, set, options) => grid.appendChild(fieldBox(label, selInput(get, set, options).el));
  const chk = (label, get, set) => grid.appendChild(checkInput(label, get, set).el);
  sel('Version', () => 1 + (getP(0) & 7), (v) => setP((nb) => { nb[5] = (nb[5] & 0xf8) | ((v - 1) & 7); }),
    Array.from({ length: 8 }, (_, i) => [i + 1, String(i + 1)]));
  chk('Headphone playback only', () => getP(0) & 0x80,
    (on) => setP((nb) => { nb[5] = on ? nb[5] | 0x80 : nb[5] & ~0x80; }));
  chk('Height speaker zone present', () => getP(0) & 0x40,
    (on) => setP((nb) => { nb[5] = on ? nb[5] | 0x40 : nb[5] & ~0x40; }));
  chk('Surround speaker zone present', () => getP(0) & 0x20,
    (on) => setP((nb) => { nb[5] = on ? nb[5] | 0x20 : nb[5] & ~0x20; }));
  chk('Center speaker zone present', () => getP(0) & 0x10,
    (on) => setP((nb) => { nb[5] = on ? nb[5] | 0x10 : nb[5] & ~0x10; }));
  chk('Supports Dolby MAT PCM decoding at 48 kHz only, does not support TrueHD', () => getP(1) & 1,
    (on) => setP((nb) => { if (nb.length > 6) nb[6] = on ? nb[6] | 1 : nb[6] & ~1; }));
  return grid;
}

function vendorBlockCard(work, idx) {
  const ext = findCta();
  const blk = work.blocks[idx];
  const parsed = ext && ext.blocks ? ext.blocks[idx] : null;
  const cur = () => work.blocks[idx].bytes;
  const length = cur()[0] & 0x1f;
  const tag = (cur()[0] & 0xe0) >> 5;
  const name = E.CTA_BLOCK_NAMES[blk.type] || 'Block';
  const card = h('div', { class: 'blockcard' });

  const head = h('div', { class: 'bhead' },
    h('span', { class: 'btitle', text: name }),
    h('span', { class: 'badge', text: `tag ${tag}${blk.extTag !== null && blk.extTag !== undefined ? '/' + blk.extTag : ''}` }),
    blk.oui !== undefined && blk.oui !== null ? h('span', { class: 'badge', text: 'OUI ' + ouiText(blk.oui) }) : null,
    h('span', { class: 'badge gray', text: length + ' B' }),
    h('span', { class: 'badge gray', text: 'CTA block #' + (idx + 1) }),
    h('button', { class: 'btn ghost mini', text: '↑', onclick: () => { if (idx > 0) { [work.blocks[idx - 1], work.blocks[idx]] = [work.blocks[idx], work.blocks[idx - 1]]; commitCta(work, true); } } }),
    h('button', { class: 'btn ghost mini', text: '↓', onclick: () => { if (idx < work.blocks.length - 1) { [work.blocks[idx + 1], work.blocks[idx]] = [work.blocks[idx], work.blocks[idx + 1]]; commitCta(work, true); } } }),
    h('button', { class: 'btn warn mini', text: 'Remove', onclick: () => { work.blocks.splice(idx, 1); commitCta(work, true); } }));
  card.appendChild(head);

  /* live-update targets for field edits */
  let breakdownBox = null;
  let payloadTa = null;
  let lldvBtn = null;
  const dvVersion = () => (cur()[5] >> 5) & 7;
  const payloadBytes = () => cur().slice(5, 1 + length);
  const lldvLabel = () => ((cur()[7] & 1) ? 'Disable LLDV-HDMI (v2)' : 'Enable LLDV-HDMI (v2)');
  const refresh = () => {
    if (breakdownBox && blk.type === 'dolbyVideo') {
      clear(breakdownBox);
      breakdownBox.appendChild(dvByteBreakdown(payloadBytes(), dvVersion(), length - 4));
    }
    if (payloadTa) payloadTa.value = hexStr(payloadBytes());
    if (lldvBtn) lldvBtn.textContent = lldvLabel();
  };

  /* decoded fields — editable for HDR10+ and Dolby Vision */
  if (blk.type === 'dolbyVideo' && parsed && parsed.dv) {
    card.appendChild(h('p', { class: 'hint', text: 'Decoded Dolby Vision VSVDB — fields are editable (edid-decode field layout):' }));
    card.appendChild(dvFieldEditors(work, idx, refresh, parsed.dv.version));
    if (parsed.dv.version === 2) {
      lldvBtn = h('button', {
        class: 'btn mini', text: lldvLabel(),
        onclick: () => {
          const nb = Uint8Array.from(cur());
          const on = !(nb[7] & 1);
          nb[7] = on ? nb[7] | 1 : nb[7] & 0xfe;
          work.blocks[idx].bytes = nb;
          commitCta(work, false);
          refresh();
          toast(on ? 'LLDV-HDMI enabled (interface bit 0 set)' : 'LLDV-HDMI disabled (interface bit 0 cleared)');
        },
      });
      card.appendChild(h('div', { class: 'row' },
        lldvBtn,
        h('span', { class: 'hint', text: 'Sets/clears the Low-Latency-HDMI bit of the v2 interface field (payload byte 2, bit 0).' })));
    }
    breakdownBox = h('div', {});
    breakdownBox.appendChild(dvByteBreakdown(payloadBytes(), parsed.dv.version, length - 4));
    card.appendChild(h('p', { class: 'hint', text: 'Byte Breakdown (as in dvfw.netlify.app):' }));
    card.appendChild(breakdownBox);
  } else if (blk.type === 'hdr10plus' && parsed && parsed.hdr10plus) {
    card.appendChild(h('p', { class: 'hint', text: 'Decoded HDR10+ fields — editable (edid-decode cta_hdr10plus):' }));
    card.appendChild(hdr10plusEditors(work, idx, refresh));
  } else if (blk.type === 'dolbyAudio' && parsed && parsed.dv) {
    card.appendChild(h('p', { class: 'hint', text: 'Decoded Dolby audio VSVDB — fields are editable (edid-decode cta_dolby_audio):' }));
    card.appendChild(dolbyAudioEditors(work, idx, refresh));
  } else {
    const dec = h('div', { class: 'rawhex' });
    dec.textContent = describeCtaBlockRaw(parsed || blk, cur(), length);
    card.appendChild(dec);
  }

  /* raw payload hex string editor — HDR10+, Dolby Vision video and Dolby audio blocks */
  if (blk.type === 'hdr10plus' || blk.type === 'dolbyVideo' || blk.type === 'dolbyAudio') {
    const payloadOff = 5; /* tag + extTag + OUI */
    const payloadLen = length - 4;
    const status = h('span', { class: 'hint' });
    payloadTa = h('textarea', { rows: 2, spellcheck: false, style: 'font-family:var(--mono);font-size:0.8rem;' });
    payloadTa.value = payloadLen > 0 ? hexStr(payloadBytes()) : '';
    const apply = () => {
      const arr = parseHex(payloadTa.value);
      if (!arr || arr.length !== payloadLen) {
        status.textContent = 'Invalid hex — expected exactly ' + payloadLen + ' bytes.';
        return;
      }
      const nb = Uint8Array.from(cur());
      for (let i = 0; i < payloadLen; i++) nb[payloadOff + i] = arr[i];
      work.blocks[idx].bytes = nb;
      commitCta(work, false);
      renderVendor();
      toast('Payload updated — checksums fixed');
    };
    payloadTa.addEventListener('change', apply);
    card.appendChild(h('p', {
      class: 'hint',
      text: `Payload hex string (${payloadLen} bytes after the OUI) — edit, then Apply (block length must not change):`,
    }));
    card.appendChild(payloadTa);
    card.appendChild(h('div', { class: 'row' },
      h('button', { class: 'btn mini', text: 'Apply payload', onclick: apply }), status));
  }

  /* full block hex, read-only */
  card.appendChild(h('p', { class: 'hint', text: 'Full block bytes (read-only here; use the CTA tab for structural edits):' }));
  const full = h('div', { class: 'rawhex' });
  full.textContent = hexStr(cur());
  card.appendChild(full);
  return card;
}

function renderVendor() {
  const pane = $('tab-vendor');
  clear(pane);
  pane.appendChild(h('div', { class: 'card' },
    h('h2', { text: 'Vendor Specific Data Blocks' }),
    h('p', {
      class: 'hint',
      text: 'Every OUI-based block of the CTA-861 extension lives here (moved out of the CTA Extension tab): HDMI, HDMI Forum, HDR10+, Dolby Vision (video/audio) and other vendor blocks — all decoded and editable. Dolby and HDR10+ blocks add an editable payload hex string; Dolby Vision blocks add the LLDV-HDMI (v2) toggle and a byte breakdown.',
    })));
  const ext = findCta();
  const work = ctaWork();
  if (!ext || !work) {
    pane.appendChild(h('div', { class: 'card' },
      h('p', { text: 'This EDID has no CTA-861 extension — no vendor-specific data blocks.' })));
    return;
  }
  const idxs = [];
  work.blocks.forEach((blk, i) => { if (VENDOR_BLOCK_TYPES.indexOf(blk.type) !== -1) idxs.push(i); });
  if (!idxs.length) {
    pane.appendChild(h('div', { class: 'card' },
      h('p', { text: 'No vendor-specific data blocks in this CTA extension.' })));
    return;
  }
  const listCard = h('div', { class: 'card' }, h('h2', { text: `Blocks (${idxs.length})` }));
  for (const i of idxs) {
    const t = work.blocks[i].type;
    if (t === 'dolbyVideo' || t === 'hdr10plus' || t === 'dolbyAudio') {
      listCard.appendChild(vendorBlockCard(work, i));
    } else {
      /* HDMI VSDB, HDMI Forum, and other OUI blocks: full type-specific editor */
      listCard.appendChild(blockEditor(work, i));
    }
  }
  pane.appendChild(listCard);
  const addRow = h('div', { class: 'card' },
    h('h2', { text: 'Add vendor-specific block' }),
    h('div', { class: 'row' },
      h('span', { class: 'hint', text: 'Add:' }),
      h('button', {
        class: 'btn ghost mini', text: 'HDMI VSDB',
        onclick: () => { addCtaBlock(work, 'hdmiVsdb'); commitCta(work, true); },
      }),
      h('button', {
        class: 'btn ghost mini', text: 'HDMI Forum SCDB',
        onclick: () => { addCtaBlock(work, 'hfScdb'); commitCta(work, true); },
      })));
  pane.appendChild(addRow);
}

function renderCta() {
  const pane = $('tab-cta');
  clear(pane);
  const ext = findCta();
  if (!ext) {
    pane.appendChild(h('div', { class: 'card' },
      h('h2', { text: 'CTA-861 extension' }),
      h('p', { text: 'This EDID has no CTA-861 extension block.' }),
      h('button', {
        class: 'btn', text: '+ Add CTA-861 extension',
        onclick: () => {
          const nb = new Uint8Array(state.bytes.length + 128);
          nb.set(state.bytes);
          nb[state.bytes.length] = 0x02;
          nb[state.bytes.length + 1] = 0x03;
          nb[state.bytes.length + 2] = 0x04;
          nb[0x7e] = Math.min(255, state.model.extCount + 1);
          loadBytes(nb, state.name);
          toast('CTA-861 extension added');
        },
      })));
    return;
  }

  const work = ctaWork();

  /* header */
  const headCard = h('div', { class: 'card' }, h('h2', { text: 'CTA-861 header' }));
  const hg = h('div', { class: 'grid two' });
  hg.appendChild(fieldBox('Extension revision', selInput(() => work.rev, (v) => { work.rev = v; commitCta(work, true); },
    [[1, 'Revision 1'], [2, 'Revision 2'], [3, 'Revision 3']], ).el, 'byte 1 of the extension'));
  hg.appendChild(fieldBox('DTD offset', numInput(() => work.dtdOff, (v) => { work.dtdOff = Math.max(4, v | 0); commitCta(work, true); },
    { min: 4, max: 109, hint: (v) => 'data area: ' + (v - 4) + ' B' }).el, 'byte 2; start of detailed timings'));
  hg.appendChild(fieldBox('Native DTD count', numInput(() => work.flags & 0x0f, (v) => { work.flags = (work.flags & 0xf0) | (v & 0x0f); commitCta(work, false); },
    { min: 0, max: 15 }).el, 'bits 3-0 of byte 3'));
  const fg = h('div', { class: 'grid two' });
  fg.appendChild(checkInput('Underscan PC formats by default', () => work.flags & 0x80, (on) => { work.flags = on ? work.flags | 0x80 : work.flags & ~0x80; commitCta(work, false); }).el);
  fg.appendChild(checkInput('Basic audio support', () => work.flags & 0x40, (on) => { work.flags = on ? work.flags | 0x40 : work.flags & ~0x40; commitCta(work, false); }).el);
  fg.appendChild(checkInput('Supports YCbCr 4:4:4', () => work.flags & 0x20, (on) => { work.flags = on ? work.flags | 0x20 : work.flags & ~0x20; commitCta(work, false); }).el);
  fg.appendChild(checkInput('Supports YCbCr 4:2:2', () => work.flags & 0x10, (on) => { work.flags = on ? work.flags | 0x10 : work.flags & ~0x10; commitCta(work, false); }).el);
  headCard.appendChild(hg);
  headCard.appendChild(fg);
  pane.appendChild(headCard);

  /* data blocks (vendor-specific blocks are managed in the Vendor Specific tab) */
  const visibleIdx = [];
  work.blocks.forEach((blk, i) => { if (VENDOR_BLOCK_TYPES.indexOf(blk.type) === -1) visibleIdx.push(i); });
  const vendorN = work.blocks.length - visibleIdx.length;
  const blockCard = h('div', { class: 'card' }, h('h2', { text: `Data blocks (${visibleIdx.length})` }));
  if (vendorN > 0) {
    blockCard.appendChild(h('p', { class: 'hint' },
      `${vendorN} vendor-specific block${vendorN > 1 ? 's' : ''} ${vendorN > 1 ? 'are' : 'is'} decoded/edited in the `,
      h('button', {
        class: 'btn ghost mini', text: 'Vendor Specific tab',
        onclick: () => { const b = document.querySelector('[data-tab="vendor"]'); if (b) b.click(); },
      }),
      '.'));
  }
  visibleIdx.forEach((i) => blockCard.appendChild(blockEditor(work, i)));
  const addRow = h('div', { class: 'row' });
  addRow.appendChild(h('span', { class: 'hint', text: 'Add block:' }));
  for (const [kind, label] of [
    ['vdb', 'Video (VIC)'], ['audio', 'Audio'], ['sadb', 'Speaker allocation'],
    ['colorimetry', 'Colorimetry'], ['hdrStatic', 'HDR static metadata'],
  ]) {
    addRow.appendChild(h('button', {
      class: 'btn ghost mini', text: label,
      onclick: () => { addCtaBlock(work, kind); commitCta(work, true); },
    }));
  }
  blockCard.appendChild(addRow);
  pane.appendChild(blockCard);

  /* CTA detailed timings */
  const dtdCard = h('div', { class: 'card' }, h('h2', { text: `Detailed timings in extension (${work.dtds.length})` }));
  work.dtds.forEach((d, i) => {
    const decoded = E.decodeDetailedTiming(d);
    const card = h('div', { class: 'blockcard' },
      h('div', { class: 'bhead' },
        h('span', { class: 'btitle', text: `DTD ${i + 1}: ${dtdRes(decoded)} @ ${decoded.refresh} Hz` }),
        h('button', { class: 'btn warn mini', text: 'Remove', onclick: () => { work.dtds.splice(i, 1); commitCta(work, true); } })));
    card.appendChild(dtdEditor(
      () => E.decodeDetailedTiming(work.dtds[i]),
      (dd) => { work.dtds[i] = Uint8Array.from(E.encodeDetailedTiming(dd)); commitCta(work, false); },
    ));
    dtdCard.appendChild(card);
  });
  dtdCard.appendChild(h('button', {
    class: 'btn mini', text: '+ Add detailed timing',
    onclick: () => { work.dtds.push(new Uint8Array(18)); commitCta(work, true); },
  }));
  pane.appendChild(dtdCard);
}

/* ============================ Other extensions ============================ */

function renderExt() {
  const pane = $('tab-ext');
  clear(pane);
  const m = state.model;
  if (!m) { pane.appendChild(h('div', { class: 'empty' }, 'No EDID loaded.')); return; }

  const addCard = h('div', { class: 'card' },
    h('h2', { text: 'Extension blocks' }),
    h('p', { class: 'hint', text: `${m.extensions.length} extension block(s) in the file. The CTA-861 block is edited in its own tab.` }));
  const addRow = h('div', { class: 'row' });
  addRow.appendChild(h('span', { class: 'hint', text: 'Append:' }));
  for (const [tagByte, label] of [[0x02, 'CTA-861'], [0x70, 'DisplayID'], [0x10, 'VTB'], [0x40, 'DI'], [0x50, 'LS'], [0x60, 'DPVL'], [0xf0, 'Block map'], [0xff, 'Manufacturer']]) {
    addRow.appendChild(h('button', {
      class: 'btn ghost mini', text: label,
      onclick: () => {
        const nb = new Uint8Array(state.bytes.length + 128);
        nb.set(state.bytes);
        nb[state.bytes.length] = tagByte;
        if (tagByte === 0x70) { nb[state.bytes.length + 1] = 0x12; nb[state.bytes.length + 2] = 5; }
        nb[0x7e] = Math.min(255, state.model.extCount + 1);
        loadBytes(nb, state.name);
      },
    }));
  }
  addCard.appendChild(addRow);
  pane.appendChild(addCard);

  m.extensions.forEach((ext, ei) => {
    if (ext.typeByte === 0x02) {
      pane.appendChild(h('div', { class: 'card' },
        h('h2', { text: `Extension ${ei + 1}: CTA-861` }),
        h('p', { text: `Revision ${ext.revision}, ${ext.blocks.length} data block(s), ${ext.dtds.length} DTD(s) — checksum ${ext.checksum.ok ? 'OK' : 'INVALID'}.` }),
        h('button', { class: 'btn mini', text: 'Open in CTA tab', onclick: () => document.querySelector('[data-tab="cta"]').click() }),
        h('button', { class: 'btn warn mini', text: 'Remove block', style: 'margin-left:8px', onclick: () => removeExtension(ei) })));
      return;
    }
    const card = h('div', { class: 'card' },
      h('h2', { text: `Extension ${ei + 1}: ${ext.typeName}` }),
      h('p', { class: 'hint', text: `Offset ${ext.offset} · checksum ${ext.checksum.ok ? 'OK' : 'INVALID'} (stored 0x${ext.checksum.stored.toString(16)}, expected 0x${ext.checksum.expected.toString(16)})` }));

    if (ext.kind === 'displayid') {
      const dg = h('div', { class: 'grid two' });
      dg.appendChild(fieldBox('Version major.minor', numInput(() => ext.versionMajor, (v) => {
        setB8(ext.offset + 1, (v << 4) | (ext.versionMinor & 0xf)); touch(); reparse(); renderExt();
      }, { min: 0, max: 15 }).el));
      // simpler: edit whole version byte
      dg.appendChild(fieldBox('Version byte (hex)', numInput(() => b8(ext.offset + 1), (v) => { setB8(ext.offset + 1, v | 0); touch(); reparse(); renderExt(); }, { min: 0, max: 255, hint: (v) => `${v >> 4}.${v & 0xf}` }).el));
      dg.appendChild(fieldBox('Length', numInput(() => ext.length, (v) => { setB8(ext.offset + 2, v | 0); touch(); reparse(); renderExt(); }, { min: 0, max: 122 }).el, 'bytes following this header'));
      dg.appendChild(fieldBox('Extension count', numInput(() => ext.extCount, (v) => { setB8(ext.offset + 4, v | 0); touch(); reparse(); renderExt(); }, { min: 0, max: 255 }).el));
      card.appendChild(dg);
      for (const blk of ext.blocks) {
        const bc = h('div', { class: 'blockcard' },
          h('div', { class: 'bhead' },
            h('span', { class: 'btitle', text: blk.name }),
            h('span', { class: 'badge', text: '0x' + blk.tag.toString(16) }),
            h('span', { class: 'badge gray', text: blk.len + ' B' })));
        if (blk.tiled) {
          const t = blk.tiled;
          bc.appendChild(h('p', { class: 'hint', text: `Tiled display: ${t.numHTiles}×${t.numVTiles} tiles, this tile at (${t.tileHLocation}, ${t.tileVLocation}), tile resolution ${t.tileWidth}×${t.tileHeight}, pixel multiplier ${t.pixMult}` }));
        }
        const ta = h('textarea', { rows: 3, spellcheck: false, style: 'font-family:var(--mono);font-size:0.75rem;' });
        ta.value = blk.raw.map((b) => b.toString(16).padStart(2, '0')).join(' ');
        ta.addEventListener('change', () => {
          const arr = parseHex(ta.value);
          if (!arr || arr.length !== blk.raw.length) { toast('Length must stay ' + blk.raw.length + ' bytes', true); return; }
          for (let k = 0; k < arr.length; k++) setB8(ext.offset + blk.start + k, arr[k]);
          touch(); reparse(); renderExt();
          toast('DisplayID block updated');
        });
        bc.appendChild(ta);
        card.appendChild(bc);
      }
    } else {
      const ta = h('textarea', { rows: 9, spellcheck: false, style: 'font-family:var(--mono);font-size:0.75rem;' });
      ta.value = hexdumpLineless(state.bytes.slice(ext.offset, ext.offset + 128));
      ta.addEventListener('change', () => {
        const arr = parseHex(ta.value);
        if (!arr || arr.length !== 128) { toast('Extension block must be exactly 128 bytes', true); return; }
        for (let k = 0; k < 128; k++) setB8(ext.offset + k, arr[k]);
        touch(); reparse(); renderExt(); updateChips();
        toast('Extension block updated');
      });
      card.appendChild(ta);
    }
    card.appendChild(h('button', { class: 'btn warn mini', text: 'Remove extension block', style: 'margin-top:8px', onclick: () => removeExtension(ei) }));
    pane.appendChild(card);
  });
}

function removeExtension(ei) {
  const ext = state.model.extensions[ei];
  if (!ext) return;
  const nb = new Uint8Array(state.bytes.length - 128);
  let w = 0;
  for (let r = 0; r < state.bytes.length; r += 128) {
    if (r === ext.offset) continue;
    nb.set(state.bytes.slice(r, r + 128), w);
    w += 128;
  }
  nb[0x7e] = Math.max(0, state.model.extCount - 1);
  loadBytes(nb, state.name);
  toast('Extension block removed');
}

/* ============================ Hex / raw ============================ */

function hexdumpLineless(bytes) {
  const out = [];
  for (let i = 0; i < bytes.length; i += 16) {
    out.push(Array.from(bytes.slice(i, Math.min(i + 16, bytes.length))).map((b) => b.toString(16).padStart(2, '0')).join(' '));
  }
  return out.join('\n');
}

function parseHex(str) {
  const clean = String(str).replace(/0x/gi, ' ').replace(/[^0-9a-fA-F]/g, '');
  if (clean.length % 2 !== 0) return null;
  const arr = new Uint8Array(clean.length / 2);
  for (let i = 0; i < arr.length; i++) arr[i] = parseInt(clean.substr(i * 2, 2), 16);
  return arr;
}

function renderHex() {
  const hd = $('hexdump');
  if (!state.bytes) { hd.textContent = ''; return; }
  const lines = [];
  const bytes = state.bytes;
  for (let i = 0; i < bytes.length; i += 16) {
    const slice = bytes.slice(i, Math.min(i + 16, bytes.length));
    const hex = Array.from(slice).map((b) => b.toString(16).padStart(2, '0')).join(' ');
    const asc = Array.from(slice).map((b) => (b >= 32 && b < 127 ? String.fromCharCode(b) : '.')).join('');
    lines.push(`${i.toString(16).padStart(4, '0')}  ${hex.padEnd(47)} ${asc}`);
  }
  hd.textContent = lines.join('\n');
}

function fillRawEditor() {
  if (!state.bytes) return;
  $('rawedit').value = hexdumpLineless(state.bytes);
  $('rawstatus').textContent = state.bytes.length + ' bytes';
}

$('btn-rawapply').addEventListener('click', () => {
  const arr = parseHex($('rawedit').value);
  if (!arr) { $('rawstatus').textContent = 'Invalid hex'; return; }
  if (arr.length === 0 || arr.length % 128 !== 0) { $('rawstatus').textContent = 'Length must be a multiple of 128 bytes'; return; }
  E.fixChecksums(arr);
  loadBytes(arr, state.name);
  $('rawstatus').textContent = 'Applied (' + arr.length + ' bytes, checksums fixed)';
  toast('Raw hex applied');
});
$('btn-rawcopy').addEventListener('click', fillRawEditor);

/* ============================ file / server plumbing ============================ */

$('file-input').addEventListener('change', async (ev) => {
  const f = ev.target.files[0];
  if (!f) return;
  loadBytes(new Uint8Array(await f.arrayBuffer()), f.name);
  ev.target.value = '';
});

// drag & drop
window.addEventListener('dragover', (e) => e.preventDefault());
window.addEventListener('drop', async (e) => {
  e.preventDefault();
  const f = e.dataTransfer.files && e.dataTransfer.files[0];
  if (f) loadBytes(new Uint8Array(await f.arrayBuffer()), f.name);
});

$('btn-download').addEventListener('click', () => {
  if (!state.bytes) return;
  const out = outputBytes();
  const blob = new Blob([out], { type: 'application/octet-stream' });
  const a = h('a', { href: URL.createObjectURL(blob), download: state.name.endsWith('.bin') ? state.name : state.name + '.bin' });
  document.body.appendChild(a);
  a.click();
  setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
  toast('Downloaded ' + a.download);
});

$('btn-save').addEventListener('click', async () => {
  if (!state.bytes) { toast('Nothing loaded', true); return; }
  const out = outputBytes();
  try {
    if (state.server) {
      const r = await fetch('api/file?name=' + encodeURIComponent(state.name), { method: 'PUT', body: out });
      if (!r.ok) throw new Error('HTTP ' + r.status);
      state.dirty = false; updateChips();
      toast('Saved to folder: ' + state.name);
    } else if (state.dirHandle) {
      const fh = await state.dirHandle.getFileHandle(state.name, { create: true });
      const w = await fh.createWritable();
      await w.write(out);
      await w.close();
      state.dirty = false; updateChips();
      toast('Saved via folder: ' + state.name);
    } else {
      $('btn-download').click();
    }
  } catch (err) {
    toast('Save failed: ' + err.message, true);
  }
});

$('btn-fixchk').addEventListener('click', () => {
  if (!state.bytes) return;
  E.fixChecksums(state.bytes);
  state.dirty = true;
  reparse(); renderAll();
  toast('Checksums recomputed');
});

/* ======================= edid-decode-style report ======================= */

let reportText = '';

function reportFileName() {
  const base = (state.name || 'edid').replace(/\.(bin|edid)$/i, '');
  return base + '-decode.txt';
}

function openReport() {
  if (!state.bytes) { toast('Nothing loaded', true); return; }
  /* Render the bytes as they would be saved (checksums fixed), so the
     report reflects every pending edit. */
  reportText = window.EDID_TEXT.report(Array.from(outputBytes()));
  $('report-text').textContent = reportText;
  $('report-title').textContent = (state.name || 'edid') + ' — edid-decode report';
  $('report-overlay').classList.remove('hidden');
}

function closeReport() { $('report-overlay').classList.add('hidden'); }

$('btn-report').addEventListener('click', openReport);
$('btn-report-close').addEventListener('click', closeReport);
$('report-overlay').addEventListener('click', (e) => {
  if (e.target === $('report-overlay')) closeReport();
});
document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeReport(); });

$('btn-report-copy').addEventListener('click', async () => {
  if (!reportText) return;
  try {
    await navigator.clipboard.writeText(reportText);
    toast('Report copied');
  } catch (err) {
    /* The clipboard API needs a secure context (plain LAN http lacks it):
       fall back to selecting the text so the OS copy menu takes over. */
    const pre = $('report-text');
    const range = document.createRange();
    range.selectNodeContents(pre);
    const sel = window.getSelection();
    sel.removeAllRanges();
    sel.addRange(range);
    toast('Clipboard blocked — text selected, use Copy', true);
  }
});

$('btn-report-dl').addEventListener('click', () => {
  if (!reportText) return;
  const blob = new Blob([reportText], { type: 'text/plain' });
  const a = h('a', { href: URL.createObjectURL(blob), download: reportFileName() });
  document.body.appendChild(a);
  a.click();
  setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
  toast('Downloaded ' + a.download);
});

$('btn-report-save').addEventListener('click', async () => {
  if (!reportText) return;
  try {
    if (state.server && state.name) {
      const r = await fetch('api/report?name=' + encodeURIComponent(state.name),
        { method: 'PUT', body: reportText });
      if (!r.ok) throw new Error('HTTP ' + r.status);
      toast('Saved report: ' + reportFileName());
    } else if (state.dirHandle) {
      const fh = await state.dirHandle.getFileHandle(reportFileName(), { create: true });
      const w = await fh.createWritable();
      await w.write(reportText);
      await w.close();
      toast('Saved report: ' + reportFileName());
    } else {
      $('btn-report-dl').click();
    }
  } catch (err) {
    toast('Report save failed: ' + err.message, true);
  }
});

$('btn-sample').addEventListener('click', async () => {
  if (SAMPLE_HEX && SAMPLE_HEX.length > 10) {
    loadBytes(parseHex(SAMPLE_HEX), 'sample-edid-1.4.bin');
    toast('Sample loaded');
    return;
  }
  // fallback: try server samples
  try {
    const r = await fetch('samples/sample-edid-1.4-cta.bin');
    if (r.ok) { loadBytes(new Uint8Array(await r.arrayBuffer()), 'sample-edid-1.4-cta.bin'); toast('Sample loaded'); return; }
  } catch (e) { /* ignore */ }
  toast('Sample not available', true);
});

$('btn-folder').addEventListener('click', async () => {
  if (!window.showDirectoryPicker) {
    toast('Folder access needs Chrome on desktop. Use “Open file…” or run server.py.', true);
    return;
  }
  try {
    state.dirHandle = await window.showDirectoryPicker({ mode: 'readwrite' });
    state.dirFiles = [];
    for await (const [name, handle] of state.dirHandle.entries()) {
      if (handle.kind === 'file' && /\.(bin|edid)$/i.test(name)) state.dirFiles.push(name);
    }
    fillFileSelect(state.dirFiles);
    toast('Folder opened: ' + state.dirFiles.length + ' EDID file(s)');
  } catch (e) { /* cancelled */ }
});

function fillFileSelect(names) {
  const sel = $('file-select');
  clear(sel);
  sel.classList.remove('hidden');
  for (const n of names) sel.appendChild(h('option', { value: n, text: n }));
}

$('file-select').addEventListener('change', async () => {
  const name = $('file-select').value;
  if (!name) return;
  try {
    let bytes;
    if (state.server) {
      const r = await fetch('api/file?name=' + encodeURIComponent(name));
      if (!r.ok) throw new Error('HTTP ' + r.status);
      bytes = new Uint8Array(await r.arrayBuffer());
    } else if (state.dirHandle) {
      const fh = await state.dirHandle.getFileHandle(name);
      bytes = new Uint8Array(await fh.getFile());
    } else return;
    state.name = name;
    loadBytes(bytes, name);
  } catch (err) {
    toast('Could not read ' + name + ': ' + err.message, true);
  }
});

async function initServer() {
  try {
    const r = await fetch('api/files', { cache: 'no-store' });
    if (!r.ok) return;
    const list = await r.json();
    if (!Array.isArray(list)) return;
    state.server = true;
    fillFileSelect(list.map((f) => f.name));
    updateChips();
  } catch (e) { /* standalone mode */ }
}

/* ============================ boot ============================ */

const verEl = document.getElementById('app-version');
if (verEl) verEl.textContent = 'v' + APP_VERSION;

initServer();
renderAll();

/* debug/test hook (for a smoke test of the page; harmless in production) */
window.__edidStudio = { APP_VERSION, state, loadBytes, renderAll, outputBytes, summarize, parseHex };

})();
