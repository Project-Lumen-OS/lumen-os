/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Lumen decoder page: sends one file or the pasted text to the decoder and shows the answer as text (never as HTML). */
(function () {
  'use strict';
  var out = document.getElementById('out');
  var status = document.getElementById('status');

  function show(text, err) {
    status.textContent = err ? 'Not decoded' : '';
    out.textContent = text;
  }

  function cecText(r) {
    var lines = [r.count + ' frame(s)' + (r.skipped ? ', ' + r.skipped + ' other line(s) skipped' : ''), ''];
    r.frames.forEach(function (f) {
      lines.push((f.dir ? f.dir + ' ' : '') + f.hex + '  ' + (f.from || '') + ' -> ' + (f.to || '') + ': ' + (f.opcode || ''));
      f.fields.forEach(function (x) { lines.push('    ' + x.n + ': ' + x.v); });
      f.errors.forEach(function (e) { lines.push('    ! ' + e); });
    });
    if (r.devices && r.devices.length) {
      lines.push('', 'Devices');
      r.devices.forEach(function (d) {
        lines.push('  LA ' + d.la + ' ' + (d.name || '') + (d.osdName ? ' "' + d.osdName + '"' : '') + (d.pa ? ' PA ' + d.pa : '') +
          (d.vendor ? ' vendor ' + d.vendor : '') + (d.powerState ? ' ' + d.powerState : ''));
      });
    }
    return lines.join('\n');
  }

  function post(url, body, type) {
    show('Decoding…');
    fetch(url, { method: 'POST', headers: { 'Content-Type': type }, body: body })
      .then(function (r) { return r.json().then(function (j) { return { ok: r.ok, j: j }; }); })
      .then(function (x) {
        if (!x.ok) { show((x.j.error && x.j.error.message) || 'refused', true); return; }
        if (x.j.kind === 'edid') {
          show(x.j.bytes + ' bytes, ' + x.j.blocks + ' block(s), checksums ' +
            x.j.checksums.map(function (c) { return c ? 'ok' : 'BAD'; }).join(' ') +
            (x.j.warnings.length ? '\n' + x.j.warnings.join('\n') : '') + '\n\n' + x.j.report);
        } else {
          show(cecText(x.j));
        }
      })
      .catch(function () { show('The decoder did not answer.', true); });
  }

  function file(input, url, type) {
    var f = input.files && input.files[0];
    if (!f) return false;
    f.arrayBuffer().then(function (b) { post(url, b, type); });
    input.value = '';
    return true;
  }

  document.getElementById('edid-go').addEventListener('click', function () {
    if (file(document.getElementById('edid-file'), '/api/edid', 'application/octet-stream')) return;
    var t = document.getElementById('edid-text').value;
    if (t.trim()) post('/api/edid', t, 'text/plain');
  });
  document.getElementById('cec-go').addEventListener('click', function () {
    if (file(document.getElementById('cec-file'), '/api/cec', 'text/plain')) return;
    var t = document.getElementById('cec-text').value;
    if (t.trim()) post('/api/cec', t, 'text/plain');
  });
})();
