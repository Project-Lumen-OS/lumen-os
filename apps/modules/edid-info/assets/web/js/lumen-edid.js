/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/*
 * EDID info on the projector (apps/modules/edid-info): HDMI Edid Center's page talks to the module's own /api/ in the
 * shape of its PC server, read only. Loaded after lumen-pair.js and before the editor's app.js: a file of the
 * projector's inputs arrives as hex (api/file) and is handed to the editor as its bytes; a Save or Save report is
 * answered here (read only: the projector's EDID is never written from this page, use Download to keep a copy).
 */
(function () {
  'use strict';
  var paired = window.fetch;

  function bytes(hex) {
    var out = new Uint8Array(hex.length >> 1);
    for (var k = 0; k < out.length; k++) out[k] = parseInt(hex.substr(2 * k, 2), 16);
    return out;
  }

  function note(text) {
    var n = document.getElementById('lumen-note');
    if (!n) {
      n = document.createElement('div');
      n.id = 'lumen-note';
      n.style.cssText = 'padding:6px 12px;background:#3b2f00;color:#ffd866';
      var top = document.getElementById('topbar');
      (top && top.parentNode ? top.parentNode : document.body).insertBefore(n, top ? top.nextSibling : null);
    }
    n.textContent = text;
  }

  window.fetch = function (input, init) {
    var url = new URL(typeof input === 'string' ? input : input.url, location.href);
    var method = ((init && init.method) || 'GET').toUpperCase();
    if (url.origin !== location.origin || url.pathname.indexOf('/api/') !== 0) return paired(input, init);
    if (method !== 'GET') {
      note('Read only on the projector: the EDID of its inputs is never written from this page. Use Download to keep a copy.');
      return Promise.resolve(new Response('read only', { status: 405, statusText: 'Read only' }));
    }
    if (url.pathname !== '/api/file') return paired(input, init);
    return paired(input, init).then(function (r) {
      if (!r.ok) return r;
      return r.json().then(function (j) {
        return new Response(bytes(j.hex || ''), { status: 200, headers: { 'Content-Type': 'application/octet-stream' } });
      });
    });
  };

  document.addEventListener('DOMContentLoaded', function () {
    note('The EDID of this projector\'s HDMI inputs, read only. Open a file in the list above, or a file of your own.');
  });
})();
