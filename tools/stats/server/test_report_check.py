# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Tests of the Sparks dump check (report_check.py): python3 tools/stats/server/test_report_check.py"""
import hashlib
import hmac
import io
import json
import os
import sys
import tempfile
import threading
import unittest
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import lumen_reports  # noqa: E402
import report_check  # noqa: E402

SERIAL = "XG1234567890"
INSTALL = "0123456789abcdef01234567"
KEY = b"a1" * 32


def apk(big=True, manifest=True, dex=True):
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w", zipfile.ZIP_DEFLATED) as z:
        if manifest:
            z.writestr("AndroidManifest.xml", b"\x03\x00" * 100)
        if dex:
            z.writestr("classes.dex", b"dex\n035\x00")
        z.writestr("res/raw/pad.bin", os.urandom(report_check.MIN_APK + 10 if big else 1000))
    return b.getvalue()


def getprop(**over):
    p = {"ro.boot.xgimi.modelname": "G0169", "ro.build.version.incremental": "v1.1.66",
         "ro.build.fingerprint": "XGIMI/Product_athena35ultrafs/horse_popular:14/UQ1A.240105.004.A1/v1.1.66:user/test-keys",
         "ro.product.brand": "XGIMI", "ro.product.manufacturer": "XGIMI", "ro.build.type": "user",
         "ro.serialno": "<serial>", "ro.boot.serialno": "<serial>", "ro.product.device": "horse_popular"}
    for i in range(report_check.MIN_PROPS):
        p["vendor.pad.%03d" % i] = str(i)
    for k, v in over.items():
        k = k.replace("__", ".")
        if v is None:
            p.pop(k, None)
        else:
            p[k] = v
    return "".join("[%s]: [%s]\n" % kv for kv in p.items())


def dump(path, gp=None, build="MODEL XGIMI TV DOHKO\nDEVICE horse_popular\nHARDWARE mt9681\n", app=None, skip=(),
         extra=(), summary="x"):
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in extra:
            z.writestr(name, data)
        if "getprop" not in skip:
            z.writestr("app/getprop.txt", gp if gp is not None else getprop())
        if "build" not in skip:
            z.writestr("app/build.txt", build)
        if "apk" not in skip:
            z.writestr("apk/com.android.newsettings/release_838_newsettings.slim.apk", app if app is not None else apk())
        if summary is not None:
            z.writestr("summary.txt", summary)
    return path


class Check(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.n = 0

    def zip(self, **kw):
        self.n += 1
        return dump(os.path.join(self.d, "d%d.zip" % self.n), **kw)

    def fails(self, path, model="g0169", version="v1.1.66"):
        return report_check.check(path, model, version)[0]

    def test_a_real_dump_passes(self):
        self.assertEqual(report_check.check(self.zip(), "g0169", "v1.1.66"), ([], "G0169", "v1.1.66"))
        self.assertEqual(self.fails(self.zip(), version="V1.1.66", model="G0169"), [])
        self.assertEqual(self.fails(self.zip(gp=getprop(ro__serialno=None))), [])

    def test_each_check(self):
        cases = {
            "model differs": dict(gp=getprop(ro__boot__xgimi__modelname="G0155")),
            "no model code": dict(gp=getprop(ro__boot__xgimi__modelname="g0169")),
            "version differs": dict(gp=getprop(ro__build__version__incremental="v1.1.65",
                                                ro__build__fingerprint="X/y/z:14/A/v1.1.65:user/k")),
            "no version": dict(gp=getprop(ro__build__version__incremental="v 1")),
            "fingerprint differs": dict(gp=getprop(ro__build__fingerprint="X/y/z:14/A/v1.1.65:user/k")),
            "not an XGIMI build": dict(gp=getprop(ro__product__brand="MediaTek", ro__product__manufacturer="MTK")),
            "not a user build": dict(gp=getprop(ro__build__type="userdebug")),
            "Lumen OS, not stock": dict(gp=getprop(ro__lumen__version="1.0.10")),
            "serial not removed": dict(gp=getprop(ro__serialno="OTHER", ro__boot__serialno="OTHER")),
            "build info differs": dict(build="DEVICE goat_elegant\n"),
            "no stock settings app": dict(app=apk(big=False)),
        }
        for want, kw in cases.items():
            self.assertIn(want, self.fails(self.zip(**kw)), want)
        self.assertEqual(self.fails(self.zip(gp=getprop(ro__product__brand="MediaTek"))), [])
        self.assertIn("no stock settings app", self.fails(self.zip(app=apk(manifest=False))))
        self.assertIn("no stock settings app", self.fails(self.zip(app=apk(dex=False))))
        self.assertIn("no stock settings app", self.fails(self.zip(app=b"PK" + os.urandom(report_check.MIN_APK))))
        self.assertIn("no stock settings app", self.fails(self.zip(skip=("apk",))))
        self.assertEqual(self.fails(self.zip(gp=getprop(ro__serialno=None, ro__boot__serialno=None))), [])
        self.assertIn("serial not removed", self.fails(self.zip(gp=getprop(ro__vendor__xgimi__sn=SERIAL))))
        self.assertEqual(self.fails(self.zip(gp=getprop(ro__vendor__xgimi__sn="<serial>"))), [])
        self.assertEqual(self.fails(self.zip(extra=[("apk/a/small.apk", apk(big=False))])), [])
        self.assertIn("build info differs", self.fails(self.zip(build="DEVICE horse_popular\nDEVICE x\n")))

    def test_short_or_missing_files(self):
        short = "".join("[k%d]: [v]\n" % i for i in range(report_check.MIN_PROPS - 12)) + getprop().split("[vendor.pad")[0]
        self.assertIn("getprop too short", self.fails(self.zip(gp=short)))
        self.assertEqual(self.fails(self.zip(skip=("getprop",))), ["no app/getprop.txt"])
        self.assertEqual(self.fails(self.zip(skip=("getprop", "build"))), ["no app/getprop.txt, app/build.txt"])
        p = os.path.join(self.d, "bad.zip")
        open(p, "wb").write(b"not a zip")
        self.assertEqual(report_check.check(p, "g0169", "v1.1.66"), (["broken zip"], "", ""))
        big = getprop() + "x" * (report_check.MAX_TEXT + 1)
        self.assertEqual(self.fails(self.zip(gp=big)), ["app/getprop.txt too large"])

    def test_verdict_body(self):
        sh = report_check.spark_hash(INSTALL)
        body = json.loads(report_check.verdict("LR-AB12CD", self.zip(), "g0169", "v1.1.66", sh, 1800000000.7))
        self.assertEqual(body, {"r": "LR-AB12CD", "m": "G0169", "fw": "v1.1.66", "ok": 1, "why": "", "t": 1800000000,
                                "sh": hashlib.sha256(b"LUMEN-SPARK-V1|" + INSTALL.encode()).hexdigest()})
        body = json.loads(report_check.verdict("LR-AB12CD", self.zip(build="DEVICE x\n"), "g0169", "v1.1.66", sh, 1))
        self.assertEqual((body["ok"], body["why"]), (0, "build info differs"))
        body = json.loads(report_check.verdict("LR-AB12CD", self.zip(skip=("getprop",)), "g0169", "V1.1.66", sh, 1))
        self.assertEqual((body["m"], body["fw"], body["ok"]), ("G0169", "v1.1.66", 0))
        self.assertIsNone(report_check.verdict("LR-AB12CD", self.zip(), "g0169", "v1.1.66", "", 1))
        self.assertIsNone(report_check.verdict("LR-AB12CD", self.zip(skip=("getprop",)), "unknown", "v1", sh, 1))
        self.assertIsNone(report_check.verdict("LR-AB12CD", self.zip(skip=("getprop",)), "g0169", "v 1", sh, 1))
        many = self.zip(gp=getprop(ro__build__type="eng", ro__lumen__x="1", ro__product__brand="A",
                                   ro__product__manufacturer="B", ro__serialno="Z" * 150, ro__boot__serialno="Z"))
        self.assertLessEqual(len(json.loads(report_check.verdict("LR-AB12CD", many, "g0169", "v1.1.66", sh, 1))["why"]), 200)
        real = report_check.check
        report_check.check = lambda *a: (["x" * 150, "y" * 150], "G0169", "v1.1.66")
        try:
            why = json.loads(report_check.verdict("LR-AB12CD", many, "g0169", "v1.1.66", sh, 1))["why"]
        finally:
            report_check.check = real
        self.assertEqual(why, ("x" * 150 + "; " + "y" * 150)[:200])

    def test_serial_hash_is_the_installer_one(self):
        self.assertEqual(report_check.serial_hash(" AB12 "), hashlib.sha256(b"LUMEN-SERIAL-V1|AB12").hexdigest())

    def test_spark_hash(self):
        """The Sparks key of a dump: of the Installer's random report install id (lumen-contrib ContribBody.idHash),
        the old serial form only for an Installer that still sent its serial; nothing without either."""
        self.assertEqual(report_check.spark_hash(INSTALL), hashlib.sha256(b"LUMEN-SPARK-V1|" + INSTALL.encode()).hexdigest())
        self.assertEqual(report_check.spark_hash(INSTALL, "AB12"), report_check.serial_hash("AB12"))
        self.assertEqual(report_check.spark_hash("", ""), "")
        self.assertNotEqual(report_check.spark_hash(INSTALL), report_check.spark_hash(INSTALL + "0"))


def installer_getprop(model, version, product, **over):
    """getprop of a dump as Lumen Installer sends it: the serial and the projector's name taken out on the unit
    (StockDump.scrubber), the rest as the stock build has it."""
    fp = "XGIMI/%s/horse_popular:14/UQ1A.240105.004.A1/%s:user/test-keys" % (product, version)
    base = dict(ro__boot__xgimi__modelname=model, ro__build__version__incremental=version, ro__build__fingerprint=fp,
                ro__serialno="<serial>", ro__boot__serialno="<serial>", ro__product__model="<name-1>",
                ro__vendor__xgimi__product__name=product)
    base.update(over)
    return getprop(**base)


def installer_build(product, hardware, version):
    return ("MODEL <name-1>\nDEVICE horse_popular\nPRODUCT %s\nHARDWARE %s\nSDK 34\nABIS [arm64-v8a, armeabi-v7a, "
            "armeabi]\nFINGERPRINT XGIMI/%s/horse_popular:14/UQ1A.240105.004.A1/%s:user/test-keys\n"
            % (product, hardware, product, version))


class InstallerDumps(unittest.TestCase):
    """The two dumps of 2026-12-11 the check wrongly failed with "serial differs" (every dump of Lumen Installer did
    since the check started: the Installer takes the serial out before sending): a user report, TITAN Noir Max H0063 on
    the new stock v1.3.44, and a user report, X50 Ultra G0111 on its old factory build v1.1.38 (a real build of branch
    MT9681_DIANA_PVT_20260112 with ro.hardware mt9952, not a misread v1.3.38)."""
    REPORTS = {
        "LR-UQVABW": ("h0063", "v1.3.44", "H0063", "Product_dianahymax", "mt9681"),
        "LR-UE28AD": ("g0111", "v1.1.38", "G0111", "Product_dianapro", "mt9952"),
    }

    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.n = 0

    def zip(self, code, **over):
        model, version, g, product, hw = self.REPORTS[code]
        self.n += 1
        return dump(os.path.join(self.d, "%s-%d.zip" % (code, self.n)), gp=installer_getprop(g, version, product, **over),
                    build=installer_build(product, hw, version))

    def test_both_reports_pass(self):
        for code, (model, version, g, product, hw) in self.REPORTS.items():
            self.assertEqual(report_check.check(self.zip(code), model, version), ([], g, version), code)
            body = json.loads(report_check.verdict(code, self.zip(code), model, version, report_check.spark_hash(INSTALL), 1800000000))
            self.assertEqual((body["m"], body["fw"], body["ok"], body["why"]), (g, version, 1, ""), code)
            self.assertEqual(body["sh"], report_check.spark_hash(INSTALL), code)

    def test_the_version_is_the_dumps_own(self):
        self.assertEqual(report_check.check(self.zip("LR-UE28AD"), "g0111", "v1.3.38"),
                         (["version differs"], "G0111", "v1.1.38"))

    def test_a_serial_the_installer_did_not_take_out_fails(self):
        """The Installer takes the serial out of every line; a serial still in clear (any serial property) was not
        made by its rules. Without a serial in clear the dump passes: the server never learns the serial."""
        for code in self.REPORTS:
            model, version = self.REPORTS[code][:2]
            other = self.zip(code, ro__vendor__xgimi__sn=SERIAL)
            self.assertEqual(report_check.check(other, model, version)[0], ["serial not removed"], code)
            half = self.zip(code, ro__serialno=SERIAL)
            self.assertEqual(report_check.check(half, model, version)[0], ["serial not removed"], code)
            raw = self.zip(code, ro__serialno="OTHER123456", ro__boot__serialno="<serial>")
            self.assertEqual(report_check.check(raw, model, version)[0], ["serial not removed"], code)
            gone = self.zip(code, ro__serialno=None, ro__boot__serialno=None)
            self.assertEqual(report_check.check(gone, model, version)[0], [], code)
            unknown = self.zip(code, ro__serialno="unknown")
            self.assertEqual(report_check.check(unknown, model, version)[0], [], code)

    def test_the_build_info_counts_too(self):
        model, version, g, product, hw = self.REPORTS["LR-UQVABW"]
        p = dump(os.path.join(self.d, "b.zip"), gp=installer_getprop(g, version, product),
                 build=installer_build(product, hw, version) + "SERIAL %s\n" % SERIAL)
        self.assertEqual(report_check.check(p, model, version)[0], ["serial not removed"])
        p = dump(os.path.join(self.d, "c.zip"), gp=installer_getprop(g, version, product),
                 build=installer_build(product, hw, version) + "SERIAL <serial>\nSERIAL unknown\n")
        self.assertEqual(report_check.check(p, model, version)[0], [])

    def test_the_token_is_the_scrubbers(self):
        """The token this check reads is the one lumen-report's Scrubber writes for a serial (skipped where the
        tree is not around, as in the mutants' copies)."""
        src = os.path.join(HERE, "..", "..", "..", "apps", "core", "lumen-report", "src", "org", "lumen", "report",
                           "Scrubber.java")
        if not os.path.exists(src):
            self.skipTest("no source tree")
        s = open(src).read()
        self.assertIn('"serial".equals(kind) || "device-name".equals(kind) ? "<" + kind + ">"', s)
        self.assertEqual(report_check.SCRUBBED, "<serial>")


def installer_summary(line):
    """summary.txt as Lumen Installer 1.0.10+ writes it (Engine.dumpCollect), with its settings app line."""
    return ("Lumen Installer stock system info (format 2)\nmodel: G0082\nboard: mt9952\nstock: v6.15.58\nproduct: \n"
            "installer: 1.0.13\nverdict: LIVE\ncatalog: 40\nroot: yes\nroot commands: 61 run, 3 failed or empty\n"
            "%s\nmade: 2026-11-29\nfiles: 120\n" % line)


KNOWN = "settings app: com.android.newsettings (70167431 bytes, not sent: the catalog knows this firmware)"


class KnownFirmwareDumps(unittest.TestCase):
    """The 18 dumps the check failed with "no stock settings app" from 2026-11-26 to 2026-12-10 (G0082 v6.15.58 and
    v6.15.62, G0125 v1.2.27, G0078 v1.6.52, G0130 v6.16.24, G0148 v6.17.12, G0171 v1.2.11 and v1.1.66, G0111 and
    H0063 v1.3.38): Lumen Installer 1.0.10 and newer leave the stock settings app out for a firmware its catalog knows
    and say so in the summary; the check wanted the APK anyway."""

    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.n = 0

    def zip(self, **kw):
        self.n += 1
        return dump(os.path.join(self.d, "k%d.zip" % self.n), **kw)

    def fails(self, path):
        return report_check.check(path, "g0169", "v1.1.66")[0]

    def test_left_out_by_the_installer_passes(self):
        self.assertEqual(self.fails(self.zip(skip=("apk",), summary=installer_summary(KNOWN))), [])
        jmgo = "settings app: com.jmgo.setting.x (51870179 bytes, not sent: the catalog knows this firmware)"
        self.assertEqual(self.fails(self.zip(skip=("apk",), summary=installer_summary(jmgo))), [])
        at_size = KNOWN.replace("70167431", str(report_check.MIN_APK))
        self.assertEqual(self.fails(self.zip(skip=("apk",), summary=installer_summary(at_size))), [])

    def test_only_that_line_of_the_installer_counts(self):
        bad = {
            "sent but missing": "settings app: com.android.newsettings (70167431 bytes, sent without media)",
            "old installer": "settings app: com.android.newsettings (70167431 bytes)",
            "no app": "settings app: - (0 bytes, -)",
            "too small": KNOWN.replace("70167431", str(report_check.MIN_APK - 1)),
            "not at a line start": "x" + KNOWN,
            "more after": KNOWN + " and more",
            "not a package": KNOWN.replace("com.android.newsettings", "newsettings"),
            "other words": KNOWN.replace("the catalog knows", "the catalog has"),
        }
        for why, line in bad.items():
            self.assertEqual(self.fails(self.zip(skip=("apk",), summary=installer_summary(line))),
                             ["no stock settings app"], why)
        self.assertEqual(self.fails(self.zip(skip=("apk",), summary=None)), ["no stock settings app"])
        self.assertEqual(self.fails(self.zip(skip=("apk",), summary=KNOWN + "\n" + "x" * (report_check.MAX_TEXT + 1))),
                         ["no stock settings app"])

    def test_an_apk_that_is_there_must_be_real(self):
        for app in (apk(big=False), apk(manifest=False), apk(dex=False)):
            self.assertEqual(self.fails(self.zip(app=app, summary=installer_summary(KNOWN))), ["no stock settings app"])
        self.assertEqual(self.fails(self.zip(summary=installer_summary(KNOWN))), [])

    def test_the_line_is_the_installers(self):
        """The words this check reads are the ones Engine.dumpCollect writes (skipped where the tree is not around)."""
        src = os.path.join(HERE, "..", "..", "..", "apps", "installer", "src", "org", "lumen", "installer", "core",
                           "Engine.java")
        if not os.path.exists(src):
            self.skipTest("no source tree")
        s = open(src).read()
        self.assertIn('.append("settings app: ").append(spkg.isEmpty() ? "-" : spkg).append(" (").append(apks).append(" bytes, ")', s)
        self.assertIn('known ? "not sent: the catalog knows this firmware" : "sent without media").append(")\\n")', s)
        self.assertIn("if (!known) items.add(StockDump.Item.slim(", s)


class Api(BaseHTTPRequestHandler):
    got, answers = [], []

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        Api.got.append((body, self.headers.get("X-Lumen-Check"), self.headers.get("Content-Type")))
        code = Api.answers.pop(0) if Api.answers else 200
        self.send_response(code)
        self.send_header("Content-Length", "2")
        self.end_headers()
        self.wfile.write(b"{}")

    def log_message(self, *a):
        pass


class Send(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.srv = ThreadingHTTPServer(("127.0.0.1", 0), Api)
        threading.Thread(target=cls.srv.serve_forever, daemon=True).start()
        cls.url = "http://127.0.0.1:%d/v1/check" % cls.srv.server_address[1]

    @classmethod
    def tearDownClass(cls):
        cls.srv.shutdown()

    def setUp(self):
        Api.got, Api.answers, self.logs, self.waits = [], [], [], []
        self.s = report_check.Sender(KEY, self.url, sleep=self.waits.append, log=self.logs.append)

    def test_signed_and_delivered_once(self):
        self.assertTrue(self.s.deliver(b'{"r": 1}'))
        self.assertEqual(Api.got, [(b'{"r": 1}', hmac.new(KEY, b"LUMEN-REPORT-CHECK-V1\n" + b'{"r": 1}', hashlib.sha256)
                                    .hexdigest(), "application/json")])
        self.assertEqual(self.waits, [0])

    def test_retries_on_server_trouble_and_429_stops_on_refusal(self):
        Api.answers = [503, 429, 200]
        self.assertTrue(self.s.deliver(b"{}"))
        self.assertEqual((len(Api.got), self.waits), (3, [0, 60, 600]))
        Api.got, self.waits[:] = [], []
        Api.answers = [403]
        self.assertTrue(self.s.deliver(b"{}"))
        self.assertEqual(len(Api.got), 1)
        self.assertIn("report check refused: 403", self.logs)
        Api.got = []
        Api.answers = [500, 500, 500]
        self.assertFalse(self.s.deliver(b"{}"))
        self.assertEqual(len(Api.got), 3)
        self.assertIn("report check not delivered", self.logs)

    def test_unreachable(self):
        s = report_check.Sender(KEY, "http://127.0.0.1:9/v1/check", sleep=lambda w: None, log=self.logs.append)
        self.assertFalse(s.deliver(b"{}"))

    def test_send_runs_the_check_in_a_thread(self):
        d = tempfile.mkdtemp()
        z = dump(os.path.join(d, "a.zip"))
        self.s.send("LR-AB12CD", z, "g0169", "v1.1.66", report_check.spark_hash(INSTALL), 1800000000).join(10)
        self.assertEqual(json.loads(Api.got[0][0])["ok"], 1)
        Api.got = []
        self.s.send("LR-AB12CD", z, "g0169", "v1.1.66", "", 1).join(10)
        self.s.send("LR-AB12CD", None, "g0169", "v1.1.66", report_check.spark_hash(INSTALL), 1).join(10)
        self.assertEqual(Api.got, [])
        self.assertEqual([l for l in self.logs if l.startswith("report check: ")], ["report check: AttributeError"])

    def test_key_and_load(self):
        with self.assertRaises(ValueError):
            report_check.Sender(b"k" * 31)
        d = tempfile.mkdtemp()
        self.assertIsNone(report_check.load(os.path.join(d, "none")))
        p = os.path.join(d, "key")
        open(p, "wb").write(b"\n")
        self.assertIsNone(report_check.load(p))
        open(p, "wb").write(KEY + b"\n")
        s = report_check.load(p, self.url)
        self.assertEqual((s.key, s.url), (KEY, self.url))
        self.assertEqual(report_check.load(p).url, "https://spark.lumen-os.net/v1/check")


class Wiring(unittest.TestCase):
    def test_a_stored_dump_goes_to_the_check_and_a_report_does_not(self):
        root = tempfile.mkdtemp()
        calls = []
        r = lumen_reports.Reports(root, b"s" * 32, on_check=lambda *a: calls.append(a))
        src = dump(os.path.join(tempfile.mkdtemp(), "x.zip"))
        sh = report_check.spark_hash("ab" * 16)
        f = {"kind": "dump", "model": "g0169", "version": "v1.1.66", "install": "ab" * 16, "unit": "c59e", "spark": sh}
        code, meta = r.store.keep(src, f, 1800000000)
        r.stored(f, meta, 1800000000)
        self.assertEqual(calls, [(code, r.store.find(code), "g0169", "v1.1.66", sh, 1800000000)])
        r.stored(dict(f, kind="crash"), meta, 1)
        self.assertEqual(len(calls), 1)

    def test_a_failing_check_never_breaks_the_store(self):
        def broken(*a):
            raise RuntimeError("down")
        r = lumen_reports.Reports(tempfile.mkdtemp(), b"s" * 32, on_check=broken)
        r.stored({"kind": "dump", "unit": "c59e", "spark": "ab" * 32}, {"code": "LR-AB12CD", "model": "g0169", "version": "v1"}, 1)


if __name__ == "__main__":
    unittest.main()
