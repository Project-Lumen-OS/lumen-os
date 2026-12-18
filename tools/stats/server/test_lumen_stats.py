#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host test of lumen_stats.py: python3 tools/stats/server/test_lumen_stats.py"""
import json
import os
import sqlite3
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lumen_stats as ls  # noqa: E402

GSI = os.environ.get("LUMEN_GSI") or os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(
    os.path.abspath(__file__)))))

ID1 = "0f8fad5b-d9cb-469f-a165-70867728950e"
ID2 = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
ID3 = "1b4e28ba-2fa1-41d2-883f-0016d3cca427"
SERIAL = "CZW1234567MK"
DAY = 86400


def ping(iid=ID1, **kw):
    p = {"v": 2, "id": iid, "serial": SERIAL, "model": "goat_elegant", "xgimi_model": "G0130",
         "version": "1.0.8-beta3", "version_code": 1000803, "build": "lumen-hb-1.0.8-beta3", "channel": "beta",
         "prev_version": "", "prev_version_code": 0, "method": ""}
    p.update(kw)
    if p.get("serial") is None:
        p.pop("serial", None)
    return p


class FakeGeo:
    def lookup(self, addr):
        return "RU" if addr == "203.0.113.9" else ""


class T(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.db = os.path.join(self.tmp, "s.db")
        self.store = ls.Store(self.db, ls.load_salt(os.path.join(self.tmp, "salt")))

    def test_validate(self):
        p = ls.validate(ping())
        self.assertEqual((p["id"], p["model"], p["version"], p["channel"], p["kind"]),
                         (ID1, "goat_elegant", "1.0.8-beta3", "beta", ""))
        self.assertEqual(ls.validate(ping(model="mt5877", xgimi_model="G0082"))["model"], "horse_popular")
        self.assertEqual(ls.validate(ping(model="Weird Model!"))["model"], "other")
        # the channel is the build's: v 2 clients sent their beta switch (a beta build with it off said stable)
        self.assertEqual(ls.validate(ping(version="1.0.10-beta9", channel="stable"))["channel"], "beta")
        self.assertEqual(ls.validate(ping(version="1.0.9", channel="beta"))["channel"], "stable")
        self.assertEqual(ls.validate(ping(version="x50max-1.0.10-rc1", channel="stable"))["channel"], "beta")
        # the registry codename: one product image, several models
        for model, xm, want in (("horse_popular", "G0082", "horse_popular"), ("horse_popular", "G0111", "g0111"),
                                ("horse_popular", "G0100", "g0100"), ("horse_popular", "G0155", "g0155"),
                                ("mt5877", "G0111", "g0111"), ("g0155", "G0155", "g0155"),
                                ("play6", "G0058", "dragon_healthy"), ("goat_elegant", "G0118", "goat_elegant")):
            self.assertEqual(ls.validate(ping(model=model, xgimi_model=xm))["model"], want, (model, xm))
        self.assertEqual(ls.validate(ping(v=3, trial=True))["kind"], "trial")
        self.assertEqual(ls.validate(ping(v=3, trial=False))["kind"], "installed")
        v1 = {"v": 1, "id": ID1, "model": "mt5877", "version": "1.0.8", "version_code": 10009, "build": "b",
              "channel": "stable"}
        self.assertEqual(ls.validate(v1)["unit"], "")
        for bad in (ping(id="x"), ping(v=4), ping(trial="yes"), ping(trial=1), ping(channel="dev"), ping(version="1.0 <b>"), ping(version_code="1"),
                    ping(version_code=True), ping(build="a b"), ping(serial="a/b"), ping(method="hack"), [], "x"):
            with self.assertRaises(ValueError):
                ls.validate(bad)

    def test_unit_is_the_projectors(self):
        """The unit exactly as lumen-privacy UnitId makes it on the projector (the same vectors as PrivacyTest)."""
        for serial, unit in (("TESTSN000001", "7175"), ("TESTSN000002", "74d7"), ("AB12S3456YCD", "3751"),
                             (" ab12s3456ycd ", "3751")):
            self.assertEqual(ls.unit_of(serial), unit, serial)
        for none in ("", "  ", "unknown", "0123456789ABCDEF", "AAAAAAAA", "ABABAB"):
            self.assertEqual(ls.unit_of(none), "", none)

    def test_v4(self):
        """v 4 (lumen-privacy): the unit instead of the serial, the Live flow event; a serial in a v 4 body is refused."""
        p = ls.validate(ping(v=4, serial=None, unit="3751", trial=False))
        self.assertEqual((p["unit"], p["event"], p["kind"]), ("3751", "", "installed"))
        self.assertNotIn("old_serial_hash", p)
        b = ping(v=4, unit="3751", event="live_prepare", trial=True)
        del b["serial"]
        self.assertEqual(ls.validate(b)["event"], "live_prepare")
        self.assertEqual(ls.validate(dict(b, event="live_install"))["event"], "live_install")
        self.assertEqual(ls.validate(dict(b, unit=""))["unit"], "")
        for bad in (dict(b, serial=SERIAL), dict(b, unit="37512"), dict(b, unit="ZZZZ"), dict(b, unit="3751 "),
                    dict(b, event="live"), dict(b, event=1)):
            with self.assertRaises(ValueError):
                ls.validate(bad)
        # an old client: its serial becomes the unit at once, only the old keyed hash form goes on to the store
        old = ls.validate(ping(v=3, serial="AB12S3456YCD", trial=False))
        self.assertEqual((old["unit"], old["event"]), ("3751", ""))

    def test_old_rows_follow_the_projector(self):
        """Rows stored under the old keyed hash of a serial move to the key of model and unit at that projector's next
        ping of an old client; a v 4 ping of it later is the same projector. The serial is stored nowhere."""
        t = 1000 * DAY
        s = self.store
        s.db.execute("INSERT INTO pings2 VALUES (?, ?, ?, 'goat_elegant', 'G0130', '1.0.8', 1000899, 'b', 'stable', 'RU', '')",
                     ("2026-11-20", s.h("id", ID1), s.h("serial", SERIAL)))
        s.db.execute("INSERT INTO pings2 VALUES (?, ?, ?, 'goat_elegant', 'G0130', '1.0.8', 1000899, 'b', 'stable', 'RU', '')",
                     ("2026-11-20", s.h("id", ID3), s.h("serial", "OTHER0000001")))
        s.db.commit()
        s.add(ls.validate(ping(ID1, v=3, trial=False)), "RU", now=t - DAY)
        new = s.unit_hash("G0130", ls.unit_of(SERIAL))
        keys = sorted(r[0] for r in s.db.execute("SELECT serial_hash FROM pings2"))
        self.assertEqual(keys.count(new), 2)
        self.assertIn(s.h("serial", "OTHER0000001"), keys)          # another projector keeps its old key until then
        self.assertNotIn(s.h("serial", SERIAL), keys)
        b = ping(ID2, v=4, unit=ls.unit_of(SERIAL), trial=False)
        del b["serial"]
        s.add(ls.validate(b), "RU", now=t)
        self.assertEqual(json.loads(s.stats(now=t))["active"]["30"]["units"], 2)
        self.assertNotIn(SERIAL.encode(), open(self.db, "rb").read())
        # the same unit on another model is another projector
        self.assertNotEqual(s.unit_hash("G0082", "3751"), s.unit_hash("G0130", "3751"))
        self.assertEqual(s.unit_hash("g0130", "3751"), s.unit_hash("G0130", "3751"))
        self.assertEqual(s.unit_hash("G0130", ""), "")

    def test_live_events_apart(self):
        """The two pings of the Lumen OS Live flow are counted apart, never as projectors running Lumen OS."""
        t = 1000 * DAY
        b = ping(ID1, v=4, unit="3751", event="live_prepare", trial=True, model="g0111", xgimi_model="G0111",
                 version="x50-1.0.11", version_code=0)
        del b["serial"]
        self.store.add(ls.validate(b), "RU", now=t)
        self.store.add(ls.validate(b), "RU", now=t)                                     # once a day
        self.store.add(ls.validate(dict(b, id=ID2, event="live_install")), "RU", now=t)
        st = json.loads(self.store.stats(now=t))
        self.assertEqual(st["active"]["7"]["units"], 0)
        self.assertEqual(st["new_daily"], [])
        self.assertEqual([(r["event"], r["units"]) for r in st["live_daily"]], [("live_install", 1), ("live_prepare", 1)])
        self.assertEqual(sqlite3.connect(self.db).execute("SELECT COUNT(*) FROM updates2").fetchone()[0], 0)

    def test_no_raw_identifiers_stored(self):
        self.store.add(ls.validate(ping(method="first")), "RU", now=1000 * DAY)
        con = sqlite3.connect(self.db)
        dump = "\n".join(con.iterdump())
        self.assertNotIn(ID1, dump)
        self.assertNotIn(SERIAL, dump)
        cols = [r[1] for r in con.execute("PRAGMA table_info(pings2)")]
        self.assertNotIn("ip", " ".join(cols))
        self.assertNotIn("city", cols)
        self.assertEqual(con.execute("SELECT country FROM pings2").fetchone(), ("RU",))

    def test_registry(self):
        """FAMILIES and NAMES are the device registry (devices/<codename>/device.conf), every supported device."""
        sys.path.insert(0, os.path.join(GSI, "tools", "devices"))
        import devices
        fam, names = {}, {}
        for code, e in devices.load(GSI).items():
            old = devices.layered.old_name(GSI, code)   # the names units already send (goat_elegant)
            for m in e["models"]:
                fam.setdefault(devices.family(e), {})[m] = old
                # every model code (reports and licences carry it) has its label: the name with the code
                self.assertRegex(ls.LABELS[m.lower()], r"^\S+ .+ \((.+, )?%s(, .+)?\)$" % m)
            names[old] = e["name"]
            self.assertTrue(ls.LABELS[old].startswith(e["name"].split()[0] + " "), old)
        self.assertEqual(ls.FAMILIES, fam)
        self.assertEqual(ls.NAMES, names)

    def test_counts_and_updates(self):
        t = 1000 * DAY
        s = self.store
        s.add(ls.validate(ping(ID1, version="1.0.7", version_code=1000799, method="first")), now=t - 20 * DAY)
        s.add(ls.validate(ping(ID1, version="1.0.8", version_code=1000899, prev_version="1.0.7",
                               prev_version_code=1000799, method="ota_delta")), now=t - 2 * DAY)
        s.add(ls.validate(ping(ID1, version="1.0.8", version_code=1000899)), now=t - 2 * DAY)
        # same projector, reset: new install id, same serial
        s.add(ls.validate(ping(ID3, version="1.0.8", version_code=1000899, method="first")), now=t - 1 * DAY)
        s.add(ls.validate(ping(ID2, serial="Z9XSERIAL", model="mt5877", xgimi_model="G0082", version="1.0.8",
                               version_code=10009, channel="stable")), "DE", now=t)
        st = json.loads(s.stats(now=t))
        a7 = st["active"]["7"]
        self.assertEqual((a7["units"], a7["ids"]), (2, 3))
        self.assertEqual({(r["model"], r["xgimi_model"]) for r in a7["by_model"]},
                         {("goat_elegant", "G0130"), ("horse_popular", "G0082")})
        self.assertIn({"country": "DE", "units": 1}, a7["by_country"])
        # the reset projector counts once in every breakdown (by its serial), not once per install id
        self.assertEqual(sum(r["units"] for r in a7["by_version"] if r["model"] == "goat_elegant"), 1)
        self.assertEqual(sum(r["units"] for r in st["daily"] if r["model"] == "goat_elegant"
                             and r["day"] == st["daily"][-1]["day"]), 0)
        self.assertNotIn("by_city", a7)
        self.assertEqual(st["pairs"], [{"model": "goat_elegant", "from_version": "1.0.7", "to_version": "1.0.8",
                                        "method": "ota_delta", "units": 1}])
        self.assertEqual(st["reinstalled"], 1)
        # two projectors new in the history: the reset one is not new again, and "first" is no update
        self.assertEqual(sum(r["units"] for r in st["new_daily"]), 2)
        self.assertNotIn("first", {r["method"] for r in st["updates_daily"]})
        self.assertEqual(st["names"]["g0111"], "XGIMI X50 Ultra")
        # old rows are pruned
        s.add(ls.validate(ping(ID2)), now=t + ls.KEEP_DAYS * DAY)
        self.assertEqual(sqlite3.connect(self.db).execute("SELECT COUNT(*) FROM pings2").fetchone()[0], 2)

    def test_trial_and_installed_one_projector(self):
        """A DSU trial run and the installed system of one projector on the same day (two install ids, one serial):
        one projector in the day, in the window, in the new ones; the installed row stands for it."""
        t = 1000 * DAY
        s = self.store
        s.add(ls.validate(ping(ID1, v=3, trial=True, model="g0111", xgimi_model="G0111", version="x50-1.0.10-beta3",
                               version_code=0, method="first")), "RU", now=t)
        s.add(ls.validate(ping(ID2, v=3, trial=False, model="g0111", xgimi_model="G0111", version="x50-1.0.10-beta4",
                               version_code=0, method="first")), "RU", now=t)
        # a second projector, trial only
        s.add(ls.validate(ping(ID3, v=3, trial=True, serial="CL45OTHER", model="horse_popular", xgimi_model="G0155",
                               version="rs30-1.0.10-beta1", version_code=0)), "AT", now=t)
        st = json.loads(s.stats(now=t))
        a7 = st["active"]["7"]
        self.assertEqual((a7["units"], a7["ids"]), (2, 3))
        self.assertEqual(sorted((r["model"], r["kind"], r["units"]) for r in a7["by_kind"]),
                         [("g0111", "installed", 1), ("g0155", "trial", 1)])
        self.assertEqual(sorted((r["model"], r["version"], r["channel"], r["units"]) for r in st["daily"]),
                         [("g0111", "x50-1.0.10-beta4", "beta", 1), ("g0155", "rs30-1.0.10-beta1", "beta", 1)])
        self.assertEqual(sum(r["units"] for r in st["new_daily"]), 2)
        self.assertEqual(sum(r["units"] for r in a7["by_country"]), 2)

    def test_migration_v2(self):
        """A schema 2 database (the VPS until 2026-11-13): backed up first, then the kind column, the channel from
        the version and the registry codename; no row is lost or added."""
        db = os.path.join(self.tmp, "v2.db")
        con = sqlite3.connect(db)
        con.executescript("""
CREATE TABLE pings2 (day TEXT NOT NULL, id_hash TEXT NOT NULL, serial_hash TEXT NOT NULL, model TEXT NOT NULL,
  xgimi_model TEXT NOT NULL, version TEXT NOT NULL, version_code INTEGER NOT NULL, build TEXT NOT NULL,
  channel TEXT NOT NULL, country TEXT NOT NULL, PRIMARY KEY (day, id_hash));
CREATE TABLE updates2 (day TEXT NOT NULL, id_hash TEXT NOT NULL, serial_hash TEXT NOT NULL, model TEXT NOT NULL,
  from_version TEXT NOT NULL, from_code INTEGER NOT NULL, to_version TEXT NOT NULL, to_code INTEGER NOT NULL,
  method TEXT NOT NULL, PRIMARY KEY (id_hash, from_code, to_code));
INSERT INTO pings2 VALUES ('2026-11-11', 'a', 's1', 'goat_elegant', 'G0130', '1.0.10-beta9', 1001009, 'b', 'stable', 'RU');
INSERT INTO pings2 VALUES ('2026-11-12', 'b', 's2', 'horse_popular', 'G0111', 'x50-1.0.10-beta3', 0, 'b', 'stable', 'RU');
INSERT INTO pings2 VALUES ('2026-11-12', 'c', 's3', 'horse_popular', 'G0082', '1.0.10', 10012, 'b', 'beta', 'RU');
INSERT INTO updates2 VALUES ('2026-11-12', 'b', 's2', 'horse_popular', '', 0, 'x50-1.0.10-beta3', 0, 'first');
INSERT INTO updates2 VALUES ('2026-11-12', 'c', 's3', 'mt5877', '1.0.9', 10011, '1.0.10', 10012, 'ota_delta');
""")
        con.commit()
        con.close()
        st = ls.Store(db, b"k", now=1000 * DAY)
        self.assertTrue(st.backup and os.path.exists(st.backup))
        bk = sqlite3.connect(st.backup)
        self.assertEqual(bk.execute("SELECT COUNT(*) FROM pings2").fetchone()[0], 3)
        self.assertEqual(bk.execute("PRAGMA user_version").fetchone()[0], 0)
        con = sqlite3.connect(db)
        self.assertEqual(con.execute("PRAGMA user_version").fetchone()[0], ls.SCHEMA_VERSION)
        self.assertEqual(con.execute("SELECT id_hash, model, channel, kind FROM pings2 ORDER BY id_hash").fetchall(),
                         [("a", "goat_elegant", "beta", ""), ("b", "g0111", "beta", ""),
                          ("c", "horse_popular", "stable", "")])
        self.assertEqual(con.execute("SELECT id_hash, model FROM updates2 ORDER BY id_hash").fetchall(),
                         [("b", "g0111"), ("c", "horse_popular")])
        self.assertEqual(con.execute("SELECT COUNT(*) FROM updates2").fetchone()[0], 2)
        # a second start migrates nothing and makes no second backup
        self.assertIsNone(ls.Store(db, b"k").backup)

    def test_github_classification(self):
        """Release tags of every model and the Lumen Installer repository get their device, installer APKs count as
        installer downloads and the installer's device index as its starts."""
        sys.path.insert(0, os.path.join(GSI, "tools", "stats"))
        import github_downloads as gd
        for tag, dev in (("x50-1.0.10-beta3", "g0111"), ("x50max-1.0.10-beta3", "g0100"), ("x50", "g0111"),
                         ("rs30-1.0.10-beta1", "g0155"), ("play6-1.0.10-beta2", "dragon_healthy"),
                         ("z9x-hb-1.0.10-beta11", "goat_elegant"), ("z9x-1.0.10", "horse_popular"), ("v1.0.7", "horse_popular"),
                         ("lumen-installer-v1.0.1", "installer"), ("lumen-installer-index", "installer")):
            self.assertEqual(gd.device(tag), dev, tag)
        self.assertEqual(gd.kind("lumen-installer-0.5.apk"), "installer")
        self.assertEqual(gd.kind("devices.json"), "manifest")
        self.assertEqual(gd.kind("index.x509.pem"), "other")
        rows = gd.rows(gd.installer_tags([{"tag_name": "index", "prerelease": False, "published_at": "2026-11-12T00:00:00Z",
                                            "assets": [{"name": "devices.json", "download_count": 14}]}]), "2026-11-13")
        self.assertEqual((rows[0]["tag"], rows[0]["device"], rows[0]["channel"], rows[0]["kind"]),
                         ("lumen-installer-index", "installer", True, "manifest"))
        self.assertRegex(gd.utc_day(), r"^\d{4}-\d{2}-\d{2}$")

    def test_rate_limit(self):
        r = ls.RateLimit()
        self.assertTrue(all(r.allow("a", now=0) for _ in range(ls.RATE_MAX)))
        self.assertFalse(r.allow("a", now=1))
        self.assertTrue(r.allow("b", now=1))
        self.assertTrue(r.allow("a", now=ls.RATE_WINDOW + 1))

    def test_geo_without_db(self):
        self.assertEqual(ls.Geo("").lookup("8.8.8.8"), "")
        self.assertEqual(ls.Geo("/nonexistent").lookup("192.0.2.1"), "")

    def test_city_column_dropped(self):
        db = os.path.join(self.tmp, "old.db")
        con = sqlite3.connect(db)
        con.execute("CREATE TABLE pings2 (day TEXT NOT NULL, id_hash TEXT NOT NULL, serial_hash TEXT NOT NULL, "
                    "model TEXT NOT NULL, xgimi_model TEXT NOT NULL, version TEXT NOT NULL, version_code INTEGER "
                    "NOT NULL, build TEXT NOT NULL, channel TEXT NOT NULL, country TEXT NOT NULL, city TEXT NOT "
                    "NULL, PRIMARY KEY (day, id_hash))")
        con.execute("INSERT INTO pings2 VALUES ('2026-11-04', 'h', 's', 'm', 'x', '1', 1, 'b', 'stable', 'RU', 'Omsk')")
        con.commit()
        con.close()
        ls.Store(db, b"k")
        con = sqlite3.connect(db)
        self.assertNotIn("city", [r[1] for r in con.execute("PRAGMA table_info(pings2)")])
        self.assertEqual(con.execute("SELECT country FROM pings2").fetchall(), [("RU",)])
        self.assertNotIn(b"Omsk", open(db, "rb").read())

    def test_dumps_counter(self):
        """Dumps of Lumen Installer: one projector once by the keyed hash of model and unit (the ping's), per model and
        stock version, the serial never stored, unknown model codes kept as they come."""
        now = 1_794_000_000
        unit = ls.unit_of(SERIAL)
        for code, u, model, version in (("LR-AAAAAA", unit, "g0111", "6.17.12"), ("LR-BBBBBB", unit, "g0111", "6.17.12"),
                                        ("LR-CCCCCC", ls.unit_of("OTHER12345"), "g0111", "6.18.1"), ("LR-DDDDDD", "", "x0999", "1.2.3")):
            self.store.add_dump({"code": code, "model": model, "version": version, "bytes": 25_000_000}, u, now)
        self.store.add_dump({"code": "LR-AAAAAA", "model": "g0111", "version": "6.17.12"}, unit, now)   # once per code
        d = json.loads(self.store.stats(now=now))["dumps"]
        self.assertEqual((d["units"], d["sent"], d["mb"]), (3, 4, 100.0))
        self.assertEqual(d["by_model"], [{"model": "g0111", "units": 2, "sent": 3, "last": ls.today(now).isoformat(),
                                          "name": "XGIMI X50 Ultra", "mb": 75.0},
                                         {"model": "x0999", "units": 1, "sent": 1, "last": ls.today(now).isoformat(),
                                          "name": "", "mb": 25.0}])
        self.assertEqual(d["by_version"], [{"model": "g0111", "version": "6.17.12", "units": 1},
                                           {"model": "g0111", "version": "6.18.1", "units": 1},
                                           {"model": "x0999", "version": "1.2.3", "units": 1}])
        self.store.add(ls.validate(ping(model="horse_popular", xgimi_model="G0111")), "", now)
        con = sqlite3.connect(self.db)
        sh = {r[0] for r in con.execute("SELECT serial_hash FROM dumps")}
        self.assertIn(con.execute("SELECT serial_hash FROM pings2").fetchone()[0], sh)   # the same unit as its pings
        self.assertNotIn(SERIAL.encode(), open(self.db, "rb").read())
        # kept DUMP_KEEP_DAYS
        self.store.add_dump({"code": "LR-EEEEEE", "model": "g0100", "version": "1"}, "0a1b", now + ls.DUMP_KEEP_DAYS * DAY + DAY)
        self.assertEqual(json.loads(self.store.stats(now=now + ls.DUMP_KEEP_DAYS * DAY + DAY))["dumps"]["sent"], 1)
        self.assertEqual(ls.xgimi_name("G0082"), "XGIMI Z9X")
        self.assertEqual(ls.xgimi_name("g0148"), "XGIMI Z9X HB")

    def test_http(self):
        srv = ThreadingHTTPServer(("127.0.0.1", 0), ls.make_handler(self.store, ls.RateLimit(), FakeGeo()))
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        base = "http://127.0.0.1:%d/lumen/v1/" % srv.server_address[1]

        def post(body, cf=None):
            h = {"Content-Type": "application/json"}
            if cf:
                h["X-Lumen-CF"] = cf
            req = urllib.request.Request(base + "ping", data=body, headers=h)
            try:
                return urllib.request.urlopen(req).status
            except urllib.error.HTTPError as e:
                return e.code
        self.assertEqual(post(json.dumps(ping()).encode(), cf="203.0.113.9"), 204)
        self.assertEqual(post(b"{"), 400)
        self.assertEqual(post(b"x" * (ls.MAX_BODY + 1)), 413)
        s = json.loads(urllib.request.urlopen(base + "stats").read())
        self.assertEqual(s["active"]["7"]["units"], 1)
        self.assertEqual(s["active"]["7"]["by_country"], [{"country": "RU", "units": 1}])
        srv.shutdown()


if __name__ == "__main__":
    unittest.main()
