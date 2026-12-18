/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/*
 * CEC tools on the projector (apps/modules/cec-tools): HDMI-CEC Inspector's page talks to the projector through the
 * module's own /api/ (Lumen Core's capability cec) instead of the PC bridge. Loaded before the inspector's app.js:
 * the Send endpoint is the projector's, simulation off; a bar reads the projector's CEC history into the decoder and
 * lists the devices on the bus. Where the projector's Core has no CEC access, the bar says so and Send simulates.
 */
(function () {
  'use strict';
  try {
    localStorage.setItem('cec-endpoint', 'api/cec/send');
    localStorage.setItem('cec-simulate', '0');
  } catch (e) { /* private mode: the inspector simulates */ }

  function el(tag, text, cls) {
    var e = document.createElement(tag);
    if (text) e.textContent = text;
    if (cls) e.className = cls;
    return e;
  }

  function lines(h) {
    var out = ['# the projector\'s CEC history, oldest first (R received, S sent by the projector)'];
    for (var k = 0; k < h.frames.length; k++) {
      var d = h.dirs[k];
      out.push(d === 'R' ? 'RX ' + h.frames[k] : d === 'S' ? 'TX ' + h.frames[k] : '# ' + h.frames[k]);
    }
    return out.join('\n');
  }

  function start() {
    var tabs = document.getElementById('tabs');
    if (!tabs) return;
    var bar = el('div', null, 'lumen-bar');
    bar.style.cssText = 'display:flex;flex-wrap:wrap;gap:8px;align-items:center;padding:8px 12px';
    var state = el('span', 'Projector: checking…');
    var history = el('button', 'Projector history', 'btn');
    var devices = el('button', 'Projector devices', 'btn ghost');
    var out = el('pre');
    out.style.cssText = 'width:100%;margin:4px 0 0;white-space:pre-wrap';
    history.disabled = devices.disabled = true;
    bar.append(state, history, devices, out);
    tabs.parentNode.insertBefore(bar, tabs.nextSibling);

    fetch('api/cec/info').then(function (r) { return r.json().then(function (j) { return { r: r, j: j }; }); })
      .then(function (x) {
        if (!x.r.ok) {
          state.textContent = x.r.status === 501
            ? 'Projector: no CEC access in this Lumen version (decoding only, Send simulates).'
            : 'Projector: ' + ((x.j.error && x.j.error.message) || x.r.status);
          if (x.r.status === 501) try { localStorage.setItem('cec-simulate', '1'); } catch (e) { /* ignore */ }
          return;
        }
        state.textContent = 'Projector: HDMI-CEC ' + (x.j.on ? 'on' : 'off') + ', sends ' + (x.j.options || []).join(' ');
        history.disabled = devices.disabled = false;
      }).catch(function () { state.textContent = 'Projector: not reachable.'; });

    history.addEventListener('click', function () {
      fetch('api/cec/history').then(function (r) { return r.json(); }).then(function (h) {
        if (!h.frames) { out.textContent = (h.error && h.error.message) || 'No history.'; return; }
        var box = document.getElementById('paste-box');
        var go = document.getElementById('btn-decode-paste');
        if (!box || !go) return;
        box.value = lines(h);
        go.click();
        out.textContent = h.frames.length + ' message(s) from the projector' + (h.limited ? ' (read a moment ago)' : '') + '.';
      });
    });

    devices.addEventListener('click', function () {
      fetch('api/cec/devices').then(function (r) { return r.json(); }).then(function (d) {
        if (!d.logical) { out.textContent = (d.error && d.error.message) || 'No devices.'; return; }
        var t = [];
        for (var k = 0; k < d.logical.length; k++) {
          var pa = d.physicals[k];
          t.push('LA ' + d.logical[k] + '  ' + ((pa >> 12) & 15) + '.' + ((pa >> 8) & 15) + '.' + ((pa >> 4) & 15) + '.' +
            (pa & 15) + '  port ' + d.ports[k] + '  vendor ' + ('000000' + d.vendors[k].toString(16).toUpperCase()).slice(-6) +
            '  ' + (d.names[k] || ''));
        }
        out.textContent = t.length ? t.join('\n') : 'No devices on the bus.';
      });
    });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();
