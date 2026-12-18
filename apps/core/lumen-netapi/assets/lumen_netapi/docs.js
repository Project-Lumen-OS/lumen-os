// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * The documentation of the projector network API with Try it (assets/lumen_netapi/docs.js). One script for two pages:
 * the page the projector serves itself (http://<projector>:8070/docs, data-mode="projector": it calls the projector
 * at its own address, which every browser allows) and the API page of the Lumen site (data-mode="site": the user
 * types the projector's address; Chrome and Edge allow the call after their local network prompt, the projector
 * grants the site's origin by CORS; Safari and Firefox block an https page calling an http device, so the page then
 * links to the projector's own copy). Everything is drawn from the OpenAPI document (data-spec), with textContent
 * only: no answer of a projector is ever parsed as HTML.
 */
(function () {
  'use strict';
  var root = document.getElementById('lumen-api');
  if (!root) return;
  var MODE = root.getAttribute('data-mode') === 'site' ? 'site' : 'projector';
  var PORT = root.getAttribute('data-port') || '8070';
  // the site page names its language; the projector's page follows the browser's
  var LANG = (root.getAttribute('data-lang') || (MODE === 'site' && document.documentElement.lang) ||
    navigator.language || 'en').slice(0, 2).toLowerCase() === 'ru' ? 'ru' : 'en';
  var T = {
    en: {
      connect: 'Connect', address: 'Projector address', check: 'Check', checking: 'Checking...',
      here: 'This page comes from the projector at ', ok: 'Projector found: ',
      offTitle: 'The browser did not reach the projector.',
      off1: 'On the projector: All settings, General, Network control (beta) is on, the address is the one under that row.',
      off2: 'This computer or phone is on the same home network.',
      off3: 'Chrome or Edge: allow access to devices on your local network when the browser asks (the icon left of the address bar).',
      off4: 'Safari, Firefox and older browsers do not let an https page call an http device. Open the same page on the projector:',
      pairH: 'Pair', showCode: 'Show the code on the projector', codeShown: 'The code is on the projector screen now.',
      code: 'Code from the screen', client: 'Name of this client', pair: 'Pair', remember: 'Remember on this device',
      paired: 'Paired. The token is kept in this browser', forget: 'Forget this browser', forgotten: 'Forgotten.',
      useToken: 'I have a token', use: 'Use', notPaired: 'Not paired yet: calls marked with a lock need pairing first.',
      features: 'Settings of this projector', featuresN: ' settings and actions', id: 'id', kind: 'kind', values: 'values',
      contents: 'Contents', open: 'no token', locked: 'token', na: 'not on this projector',
      fields: 'Body', field: 'field', type: 'type', about: 'what it is', required: 'required',
      body: 'Request body (JSON)', send: 'Send', sending: 'Sending...', answer: 'Answer', example: 'Example answer',
      curl: 'curl', copy: 'Copy', copied: 'Copied', idParam: 'id', needAddress: 'Type the projector address first.',
      needPair: 'Pair first (above).', noJson: 'The body is not valid JSON.', error: 'Error', status: 'HTTP ',
      spec: 'OpenAPI document', loading: 'Loading the API description...', specFail: 'The API description did not load.',
      link: 'Link token: it also works in the address (?token=). Only for a controller that cannot send a header: anyone who sees the link can control the projector.',
      yourToken: 'Token (copy it into your controller):', query: 'query',
      ht: 'Home theater controllers', htIntro: 'Pair once above with the name of the controller and copy its token. Every button is then one POST with no body (the commands of this projector: /v1/capabilities, field commands). Replace YOUR_TOKEN with the token.',
      htHtwr: 'HTWebRemote: Configure Devices, a device of type httppost', htHtwrBtn: 'A button of that device (Remote Editor): Cmd is the path, Param stays empty',
      htHa: 'Home Assistant, configuration.yaml (rest_command, then call the action rest_command.projector_focus_far)',
      htCurl: 'curl', htLink: 'A controller that cannot send a header: pair with the link box ticked, then the token goes into the address',
      htHaInt: 'Home Assistant, the integration Lumen OS (HACS custom repository): it finds the projector and asks for the code on the screen'
    },
    ru: {
      connect: 'Подключение', address: 'Адрес проектора', check: 'Проверить', checking: 'Проверяю...',
      here: 'Эту страницу отдаёт проектор по адресу ', ok: 'Проектор найден: ',
      offTitle: 'Браузер не достучался до проектора.',
      off1: 'На проекторе: Все настройки, Общие, Управление по сети (бета) включено, адрес тот, что написан под этой строкой.',
      off2: 'Этот компьютер или телефон в той же домашней сети.',
      off3: 'Chrome или Edge: разрешите доступ к устройствам в локальной сети, когда браузер спросит (значок слева от адресной строки).',
      off4: 'Safari, Firefox и старые браузеры не дают странице https обращаться к устройству по http. Откройте эту же страницу на проекторе:',
      pairH: 'Сопряжение', showCode: 'Показать код на проекторе', codeShown: 'Код сейчас на экране проектора.',
      code: 'Код с экрана', client: 'Имя этого клиента', pair: 'Сопрячь', remember: 'Запомнить на этом устройстве',
      paired: 'Сопряжено. Токен хранится в этом браузере', forget: 'Забыть этот браузер', forgotten: 'Забыто.',
      useToken: 'У меня есть токен', use: 'Использовать', notPaired: 'Сопряжения ещё нет: вызовы с замком работают только после него.',
      features: 'Настройки этого проектора', featuresN: ' настроек и действий', id: 'id', kind: 'тип', values: 'значения',
      contents: 'Содержание', open: 'без токена', locked: 'токен', na: 'нет на этом проекторе',
      fields: 'Тело запроса', field: 'поле', type: 'тип', about: 'что это', required: 'обязательно',
      body: 'Тело запроса (JSON)', send: 'Отправить', sending: 'Отправляю...', answer: 'Ответ', example: 'Пример ответа',
      curl: 'curl', copy: 'Копировать', copied: 'Скопировано', idParam: 'id', needAddress: 'Сначала введите адрес проектора.',
      needPair: 'Сначала сопряжение (выше).', noJson: 'Тело запроса не JSON.', error: 'Ошибка', status: 'HTTP ',
      spec: 'Документ OpenAPI', loading: 'Загружаю описание API...', specFail: 'Описание API не загрузилось.',
      link: 'Токен для ссылки: работает и в адресе (?token=). Только для контроллера, который не умеет передавать заголовок: любой, кто увидит ссылку, сможет управлять проектором.',
      yourToken: 'Токен (скопируйте его в контроллер):', query: 'параметр',
      ht: 'Контроллеры домашнего кинотеатра', htIntro: 'Один раз пройдите сопряжение выше с именем контроллера и скопируйте его токен. Дальше каждая кнопка это один POST без тела (команды этого проектора: /v1/capabilities, поле commands). Вместо YOUR_TOKEN подставьте токен.',
      htHtwr: 'HTWebRemote: Configure Devices, устройство типа httppost', htHtwrBtn: 'Кнопка этого устройства (Remote Editor): в Cmd путь, Param пустой',
      htHa: 'Home Assistant, configuration.yaml (rest_command, затем действие rest_command.projector_focus_far)',
      htCurl: 'curl', htLink: 'Контроллер без заголовков: сопряжение с отмеченным токеном для ссылки, затем токен идёт в адрес',
      htHaInt: 'Home Assistant, интеграция Lumen OS (свой репозиторий в HACS): она сама находит проектор и спрашивает код с экрана'
    }
  }[LANG];

  var spec = null, ops = [], available = null;
  var hostInput = null, statusBox = null, hintBox = null, pairBox = null, tokenBox = null, featBox = null;
  var tokenText = null, htBox = null;

  // ------------------------------------------------------------------ small helpers

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }

  function add(parent) {
    for (var i = 1; i < arguments.length; i++) if (arguments[i]) parent.appendChild(arguments[i]);
    return parent;
  }

  /** Text with `code` spans and paragraphs, never HTML. */
  function rich(text, cls) {
    var box = el('div', cls);
    String(text || '').split(/\n\n+/).forEach(function (para) {
      var p = el('p');
      para.split('`').forEach(function (part, i) {
        if (!part) return;
        p.appendChild(i % 2 ? el('code', null, part) : document.createTextNode(part));
      });
      box.appendChild(p);
    });
    return box;
  }

  function tr(obj, key) {
    if (!obj) return '';
    var ru = obj['x-ru'];
    if (LANG === 'ru' && ru) return typeof ru === 'string' ? ru : (ru[key] || obj[key] || '');
    return obj[key] || '';
  }

  function resolve(s) {
    var guard = 0;
    while (s && s.$ref && guard++ < 10) s = spec.components.schemas[s.$ref.split('/').pop()];
    return s || {};
  }

  function store() {
    try { return window.localStorage; } catch (e) { return null; }
  }

  function session() {
    try { return window.sessionStorage; } catch (e) { return null; }
  }

  function host() {
    if (MODE === 'projector') return location.host;
    var h = (hostInput && hostInput.value || '').trim().replace(/^https?:\/\//i, '').replace(/\/.*$/, '');
    if (!h) return '';
    return /:\d+$/.test(h) || /^\[.*\]$/.test(h) ? h : h + ':' + PORT;
  }

  function base() { return MODE === 'projector' ? location.origin : 'http://' + host(); }

  function tokenKey() { return 'lumen-api-token:' + host(); }

  function token() {
    var k = tokenKey(), l = store(), s = session();
    return (l && l.getItem(k)) || (s && s.getItem(k)) || '';
  }

  function keepToken(t, remember) {
    var k = tokenKey(), l = store(), s = session();
    if (l) l.removeItem(k);
    if (s) s.removeItem(k);
    if (!t) return;
    var where = remember ? l : s;
    if (where) where.setItem(k, t);
  }

  function pretty(text) {
    try { return JSON.stringify(JSON.parse(text), null, 2); } catch (e) { return text; }
  }

  /** One call of the API; {status, text} or {error}. */
  function call(method, path, body, auth) {
    var opt = { method: method, headers: {}, mode: 'cors', cache: 'no-store', credentials: 'omit' };
    if (MODE === 'site') opt.targetAddressSpace = 'local';     // Chrome: an http device on the LAN, not mixed content
    if (auth && token()) opt.headers.Authorization = 'Bearer ' + token();
    if (body != null && body !== '') {
      opt.headers['Content-Type'] = 'application/json';
      opt.body = body;
    }
    var ctl = window.AbortController ? new AbortController() : null;
    if (ctl) opt.signal = ctl.signal;
    var timer = setTimeout(function () { if (ctl) ctl.abort(); }, 12000);
    return fetch(base() + path, opt).then(function (r) {
      return r.text().then(function (text) { return { status: r.status, text: text }; });
    }, function (e) { return { error: e }; }).then(function (x) { clearTimeout(timer); return x; });
  }

  function unreachable() {
    if (!hintBox) return;
    hintBox.textContent = '';
    var list = el('ul');
    [T.off1, T.off2].concat(MODE === 'site' ? [T.off3] : []).forEach(function (t) { list.appendChild(el('li', null, t)); });
    add(hintBox, el('p', 'api-strong', T.offTitle), list);
    if (MODE === 'site' && host()) {
      var p = el('p', null, T.off4 + ' ');
      var a = el('a', null, 'http://' + host() + '/docs');
      a.href = 'http://' + host() + '/docs';
      a.target = '_blank';
      a.rel = 'noopener';
      add(hintBox, add(p, a));
    }
    hintBox.hidden = false;
  }

  // ------------------------------------------------------------------ connection and pairing

  function connectCard() {
    var card = el('section', 'api-conn');
    card.setAttribute('aria-labelledby', 'api-conn-h');
    var h = el('h2', null, T.connect);
    h.id = 'api-conn-h';
    add(card, h);
    if (MODE === 'site') {
      var form = el('form', 'api-row');
      var label = el('label', 'api-label', T.address);
      label.htmlFor = 'api-host';
      hostInput = el('input', 'api-in');
      hostInput.id = 'api-host';
      hostInput.autocomplete = 'off';
      hostInput.spellcheck = false;
      hostInput.inputMode = 'url';
      hostInput.placeholder = root.getAttribute('data-placeholder') || 'PROJECTOR_IP';
      var l = store();
      hostInput.value = (l && l.getItem('lumen-api-host')) || '';
      var go = el('button', 'api-btn api-acc', T.check);
      go.type = 'submit';
      form.addEventListener('submit', function (e) {
        e.preventDefault();
        var st = store();
        if (st) st.setItem('lumen-api-host', hostInput.value.trim());
        check(go);
      });
      hostInput.addEventListener('input', refreshUrls);
      add(card, label, add(form, hostInput, go));
    } else {
      add(card, el('p', 'api-muted', T.here + location.host));
    }
    statusBox = el('p', 'api-status');
    statusBox.setAttribute('role', 'status');
    hintBox = el('div', 'api-hint');
    hintBox.hidden = true;
    add(card, statusBox, hintBox, pairCard(), featuresBox(), controllersBox());
    return card;
  }

  /** Ready examples for home theater controllers, with this projector's address when it is known. */
  function controllersBox() {
    var box = el('details', 'api-ht');
    add(box, el('summary', null, T.ht));
    htBox = el('div');
    add(box, el('p', 'api-muted', T.htIntro), htBox);
    fillControllers();
    return box;
  }

  function fillControllers() {
    if (!htBox) return;
    var at = 'http://' + (host() || 'PROJECTOR_IP:' + PORT);
    htBox.textContent = '';
    var ex = function (title, text) {
      add(htBox, add(el('div', 'api-row api-between'), el('span', 'api-label', title), copyButton(function () { return text; })),
        el('pre', 'api-curl', text));
    };
    ex(T.htHtwr, 'Device type: httppost\nIP: ' + at + '\nSpecial data: bearer:YOUR_TOKEN');
    ex(T.htHtwrBtn, 'Cmd: /v1/focus/far?steps=2\nCmd: /v1/lens/zoom/bigger\nCmd: /v1/lens/memory/3/recall\n' +
      'Cmd: /v1/picture/mode/next\nCmd: /v1/input/hdmi1\nCmd: /v1/power/standby');
    ex(T.htHaInt, 'HACS: Custom repositories: https://github.com/Project-Lumen-OS/lumen-homeassistant (Integration)\n' +
      'Settings: Devices and services: Add integration: Lumen OS');
    ex(T.htHa, 'rest_command:\n  projector_focus_far:\n    url: "' + at + '/v1/focus/far?steps=2"\n    method: post\n' +
      '    headers:\n      Authorization: "Bearer YOUR_TOKEN"\n  projector_lens_memory:\n    url: "' + at +
      '/v1/lens/memory/{{ slot }}/recall"\n    method: post\n    headers:\n      Authorization: "Bearer YOUR_TOKEN"');
    ex(T.htCurl, 'curl -s -X POST -H "Authorization: Bearer YOUR_TOKEN" "' + at + '/v1/focus/far?steps=2"');
    ex(T.htLink, 'curl -s -X POST "' + at + '/v1/power/standby?token=YOUR_LINK_TOKEN"');
  }

  function check(btn) {
    hintBox.hidden = true;
    if (!host()) { statusBox.textContent = T.needAddress; return; }
    if (btn) { btn.disabled = true; btn.textContent = T.checking; }
    call('GET', '/v1/info').then(function (r) {
      if (btn) { btn.disabled = false; btn.textContent = T.check; }
      if (r.error || r.status !== 200) {
        statusBox.textContent = r.error ? '' : T.status + r.status;
        if (r.error) unreachable();
        return;
      }
      var i = {};
      try { i = JSON.parse(r.text); } catch (e) { /* shown raw below */ }
      statusBox.textContent = T.ok + [i.name, i.model, i.device, 'Lumen OS ' + i.build].filter(Boolean).join(', ');
      pairState();
      if (token()) capabilities();
    });
  }

  function pairCard() {
    pairBox = el('div', 'api-pair');
    var showBtn = el('button', 'api-btn', T.showCode);
    showBtn.type = 'button';
    var code = el('input', 'api-in api-code');
    code.inputMode = 'numeric';
    code.autocomplete = 'one-time-code';
    code.maxLength = 6;
    code.placeholder = '123456';
    code.setAttribute('aria-label', T.code);
    var client = el('input', 'api-in');
    client.value = MODE === 'site' ? 'Browser (lumen-os.net)' : 'Browser';
    client.maxLength = 40;
    client.setAttribute('aria-label', T.client);
    var remember = el('input');
    remember.type = 'checkbox';
    remember.id = 'api-remember';
    var rl = el('label', 'api-check', T.remember);
    rl.htmlFor = 'api-remember';
    var link = el('input');
    link.type = 'checkbox';
    link.id = 'api-link';
    var ll = el('label', 'api-check', T.link);
    ll.htmlFor = 'api-link';
    var go = el('button', 'api-btn api-acc', T.pair);
    go.type = 'button';
    var msg = el('p', 'api-muted');
    showBtn.addEventListener('click', function () {
      if (!host()) { msg.textContent = T.needAddress; return; }
      call('POST', '/v1/pair', '{}').then(function (r) {
        if (r.error) { unreachable(); return; }
        msg.textContent = r.status === 200 ? T.codeShown : T.status + r.status + ' ' + r.text;
        code.focus();
      });
    });
    go.addEventListener('click', function () {
      if (!host()) { msg.textContent = T.needAddress; return; }
      var want = { pin: code.value.trim(), client: client.value.trim() };
      if (link.checked) want.link = true;
      var body = JSON.stringify(want);
      call('POST', '/v1/pair', body).then(function (r) {
        if (r.error) { unreachable(); return; }
        var j = {};
        try { j = JSON.parse(r.text); } catch (e) { /* not JSON */ }
        if (r.status === 200 && j.token) {
          keepToken(j.token, remember.checked);
          code.value = '';
          msg.textContent = '';
          pairState();
          capabilities();
        } else {
          msg.textContent = T.status + r.status + ' ' + ((j.error && j.error.message) || r.text);
        }
      });
    });
    var h = el('h3', null, T.pairH);
    add(pairBox, h, el('p', 'api-muted', T.notPaired), add(el('div', 'api-row'), showBtn),
      add(el('div', 'api-row'), code, client, go), add(el('div', 'api-row'), remember, rl),
      add(el('div', 'api-row'), link, ll), msg);
    tokenBox = el('div', 'api-token');
    tokenBox.hidden = true;
    var forget = el('button', 'api-btn', T.forget);
    forget.type = 'button';
    forget.addEventListener('click', function () {
      call('DELETE', '/v1/pair', null, true).then(function () {
        keepToken('', false);
        available = null;
        markAvailable();
        pairState();
        statusBox.textContent = T.forgotten;
      });
    });
    var own = el('details', 'api-own');
    var tin = el('input', 'api-in');
    tin.setAttribute('aria-label', T.useToken);
    tin.autocomplete = 'off';
    var use = el('button', 'api-btn', T.use);
    use.type = 'button';
    use.addEventListener('click', function () {
      if (!tin.value.trim()) return;
      keepToken(tin.value.trim(), remember.checked);
      tin.value = '';
      pairState();
      capabilities();
    });
    add(own, el('summary', null, T.useToken), add(el('div', 'api-row'), tin, use));
    tokenText = el('code', 'api-tok');
    add(tokenBox, el('p', 'api-ok', T.paired), add(el('div', 'api-row'), el('span', 'api-muted', T.yourToken), tokenText,
      copyButton(function () { return token(); })), forget);
    var wrap = el('div');
    add(wrap, pairBox, tokenBox, own);
    return wrap;
  }

  function pairState() {
    var has = !!(host() && token());
    pairBox.hidden = has;
    tokenBox.hidden = !has;
    if (tokenText) tokenText.textContent = has ? token() : '';
  }

  function featuresBox() {
    featBox = el('details', 'api-feats');
    featBox.hidden = true;
    return featBox;
  }

  function capabilities() {
    call('GET', '/v1/capabilities', null, true).then(function (r) {
      if (r.error || r.status !== 200) return;
      var c;
      try { c = JSON.parse(r.text); } catch (e) { return; }
      available = c.endpoints || [];
      markAvailable();
      featBox.textContent = '';
      var feats = c.features || [];
      add(featBox, el('summary', null, T.features + ': ' + feats.length + T.featuresN));
      var table = el('table', 'api-table');
      var head = add(el('tr'), el('th', null, T.id), el('th', null, T.kind), el('th', null, T.values));
      add(table, add(el('thead'), head));
      var tb = el('tbody');
      feats.forEach(function (f) {
        var v = f.options ? f.options.join(', ') : (f.min != null ? f.min + '..' + f.max : '');
        add(tb, add(el('tr'), add(el('td'), el('code', null, f.id)), el('td', null, f.kind), el('td', null, v)));
      });
      add(featBox, add(table, tb));
      featBox.hidden = false;
    });
  }

  function markAvailable() {
    ops.forEach(function (o) {
      var name = o.path.indexOf('/v1/') === 0 && o.path.indexOf('{') < 0 ? o.path.slice(4) : null;
      var na = !!(available && name && available.indexOf(name) < 0);
      o.card.classList.toggle('api-na', na);
      o.naBadge.hidden = !na;
    });
  }

  // ------------------------------------------------------------------ operations

  function slug(method, path) { return 'op-' + method.toLowerCase() + path.replace(/[^a-z0-9]+/gi, '-').replace(/-+$/, ''); }

  function bodyOf(op) {
    var c = op.requestBody && op.requestBody.content && op.requestBody.content['application/json'];
    return c || null;
  }

  function exampleAnswer(op) {
    var codes = Object.keys(op.responses || {});
    for (var i = 0; i < codes.length; i++) {
      var r = op.responses[codes[i]];
      var c = r && r.content && (r.content['application/json']);
      if (!c) continue;
      if (c.example) return { code: codes[i], value: c.example };
      if (c.examples) {
        var k = Object.keys(c.examples);
        if (k.length) return { code: codes[i], value: c.examples[k[k.length - 1]].value };
      }
    }
    return null;
  }

  function typeOf(s) {
    s = s || {};
    if (s.$ref) {
      var r = resolve(s);
      return r.enum ? r.enum.join(' | ') : s.$ref.split('/').pop();
    }
    if (s.enum) return s.enum.join(' | ');
    if (s.const != null) return JSON.stringify(s.const);
    return Array.isArray(s.type) ? s.type.join(' | ') : (s.type || '');
  }

  function fieldsTable(c) {
    var s = resolve(c.schema);
    var props = s.properties || {};
    var names = Object.keys(props);
    if (!names.length) return null;
    var req = s.required || [];
    var table = el('table', 'api-table');
    add(table, add(el('thead'), add(el('tr'), el('th', null, T.field), el('th', null, T.type), el('th', null, T.about))));
    var tb = el('tbody');
    names.forEach(function (n) {
      var p = props[n];
      var desc = tr(p, 'description') || tr(resolve(p), 'description');
      var name = add(el('td'), el('code', null, n));
      if (req.indexOf(n) >= 0) add(name, el('span', 'api-req', ' ' + T.required));
      add(tb, add(el('tr'), name, add(el('td'), el('code', null, typeOf(p))), el('td', null, desc)));
    });
    var box = add(el('div', 'api-fields'), el('h4', null, T.fields));
    return add(box, add(table, tb));
  }

  function shellQuote(s) { return "'" + String(s).replace(/'/g, "'\\''") + "'"; }

  function curlOf(o) {
    var parts = ['curl -s'];
    if (o.method !== 'GET') parts.push('-X ' + o.method);
    if (!o.open) parts.push('-H "Authorization: Bearer $T"');
    var b = o.bodyArea ? o.bodyArea.value.trim() : '';
    if (b) {
      var compact = b;
      try { compact = JSON.stringify(JSON.parse(b)); } catch (e) { /* as typed */ }
      parts.push("-H 'Content-Type: application/json'", '-d ' + shellQuote(compact));
    }
    var u = 'http://' + (host() || 'PROJECTOR_IP:' + PORT) + o.url();
    parts.push(u.indexOf('?') < 0 ? u : shellQuote(u));
    return parts.join(' ');
  }

  function refreshUrls() {
    ops.forEach(function (o) {
      o.urlBox.textContent = (MODE === 'projector' || host() ? base() : 'http://PROJECTOR_IP:' + PORT) + o.url();
      if (o.curlBox) o.curlBox.textContent = curlOf(o);
    });
    if (pairBox) pairState();
    fillControllers();
  }

  function copyButton(getText) {
    var b = el('button', 'api-btn api-small', T.copy);
    b.type = 'button';
    b.addEventListener('click', function () {
      var text = getText();
      var done = function () { b.textContent = T.copied; setTimeout(function () { b.textContent = T.copy; }, 1500); };
      if (navigator.clipboard && window.isSecureContext) navigator.clipboard.writeText(text).then(done, function () {});
      else {
        var ta = el('textarea');
        ta.value = text;
        document.body.appendChild(ta);
        ta.select();
        try { document.execCommand('copy'); done(); } catch (e) { /* select is enough */ }
        document.body.removeChild(ta);
      }
    });
    return b;
  }

  function opCard(method, path, op) {
    var o = { method: method.toUpperCase(), path: path, spec: op, open: Array.isArray(op.security) && !op.security.length };
    var card = el('article', 'api-op');
    card.id = slug(o.method, path);
    o.card = card;
    var head = el('header', 'api-head');
    var m = el('span', 'api-m api-m-' + method.toLowerCase(), o.method);
    var p = el('code', 'api-path', path);
    var badge = el('span', o.open ? 'api-badge api-open' : 'api-badge api-lock', o.open ? T.open : T.locked);
    o.naBadge = el('span', 'api-badge api-nab', T.na);
    o.naBadge.hidden = true;
    add(head, m, p, badge, o.naBadge);
    add(card, head, el('h3', 'api-sum', tr(op, 'summary')), rich(tr(op, 'description'), 'api-desc'));
    var idParam = (op.parameters || []).filter(function (x) { return x.name === 'id'; })[0];
    var idInput = null;
    if (idParam) {
      idInput = el('input', 'api-in api-id');
      idInput.value = idParam.example || '';
      idInput.setAttribute('aria-label', T.idParam);
      idInput.addEventListener('input', refreshUrls);
      add(card, add(el('label', 'api-param'), el('code', null, '{id}'), idInput, el('span', 'api-muted', tr(idParam, 'description'))));
    }
    var queries = (op.parameters || []).filter(function (x) { return x.in === 'query'; }).map(function (q) {
      var qi = el('input', 'api-in api-id');
      qi.placeholder = q.schema && q.schema['default'] != null ? String(q.schema['default']) : '';
      qi.setAttribute('aria-label', q.name);
      qi.addEventListener('input', refreshUrls);
      add(card, add(el('label', 'api-param'), el('code', null, q.name), qi, el('span', 'api-muted', T.query + ': ' + tr(q, 'description'))));
      return { name: q.name, input: qi };
    });
    o.url = function () {
      var u = idInput ? path.replace('{id}', encodeURIComponent(idInput.value.trim() || 'id')) : path;
      var q = queries.filter(function (x) { return x.input.value.trim(); }).map(function (x) {
        return encodeURIComponent(x.name) + '=' + encodeURIComponent(x.input.value.trim());
      });
      return q.length ? u + '?' + q.join('&') : u;
    };
    o.urlBox = el('code', 'api-url');
    add(card, add(el('div', 'api-urlrow'), o.urlBox));
    var c = bodyOf(op);
    if (c) add(card, fieldsTable(c));
    if (path.indexOf('/v1/') === 0) {
      var tryBox = el('div', 'api-try');
      if (c) {
        o.bodyArea = el('textarea', 'api-in api-body');
        o.bodyArea.spellcheck = false;
        o.bodyArea.rows = 3;
        o.bodyArea.value = c.example ? JSON.stringify(c.example, null, 1).replace(/\n\s*/g, ' ') : '';
        o.bodyArea.setAttribute('aria-label', T.body);
        o.bodyArea.addEventListener('input', refreshUrls);
        add(tryBox, el('label', 'api-label', T.body), o.bodyArea);
      }
      var send = el('button', 'api-btn api-acc', T.send);
      send.type = 'button';
      var out = el('pre', 'api-out');
      out.hidden = true;
      out.setAttribute('aria-live', 'polite');
      send.addEventListener('click', function () {
        if (!host()) { out.hidden = false; out.textContent = T.needAddress; return; }
        if (!o.open && !token()) { out.hidden = false; out.textContent = T.needPair; return; }
        var b = o.bodyArea ? o.bodyArea.value.trim() : null;
        if (b) {
          try { JSON.parse(b); } catch (e) { out.hidden = false; out.textContent = T.noJson; return; }
        }
        send.disabled = true;
        send.textContent = T.sending;
        call(o.method, o.url(), b, !o.open).then(function (r) {
          send.disabled = false;
          send.textContent = T.send;
          out.hidden = false;
          out.classList.toggle('api-bad', !!r.error || r.status >= 400);
          if (r.error) { out.textContent = T.error + ': ' + (r.error.message || r.error); unreachable(); return; }
          out.textContent = T.status + r.status + '\n' + pretty(r.text);
        });
      });
      add(tryBox, add(el('div', 'api-row'), send), out);
      add(card, tryBox);
    }
    var more = el('details', 'api-more');
    var ex = exampleAnswer(op);
    add(more, el('summary', null, T.curl + (ex ? ', ' + T.example.toLowerCase() : '')));
    o.curlBox = el('pre', 'api-curl');
    add(more, add(el('div', 'api-row api-between'), el('span', 'api-label', T.curl), copyButton(function () { return curlOf(o); })), o.curlBox);
    if (ex) add(more, el('span', 'api-label', T.example + ' (' + ex.code + ')'), el('pre', 'api-ex', JSON.stringify(ex.value, null, 2)));
    add(card, more);
    ops.push(o);
    return card;
  }

  function render() {
    root.textContent = '';
    root.classList.add('api-ready');
    if (MODE === 'projector') {                                  // the site page has its own title and intro
      var h1 = document.querySelector('h1');
      if (h1) h1.textContent = tr(spec.info, 'title');
      document.title = tr(spec.info, 'title');
      document.documentElement.lang = LANG;
      add(root, rich(tr(spec.info, 'description'), 'api-intro'));
    }
    add(root, connectCard());
    var groups = {}, order = [];
    (spec.tags || []).forEach(function (t) { groups[t.name] = { tag: t, ops: [] }; order.push(t.name); });
    Object.keys(spec.paths).forEach(function (path) {
      var item = spec.paths[path];
      Object.keys(item).forEach(function (method) {
        var op = item[method];
        var g = (op.tags && op.tags[0]) || 'other';
        if (!groups[g]) { groups[g] = { tag: { name: g, description: g }, ops: [] }; order.push(g); }
        groups[g].ops.push([method, path, op]);
      });
    });
    var toc = el('nav', 'api-toc');
    toc.setAttribute('aria-label', T.contents);
    order.forEach(function (name) {
      var g = groups[name];
      if (!g.ops.length) return;
      var a = el('a', null, tr(g.tag, 'description'));
      a.href = '#api-' + name;
      toc.appendChild(a);
    });
    var specLink = el('a', 'api-speclink', T.spec);
    specLink.href = root.getAttribute('data-spec');
    toc.appendChild(specLink);
    add(root, toc);
    order.forEach(function (name) {
      var g = groups[name];
      if (!g.ops.length) return;
      var sec = el('section', 'api-group');
      sec.id = 'api-' + name;
      add(sec, el('h2', null, tr(g.tag, 'description')));
      g.ops.forEach(function (x) { sec.appendChild(opCard(x[0], x[1], x[2])); });
      root.appendChild(sec);
    });
    refreshUrls();
    if (MODE === 'projector') check(null);
    else if (host()) { pairState(); if (token()) capabilities(); }
  }

  root.textContent = T.loading;
  fetch(root.getAttribute('data-spec'), { cache: 'no-cache' }).then(function (r) {
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return r.json();
  }).then(function (s) {
    spec = s;
    render();
  }).catch(function () {
    root.textContent = T.specFail;
  });
})();
