#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Lumen OS HDMI reports: the upload end of "Send EDID and CEC logs for analysis" (the CEC tools and EDID info modules,
apps/core/lumen-hdmi-report on the projector), served by lumen_stats.py on the same port, behind the same nginx.

    POST /lumen/v1/hdmi   body = the report as JSON (HdmiReport.json on the projector), gzip: Content-Type
                          application/json, Content-Encoding gzip, at most MAX_GZIP bytes, at most MAX_JSON unpacked.
                          Exactly the keys of KEYS (and of EDID_KEYS, CEC_KEYS, DEVICE_KEYS, MESSAGE_KEYS inside), each
                          of its type and range: a report with any other key or value is refused whole. No header names
                          the projector (no install id, no serial); the unit is 16 bits of a slow hash of the serial.
        201 {"code":"LH-XXXXXX","token":"<32 url-safe>","link":"https://t.me/<bot>?start=h_<token>","expires":"<UTC>"}
        400 not a report (a key, a type or a range), 411 no length, 413 too big, 415 not gzip JSON, 429 too many
        (Retry-After), 507 store full
    The code names the report for us and for the user; the token is a secret that only this answer carries (the store
    keeps its SHA-256). The Telegram bot tells the status only to the chat that brings the token first (status_of):
    the guessable code alone tells nobody anything.

There is no way to read HDMI reports over HTTP. Over ssh only:
    lumen_hdmi.py list [DAYS]        newest first: code, received (UTC), model, Lumen version, EDIDs, CEC messages
    lumen_hdmi.py show CODE          the report as stored (JSON)
    lumen_hdmi.py edid CODE N        the N-th EDID (from 1) as binary on stdout
    lumen_hdmi.py seen CODE          marks it looked at (the status the bot tells becomes "looked at")
    lumen_hdmi.py rm CODE            deletes it
    lumen_hdmi.py prune              retention and size cap now (the server also prunes every hour)
    lumen_hdmi.py status TOKEN CHAT  what the bot may tell CHAT: the first chat that asks binds the token
The bot asks the same over a local Unix socket (lumen_stats.py --hdmi-socket PATH, serve_status): GET
/hdmi/<token>?chat=<chat id> -> 200 {code, received, state} or 404; never on the network.
Stored under the state directory (hdmi/YYYYMMDD/<code>.json): the checked report, the received time, the SHA-256 of the
token and, once the bot asked, the HMAC of the chat that owns it. No address, no install id. Limits per sender
RATE_HOUR an hour and RATE_DAY a day, GLOBAL_DAY a day in all; kept KEEP_DAYS days and at most STORE_MAX_BYTES, oldest
first.
"""
import datetime
import hashlib
import hmac
import json
import os
import re
import secrets
import shutil
import sys
import threading
import time
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lumen_reports  # noqa: E402

MAX_GZIP = 32 * 1024            # apps/core/lumen-hdmi-report Upload.MAX_GZIP
MAX_JSON = 96 * 1024            # Upload.MAX_JSON
KEEP_DAYS = 90
STORE_MAX_BYTES = 512 * 1024 ** 2
DISK_FLOOR = 3 * 1024 ** 3
RATE_HOUR, RATE_DAY = 4, 10
GLOBAL_DAY = 500
CHUNK = 64 * 1024
BOT_LINK = "https://t.me/Lumen_OS_Bot?start=h_"
# the report (apps/core/lumen-hdmi-report HdmiReport: KEYS and the lists inside, in this order)
VERSION = 1
KEYS = ("v", "model", "lumen", "stock", "unit", "edid", "cec", "note")
EDID_KEYS = ("port", "name", "hex")
CEC_KEYS = ("timed", "devices", "messages")
DEVICE_KEYS = ("logical", "physical", "port", "type", "vendor", "power", "name")
MESSAGE_KEYS = ("t", "d", "f")
EDID_BLOCK, EDID_MIN, EDID_MAX, MAX_EDIDS = 128, 128, 512, 16
MAX_DEVICES, MAX_MESSAGES, MAX_NOTE, MAX_TEXT = 16, 300, 1000, 40
EDID_HEADER = "00ffffffffffff00"
MODEL_RE = re.compile(r"^[a-z0-9_]{1,32}$")
VERSION_RE = re.compile(r"^[0-9A-Za-z._+\-]{1,40}$")
UNIT_RE = lumen_reports.UNIT_RE
EDID_NAME_RE = re.compile(r"^[A-Za-z0-9._\-]{1,%d}$" % MAX_TEXT)
HEX_RE = re.compile(r"^(?:[0-9a-f]{2})+$")
FRAME_RE = re.compile(r"^[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){0,15}$")
FIVE_VOLT_RE = re.compile(r"^port=[0-9]{1,2} connected=(?:true|false)$")
CODE_ALPHABET = lumen_reports.CODE_ALPHABET
CODE_RE = re.compile(r"^LH-[0-9A-HJKMNP-TV-Z]{6}$")
TOKEN_RE = re.compile(r"^[A-Za-z0-9_\-]{32}$")
CHAT_RE = re.compile(r"^[0-9A-Za-z_\-:]{1,64}$")
DEVICE_RANGES = {"logical": (0, 15), "physical": (-1, 0xFFFF), "port": (-1, 15), "type": (-1, 255),
                 "vendor": (-1, 0xFFFFFF), "power": (-1, 255)}
HOUR, DAY = 3600, 86400


class Bad(ValueError):
    """Not a report: the reason (a key path and what is wrong with it)."""


def utc(t):
    return lumen_reports.utc(t)


def new_code():
    return "LH-" + "".join(secrets.choice(CODE_ALPHABET) for _ in range(6))


def token_hash(token):
    return hashlib.sha256(b"lumen-hdmi-token:" + token.encode("ascii")).hexdigest()


def _int(v, lo, hi, where):
    # bool is an int in Python: JSON true is not a number of the report
    if isinstance(v, bool) or not isinstance(v, int) or not lo <= v <= hi:
        raise Bad(where)
    return v


def _text(v, where, rx=None, cap=MAX_TEXT, empty=True, newline=False):
    if not isinstance(v, str) or len(v) > cap or (not v and not empty):
        raise Bad(where)
    if rx is not None and v and not rx.match(v):
        raise Bad(where)
    for c in v:
        if (ord(c) < 0x20 and not (newline and c == "\n")) or c == "\x7f":
            raise Bad(where + " control character")
    return v


def _keys(obj, keys, where):
    if not isinstance(obj, dict) or tuple(obj.keys()) != keys:
        raise Bad(where + " keys")
    return obj


def check(report):
    """The report when every key and value is the projector's (HdmiReport), else Bad: nothing else is ever kept."""
    _keys(report, KEYS, "report")
    if report["v"] != VERSION or isinstance(report["v"], bool):
        raise Bad("v")
    _text(report["model"], "model", MODEL_RE, 32)
    _text(report["lumen"], "lumen", VERSION_RE)
    _text(report["stock"], "stock", VERSION_RE)
    _text(report["unit"], "unit", UNIT_RE, 4)
    edid = report["edid"]
    if not isinstance(edid, list) or len(edid) > MAX_EDIDS:
        raise Bad("edid")
    for k, e in enumerate(edid):
        w = "edid[%d]" % k
        _keys(e, EDID_KEYS, w)
        _int(e["port"], 0, 15, w + ".port")
        _text(e["name"], w + ".name", EDID_NAME_RE, empty=False)
        h = e["hex"]
        if not isinstance(h, str) or not HEX_RE.match(h):
            raise Bad(w + ".hex")
        n = len(h) // 2
        if n < EDID_MIN or n > EDID_MAX or n % EDID_BLOCK or not h.startswith(EDID_HEADER):
            raise Bad(w + ".hex size %d" % n)
    cec = _keys(report["cec"], CEC_KEYS, "cec")
    if not isinstance(cec["timed"], bool):
        raise Bad("cec.timed")
    devices, messages = cec["devices"], cec["messages"]
    if not isinstance(devices, list) or len(devices) > MAX_DEVICES:
        raise Bad("cec.devices")
    for k, d in enumerate(devices):
        w = "cec.devices[%d]" % k
        _keys(d, DEVICE_KEYS, w)
        for f, (lo, hi) in DEVICE_RANGES.items():
            _int(d[f], lo, hi, w + "." + f)
        _text(d["name"], w + ".name")
    if not isinstance(messages, list) or len(messages) > MAX_MESSAGES:
        raise Bad("cec.messages")
    for k, m in enumerate(messages):
        w = "cec.messages[%d]" % k
        _keys(m, MESSAGE_KEYS, w)
        _int(m["t"], 0 if not cec["timed"] else 1, 0 if not cec["timed"] else 2 ** 53, w + ".t")
        if m["d"] not in ("R", "S", "H"):
            raise Bad(w + ".d")
        f = m["f"]
        if not isinstance(f, str) or not (FIVE_VOLT_RE if m["d"] == "H" else FRAME_RE).match(f):
            raise Bad(w + ".f")
    _text(report["note"], "note", cap=MAX_NOTE, newline=True)
    if not edid and not devices and not messages:
        raise Bad("empty")
    return report


def unpack(body):
    """The JSON of a gzip body, at most MAX_JSON bytes unpacked (a packed bomb stops there), else Bad."""
    z = zlib.decompressobj(16 + zlib.MAX_WBITS)
    try:
        raw = z.decompress(body, MAX_JSON + 1)
    except zlib.error:
        raise Bad("not gzip")
    if len(raw) > MAX_JSON or z.unconsumed_tail:
        raise Bad("too big")
    if not z.eof or z.unused_data:
        raise Bad("not one gzip stream")
    try:
        return json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        raise Bad("not JSON")


class Limits:
    """Sliding counts in memory: per sender an hour and a day, all HDMI reports a day."""

    def __init__(self):
        self.lock = threading.Lock()
        self.addr = {}
        self.total = []

    def check(self, addr, now):
        """0 when allowed (and counted), else the seconds to wait."""
        with self.lock:
            if len(self.addr) > 50000:
                self.addr = {a: v for a, v in self.addr.items() if any(now - t < DAY for t in v)}
            a = [t for t in self.addr.get(addr, []) if now - t < DAY]
            self.total = [t for t in self.total if now - t < DAY]
            hour = [t for t in a if now - t < HOUR]
            if len(hour) >= RATE_HOUR:
                return int(HOUR - (now - min(hour))) + 1
            for times, lim in ((a, RATE_DAY), (self.total, GLOBAL_DAY)):
                if len(times) >= lim:
                    return int(DAY - (now - min(times))) + 1
            a.append(now)
            self.total.append(now)
            self.addr[addr] = a
            return 0


class Store:
    """hdmi/YYYYMMDD/<code>.json under root: {"meta": {...}, "report": the checked report}."""

    def __init__(self, root, salt):
        self.root = root
        self.salt = salt
        self.lock = threading.Lock()
        os.makedirs(root, mode=0o700, exist_ok=True)
        try:
            os.chmod(root, 0o700)
        except OSError:
            pass

    def chat_mark(self, chat):
        return hmac.new(self.salt, b"hdmi-chat:" + chat.encode(), hashlib.sha256).hexdigest()[:32]

    def days(self):
        return sorted((d for d in os.listdir(self.root) if re.match(r"^\d{8}$", d)), reverse=True)

    def paths(self):
        out = []
        for d in self.days():
            dd = os.path.join(self.root, d)
            out += [os.path.join(dd, n) for n in os.listdir(dd) if CODE_RE.match(n[:-5]) and n.endswith(".json")]
        return out

    @staticmethod
    def load(p):
        try:
            with open(p) as f:
                return json.load(f)
        except (OSError, ValueError):
            return None

    def entries(self):
        """[(stored, path)] newest first."""
        out = [(s, p) for p in self.paths() for s in [self.load(p)] if s is not None]
        out.sort(key=lambda e: e[0]["meta"].get("received_ts", 0), reverse=True)
        return out

    def find(self, code):
        code = (code or "").strip().upper()
        if not CODE_RE.match(code):
            return None
        for d in self.days():
            p = os.path.join(self.root, d, code + ".json")
            if os.path.isfile(p):
                return p
        return None

    def total_bytes(self):
        n = 0
        for p in self.paths():
            try:
                n += os.path.getsize(p)
            except OSError:
                pass
        return n

    def write(self, p, stored):
        t = p + ".tmp"
        with open(t, "w") as f:
            json.dump(stored, f, separators=(",", ":"))
        os.chmod(t, 0o600)
        os.replace(t, p)

    def prune(self, now, extra=0):
        """Drop what is older than KEEP_DAYS, then the oldest while the store is over STORE_MAX_BYTES (extra: bytes
        about to come)."""
        removed = 0
        with self.lock:
            for s, p in self.entries():
                if s["meta"].get("received_ts", 0) < now - KEEP_DAYS * DAY:
                    os.remove(p)
                    removed += 1
            if self.total_bytes() + extra > STORE_MAX_BYTES:
                for s, p in reversed(self.entries()):
                    os.remove(p)
                    removed += 1
                    if self.total_bytes() + extra <= STORE_MAX_BYTES:
                        break
            for d in self.days():
                dd = os.path.join(self.root, d)
                if not os.listdir(dd):
                    os.rmdir(dd)
        return removed

    def keep(self, report, now):
        """Stores a checked report; returns (code, token, meta)."""
        day = datetime.datetime.fromtimestamp(now, datetime.timezone.utc).strftime("%Y%m%d")
        dd = os.path.join(self.root, day)
        token = secrets.token_urlsafe(24)
        with self.lock:
            os.makedirs(dd, mode=0o700, exist_ok=True)
            for _ in range(20):
                code = new_code()
                if self.find(code) is None:
                    break
            else:
                raise OSError("no free code")
            meta = {"code": code, "received": utc(now), "received_ts": int(now), "expires": utc(now + KEEP_DAYS * DAY),
                    "token_sha256": token_hash(token), "chat": "", "seen": False}
            self.write(os.path.join(dd, code + ".json"), {"meta": meta, "report": report})
        return code, token, meta

    def status_of(self, token, chat):
        """What the bot may tell the chat CHAT that brings TOKEN: {code, received, state} or None (no such token, or
        another chat brought it first). The first chat to ask binds the token (its HMAC is stored)."""
        if not TOKEN_RE.match(token or "") or not CHAT_RE.match(chat or ""):
            return None
        want, mark = token_hash(token), self.chat_mark(chat)
        with self.lock:
            for s, p in self.entries():
                m = s["meta"]
                if not hmac.compare_digest(m.get("token_sha256", ""), want):
                    continue
                if m.get("chat") and not hmac.compare_digest(m["chat"], mark):
                    return None
                if not m.get("chat"):
                    m["chat"] = mark
                    self.write(p, s)
                return {"code": m["code"], "received": m["received_ts"], "state": "seen" if m.get("seen") else "received"}
        return None


class HdmiReports:
    """The POST /lumen/v1/hdmi end: headers, limits, the body (gzip JSON, checked whole), the store."""

    def __init__(self, root, salt):
        self.store = Store(root, salt)
        self.limits = Limits()

    def handle(self, headers, rfile, addr, now=None):
        """(status, json body, extra headers)."""
        now = time.time() if now is None else now
        ctype = (headers.get("Content-Type") or "").split(";")[0].strip().lower()
        if ctype != "application/json" or (headers.get("Content-Encoding") or "").strip().lower() != "gzip":
            return 415, {"error": "gzip JSON"}, {}
        length = headers.get("Content-Length")
        if length is None:
            return 411, {"error": "no length"}, {}
        try:
            n = int(length)
        except ValueError:
            return 400, {"error": "bad length"}, {}
        if n <= 0:
            return 400, {"error": "empty"}, {}
        if n > MAX_GZIP:
            return 413, {"error": "too big"}, {}
        wait = self.limits.check(lumen_reports.sender(addr), now)
        if wait:
            return 429, {"error": "too many reports"}, {"Retry-After": str(wait)}
        body = b""
        while len(body) < n:
            b = rfile.read(min(CHUNK, n - len(body)))
            if not b:
                return 400, {"error": "short body"}, {}
            body += b
        try:
            report = check(unpack(body))
        except Bad as e:
            why = str(e)
            return (413 if why == "too big" else 415 if why.startswith("not ") else 400), {"error": why[:120]}, {}
        need = len(json.dumps(report, separators=(",", ":"))) + 512
        try:
            if self.store.total_bytes() + need > STORE_MAX_BYTES:
                self.store.prune(now, need)
                if self.store.total_bytes() + need > STORE_MAX_BYTES:
                    return 507, {"error": "store full"}, {}
            if shutil.disk_usage(self.store.root).free - need < DISK_FLOOR:
                return 507, {"error": "disk full"}, {}
            code, token, meta = self.store.keep(report, now)
        except OSError:
            return 503, {"error": "store"}, {}
        return 201, {"code": code, "token": token, "link": BOT_LINK + token, "expires": meta["expires"]}, {}

    def start_pruner(self, every=HOUR):
        def loop():
            while True:
                try:
                    self.store.prune(time.time())
                except OSError:
                    pass
                time.sleep(every)
        threading.Thread(target=loop, name="hdmi-prune", daemon=True).start()


# ---------------------------------------------------------------------------------------------- reading side (ssh)
def cli(argv, root, salt=b""):
    store = Store(root, salt)
    cmd = argv[0] if argv else "list"
    if cmd == "list":
        days = int(argv[1]) if len(argv) > 1 else KEEP_DAYS
        cut = time.time() - days * DAY
        print("%-9s  %-20s  %-10s  %-24s  %4s  %4s  %s" % ("code", "received (UTC)", "model", "lumen", "edid", "cec", "seen"))
        rows = [s for s, _ in store.entries() if s["meta"].get("received_ts", 0) >= cut]
        for s in rows:
            m, r = s["meta"], s["report"]
            print("%-9s  %-20s  %-10s  %-24s  %4d  %4d  %s" % (m["code"], m["received"], r["model"] or "-", r["lumen"] or "-",
                                                              len(r["edid"]), len(r["cec"]["messages"]),
                                                              "yes" if m.get("seen") else "no"))
        print("%d HDMI reports, %.1f MB in the store" % (len(rows), store.total_bytes() / 1e6))
        return 0
    if cmd in ("show", "seen", "rm", "edid") and len(argv) == (3 if cmd == "edid" else 2):
        p = store.find(argv[1])
        if not p:
            print("no HDMI report %s" % argv[1], file=sys.stderr)
            return 1
        s = store.load(p)
        if s is None:
            print("unreadable %s" % p, file=sys.stderr)
            return 1
        if cmd == "show":
            out = dict(s)
            out["meta"] = {k: v for k, v in s["meta"].items() if k not in ("token_sha256", "chat")}
            print(json.dumps(out, indent=1))
        elif cmd == "seen":
            s["meta"]["seen"] = True
            store.write(p, s)
            print("%s marked looked at" % s["meta"]["code"])
        elif cmd == "rm":
            os.remove(p)
            print("deleted %s" % s["meta"]["code"])
        else:
            k = int(argv[2]) - 1
            if not 0 <= k < len(s["report"]["edid"]):
                print("%s has %d EDIDs" % (s["meta"]["code"], len(s["report"]["edid"])), file=sys.stderr)
                return 1
            sys.stdout.buffer.write(bytes.fromhex(s["report"]["edid"][k]["hex"]))
        return 0
    if cmd == "prune":
        print("removed %d" % store.prune(time.time()))
        return 0
    if cmd == "status" and len(argv) == 3:
        st = store.status_of(argv[1], argv[2])
        print(json.dumps(st) if st else "none")
        return 0 if st else 1
    print((__doc__ or "").split("There is no way")[1], file=sys.stderr)
    return 2


def serve_status(path, store):
    """The bot's local socket (a Unix socket at PATH, never on the network): GET /hdmi/<token>?chat=<chat> answers
    200 {code, received, state} to the chat that owns the token (status_of), 404 to anything else. Returns the server
    (started on its own thread)."""
    from http.server import BaseHTTPRequestHandler
    from socketserver import ThreadingUnixStreamServer
    from urllib.parse import parse_qs, urlsplit

    class H(BaseHTTPRequestHandler):
        server_version = "lumen-hdmi"
        sys_version = ""

        def log_message(self, *a):
            pass

        def address_string(self):
            return "local"

        def do_GET(self):
            u = urlsplit(self.path)
            m = re.match(r"^/hdmi/([A-Za-z0-9_\-]{32})$", u.path)
            chat = (parse_qs(u.query).get("chat") or [""])[0]
            st = store.status_of(m.group(1), chat) if m else None
            data = json.dumps(st, separators=(",", ":")).encode() if st else b""
            self.send_response(200 if st else 404)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    if os.path.exists(path):
        os.remove(path)
    old = os.umask(0o117)                       # the socket rw for its owner and group only
    try:
        srv = ThreadingUnixStreamServer(path, H)
    finally:
        os.umask(old)
    srv.daemon_threads = True
    threading.Thread(target=srv.serve_forever, name="hdmi-status", daemon=True).start()
    return srv


def load_salt(state):
    p = os.path.join(state, "salt")
    try:
        with open(p, "rb") as f:
            return f.read()
    except OSError:
        return b""


if __name__ == "__main__":
    state = os.environ.get("STATE_DIRECTORY", "/var/lib/private/lumen-stats")
    sys.exit(cli(sys.argv[1:], os.environ.get("LUMEN_HDMI", os.path.join(state, "hdmi")), load_salt(state)))
