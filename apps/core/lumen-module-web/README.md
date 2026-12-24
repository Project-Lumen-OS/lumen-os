# lumen-module-web

The web page of a Lumen Store module on the LAN: what a phone or a computer opens while the module's Web access row
is on. Used by CEC tools (`cec-tools`, port 8761) and EDID info (`edid-info`, port 8765) of [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules).

- `WebAccess` (plain Java, `lumen-netapi`'s `HttpServer.Handler`): the module's `assets/web` files by plain names only
  (no `..`, no escapes, only html, js, css, svg, txt, webmanifest, json), `POST /api/pair` with the 6-digit code shown on
  the projector (lumen-netapi `Pairing`: a token whose SHA-256 alone is kept, a new code after every pairing, a minute's
  wait after 5 wrong codes), every other `/api/` path only with `Authorization: Bearer <token>`, then the module's own
  `Api`. Every answer carries a Content-Security-Policy (own scripts and calls only, no framing) and `nosniff`,
  `X-Frame-Options`, `Referrer-Policy`. `core()` turns a Lumen Core answer into the page's: 200, 409 (Core refused, its
  reason), 501 (this Core lacks the capability: the page hides the action), 403, 502.
- `android/WebService`: the module's run service (Core binds it while the row is on and the projector is awake): the
  server on the module's port, the line under the row at the code and the address, every client forgotten when the
  row is turned off.
- `android/WebScreen`: the module's short screen for the remote: its status lines, the address, the code and a QR code
  of `http://<address>:<port>/#pair=<code>` (a fragment: the browser never sends it), the credits.
- `share/lumen-pair.js`: the page's half, taken by each module's recipe into `assets/web/js/`: pairs from the QR code's
  fragment or the typed code, keeps the token in that browser, sends it in the header of every `api/` call.

A recipe takes with this module, as file lines, lumen-netapi's `Http`, `HttpServer` and `Pairing`, lumen-control's
`Json` and `LanAddress`. Tests: `test/run.sh` (WebAccessTest, the Android half against android.jar), `test/mutate.sh`
(the auth, path, header, EDID read-only and CEC frame guards of this module and of both modules' `/api/`).
