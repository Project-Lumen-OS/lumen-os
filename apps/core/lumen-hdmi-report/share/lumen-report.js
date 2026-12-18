/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/*
 * "Send EDID and CEC logs for analysis" on a module's page (lumen-hdmi-report, taken by the CEC tools and EDID info
 * recipes into assets/web/js/): a bar under the page's top bar with one button. The button reads the projector's
 * report (GET api/hdmi-report/preview: nothing is sent) and shows every value that goes, exactly, then the optional
 * description and Send; only Send (POST api/hdmi-report/send with the preview's id) sends, once. While "No contact
 * with Lumen servers" is on the button is off and the reason shows. Texts come from the projector, in its language.
 * Loaded after lumen-pair.js (its fetch carries the pairing token).
 */
(function () {
  'use strict';

  function el(tag, text, cls) {
    var e = document.createElement(tag);
    if (text) e.textContent = text;
    if (cls) e.className = cls;
    return e;
  }

  function json(r) {
    return r.json().then(function (j) { return { ok: r.ok, status: r.status, j: j }; });
  }

  function start() {
    var top = document.getElementById('topbar');
    if (!top) return;
    var bar = el('div', null, 'lumen-report');
    bar.style.cssText = 'display:flex;flex-wrap:wrap;gap:8px;align-items:center;padding:8px 12px';
    var open = el('button', 'EDID + CEC', 'btn ghost');
    var why = el('span');
    var panel = el('div');
    panel.style.cssText = 'width:100%;display:none';
    open.disabled = true;
    bar.append(open, why, panel);
    top.parentNode.insertBefore(bar, top.nextSibling);
    var text = {};

    fetch('api/hdmi-report/text').then(json).then(function (x) {
      if (!x.ok) return;                                  // an older module page or no pairing yet: no button
      text = x.j.text || {};
      open.textContent = text.lumen_hdmi_report_title || open.textContent;
      open.disabled = !!x.j.no_contact;
      why.textContent = x.j.no_contact ? (text.lumen_hdmi_report_no_contact || '') : '';
    }).catch(function () { /* not reachable */ });

    open.addEventListener('click', function () {
      open.disabled = true;
      fetch('api/hdmi-report/preview').then(json).then(function (x) {
        open.disabled = false;
        if (!x.ok) { why.textContent = (x.j.error && x.j.error.message) || String(x.status); return; }
        text = x.j.text || text;
        if (x.j.no_contact) { open.disabled = true; why.textContent = x.j.reason || ''; return; }
        show(x.j);
      }).catch(function () { open.disabled = false; });
    });

    function show(p) {
      panel.textContent = '';
      panel.style.display = 'block';
      panel.append(el('p', text.lumen_hdmi_report_intro || ''));
      var note = el('textarea');
      note.rows = 3;
      note.maxLength = 1000;
      note.placeholder = text.lumen_hdmi_report_note_hint || '';
      note.style.cssText = 'width:100%;box-sizing:border-box';
      var send = el('button', text.lumen_hdmi_report_send || 'Send', 'btn');
      var state = el('p');
      send.disabled = !p.sendable;
      if (!p.sendable) state.textContent = text.lumen_hdmi_report_nothing || '';
      panel.append(note, send, state);
      var list = el('pre');
      list.style.cssText = 'white-space:pre-wrap;margin:8px 0 0';
      var lines = [];
      for (var k = 0; k < p.lines.length; k++) lines.push((p.lines[k].raw ? '    ' : '') + p.lines[k].text);
      list.textContent = lines.join('\n');
      var raw = el('details');
      raw.append(el('summary', 'JSON'), el('pre', p.body));
      raw.lastChild.style.cssText = 'white-space:pre-wrap;word-break:break-all';
      panel.append(list, raw);
      send.addEventListener('click', function () {
        send.disabled = true;
        state.textContent = text.lumen_hdmi_report_sending || '';
        fetch('api/hdmi-report/send', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ id: p.id, note: note.value })
        }).then(json).then(function (x) {
          if (!x.ok) {
            state.textContent = (x.j.error && x.j.error.message) || String(x.status);
            send.disabled = x.status === 404 || x.status === 409;
            return;
          }
          note.remove();
          send.remove();
          state.textContent = x.j.text || x.j.code;
          if (x.j.link) {
            var a = el('a', x.j.link);
            a.href = x.j.link;
            a.rel = 'noopener noreferrer';
            a.target = '_blank';
            var s = el('p', text.lumen_hdmi_report_status || '');
            s.append(document.createElement('br'), a);
            state.after(s);
          }
        }).catch(function () { send.disabled = false; state.textContent = ''; });
      });
    }
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();
