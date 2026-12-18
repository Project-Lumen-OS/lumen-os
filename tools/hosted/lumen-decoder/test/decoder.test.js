// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen decoder tests (node --test): the upload rules by content (lib/limits.js), the server's limits, headers and
// paths over real HTTP, fuzzing of the parsers and decoders with malformed, truncated, oversized, wrong-type and
// compressed files, and the code guards (no shell, no file written, no dependency).
'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const zlib = require('node:zlib');
const http = require('node:http');
const limits = require('../lib/limits');
const { create, limiter, CSP } = require('../server');

const ROOT = path.join(__dirname, '..');

// a valid two-block EDID: header, a manufacturer, a CTA extension, checksums
function sampleEdid() {
  const b = new Uint8Array(256);
  [0x00, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x00].forEach((v, i) => { b[i] = v; });
  b[8] = 0x1e; b[9] = 0x6d;                 // "GSM"
  b[18] = 1; b[19] = 3; b[126] = 1;         // EDID 1.3, one extension
  b[128] = 0x02; b[129] = 0x03; b[130] = 4;  // CTA-861 rev 3, no data blocks
  for (const off of [0, 128]) {
    let s = 0;
    for (let i = off; i < off + 127; i++) s = (s + b[i]) & 0xff;
    b[off + 127] = (-s) & 0xff;
  }
  return Buffer.from(b);
}

function hex(buf) { return Array.from(buf, (x) => x.toString(16).padStart(2, '0')).join(' '); }

function rng(seed) {
  let s = seed >>> 0;
  return () => { s = (s * 1664525 + 1013904223) >>> 0; return s / 4294967296; };
}

test('EDID: raw and hex text are taken, by content', () => {
  const e = sampleEdid();
  assert.strictEqual(limits.edid(e).length, 256);
  assert.strictEqual(limits.edid(Buffer.from(hex(e))).length, 256);
  assert.strictEqual(limits.edid(Buffer.from('edid-decode (hex):\n\n' + hex(e).replace(/(.{48})/g, '$1\n'))).length, 256);
  assert.strictEqual(limits.edid(Buffer.from(Array.from(e, (x) => '0x' + x.toString(16).padStart(2, '0')).join(', '))).length, 256);
  assert.strictEqual(limits.edid(Buffer.from('00000000: ' + hex(e.subarray(0, 128)) + '\n00000080: ' + hex(e.subarray(128)))).length, 256);
});

test('EDID: wrong, partial and oversized files are refused', () => {
  const e = sampleEdid();
  const codes = (b) => { try { limits.edid(b); return 'taken'; } catch (x) { assert.ok(x instanceof limits.Refused); return x.code; } };
  assert.strictEqual(codes(Buffer.alloc(0)), 'empty');
  assert.strictEqual(codes(e.subarray(0, 200)), 'not_edid');                     // not whole blocks
  assert.strictEqual(codes(e.subarray(0, 64)), 'not_edid');
  assert.strictEqual(codes(Buffer.concat([e, Buffer.alloc(4096)])), 'too_large');   // raw over 4 KiB
  assert.strictEqual(codes(Buffer.from(hex(Buffer.concat([e, Buffer.alloc(4096 - 256 + 128)])))), 'too_large');
  assert.strictEqual(codes(Buffer.alloc(64 * 1024 + 1, 0x20)), 'too_large');      // text over 64 KiB
  const noHeader = Buffer.from(e); noHeader[1] = 0;
  assert.strictEqual(codes(Buffer.from(hex(noHeader))), 'not_edid');
  assert.strictEqual(codes(Buffer.from('hello world')), 'not_hex');
  assert.strictEqual(codes(Buffer.from('00 ff ff ff ff ff ff 0')), 'not_hex');     // half a byte
  assert.strictEqual(codes(Buffer.from([0x00, 0xff, 0x00, 0xd8])), 'not_text');   // binary, not an EDID header
  assert.strictEqual(codes(Buffer.from('00 ff\u0000ff')), 'not_text');
  assert.strictEqual(codes(Buffer.from('../../etc/passwd')), 'not_hex');           // a name is just text here
});

test('EDID and CEC: archives and documents are refused as themselves, never opened (zip bomb)', () => {
  const bomb = zlib.gzipSync(Buffer.alloc(50 * 1024 * 1024));                    // 50 MiB of zeros in ~50 KiB
  const zipHead = Buffer.concat([Buffer.from([0x50, 0x4b, 0x03, 0x04]), zlib.deflateRawSync(Buffer.alloc(10 * 1024 * 1024))]);
  for (const [b, kind] of [[bomb, 'gzip'], [zipHead, 'zip'], [Buffer.from('%PDF-1.7'), 'pdf'],
    [Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a]), 'png'], [Buffer.from([0x7f, 0x45, 0x4c, 0x46, 2]), 'elf'],
    [Buffer.from([0x28, 0xb5, 0x2f, 0xfd, 0]), 'zstd'], [Buffer.from('7z\xbc\xaf\x27\x1c', 'latin1'), '7z']]) {
    assert.strictEqual(limits.container(b), kind);
    for (const fn of [limits.edid, limits.cec]) {
      assert.throws(() => fn(b), (x) => x instanceof limits.Refused && (x.code === 'wrong_type' || x.code === 'too_large'));
    }
  }
});

test('CEC: the inspector\'s line format, and only it', () => {
  const ok = limits.cec(Buffer.from('# a log\nRX 0F 83\nTX 40:84:10:00:04  # comment\n0x4F,0x82,0x10,0x00\n\n// end\n'));
  assert.deepStrictEqual(ok.frames.map((f) => f.bytes), [[0x0f, 0x83], [0x40, 0x84, 0x10, 0x00, 0x04], [0x4f, 0x82, 0x10, 0x00]]);
  assert.deepStrictEqual(ok.frames.map((f) => f.dir), ['RX', 'TX', null]);
  const codes = (s) => { try { limits.cec(Buffer.isBuffer(s) ? s : Buffer.from(s)); return 'taken'; } catch (x) { return x.code; } };
  assert.strictEqual(codes(''), 'empty');
  assert.strictEqual(codes('hello\nworld\n'), 'not_cec');
  assert.strictEqual(codes('RX 0F 83\nfoo\nbar\n'), 'not_cec');                   // more other lines than frames
  assert.strictEqual(codes('RX 0F 83 ' + '00 '.repeat(16)), 'not_cec');           // 18 bytes: not one frame
  assert.strictEqual(codes('RX 0F 83\n' + 'x'.repeat(513)), 'line_too_long');
  assert.strictEqual(codes(Buffer.alloc(1024 * 1024 + 1, 0x30)), 'too_large');
  assert.strictEqual(codes(Buffer.from([0x52, 0x58, 0x20, 0xc3, 0x28])), 'not_text');  // broken UTF-8
  assert.strictEqual(codes('RX 0F 83\u0000\n'), 'not_text');
  assert.strictEqual(codes(sampleEdid()), 'wrong_type');
  assert.strictEqual(codes(('RX 0F 83\n').repeat(20001)), 'too_many_frames');
});

test('fuzz: random and mutated inputs never escape the rules', () => {
  const r = rng(20261215);
  const e = sampleEdid();
  for (let k = 0; k < 3000; k++) {
    let b;
    const pick = r();
    if (pick < 0.3) {
      b = Buffer.alloc(Math.floor(r() * 5000));
      for (let i = 0; i < b.length; i++) b[i] = Math.floor(r() * 256);
    } else if (pick < 0.6) {
      b = Buffer.from(e);
      const flips = 1 + Math.floor(r() * 20);
      for (let i = 0; i < flips; i++) b[Math.floor(r() * b.length)] = Math.floor(r() * 256);
      if (r() < 0.3) b = b.subarray(0, Math.floor(r() * b.length));
    } else if (pick < 0.8) {
      const words = ['RX', 'TX', '0F', '83', '4F', 'zz', '0x', ':', '#', '//', '\u2192', '1', 'ffff', '\t', ' ', '\n'];
      let s = '';
      const n = Math.floor(r() * 400);
      for (let i = 0; i < n; i++) s += words[Math.floor(r() * words.length)] + (r() < 0.5 ? ' ' : '');
      b = Buffer.from(s);
    } else {
      b = Buffer.from(hex(e).split('').map((c) => (r() < 0.02 ? String.fromCharCode(32 + Math.floor(r() * 95)) : c)).join(''));
    }
    for (const fn of [limits.edid, limits.cec]) {
      try {
        const v = fn(b);
        if (fn === limits.edid) {
          assert.ok(v.length >= 128 && v.length <= 4096 && v.length % 128 === 0);
          assert.deepStrictEqual(Array.from(v.subarray(0, 8)), [0, 255, 255, 255, 255, 255, 255, 0]);
        } else {
          assert.ok(v.frames.length >= 1 && v.frames.every((f) => f.bytes.length >= 1 && f.bytes.length <= 16 &&
            f.bytes.every((x) => x >= 0 && x <= 255)));
        }
      } catch (x) {
        assert.ok(x instanceof limits.Refused, 'only a refusal, never a crash: ' + x);
        assert.ok(x.status >= 400 && x.status < 500);
      }
    }
  }
});

test('rate limit: a burst, then the per-minute rate', () => {
  let t = 0;
  const allow = limiter(30, 3, () => t);
  assert.deepStrictEqual([allow('a'), allow('a'), allow('a'), allow('a')], [true, true, true, false]);
  assert.strictEqual(allow('b'), true);
  t += 2000;                                                                         // 30 a minute: one every 2 s
  assert.strictEqual(allow('a'), true);
  assert.strictEqual(allow('a'), false);
});

function request(port, method, url, body, headers = {}) {
  return new Promise((resolve, reject) => {
    const h = Object.assign({}, headers);
    if (body !== undefined && !('Content-Length' in h)) h['Content-Length'] = Buffer.byteLength(body);
    if (h['Content-Length'] === null) delete h['Content-Length'];             // a chunked upload
    const req = http.request({ host: '127.0.0.1', port, method, path: url, headers: h }, (res) => {
      const parts = [];
      res.on('data', (c) => parts.push(c));
      res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, body: Buffer.concat(parts).toString('utf8') }));
    });
    req.on('error', reject);
    if (body !== undefined) req.end(body); else req.end();
  });
}

test('server: pages, paths, types, limits, headers, decoding', async () => {
  const server = create({ log: false, ratePerMin: 6000, rateBurst: 1000 });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  try {
    const index = await request(port, 'GET', '/');
    assert.strictEqual(index.status, 200);
    assert.match(index.body, /EDID and CEC decoder/);
    for (const [k, v] of [['content-security-policy', CSP], ['x-content-type-options', 'nosniff'], ['x-frame-options', 'DENY'],
      ['referrer-policy', 'no-referrer'], ['cache-control', 'no-store']]) assert.strictEqual(index.headers[k], v);
    assert.strictEqual((await request(port, 'GET', '/app.js')).status, 200);
    // path tricks: only the three pages, by exact name; the server's own files never answer
    for (const p of ['/../server.js', '/%2e%2e/server.js', '/public/../server.js', '//etc/passwd', '/index.html',
      '/server.js', '/worker.js', '/lib/limits.js', '/app.js/../server.js', '/app.js%00', '/.env', '/decoders/edid/edid.js',
      '/public/app.js', '/..%2f..%2fetc%2fpasswd', '/%5c..%5cserver.js']) {
      const r = await request(port, 'GET', p);
      assert.strictEqual(r.status, 404, p);
      assert.doesNotMatch(r.body, /require\(|module\.exports|root:/, p);
      assert.strictEqual(r.headers['content-security-policy'], CSP, p);
    }
    assert.strictEqual((await request(port, 'PUT', '/api/edid', 'x', { 'Content-Type': 'text/plain' })).status, 405);
    assert.strictEqual((await request(port, 'POST', '/api/nope', 'x', { 'Content-Type': 'text/plain' })).status, 404);
    assert.strictEqual((await request(port, 'POST', '/api/edid', 'x', { 'Content-Type': 'image/png' })).status, 415);
    assert.strictEqual((await request(port, 'POST', '/api/cec', 'x', { 'Content-Type': 'application/octet-stream' })).status, 415);
    const gz = zlib.gzipSync(Buffer.from(hex(sampleEdid())));
    assert.strictEqual((await request(port, 'POST', '/api/edid', gz, { 'Content-Type': 'text/plain', 'Content-Encoding': 'gzip' })).status, 415);
    assert.strictEqual((await request(port, 'POST', '/api/edid', 'x', { 'Content-Type': 'text/plain', 'Content-Length': '99999999' })).status, 413);
    assert.strictEqual((await request(port, 'POST', '/api/cec', 'RX 0F 83', { 'Content-Type': 'text/plain', 'Transfer-Encoding': 'chunked', 'Content-Length': null })).status, 411);
    assert.strictEqual((await request(port, 'POST', '/api/edid', Buffer.alloc(70000, 0x30), { 'Content-Type': 'text/plain' })).status, 413);
    const edid = await request(port, 'POST', '/api/edid', sampleEdid(), { 'Content-Type': 'application/octet-stream' });
    assert.strictEqual(edid.status, 200, edid.body);
    const ej = JSON.parse(edid.body);
    assert.strictEqual(ej.kind, 'edid');
    assert.deepStrictEqual(ej.checksums, [true, true]);
    assert.match(ej.report, /GSM|Manufacturer/);
    const cec = await request(port, 'POST', '/api/cec', 'RX 0F 83\nRX 40 84 10 00 04\nRX 40 87 00 E0 4C\n', { 'Content-Type': 'text/plain; charset=utf-8' });
    assert.strictEqual(cec.status, 200, cec.body);
    const cj = JSON.parse(cec.body);
    assert.strictEqual(cj.count, 3);
    assert.match(JSON.stringify(cj.frames[1]), /Report Physical Address/);
    const bad = await request(port, 'POST', '/api/cec', 'just some words\n', { 'Content-Type': 'text/plain' });
    assert.strictEqual(bad.status, 422);
    assert.strictEqual(bad.headers['content-security-policy'], CSP);
  } finally {
    await new Promise((r) => server.close(r));
  }
});

test('server: mutated EDIDs and logs decode or are refused, never a 500, never a hang', async () => {
  const server = create({ log: false, ratePerMin: 60000, rateBurst: 10000 });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  const r = rng(7);
  try {
    for (let k = 0; k < 120; k++) {
      const b = Buffer.from(sampleEdid());
      for (let i = 0; i < 1 + Math.floor(r() * 40); i++) b[8 + Math.floor(r() * 248)] = Math.floor(r() * 256);
      if (r() < 0.5) b[126] = Math.floor(r() * 256);                               // a wrong extension count
      if (r() < 0.5) b[130] = Math.floor(r() * 256);                               // a wrong CTA offset
      const res = await request(port, 'POST', '/api/edid', b, { 'Content-Type': 'application/octet-stream' });
      assert.ok(res.status === 200 || res.status === 422, 'EDID ' + res.status + ' ' + res.body.slice(0, 80));
    }
    for (let k = 0; k < 60; k++) {
      let s = '';
      for (let i = 0; i < 1 + Math.floor(r() * 50); i++) {
        const n = 1 + Math.floor(r() * 16);
        s += 'RX ' + Array.from({ length: n }, () => Math.floor(r() * 256).toString(16).padStart(2, '0')).join(' ') + '\n';
      }
      const res = await request(port, 'POST', '/api/cec', s, { 'Content-Type': 'text/plain' });
      assert.ok(res.status === 200 || res.status === 422, 'CEC ' + res.status + ' ' + res.body.slice(0, 80));
    }
  } finally {
    await new Promise((x) => server.close(x));
  }
});

test('server: the rate limit answers 429', async () => {
  const server = create({ log: false, ratePerMin: 1, rateBurst: 2 });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  try {
    const statuses = [];
    for (let k = 0; k < 4; k++) statuses.push((await request(port, 'POST', '/api/cec', 'RX 0F 83', { 'Content-Type': 'text/plain' })).status);
    assert.deepStrictEqual(statuses, [200, 200, 429, 429]);
  } finally {
    await new Promise((x) => server.close(x));
  }
});

test('guards: no shell, no file written, no dependency, no third-party EDID data', () => {
  const own = ['server.js', 'worker.js', 'lib/limits.js', 'public/app.js'].map((f) => fs.readFileSync(path.join(ROOT, f), 'utf8'));
  for (const s of own) {
    assert.doesNotMatch(s, /child_process|execSync|execFile|spawn\(|\.exec\(\s*['"`]|writeFile|appendFile|createWriteStream|mkdir|eval\(|new Function/);
    assert.doesNotMatch(s, /require\(['"](?!node:|\.\/|\.\.\/)/);                   // node's own modules and ours only
  }
  assert.ok(!fs.existsSync(path.join(ROOT, 'package-lock.json')) && !fs.existsSync(path.join(ROOT, 'node_modules')));
  const files = [];
  const walk = (d) => fs.readdirSync(d, { withFileTypes: true }).forEach((e) => (e.isDirectory() ? walk(path.join(d, e.name)) : files.push(e.name)));
  walk(ROOT);
  assert.ok(!files.some((f) => /\.(bin|inf|zip)$/i.test(f)), 'no EDID collection or archive in the service');
  const docker = fs.readFileSync(path.join(ROOT, 'Dockerfile'), 'utf8');
  assert.match(docker, /^USER 10001:10001$/m);
  assert.doesNotMatch(docker, /collection|_ref|samples/);
  const compose = fs.readFileSync(path.join(ROOT, 'compose.yaml'), 'utf8');
  for (const want of [/read_only: true/, /cap_drop:\s*\n\s*- ALL/, /no-new-privileges:true/, /network_mode: "none"/,
    /pids_limit: \d+/, /mem_limit: \d+m/, /cpus: "?0\.\d+"?/, /tmpfs:/, /user: "10001:10001"/]) assert.match(compose, want);
  assert.doesNotMatch(compose, /seccomp[:=]unconfined|privileged: true|cap_add/);
});
