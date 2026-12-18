/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/*
 * Lumen module web page, the page's half of the pairing (apps/core/lumen-module-web, WebAccess): every call of the
 * page to this server's api/ carries the token of a paired browser. The QR code on the projector opens the page with
 * #pair=CODE (a fragment: the browser never sends it); without a token the page asks for the 6-digit code shown on the
 * projector's screen. The token stays in this browser only (localStorage of this address).
 */
(function () {
  'use strict';
  var KEY = 'lumen-token';
  var plain = window.fetch.bind(window);

  function token() {
    try { return localStorage.getItem(KEY) || ''; } catch (e) { return ''; }
  }

  function isApi(input) {
    var u = new URL(typeof input === 'string' ? input : input.url, location.href);
    return u.origin === location.origin && u.pathname.indexOf('/api/') === 0 && u.pathname !== '/api/pair';
  }

  function pair(code) {
    return plain('/api/pair', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pin: String(code), client: (navigator.platform || 'browser').slice(0, 40) })
    }).then(function (r) {
      if (!r.ok) return false;
      return r.json().then(function (j) {
        try { localStorage.setItem(KEY, j.token); } catch (e) { return false; }
        return true;
      });
    }).catch(function () { return false; });
  }

  var shown = null;
  function ask(why) {
    if (shown) return;
    var wrap = document.createElement('div');
    wrap.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.75);display:flex;align-items:center;' +
      'justify-content:center;z-index:99999;font:16px system-ui,sans-serif';
    var card = document.createElement('form');
    card.style.cssText = 'background:#161b22;color:#e6edf3;padding:24px;border-radius:12px;max-width:340px;width:90%';
    var h = document.createElement('div');
    h.textContent = 'Pair with the projector';
    h.style.cssText = 'font-weight:600;font-size:18px;margin-bottom:8px';
    var p = document.createElement('div');
    p.textContent = why || 'Enter the 6-digit code shown on the projector (the module\'s screen or the line under ' +
      'its Web access row).';
    p.style.cssText = 'margin-bottom:12px;color:#9da7b3';
    var input = document.createElement('input');
    input.type = 'text';
    input.inputMode = 'numeric';
    input.maxLength = 6;
    input.autocomplete = 'off';
    input.style.cssText = 'width:100%;font-size:24px;letter-spacing:6px;padding:8px;box-sizing:border-box';
    var btn = document.createElement('button');
    btn.type = 'submit';
    btn.textContent = 'Pair';
    btn.style.cssText = 'margin-top:12px;width:100%;padding:10px;font-size:16px';
    card.append(h, p, input, btn);
    wrap.appendChild(card);
    card.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var code = input.value.replace(/\D/g, '');
      pair(code).then(function (ok) {
        if (ok) { location.reload(); return; }
        p.textContent = 'That code did not work. Use the code the projector shows now (after 5 wrong codes, ' +
          'wait a minute).';
      });
    });
    shown = wrap;
    (document.body || document.documentElement).appendChild(wrap);
    input.focus();
  }

  window.fetch = function (input, init) {
    if (!isApi(input)) return plain(input, init);
    var opts = Object.assign({}, init || {});
    var headers = new Headers(opts.headers || {});
    headers.set('Authorization', 'Bearer ' + token());
    opts.headers = headers;
    return plain(input, opts).then(function (r) {
      if (r.status === 401) {
        try { localStorage.removeItem(KEY); } catch (e) { /* private mode */ }
        if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { ask(); });
        else ask();
      }
      return r;
    });
  };

  var m = /(?:^#|&)pair=(\d{6})/.exec(location.hash);
  if (m) {
    history.replaceState(null, '', location.pathname + location.search);
    pair(m[1]).then(function (ok) {
      if (ok) location.reload();
      else ask('The QR code\'s code is no longer valid. Enter the code the projector shows now.');
    });
  }

  window.LumenPair = { pair: pair, token: token, ask: ask };
})();
