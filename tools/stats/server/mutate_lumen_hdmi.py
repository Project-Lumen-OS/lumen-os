#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the HDMI report end that test_lumen_hdmi.py must kill (each one a rule of the upload: only the listed
keys, the types and ranges, the EDID and CEC caps, the gzip and size caps, the limits, the token kept as a hash, the
status only to the owning chat, the store): python3 tools/stats/server/mutate_lumen_hdmi.py. Works on copies in a
temporary folder; every anchor must be in its file once; exit 1 on a surviving mutant."""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
H, S = "lumen_hdmi.py", "lumen_stats.py"
MUTANTS = [
    (H, "any keys", 'if not isinstance(obj, dict) or tuple(obj.keys()) != keys:', "if not isinstance(obj, dict):"),
    (H, "keys in any order", 'if not isinstance(obj, dict) or tuple(obj.keys()) != keys:',
     "if not isinstance(obj, dict) or set(obj.keys()) != set(keys):"),
    (H, "an extra key at the top", '_keys(report, KEYS, "report")', "pass"),
    (H, "an extra key in an EDID", "_keys(e, EDID_KEYS, w)", "pass"),
    (H, "an extra key in a device", "_keys(d, DEVICE_KEYS, w)", "pass"),
    (H, "an extra key in a message", "_keys(m, MESSAGE_KEYS, w)", "pass"),
    (H, "an extra key in cec", 'cec = _keys(report["cec"], CEC_KEYS, "cec")', 'cec = report["cec"]'),
    (H, "any version", 'if report["v"] != VERSION or isinstance(report["v"], bool):', "if False:"),
    (H, "a bool is a number", "if isinstance(v, bool) or not isinstance(v, int) or not lo <= v <= hi:",
     "if not isinstance(v, int) or not lo <= v <= hi:"),
    (H, "any model", 'MODEL_RE = re.compile(r"^[a-z0-9_]{1,32}$")', 'MODEL_RE = re.compile(r"^.{1,32}$")'),
    (H, "any version text", 'VERSION_RE = re.compile(r"^[0-9A-Za-z._+\\-]{1,40}$")', 'VERSION_RE = re.compile(r"^.{1,40}$")'),
    (H, "any unit", '_text(report["unit"], "unit", UNIT_RE, 4)', '_text(report["unit"], "unit", None, 5)'),
    (H, "control characters", 'if (ord(c) < 0x20 and not (newline and c == "\\n")) or c == "\\x7f":', "if False:"),
    (H, "note uncapped", '_text(report["note"], "note", cap=MAX_NOTE, newline=True)', '_text(report["note"], "note", cap=10 ** 6, newline=True)'),
    (H, "EDID any size", "if n < EDID_MIN or n > EDID_MAX or n % EDID_BLOCK or not h.startswith(EDID_HEADER):",
     "if not h.startswith(EDID_HEADER):"),
    (H, "EDID whole blocks", "if n < EDID_MIN or n > EDID_MAX or n % EDID_BLOCK or not h.startswith(EDID_HEADER):",
     "if n < EDID_MIN or n > EDID_MAX or not h.startswith(EDID_HEADER):"),
    (H, "EDID header", "if n < EDID_MIN or n > EDID_MAX or n % EDID_BLOCK or not h.startswith(EDID_HEADER):",
     "if n < EDID_MIN or n > EDID_MAX or n % EDID_BLOCK:"),
    (H, "EDID upper hex", 'HEX_RE = re.compile(r"^(?:[0-9a-f]{2})+$")', 'HEX_RE = re.compile(r"^(?:[0-9a-fA-F]{2})+$")'),
    (H, "EDID count", 'if not isinstance(edid, list) or len(edid) > MAX_EDIDS:', "if not isinstance(edid, list):"),
    (H, "EDID name", '_text(e["name"], w + ".name", EDID_NAME_RE, empty=False)', '_text(e["name"], w + ".name")'),
    (H, "device count", 'if not isinstance(devices, list) or len(devices) > MAX_DEVICES:', "if not isinstance(devices, list):"),
    (H, "device ranges", "_int(d[f], lo, hi, w + \".\" + f)", "pass"),
    (H, "message count", 'if not isinstance(messages, list) or len(messages) > MAX_MESSAGES:', "if not isinstance(messages, list):"),
    (H, "message frame", 'if not isinstance(f, str) or not (FIVE_VOLT_RE if m["d"] == "H" else FRAME_RE).match(f):',
     "if not isinstance(f, str):"),
    (H, "message direction", 'if m["d"] not in ("R", "S", "H"):', "if False:"),
    (H, "frame length", 'FRAME_RE = re.compile(r"^[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){0,15}$")',
     'FRAME_RE = re.compile(r"^[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2})*$")'),
    (H, "times of the window", '_int(m["t"], 0 if not cec["timed"] else 1, 0 if not cec["timed"] else 2 ** 53, w + ".t")',
     '_int(m["t"], 0, 2 ** 53, w + ".t")'),
    (H, "empty report", "if not edid and not devices and not messages:", "if False:"),
    (H, "gzip only", 'if ctype != "application/json" or (headers.get("Content-Encoding") or "").strip().lower() != "gzip":',
     'if ctype != "application/json":'),
    (H, "packed size cap", "if n > MAX_GZIP:", "if n > MAX_GZIP * 64:"),
    (H, "unpacked size cap", "if len(raw) > MAX_JSON or z.unconsumed_tail:", "if False:"),
    (H, "one whole stream", "if not z.eof or z.unused_data:", "if False:"),
    (H, "length required", 'if length is None:\n            return 411', 'if False:\n            return 411'),
    (H, "short body", 'if not b:\n                return 400, {"error": "short body"}, {}', "if not b:\n                break"),
    (H, "per sender an hour", "if len(hour) >= RATE_HOUR:", "if False:"),
    (H, "per sender a day", "for times, lim in ((a, RATE_DAY), (self.total, GLOBAL_DAY)):", "for times, lim in ((self.total, GLOBAL_DAY),):"),
    (H, "all a day", "for times, lim in ((a, RATE_DAY), (self.total, GLOBAL_DAY)):", "for times, lim in ((a, RATE_DAY),):"),
    (H, "IPv6 by its /64", "wait = self.limits.check(lumen_reports.sender(addr), now)", "wait = self.limits.check(addr, now)"),
    (H, "token in clear", '"token_sha256": token_hash(token),', '"token_sha256": token,'),
    (H, "token length", "token = secrets.token_urlsafe(24)", "token = secrets.token_urlsafe(8)"),
    (H, "status by any token", "if not hmac.compare_digest(m.get(\"token_sha256\", \"\"), want):\n                    continue",
     "if False:\n                    continue"),
    (H, "status to any chat", 'if m.get("chat") and not hmac.compare_digest(m["chat"], mark):\n                    return None', "pass"),
    (H, "chat in clear", 'm["chat"] = mark', 'm["chat"] = chat'),
    (H, "status without a chat", 'if not TOKEN_RE.match(token or "") or not CHAT_RE.match(chat or ""):',
     'if not TOKEN_RE.match(token or ""):'),
    (H, "seen state", '"state": "seen" if m.get("seen") else "received"', '"state": "received"'),
    (H, "code prefix", 'return "LH-" + "".join(', 'return "LR-" + "".join('),
    (H, "retention", 'if s["meta"].get("received_ts", 0) < now - KEEP_DAYS * DAY:', "if False:"),
    (H, "size cap", "if self.total_bytes() + extra > STORE_MAX_BYTES:", "if False:"),
    (H, "store full", 'return 507, {"error": "store full"}, {}', "pass"),
    (H, "private files", "os.chmod(t, 0o600)", "pass"),
    (H, "show hides the token hash", 'if k not in ("token_sha256", "chat")}', "}"),
    (H, "socket private", "old = os.umask(0o117)", "old = os.umask(0o000)"),
    (H, "bot link", 'BOT_LINK = "https://t.me/Lumen_OS_Bot?start=h_"', 'BOT_LINK = "https://t.me/Lumen_OS_Bot?start=r_"'),
    (S, "hdmi route", 'if self.path == "/lumen/v1/hdmi" and hdmi is not None:', "if False:"),
]


def main():
    src = {f: open(os.path.join(HERE, f)).read() for f in (H, S)}
    bad = [n for f, n, a, _ in MUTANTS if src[f].count(a) != 1]
    if bad:
        print("BROKEN anchors: %s" % ", ".join(bad))
        return 2
    tmp = tempfile.mkdtemp()
    try:
        # the test and the modules lumen_stats.py imports, unmutated
        for f in ("test_lumen_hdmi.py", "lumen_reports.py", "report_check.py"):
            shutil.copy(os.path.join(HERE, f), tmp)
        alive = []
        for f, n, a, b in [(None, "unmutated", "", "")] + MUTANTS:
            for g in (H, S):
                open(os.path.join(tmp, g), "w").write(src[g].replace(a, b, 1) if g == f else src[g])
            r = subprocess.run([sys.executable, "-B", os.path.join(tmp, "test_lumen_hdmi.py")], capture_output=True,
                               text=True, timeout=300)
            if f is None:
                if r.returncode != 0:
                    print("FAIL unmutated: " + r.stderr[-1500:])
                    return 1
                continue
            print("%-30s %s" % (n, "killed" if r.returncode else "ALIVE"))
            if r.returncode == 0:
                alive.append(n)
        print("mutants: %d killed, %d alive" % (len(MUTANTS) - len(alive), len(alive)))
        return 1 if alive else 0
    finally:
        shutil.rmtree(tmp)


if __name__ == "__main__":
    sys.exit(main())
