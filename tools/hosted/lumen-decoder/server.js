// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen decoder (tools/hosted/lumen-decoder, README.md): a public page where anyone decodes an EDID or a CEC log
// without a projector, with Avalones' decoders (HDMI Edid Center, HDMI-CEC Inspector). Node's own http
// only, no dependency, no shell, no file written: an upload lives in memory for its one request (read with hard
// limits, checked by content in lib/limits.js, decoded in a fresh worker with its own heap and time limit) and is gone
// with the answer. Behind nginx on a unix socket in a container without network, privileges or a writable root.
'use strict';

const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { Worker } = require('node:worker_threads');
const limits = require('./lib/limits');

const CSP = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; " +
  "form-action 'none'; frame-ancestors 'none'; base-uri 'none'";
const HEADERS = Object.freeze({
  'Content-Security-Policy': CSP,
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'no-referrer',
  'Cross-Origin-Opener-Policy': 'same-origin',
  'Cross-Origin-Resource-Policy': 'same-origin',
  'Permissions-Policy': 'camera=(), microphone=(), geolocation=(), usb=(), serial=(), hid=()',
  'Cache-Control': 'no-store',
});
const CONFIG = Object.freeze({
  workerMs: 3000,           // a decode longer than this is stopped (a malformed file that loops)
  workerHeapMb: 64,
  workers: 4,               // decodes at once; more wait for none: 503
  ratePerMin: 30,           // uploads per client a minute (nginx limits first, this is the second line)
  rateBurst: 10,
  maxBody: limits.LIMITS.cecText,
});

// the page: three files read once at start, served by exact name; no path ever reaches the file system
const PUBLIC = path.join(__dirname, 'public');
const PAGES = new Map([
  ['/', ['index.html', 'text/html; charset=utf-8']],
  ['/app.js', ['app.js', 'text/javascript; charset=utf-8']],
  ['/style.css', ['style.css', 'text/css; charset=utf-8']],
].map(([url, [file, type]]) => [url, { body: fs.readFileSync(path.join(PUBLIC, file)), type }]));

function send(res, status, type, body) {
  if (res.headersSent) return;
  res.writeHead(status, Object.assign({ 'Content-Type': type, 'Content-Length': Buffer.byteLength(body) }, HEADERS));
  res.end(body);
}

function json(res, status, obj) { send(res, status, 'application/json; charset=utf-8', JSON.stringify(obj)); }

function refuse(res, status, code, message) { json(res, status, { error: { code, message } }); }

// per-client token bucket; the client is nginx's X-Real-IP on the unix socket, the peer on TCP (tests)
function limiter(perMin, burst, now = () => Date.now()) {
  const buckets = new Map();
  return (key) => {
    const t = now();
    let b = buckets.get(key);
    if (!b) { b = { tokens: burst, at: t }; buckets.set(key, b); }
    b.tokens = Math.min(burst, b.tokens + ((t - b.at) * perMin) / 60000);
    b.at = t;
    if (buckets.size > 10000) for (const [k, v] of buckets) if (v.tokens >= burst) buckets.delete(k);
    if (b.tokens < 1) return false;
    b.tokens -= 1;
    return true;
  };
}

// the body, at most max bytes: a declared length over it is refused before a byte is read, a stream that grows past it
// is cut; anything but an identity body is refused (a compressed upload is never inflated)
function body(req, max) {
  return new Promise((resolve, reject) => {
    const enc = (req.headers['content-encoding'] || 'identity').toLowerCase();
    if (enc !== 'identity') return reject(new limits.Refused(415, 'encoded', 'send the file itself, not compressed'));
    const declared = req.headers['content-length'];
    if (declared === undefined) return reject(new limits.Refused(411, 'length_required', 'Content-Length is required'));
    if (!/^\d{1,9}$/.test(declared) || Number(declared) > max) return reject(new limits.Refused(413, 'too_large', 'the upload is too large'));
    const parts = [];
    let size = 0;
    req.on('data', (c) => {
      size += c.length;
      if (size > max) { req.destroy(); reject(new limits.Refused(413, 'too_large', 'the upload is too large')); return; }
      parts.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(parts, size)));
    req.on('error', () => reject(new limits.Refused(400, 'bad_request', 'the upload broke off')));
  });
}

function decode(job, cfg) {
  return new Promise((resolve) => {
    const w = new Worker(path.join(__dirname, 'worker.js'), {
      workerData: job,
      resourceLimits: { maxOldGenerationSizeMb: cfg.workerHeapMb, maxYoungGenerationSizeMb: 16, stackSizeMb: 4 },
      env: {},                 // nothing of the server's environment
      stdout: true,
      stderr: true,
    });
    let done = false;
    const finish = (r) => { if (!done) { done = true; clearTimeout(timer); w.terminate(); resolve(r); } };
    const timer = setTimeout(() => finish({ ok: false, error: 'the decoder took too long on this file' }), cfg.workerMs);
    w.on('message', finish);
    w.on('error', () => finish({ ok: false, error: 'the decoder could not read this file' }));
    w.on('exit', () => finish({ ok: false, error: 'the decoder stopped on this file' }));
  });
}

function create(options = {}) {
  const cfg = Object.assign({}, CONFIG, options);
  const allow = limiter(cfg.ratePerMin, cfg.rateBurst, cfg.now);
  let busy = 0;
  const server = http.createServer({ maxHeaderSize: 8192, requestTimeout: 15000, headersTimeout: 10000 }, async (req, res) => {
    const started = Date.now();
    res.on('finish', () => {
      if (cfg.log !== false) console.log(`${req.method} ${req.url.split('?')[0].slice(0, 40)} ${res.statusCode} ${Date.now() - started}ms`);
    });
    try {
      const url = req.url.split('?')[0];
      if (req.method === 'GET' || req.method === 'HEAD') {
        const page = PAGES.get(url);
        if (!page) return refuse(res, 404, 'not_found', 'no such page');
        return send(res, 200, page.type, page.body);
      }
      if (url !== '/api/edid' && url !== '/api/cec') return refuse(res, 404, 'not_found', 'no such path');
      if (req.method !== 'POST') return refuse(res, 405, 'method_not_allowed', 'POST the file');
      const type = (req.headers['content-type'] || '').split(';')[0].trim().toLowerCase();
      const types = url === '/api/edid' ? ['application/octet-stream', 'text/plain'] : ['text/plain'];
      if (!types.includes(type)) return refuse(res, 415, 'wrong_type', 'Content-Type ' + types.join(' or '));
      const client = (server.unixSocket && req.headers['x-real-ip']) || req.socket.remoteAddress || '-';
      if (!allow(client)) return refuse(res, 429, 'too_many_requests', 'wait a minute');
      const buf = await body(req, url === '/api/edid' ? limits.LIMITS.edidText : cfg.maxBody);
      const job = url === '/api/edid' ? { kind: 'edid', bytes: Array.from(limits.edid(buf)) } : Object.assign({ kind: 'cec' }, limits.cec(buf));
      if (busy >= cfg.workers) return refuse(res, 503, 'busy', 'try again in a moment');
      busy++;
      let r;
      try {
        r = await decode(job, cfg);
      } finally {
        busy--;
      }
      if (!r.ok) return refuse(res, 422, 'undecodable', r.error);
      if (job.skipped) r.result.skipped = job.skipped;
      return json(res, 200, r.result);
    } catch (e) {
      if (!req.complete) {                     // refused before the body was read: drop it, answer, close
        res.setHeader('Connection', 'close');
        req.resume();
      }
      if (e instanceof limits.Refused) return refuse(res, e.status, e.code, e.message);
      return refuse(res, 500, 'error', 'something went wrong');
    }
  });
  server.on('clientError', (err, socket) => {
    if (socket.writable) socket.end('HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n');
  });
  return server;
}

module.exports = { create, limiter, CSP, HEADERS, CONFIG };

if (require.main === module) {
  // LISTEN: a unix socket path (the container, nginx in front) or HOST:PORT (a test on a workstation)
  const listen = process.env.LISTEN || '/run/decoder/decoder.sock';
  const server = create();
  if (listen.startsWith('/')) {
    try { fs.unlinkSync(listen); } catch (e) { /* none yet */ }
    server.unixSocket = true;
    server.listen(listen, () => {
      fs.chmodSync(listen, 0o660);              // the socket folder's group (nginx's) may connect, nobody else
      console.log('lumen-decoder on ' + listen);
    });
  } else {
    const i = listen.lastIndexOf(':');
    server.listen(Number(listen.slice(i + 1)), listen.slice(0, i), () => console.log('lumen-decoder on ' + listen));
  }
  const stop = () => server.close(() => process.exit(0));
  process.on('SIGTERM', stop);
  process.on('SIGINT', stop);
}
