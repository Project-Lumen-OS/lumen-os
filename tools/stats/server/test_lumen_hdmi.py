#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host test of lumen_hdmi.py (the HDMI report upload end): python3 tools/stats/server/test_lumen_hdmi.py
The report checked whole (exactly the projector's keys, each of its type and range; any other key refuses it), the
EDID sizes (128 to 512 bytes, whole blocks, the header), the CEC caps, the gzip and size caps, the limits, the store
(an LH- code, the token kept as its SHA-256 only, no address), the status only to the chat that owns the token, the
ssh commands, and the HTTP route through lumen_stats.make_handler and the bot's Unix socket with real servers."""
import copy
import gzip
import io
import json
import os
import shutil
import socket
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from contextlib import redirect_stdout
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lumen_hdmi as lh  # noqa: E402
import lumen_stats as ls  # noqa: E402

NOW = 1_795_688_647.0


def edid(blocks=2, seed=0):
    return "00ffffffffffff00" + "".join("%02x" % ((seed + k) & 0xFF) for k in range(8, blocks * 128))


def report(**kw):
    r = {"v": 1, "model": "g0111", "lumen": "x50-1.0.10-beta40", "stock": "v1.2.64", "unit": "0a1f",
         "edid": [{"port": 1, "name": "edid20_1.bin", "hex": edid(2)}, {"port": 2, "name": "edid14_2.bin", "hex": edid(1, 5)}],
         "cec": {"timed": True,
                 "devices": [{"logical": 4, "physical": 0x1000, "port": 1, "type": 4, "vendor": 0x00A0DE, "power": 0,
                              "name": "PlayStation 5"}],
                 "messages": [{"t": int(NOW * 1000) - 60000, "d": "H", "f": "port=1 connected=true"},
                              {"t": int(NOW * 1000), "d": "R", "f": "4F:82:10:00"}]},
         "note": "HDMI 2 drops to 1080p\nafter standby"}
    r.update(kw)
    return r


def body(r):
    return gzip.compress(json.dumps(r, separators=(",", ":")).encode())


def headers(n, **kw):
    h = {"Content-Type": "application/json", "Content-Encoding": "gzip", "Content-Length": str(n)}
    for k, v in kw.items():
        k = k.replace("_", "-")
        if v is None:
            h.pop(k, None)
        else:
            h[k] = v
    return h


class T(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.root = os.path.join(self.tmp, "hdmi")
        self.h = lh.HdmiReports(self.root, b"salt-for-tests")
        self.n = 0

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def post(self, data, addr=None, now=NOW, **kw):
        if addr is None:
            self.n += 1
            addr = "198.51.100.%d" % self.n
        return self.h.handle(headers(len(data), **kw), io.BytesIO(data), addr, now)

    def refused(self, r, why=None):
        code, b, _ = self.post(body(r))
        self.assertEqual(400, code, (why, b))
        return b["error"]

    def test_caps_are_the_projectors(self):
        # apps/core/lumen-hdmi-report: Upload.MAX_GZIP/MAX_JSON, HdmiReport.KEYS and its caps
        self.assertEqual((32 * 1024, 96 * 1024), (lh.MAX_GZIP, lh.MAX_JSON))
        self.assertEqual(("v", "model", "lumen", "stock", "unit", "edid", "cec", "note"), lh.KEYS)
        self.assertEqual((128, 512, 16, 16, 300, 1000, 40),
                         (lh.EDID_MIN, lh.EDID_MAX, lh.MAX_EDIDS, lh.MAX_DEVICES, lh.MAX_MESSAGES, lh.MAX_NOTE, lh.MAX_TEXT))
        self.assertEqual((4, 10, 500, 90), (lh.RATE_HOUR, lh.RATE_DAY, lh.GLOBAL_DAY, lh.KEEP_DAYS))

    def test_stored_with_code_and_token(self):
        code, b, _ = self.post(body(report()))
        self.assertEqual(201, code, b)
        self.assertRegex(b["code"], r"^LH-[0-9A-HJKMNP-TV-Z]{6}$")
        self.assertRegex(b["token"], r"^[A-Za-z0-9_-]{32}$")
        self.assertEqual("https://t.me/Lumen_OS_Bot?start=h_" + b["token"], b["link"])
        p = self.h.store.find(b["code"])
        with open(p) as f:
            text = f.read()
        s = json.loads(text)
        self.assertEqual(report(), s["report"])
        self.assertEqual(lh.token_hash(b["token"]), s["meta"]["token_sha256"])
        self.assertNotIn(b["token"], text)                      # the token itself is never stored
        self.assertNotIn("198.51.100", text)                    # nor the address
        self.assertEqual({"code", "received", "received_ts", "expires", "token_sha256", "chat", "seen"}, set(s["meta"]))
        self.assertEqual(0o600, os.stat(p).st_mode & 0o777)

    def test_only_the_listed_keys(self):
        for extra in ("serial", "device", "ip", "mac", "install", "logs"):
            self.refused(dict(report(), **{extra: "x"}), extra)
        r = report()
        r["edid"][0]["serial"] = "x"
        self.refused(r, "a key in an EDID")
        r = report()
        r["cec"]["devices"][0]["osd"] = "x"
        self.refused(r, "a key in a device")
        r = report()
        r["cec"]["messages"][0]["raw"] = "x"
        self.refused(r, "a key in a message")
        r = report()
        r["cec"]["log"] = "x"
        self.refused(r, "a key in cec")
        r = report()
        del r["note"]
        self.refused(r, "a key missing")
        r = {k: report()[k] for k in reversed(lh.KEYS)}
        self.refused(r, "the keys in another order")

    def test_types_and_ranges(self):
        bad = [("v", 2), ("v", True), ("model", "G0111"), ("model", "x" * 33), ("lumen", "1.0 beta"), ("stock", "v1;rm"),
               ("unit", "0A1F"), ("unit", "0a1f0"), ("unit", 1234), ("note", "x" * 1001), ("note", "a\x1b[2J"),
               ("note", 5), ("edid", "00ff"), ("cec", [])]
        for k, v in bad:
            self.refused(report(**{k: v}), k)
        for path, v in [(("edid", 0, "port"), 16), (("edid", 0, "port"), -1), (("edid", 0, "port"), "1"),
                        (("edid", 0, "name"), "../x"), (("edid", 0, "name"), ""),
                        (("cec", "devices", 0, "logical"), 16), (("cec", "devices", 0, "physical"), 0x10000),
                        (("cec", "devices", 0, "vendor"), 0x1000000), (("cec", "devices", 0, "power"), True),
                        (("cec", "devices", 0, "name"), "x" * 41), (("cec", "devices", 0, "name"), "a\nb"),
                        (("cec", "messages", 0, "d"), "X"), (("cec", "messages", 1, "d"), "X"),
                        (("cec", "messages", 1, "f"), "4F:82:10:00:" * 5 + "00"),
                        (("cec", "messages", 1, "f"), "hello"), (("cec", "messages", 0, "f"), "port=1 connected=yes"),
                        (("cec", "messages", 1, "t"), 0), (("cec", "messages", 1, "t"), 1.5), (("cec", "timed"), 1)]:
            r = report()
            o = r
            for p in path[:-1]:
                o = o[p]
            o[path[-1]] = v
            self.refused(r, path)
        r = report()
        r["cec"]["timed"] = False
        self.refused(r, "a time in an untimed report")
        for m in r["cec"]["messages"]:
            m["t"] = 0
        self.assertEqual(201, self.post(body(r))[0])
        self.assertEqual("empty", self.refused(report(edid=[], cec={"timed": False, "devices": [], "messages": []})))

    def test_edid_sizes(self):
        for blocks in (1, 2, 3, 4):
            r = report(edid=[{"port": 0, "name": "e.bin", "hex": edid(blocks)}])
            self.assertEqual(201, self.post(body(r))[0], blocks)
        for h, why in [(edid(1)[:-2], "127 bytes"), (edid(1) + "00", "129 bytes"), (edid(5), "640 bytes"),
                       ("11" + edid(1)[2:], "no header"), (edid(1).upper(), "upper case"), ("0" + edid(1)[1:-1], "odd"),
                       (edid(1)[:16] + edid(1)[16:].upper(), "upper case after the header")]:
            self.refused(report(edid=[{"port": 0, "name": "e.bin", "hex": h}]), why)
        self.refused(report(edid=[{"port": 0, "name": "e%d.bin" % k, "hex": edid(1)} for k in range(17)]), "17 EDIDs")

    def test_cec_caps(self):
        msgs = [{"t": 1, "d": "R", "f": "40:04"}] * 301
        self.refused(report(cec={"timed": True, "devices": [], "messages": msgs}), "301 messages")
        dev = report()["cec"]["devices"][0]
        self.refused(report(cec={"timed": True, "devices": [dev] * 17, "messages": []}), "17 devices")
        self.assertEqual(201, self.post(body(report(cec={"timed": True, "devices": [dev] * 16, "messages": msgs[:300]})))[0])

    def test_body_caps(self):
        self.assertEqual(415, self.post(json.dumps(report()).encode(), Content_Encoding=None)[0])
        self.assertEqual(415, self.post(body(report()), Content_Encoding="br")[0])
        self.assertEqual(415, self.post(body(report()), Content_Type="application/zip")[0])
        self.assertEqual(415, self.post(b"\x1f\x8b not gzip at all")[0])
        self.assertEqual(415, self.post(gzip.compress(b"{not json"))[0])
        self.assertEqual(415, self.post(body(report()) + body(report()))[0])            # two streams
        self.assertEqual(415, self.post(body(report())[:-6])[0])                       # cut short
        self.assertEqual(411, self.h.handle({"Content-Type": "application/json", "Content-Encoding": "gzip"},
                                            io.BytesIO(b""), "198.51.100.200", NOW)[0])
        self.assertEqual(400, self.post(b"", Content_Length="0")[0])
        self.assertEqual(413, self.post(b"x", Content_Length=str(lh.MAX_GZIP + 1))[0])
        bomb = gzip.compress(b"{" + b" " * (lh.MAX_JSON + 10) + b"}")                  # small packed, too big unpacked
        self.assertLess(len(bomb), lh.MAX_GZIP)
        self.assertEqual(413, self.post(bomb)[0])
        self.assertEqual(400, self.h.handle(headers(100), io.BytesIO(b"short"), "198.51.100.201", NOW)[0])
        self.assertEqual([], self.h.store.paths())

    def test_limits(self):
        for k in range(lh.RATE_HOUR):
            self.assertEqual(201, self.post(body(report()), addr="203.0.113.1", now=NOW + k)[0])
        code, _, extra = self.post(body(report()), addr="203.0.113.1", now=NOW + 10)
        self.assertEqual(429, code)
        self.assertGreater(int(extra["Retry-After"]), 0)
        for k in range(lh.RATE_HOUR):
            self.post(body(report()), addr="2001:db8:1:2::%x" % (k + 1), now=NOW + k)
        self.assertEqual(429, self.post(body(report()), addr="2001:db8:1:2::ff", now=NOW + 9)[0])   # one /64
        t = NOW
        for k in range(lh.RATE_DAY - lh.RATE_HOUR):
            t += 3601
            self.assertEqual(201, self.post(body(report()), addr="203.0.113.1", now=t)[0], k)
        self.assertEqual(429, self.post(body(report()), addr="203.0.113.1", now=t + 3601)[0])
        lim = lh.Limits()
        for k in range(lh.GLOBAL_DAY):
            self.assertEqual(0, lim.check("2001:db8:a:%x::1" % k, NOW))
        self.assertGreater(lim.check("2001:db8:b::9", NOW), 0)

    def test_status_only_to_the_owner(self):
        _, b, _ = self.post(body(report()))
        st = self.h.store
        self.assertIsNone(st.status_of(b["token"], ""))                                # no chat binds nothing
        self.assertIsNone(st.status_of(b["code"], "chat1"))                            # the code alone tells nothing
        self.assertIsNone(st.status_of("A" * 32, "chat1"))
        got = st.status_of(b["token"], "chat1")
        self.assertEqual({"code": b["code"], "received": int(NOW), "state": "received"}, got)
        self.assertIsNone(st.status_of(b["token"], "chat2"))                           # bound to the first chat
        self.assertEqual(got, st.status_of(b["token"], "chat1"))
        with open(st.find(b["code"])) as f:
            meta = json.load(f)["meta"]
        self.assertEqual(st.chat_mark("chat1"), meta["chat"])
        self.assertNotIn("chat1", json.dumps(meta))
        with redirect_stdout(io.StringIO()):
            self.assertEqual(0, lh.cli(["seen", b["code"]], self.root, b"salt-for-tests"))
        self.assertEqual("seen", st.status_of(b["token"], "chat1")["state"])
        self.assertIsNone(st.status_of(b["token"], "bad chat!"))

    def test_retention_and_cap(self):
        _, old, _ = self.post(body(report()), now=NOW - (lh.KEEP_DAYS + 1) * 86400)
        _, new, _ = self.post(body(report()), now=NOW)
        self.assertEqual(1, self.h.store.prune(NOW))
        self.assertIsNone(self.h.store.find(old["code"]))
        self.assertIsNotNone(self.h.store.find(new["code"]))
        cap = lh.STORE_MAX_BYTES
        try:
            lh.STORE_MAX_BYTES = self.h.store.total_bytes() + 1000
            _, b2, _ = self.post(body(report()), now=NOW + 1)
            self.assertIsNone(self.h.store.find(new["code"]))                         # the oldest made room
            self.assertIsNotNone(self.h.store.find(b2["code"]))
            lh.STORE_MAX_BYTES = 10
            self.assertEqual(507, self.post(body(report()), now=NOW + 2)[0])
        finally:
            lh.STORE_MAX_BYTES = cap

    def test_ssh_commands(self):
        _, b, _ = self.post(body(report()))
        out = io.StringIO()
        with redirect_stdout(out):
            self.assertEqual(0, lh.cli(["list"], self.root))
        self.assertIn(b["code"], out.getvalue())
        out = io.StringIO()
        with redirect_stdout(out):
            self.assertEqual(0, lh.cli(["show", b["code"].lower()], self.root))
        shown = json.loads(out.getvalue())
        self.assertEqual(report(), shown["report"])
        self.assertNotIn("token_sha256", shown["meta"])
        bout = io.BytesIO()

        class Out:
            buffer = bout
        real = sys.stdout
        sys.stdout = Out()
        try:
            self.assertEqual(0, lh.cli(["edid", b["code"], "1"], self.root))
        finally:
            sys.stdout = real
        self.assertEqual(bytes.fromhex(edid(2)), bout.getvalue())
        with redirect_stdout(io.StringIO()):
            self.assertEqual(0, lh.cli(["rm", b["code"]], self.root))
        self.assertIsNone(self.h.store.find(b["code"]))
        self.assertIsNone(self.h.store.find("LR-UZ4GX2"))                              # a problem report code is no LH

    def test_http_route_and_socket(self):
        st = ls.Store(os.path.join(self.tmp, "stats.db"), b"salt")
        srv = ThreadingHTTPServer(("127.0.0.1", 0), ls.make_handler(st, ls.RateLimit(), ls.Geo(""), None, self.h))
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        place = tempfile.mkdtemp(prefix="hdmi.", dir="/tmp")      # the path of a socket has at most 107 bytes
        self.addCleanup(shutil.rmtree, place)
        sock = os.path.join(place, "s")
        us = lh.serve_status(sock, self.h.store)
        try:
            url = "http://127.0.0.1:%d/lumen/v1/hdmi" % srv.server_address[1]
            req = urllib.request.Request(url, data=body(report()), method="POST",
                                         headers={"Content-Type": "application/json", "Content-Encoding": "gzip"})
            with urllib.request.urlopen(req, timeout=10) as r:
                self.assertEqual(201, r.status)
                self.assertEqual("no-store", r.headers["Cache-Control"])
                b = json.loads(r.read())
            bad = urllib.request.Request(url, data=body(dict(report(), serial="XG0111ABCDEF")), method="POST",
                                         headers={"Content-Type": "application/json", "Content-Encoding": "gzip"})
            with self.assertRaises(urllib.error.HTTPError) as e:
                urllib.request.urlopen(bad, timeout=10)
            self.assertEqual(400, e.exception.code)
            e.exception.close()
            with self.assertRaises(urllib.error.HTTPError) as e:
                urllib.request.urlopen(url, timeout=10)                               # no read path over HTTP
            self.assertEqual(404, e.exception.code)
            e.exception.close()

            def ask(path):
                s = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
                s.settimeout(5)
                s.connect(sock)
                s.sendall(("GET %s HTTP/1.0\r\nHost: stats\r\n\r\n" % path).encode())
                data = b""
                while True:
                    c = s.recv(4096)
                    if not c:
                        break
                    data += c
                s.close()
                head, _, rest = data.partition(b"\r\n\r\n")
                return int(head.split()[1]), rest
            self.assertEqual(0o660, os.stat(sock).st_mode & 0o777)
            self.assertEqual(404, ask("/hdmi/%s?chat=7" % b["code"])[0])
            code, rest = ask("/hdmi/%s?chat=7" % b["token"])
            self.assertEqual(200, code)
            self.assertEqual(b["code"], json.loads(rest)["code"])
            self.assertEqual(404, ask("/hdmi/%s?chat=8" % b["token"])[0])
            self.assertEqual(404, ask("/hdmi/%s" % b["token"])[0])
        finally:
            srv.shutdown()
            srv.server_close()
            us.shutdown()
            us.server_close()

    def test_mutation_of_a_copy_never_changes_the_check(self):
        r = report()
        c = copy.deepcopy(r)
        self.assertIs(r, lh.check(r))
        self.assertEqual(c, r)


if __name__ == "__main__":
    unittest.main()
