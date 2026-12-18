// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Author: HDMI-CEC Inspector 2.1.0a by Avalones
'use strict';

/* HDMI-CEC Inspector — UI logic */

const APP_VERSION = '2.1.0a';

(() => {
  const $ = sel => document.querySelector(sel);

  /* ---------------- tabs ---------------- */

  const tabs = { decode: $('#tab-decode'), compose: $('#tab-compose'), devices: $('#tab-devices') };
  const views = { decode: $('#view-decode'), compose: $('#view-compose'), devices: $('#view-devices') };

  function showTab(name) {
    for (const k of Object.keys(tabs)) {
      tabs[k].classList.toggle('active', k === name);
      tabs[k].setAttribute('aria-selected', k === name);
      views[k].classList.toggle('active', k === name);
    }
  }
  tabs.decode.addEventListener('click', () => showTab('decode'));
  tabs.compose.addEventListener('click', () => showTab('compose'));
  tabs.devices.addEventListener('click', () => showTab('devices'));

  /* ---------------- decode view ---------------- */

  const decodedList = $('#decoded-list');
  const fileStatus = $('#file-status');
  let frameCounter = 0;

  /* session state: every decoded/sent frame feeds the device chain + log */
  const sessionFrames = []; // decodeBytes() results, in arrival order
  const sessionLog = [];    // { dir, raw, opcodeName, from, to, fields }

  const chipFrames = $('#chip-frames');
  const chipDevices = $('#chip-devices');

  let toastTimer = null;
  function toast(msg, isErr) {
    const t = $('#toast');
    t.textContent = msg;
    t.className = isErr ? 'err' : '';
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.className = 'hidden'; }, 3200);
  }

  function updateFramesChip() {
    chipFrames.textContent = `frames: ${sessionFrames.length}`;
  }

  function setStatus(el, msg, cls) {
    el.textContent = msg;
    el.className = 'status' + (cls ? ' ' + cls : '');
  }

  function addDecodedCard(decoded, direction) {
    frameCounter++;
    sessionFrames.push(decoded);
    sessionLog.push({
      dir: direction || '--',
      raw: CECCodec.hexAll(decoded.raw),
      opcodeName: decoded.isPoll ? 'Poll Message' : decoded.opcodeName,
      from: `${decoded.initiatorName} (LA ${CECCodec.hex(decoded.initiator)})`,
      to: decoded.isPoll ? '—' : `${decoded.destinationName} (LA ${CECCodec.hex(decoded.destination)})`,
      fields: decoded.fields
    });
    updateFramesChip();
    const card = document.createElement('div');
    card.className = 'frame-card';

    const head = document.createElement('div');
    head.className = 'card-head';

    if (direction) {
      const dir = document.createElement('span');
      dir.className = 'dir ' + direction.toLowerCase();
      dir.textContent = direction.toUpperCase();
      head.appendChild(dir);
    }

    const raw = document.createElement('span');
    raw.className = 'frame-raw';
    raw.textContent = CECCodec.hexAll(decoded.raw);
    head.appendChild(raw);

    const title = document.createElement('span');
    title.className = 'frame-title';
    title.textContent = decoded.opcodeName;
    head.appendChild(title);

    const feat = document.createElement('span');
    feat.className = 'frame-feature';
    feat.textContent = decoded.feature;
    head.appendChild(feat);

    card.appendChild(head);

    const body = document.createElement('div');
    body.className = 'frame-body';

    const table = document.createElement('table');
    table.className = 'field-table';

    const rows = [
      ['Frame #', String(frameCounter)],
      ['Source', `${decoded.initiatorName} (LA ${decoded.initiator})`],
      ['Destination', decoded.isPoll
        ? '—'
        : `${decoded.destinationName} (LA ${decoded.destination})`]
    ];
    if (!decoded.isPoll) {
      rows.push(['Opcode', `0x${CECCodec.hex(decoded.opcode)}`]);
    } else {
      rows.push(['Opcode', 'none (Poll Message)']);
    }

    for (const [k, v] of rows) {
      const tr = document.createElement('tr');
      const td1 = document.createElement('td'); td1.textContent = k;
      const td2 = document.createElement('td'); td2.textContent = v;
      tr.append(td1, td2);
      table.appendChild(tr);
    }
    for (const f of decoded.fields) {
      const tr = document.createElement('tr');
      const td1 = document.createElement('td'); td1.textContent = f.n;
      const td2 = document.createElement('td'); td2.textContent = f.v;
      tr.append(td1, td2);
      table.appendChild(tr);
    }
    body.appendChild(table);

    for (const err of decoded.errors) {
      const d = document.createElement('div');
      d.className = 'err-line';
      d.textContent = '⚠ ' + err;
      body.appendChild(d);
    }

    card.appendChild(body);
    decodedList.prepend(card);
  }

  function decodeText(text, fileName) {
    const lines = text.split(/\r?\n/);
    let ok = 0, bad = 0;
    for (const line of lines) {
      const trimmed = line.trim();
      if (!trimmed || trimmed.startsWith('#') || trimmed.startsWith('//')) continue;

      let direction = null;
      let body = trimmed;
      const m = body.match(/^(TX|RX|tx|rx)\b[:\s]?\s*/);
      if (m) {
        direction = m[1].toUpperCase();
        body = body.slice(m[0].length);
      }
      // strip inline comments (# or //) — hex frames never contain them
      body = body.replace(/\s+#.*$/, '').replace(/\s+\/\/.*$/, '').trim();

      const bytes = CECCodec.parseFrameBytes(body);
      if (bytes.length === 0) { bad++; continue; }
      addDecodedCard(CECCodec.decodeBytes(bytes), direction);
      ok++;
    }
    let msg = `Decoded ${ok} frame(s)`;
    if (bad) msg += `, ${bad} unparseable line(s)`;
    if (fileName) msg += ` from ${fileName}`;
    setStatus(fileStatus, msg, ok ? 'ok' : 'err');
    renderDevices();
  }

  $('#file-input').addEventListener('change', async ev => {
    const file = ev.target.files[0];
    if (!file) return;
    const text = await file.text();
    decodedList.innerHTML = '';
    frameCounter = 0;
    sessionFrames.length = 0;
    sessionLog.length = 0;
    updateFramesChip();
    decodeText(text, file.name);
    ev.target.value = '';
  });

  $('#btn-decode-paste').addEventListener('click', () => {
    const text = $('#paste-box').value;
    if (!text.trim()) { setStatus(fileStatus, 'Nothing to decode.', 'err'); return; }
    decodeText(text, null);
  });

  $('#btn-clear').addEventListener('click', () => {
    decodedList.innerHTML = '';
    frameCounter = 0;
    sessionFrames.length = 0;
    sessionLog.length = 0;
    updateFramesChip();
    renderDevices();
    setStatus(fileStatus, '');
  });

  $('#btn-sample').addEventListener('click', async () => {
    try {
      const resp = await fetch('samples/sample-frames.txt');
      const text = await resp.text();
      decodedList.innerHTML = '';
      frameCounter = 0;
      sessionFrames.length = 0;
      sessionLog.length = 0;
      updateFramesChip();
      decodeText(text, 'samples/sample-frames.txt');
    } catch {
      setStatus(fileStatus, 'Could not load sample file (serve the folder over HTTP).', 'err');
    }
  });

  /* ---------------- compose view ---------------- */

  const selFrom = $('#cmp-from');
  const selTo = $('#cmp-to');
  const selOpcode = $('#cmp-opcode');
  const fieldsBox = $('#cmp-fields');
  const framePreview = $('#cmp-frame');
  const cmpResult = $('#cmp-result');
  const endpointInput = $('#cfg-endpoint');
  const simulateInput = $('#cfg-simulate');

  // populate logical addresses
  for (let la = 0; la <= 15; la++) {
    const name = la === 0xf ? 'Unregistered / Broadcast (F)' : `${CEC_LA[la]} (${la})`;
    selFrom.add(new Option(name, la));
    selTo.add(new Option(la === 0xf ? `Broadcast — all devices (F)` : name, la));
  }
  selFrom.value = '0';   // TV
  selTo.value = '4';     // Playback 1

  // populate opcode dropdown grouped by feature
  const pollOpt = new Option('— Poll Message (header only) —', '');
  selOpcode.add(pollOpt);
  for (const [feature, entries] of Object.entries(OPCODE_GROUPS)) {
    const grp = document.createElement('optgroup');
    grp.label = feature;
    for (const [op, name] of entries) {
      grp.appendChild(new Option(`${CECCodec.hex(op)}  ${name}`, CECCodec.hex(op)));
    }
    selOpcode.appendChild(grp);
  }
  selOpcode.value = CECCodec.hex(0x82); // Active Source

  // persisted settings
  endpointInput.value = localStorage.getItem('cec-endpoint') || '';
  simulateInput.checked = localStorage.getItem('cec-simulate') === '1';
  endpointInput.addEventListener('change', () =>
    localStorage.setItem('cec-endpoint', endpointInput.value.trim()));
  simulateInput.addEventListener('change', () =>
    localStorage.setItem('cec-simulate', simulateInput.checked ? '1' : '0'));

  /* ----- dynamic field forms ----- */

  let fieldInputs = []; // { idx, def, el }

  function clearFields() {
    fieldsBox.innerHTML = '';
    fieldInputs = [];
  }

  function makeField(def, idx) {
    const wrap = document.createElement('div');
    wrap.className = 'cmp-field';
    const lab = document.createElement('label');
    lab.textContent = def.n;
    wrap.appendChild(lab);

    let el;
    const getValue = () => {
      switch (def.t) {
        case 'bits': {
          const boxes = wrap.querySelectorAll('input[type=checkbox]');
          const vals = [];
          boxes.forEach(b => { if (b.checked) vals.push(Number(b.value)); });
          return vals;
        }
        case 'bool':
          return el.checked;
        default:
          return el.value;
      }
    };

    if (def.t === 'bits') {
      const group = document.createElement('div');
      group.className = 'bits-group';
      for (const [mask, label] of Object.entries(def.e)) {
        const l = document.createElement('label');
        const cb = document.createElement('input');
        cb.type = 'checkbox';
        cb.value = mask;
        l.append(cb, ` ${label}`);
        group.appendChild(l);
      }
      wrap.appendChild(group);
      el = group;
    } else if (def.t === 'bool') {
      el = document.createElement('select');
      el.add(new Option('No', '0'));
      el.add(new Option('Yes', '1'));
      wrap.appendChild(el);
    } else if (def.t === 'enum' && def.e) {
      el = document.createElement('select');
      el.add(new Option('— select —', ''));
      for (const [v, label] of Object.entries(def.e)) {
        el.add(new Option(`${label} (${CECCodec.hex(Number(v))})`, v));
      }
      wrap.appendChild(el);
    } else {
      el = document.createElement('input');
      el.type = 'text';
      const ph = {
        byte: 'hex, e.g. 10',
        u16: '4 hex digits, e.g. 0102',
        pa: 'physical address a.b.c.d',
        vendor: '6 hex digits, e.g. 00A0DE',
        lang: '3-letter code, e.g. eng',
        text: 'text…',
        hex: 'hex bytes, e.g. 01 02 03',
        bcd_time: 'HH:MM:SS',
        bcd_hm: 'HH:MM (BCD)',
        aud_status: 'byte, e.g. 0x32 (mute off, vol 50)',
        bcd_time2: 'channel number, e.g. 101 or 5.2'
      };
      el.placeholder = ph[def.t] || '';
      wrap.appendChild(el);
    }

    el.addEventListener('input', updateFramePreview);
    el.addEventListener('change', () => { updateCondVisibility(); updateFramePreview(); });

    fieldInputs.push({ idx, def, el, wrap, getValue });
    return wrap;
  }

  function updateCondVisibility() {
    const cap = {};
    for (const fi of fieldInputs) {
      if (fi.def.id) cap[fi.def.id] = readByteValue(fi);
    }
    for (const fi of fieldInputs) {
      if (!fi.def.cond || fi.def.cond.field === null || fi.def.cond.field === undefined) continue;
      const ctrl = cap[fi.def.cond.field];
      const show = ctrl !== undefined && ctrl === fi.def.cond.v;
      fi.wrap.style.display = show ? '' : 'none';
    }
  }

  function readByteValue(fi) {
    const def = fi.def;
    if (def.t === 'bits') {
      let b = 0;
      fi.wrap.querySelectorAll('input:checked').forEach(cb => { b |= Number(cb.value); });
      return b;
    }
    if (def.t === 'bool') return fi.el.checked ? 1 : 0;
    if (def.t === 'enum' && def.e) {
      const v = parseInt(fi.el.value, 10);
      return isNaN(v) ? undefined : v;
    }
    const s = String(fi.el.value || '').trim().replace(/^0x/i, '');
    if (!s) return undefined;
    const v = parseInt(s, 16);
    return isNaN(v) ? undefined : v;
  }

  function buildComposerFields() {
    clearFields();
    const op = selOpcode.value === '' ? null : parseInt(selOpcode.value, 16);
    if (op === null) { updateFramePreview(); return; }
    const def = OPCODES[op];
    if (!def) { updateFramePreview(); return; }
    def.fields.forEach((f, i) => fieldsBox.appendChild(makeField(f, i)));
    updateCondVisibility();
    updateFramePreview();
  }

  function collectValues() {
    const values = {};
    for (const fi of fieldInputs) {
      values[fi.idx] = fi.getValue();
    }
    return values;
  }

  function currentFrame() {
    const from = parseInt(selFrom.value, 10);
    const to = parseInt(selTo.value, 10);
    const op = selOpcode.value === '' ? null : parseInt(selOpcode.value, 16);
    return CECCodec.encodeFrameCond(from, to, op, collectValues());
  }

  function updateFramePreview() {
    const { bytes, errors } = currentFrame();
    framePreview.textContent = CECCodec.hexAll(bytes);
    if (errors.length) {
      setStatus(cmpResult, '⚠ ' + errors.join('\n⚠ '), 'err');
    } else {
      setStatus(cmpResult, '');
    }
    updateCondVisibility();
  }

  selFrom.addEventListener('change', updateFramePreview);
  selTo.addEventListener('change', updateFramePreview);
  selOpcode.addEventListener('change', buildComposerFields);

  /* ----- send ----- */

  $('#btn-copy-frame').addEventListener('click', async () => {
    const { bytes } = currentFrame();
    const hex = CECCodec.hexAll(bytes);
    try {
      await navigator.clipboard.writeText(hex);
      setStatus(cmpResult, `Copied: ${hex}`, 'ok');
    } catch {
      setStatus(cmpResult, `Clipboard unavailable. Frame: ${hex}`, 'ok');
    }
  });

  $('#btn-send').addEventListener('click', async () => {
    const { bytes, errors } = currentFrame();
    if (errors.length) {
      setStatus(cmpResult, 'Fix errors before sending:\n' + errors.join('\n'), 'err');
      return;
    }
    const endpoint = endpointInput.value.trim();
    const simulate = simulateInput.checked || !endpoint;

    if (simulate) {
      // Simulation: append to decoder view and copy to clipboard
      const decoded = CECCodec.decodeBytes(bytes);
      addDecodedCard(decoded, 'TX');
      renderDevices();
      try { await navigator.clipboard.writeText(CECCodec.hexAll(bytes)); } catch { /* ignore */ }
      setStatus(cmpResult,
        `SIMULATED send of ${CECCodec.hexAll(bytes)}\n` +
        `Frame added to the Decode tab and hex copied to clipboard.\n` +
        `Set a bridge endpoint URL to transmit for real.`, 'ok');
      showTab('decode');
      return;
    }

    try {
      setStatus(cmpResult, 'Sending…');
      const resp = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          frame: bytes,
          from: bytes[0] >> 4,
          to: bytes[0] & 0xf
        })
      });
      // Lumen OS module: the projector's refusal (Core's reason) instead of the bare status
      if (!resp.ok) throw new Error((await resp.text().catch(() => '')) || `HTTP ${resp.status}`);
      const text = await resp.text().catch(() => '');
      const decoded = CECCodec.decodeBytes(bytes);
      addDecodedCard(decoded, 'TX');
      renderDevices();
      setStatus(cmpResult, `Sent ${CECCodec.hexAll(bytes)}\nBridge response: ${text || '(empty)'}`, 'ok');
    } catch (err) {
      setStatus(cmpResult,
        `Send failed: ${err.message}\n` +
        `Check that the bridge (tools/cec-bridge.py) is running and reachable,\n` +
        `and that it allows CORS from this origin.`, 'err');
    }
  });

  /* ---------------- device chain view ---------------- */

  const chainTree = $('#chain-tree');
  const laMapBox = $('#la-map');
  const deviceCards = $('#device-cards');
  const chainStatus = $('#chain-status');

  function devChipsRow(dev) {
    const chips = document.createElement('span');
    chips.className = 'dev-chips';
    const addChip = (txt, cls) => {
      const c = document.createElement('span');
      c.className = 'mini-chip' + (cls ? ' ' + cls : '');
      c.textContent = txt;
      chips.appendChild(c);
    };
    if (dev.powerState) {
      addChip(`power: ${dev.powerState}`, dev.powerState.toLowerCase() === 'on' ? 'ok' : 'warn');
    }
    if (dev.activeSource) addChip('active source', 'ok');
    if (dev.cecVersion) addChip(`CEC ${dev.cecVersion}`);
    addChip(`${dev.frameCount} frame${dev.frameCount === 1 ? '' : 's'}`);
    return chips;
  }

  function devCard(dev) {
    const card = document.createElement('div');
    card.className = 'dev-card';

    const head = document.createElement('div');
    head.className = 'dev-head';

    if (dev.pa) {
      const pa = document.createElement('span');
      pa.className = 'dev-pa';
      pa.textContent = dev.pa;
      head.appendChild(pa);
    }
    const la = document.createElement('span');
    la.className = 'dev-la';
    la.textContent = `LA ${CECCodec.hex(dev.la)}`;
    head.appendChild(la);

    const title = document.createElement('span');
    title.className = 'dev-title';
    title.textContent = dev.deviceType || dev.name;
    head.appendChild(title);

    const subParts = [];
    if (dev.osdName) subParts.push(`"${dev.osdName}"`);
    if (dev.vendor) subParts.push(`vendor ${dev.vendor}`);
    if (subParts.length) {
      const sub = document.createElement('span');
      sub.className = 'dev-sub';
      sub.textContent = subParts.join(' · ');
      head.appendChild(sub);
    }

    head.appendChild(devChipsRow(dev));
    card.appendChild(head);

    const body = document.createElement('div');
    body.className = 'dev-body';
    const table = document.createElement('table');
    table.className = 'field-table';
    const rows = [
      ['Logical address', `${dev.name} (LA ${CECCodec.hex(dev.la)})`],
      ['Physical address', dev.pa || 'not reported'],
      ['Primary device type', dev.deviceType || '—'],
      ['CEC version', dev.cecVersion || '—'],
      ['Vendor ID', dev.vendor || '—'],
      ['OSD name', dev.osdName || '—'],
      ['Power status', dev.powerState || '—'],
      ['All device types', dev.allDevTypes || '—'],
      ['RC profile', dev.rcProfile || '—'],
      ['Device features', dev.deviceFeatures || '—'],
      ['Active source', dev.activeSource ? 'Yes — announced <Active Source>' : 'No'],
      ['Stream path(s)', dev.streamPaths.length ? dev.streamPaths.join(', ') : '—'],
      ['Frames seen', String(dev.frameCount)],
      ['Last message', dev.lastOpcode || '—']
    ];
    for (const [k, v] of rows) {
      const tr = document.createElement('tr');
      const td1 = document.createElement('td'); td1.textContent = k;
      const td2 = document.createElement('td'); td2.textContent = v;
      tr.append(td1, td2);
      table.appendChild(tr);
    }
    body.appendChild(table);
    card.appendChild(body);
    return card;
  }

  function treeRow(indentText, paText, dev, nameText) {
    const row = document.createElement('div');
    row.className = 'tree-row';
    const indent = document.createElement('span');
    indent.className = 'tree-indent';
    indent.textContent = indentText;
    const pa = document.createElement('span');
    pa.className = 'tree-pa';
    pa.textContent = paText;
    const la = document.createElement('span');
    la.className = 'tree-la';
    la.textContent = `LA ${CECCodec.hex(dev.la)}`;
    const name = document.createElement('span');
    name.className = 'tree-name';
    name.textContent = nameText;
    row.append(indent, pa, la, name);
    return row;
  }

  function devSummary(dev) {
    const bits = [];
    if (dev.deviceType) bits.push(dev.deviceType);
    if (dev.osdName) bits.push(`"${dev.osdName}"`);
    if (dev.vendor) bits.push(`vendor ${dev.vendor}`);
    return bits.join(' · ') || dev.name;
  }

  function renderDevices() {
    const { devices, rows, unaddressed } = CECCodec.buildDeviceChain(sessionFrames);
    chipDevices.textContent = `devices: ${devices.length}`;

    chainTree.innerHTML = '';
    if (!rows.length && !unaddressed.length) {
      const empty = document.createElement('div');
      empty.className = 'tree-empty';
      empty.textContent = 'No devices detected yet — open a log or send a frame.';
      chainTree.appendChild(empty);
    }
    for (const { depth, dev } of rows) {
      chainTree.appendChild(treeRow(
        depth === 0 ? '' : '│ '.repeat(depth - 1) + '└─ ',
        dev.pa, dev, devSummary(dev)
      ));
    }
    for (const dev of unaddressed) {
      chainTree.appendChild(treeRow('└─ ?', 'no PA', dev, devSummary(dev)));
    }

    laMapBox.innerHTML = '';
    if (!devices.length) {
      laMapBox.innerHTML = '<div class="tree-empty">No logical addresses seen yet.</div>';
    } else {
      const table = document.createElement('table');
      table.className = 'field-table';
      for (const dev of devices.slice().sort((a, b) => a.la - b.la)) {
        const tr = document.createElement('tr');
        const td1 = document.createElement('td');
        td1.textContent = `${dev.name} (LA ${CECCodec.hex(dev.la)})`;
        const td2 = document.createElement('td');
        const parts = [];
        if (dev.pa) parts.push(dev.pa);
        if (dev.deviceType) parts.push(dev.deviceType);
        if (dev.vendor) parts.push(`vendor ${dev.vendor}`);
        td2.textContent = parts.join(' · ') || '—';
        tr.append(td1, td2);
        table.appendChild(tr);
      }
      laMapBox.appendChild(table);
    }

    deviceCards.innerHTML = '';
    const sorted = devices.slice().sort((a, b) => {
      if (a.paNum !== null && b.paNum !== null && a.paNum !== b.paNum) return a.paNum - b.paNum;
      if (a.paNum !== null && b.paNum === null) return -1;
      if (a.paNum === null && b.paNum !== null) return 1;
      return a.la - b.la;
    });
    for (const dev of sorted) deviceCards.appendChild(devCard(dev));

    chainStatus.textContent = devices.length
      ? `${devices.length} device(s) · ${sessionFrames.length} frame(s) analyzed`
      : '';
  }

  $('#btn-rebuild-chain').addEventListener('click', () => {
    renderDevices();
    toast(`Chain rebuilt from ${sessionFrames.length} frame(s)`);
  });

  /* ---------------- open / save log ---------------- */

  const logInput = $('#log-input');

  $('#btn-open-log').addEventListener('click', () => logInput.click());

  logInput.addEventListener('change', async ev => {
    const file = ev.target.files[0];
    if (!file) return;
    const text = await file.text();
    decodedList.innerHTML = '';
    frameCounter = 0;
    sessionFrames.length = 0;
    sessionLog.length = 0;
    updateFramesChip();
    decodeText(text, file.name);
    showTab('decode');
    toast(`Opened ${file.name}`);
    ev.target.value = '';
  });

  function buildLogText() {
    const rx = sessionLog.filter(e => e.dir === 'RX').length;
    const tx = sessionLog.filter(e => e.dir === 'TX').length;
    const lines = [
      '# HDMI-CEC Inspector — session log',
      `# app version: ${APP_VERSION}`,
      `# saved: ${new Date().toISOString()}`,
      `# frames: ${sessionLog.length} (RX ${rx} / TX ${tx})`,
      '#'
    ];
    for (const e of sessionLog) {
      let s = `${e.dir} ${e.raw}`;
      if (e.opcodeName) s += ` | ${e.opcodeName}`;
      s += ` | ${e.from} -> ${e.to}`;
      if (e.fields && e.fields.length) {
        s += ' | ' + e.fields.map(f => `${f.n}: ${f.v}`).join(' | ');
      }
      lines.push(s);
    }
    return lines.join('\n') + '\n';
  }

  $('#btn-save-log').addEventListener('click', () => {
    if (!sessionLog.length) {
      toast('No frames in the session log yet — decode a log or send a frame first.', true);
      return;
    }
    const blob = new Blob([buildLogText()], { type: 'text/plain' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    const ts = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
    a.href = url;
    a.download = `cec-session-${ts}.log`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    toast(`Saved ${sessionLog.length} frame(s) to ${a.download}`);
  });

  /* initial state */
  buildComposerFields();
  renderDevices();

  console.info(`HDMI-CEC Inspector ${APP_VERSION}`);
})();
