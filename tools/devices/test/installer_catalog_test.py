#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""installer_catalog_test.py: the catalog of Lumen Installer against the published releases.

    python3 tools/devices/test/installer_catalog_test.py           the recorded snapshots (catalog_fixture*/)
    LI_CATALOG_LIVE=1 python3 tools/devices/test/installer_catalog_test.py   also GitHub now (read only)

Every published stable and beta of every projector appears with the right channel, way (trial / computer), files and
stock versions; a trial starts from the newest beta (a stable trial build only on stock versions no beta takes); every
trial build carries the reader of the projector's own vendor files, else the build stops; a trial build is offered to a
model only when its image names the model (ro.lumen.models); a model with no build is absent; broken releases stop the
build; the remote erofs lookups agree with mkfs.erofs images; the strict format and the signature hold. Exit 0 only if all pass.
"""
import contextlib
import io
import copy
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(os.path.abspath(__file__)).parent
G = HERE.parents[2]
sys.path.insert(0, str(G / "tools" / "devices"))
import installer_catalog as ic  # noqa: E402

# what was published on 2026-11-15 after HB 1.0.10-beta16 (build --record), and on 2026-11-13, when the Z9X and HB
# betas had no reader of the projector's own vendor files yet (readers.json: lookups of those images, 2026-11-15).
# models.json: ro.lumen.models of the eight trial images, read on 2026-12-01 from the three still published (the
# TITAN betas); the other five were deleted from the releases by then, theirs is the prop line of the tree they were
# built from (2026-11-15). The 2026-11-13 images predate ro.lumen.models (76edd6d8a, 2026-11-14): OLD's models.json
# names none for the three with a reader (X50, X50 Max, RS30 betas, all deleted since)
FIX = HERE / "catalog_fixture_1115"
OLD = HERE / "catalog_fixture"
FAILED = []
GH = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/"


def check(ok, what):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILED.append(what)


def build_from(fix):
    return ic.build(serial=1, net=ic.Net(str(fix)))


def dies(fn, text=None):
    """fn stops the build (exit 2), with text in what it says when text is given"""
    err = io.StringIO()
    try:
        with contextlib.redirect_stderr(err):
            fn()
    except SystemExit as e:
        return e.code == 2 and (text is None or text in err.getvalue())
    return False


def builds(c, code):
    for e in c["models"]:
        if e["model"] == code:
            return {b["channel"]: b for b in e["builds"]}, e
    return None, None


# what was published on 2026-11-15 (FIX): model -> channel -> (version, tag, image, way, install, stock). The Z9X and
# the HB G0130 also have a published stable release (LEFT_OUT), which a trial no longer starts from.
Z9X_STOCK = ["v6.15.58", "v6.15.62", "v6.15.19"]
WANT = {
    "G0082": {"beta": ("1.0.11-beta9", "z9x-1.0.11-beta9", "lumen-os-1.0.11-beta9-nogms-system.img", "trial", True, Z9X_STOCK)},
    "G0130": {"beta": ("1.0.10-beta16", "z9x-hb-1.0.10-beta16", "lumen-os-hb-1.0.10-beta16-nogms-system.img", "trial", True,
                       ["v6.16.24", "v6.17.12"])},
    "G0148": {"beta": ("1.0.10-beta16", "z9x-hb-1.0.10-beta16", "lumen-os-hb-1.0.10-beta16-nogms-system.img", "trial", True, ["v6.17.12"])},
    "G0111": {"beta": ("1.0.10-beta8", "x50-1.0.10-beta8", "lumen-os-x50-1.0.10-beta8-nogms-system.img", "trial", True, ["v1.2.64", "v1.2.54"])},
    "G0100": {"beta": ("1.0.10-beta8", "x50max-1.0.10-beta8", "lumen-os-x50max-1.0.10-beta8-nogms-system.img", "trial", True,
                       ["v1.2.64", "v1.2.54"])},
    "G0155": {"beta": ("1.0.10-beta6", "rs30-1.0.10-beta6", "system_dsu.img", "trial", False, ["v1.2.28", "v1.1.42", "v1.1.78", "v1.1.66"])},
    "G0058": {"stable": ("1.0.10", "play6-1.0.10", "lumen-os-play6-1.0.10-nogms-system.img", "computer", False, ["v1.7.116", "v1.8.127"])},
}
LEFT_OUT = {"G0082": "z9x-1.0.10", "G0130": "z9x-hb-1.0.9"}


def published_cases(c, rels, exact):
    sizes = {(r["tag_name"], a["name"]): a["size"] for r in rels for a in r["assets"]}
    pre = {r["tag_name"]: r["prerelease"] for r in rels}
    for code, chans in WANT.items():
        got, e = builds(c, code)
        check(got is not None, "%s is in the catalog" % code)
        if got is None:
            continue
        check(set(got) == set(chans), "%s channels %s (want %s)" % (code, sorted(got), sorted(chans)))
        for ch, (v, tag, img, way, inst, stock) in chans.items():
            b = got.get(ch)
            if not b:
                continue
            t = b["image"][len(GH):].split("/")[0]
            if exact:
                check(b["version"] == v and t == tag and b["image"] == GH + tag + "/" + img, "%s %s is %s (%s)" % (code, ch, v, b["image"]))
                check(b["install"] == inst, "%s %s install from the trial %s" % (code, ch, inst))
            check(b["way"] == way and b["edition"] == "nogms", "%s %s way %s" % (code, ch, way))
            check(pre.get(t) == (ch == "beta"), "%s %s: the release %s is a %s" % (code, ch, t, "pre-release" if ch == "beta" else "release"))
            check(b["size"] == sizes.get((t, b["image"].rsplit("/", 1)[1])) and b["sums"] == GH + t + "/SHA256SUMS",
                  "%s %s size and SHA256SUMS of the release" % (code, ch))
            check(b["stock"] == stock, "%s %s stock %s" % (code, ch, b["stock"]))
    for code in ("G0118",):
        check(builds(c, code)[0] is None, "%s (no build published) is not in the catalog" % code)
    if exact:
        for code, tag in LEFT_OUT.items():
            check(pre.get(tag) is False and "stable" not in (builds(c, code)[0] or {}),
                  "%s: the stable release %s is published, a trial starts from the beta" % (code, tag))
    tags = [b["image"][len(GH):].split("/")[0] for e in c["models"] for b in e["builds"]]
    check(not any(x in t for t in tags for x in ("kst", "diag", "play6-beta1")), "test builds (kst, diag) are never builds: %s" % tags)


def files_cases(c, t):
    """catalog.json (Lumen Installer 1.0.3: G codes only) and catalog-v2.json (1.0.4: every capital letter), one build,
    each file checked against its own live serial"""
    ch = ic.for_file(c, 2)
    v1, v2 = ic.for_file(ch, 1), ic.for_file(ch, 2)
    check([e["model"] for e in v1["models"]] == [e["model"] for e in c["models"] if e["model"][0] == "G"] and v1["serial"] == v2["serial"]
          and [e["model"] for e in v2["models"] if e["model"][0] != "G"] == ["H0061", "H0062", "H0063"] and v2 == ch,
          "files: catalog.json leaves the H0061, H0062 and H0063 rows out, catalog-v2.json keeps them, one serial")
    for what, x, v, good in (("H rows in catalog.json", ch, 1, False), ("H rows in catalog-v2.json", ch, 2, True),
                             ("catalog.json without them", v1, 1, True)):
        try:
            ic.strict(x, v)
            check(good, "strict %s: taken" % what)
        except ValueError:
            check(not good, "strict %s: refused" % what)
    for code in ("h0062", "GH062", "H00620", "H062"):
        x = copy.deepcopy(v2)
        x["models"][[e["model"] for e in x["models"]].index("H0062")]["model"] = code
        try:
            ic.strict(x, 2)
            check(False, "strict catalog-v2.json refuses the model code %r" % code)
        except ValueError:
            check(True, "strict catalog-v2.json refuses the model code %r" % code)
    # both files from one build, the published names, the same rows while no other letter is published
    out = t / "out"
    check(ic.main(["x", "build", "--serial", "50", "--from", str(FIX), "--out-dir", str(out)]) == 0
          and json.loads((out / "catalog.json").read_text()) == dict(v1, serial=50)
          and json.loads((out / "catalog-v2.json").read_text()) == dict(ch, serial=50),
          "build --out-dir: catalog.json (G rows) and catalog-v2.json (every row), serial 50")
    check(ic.main(["x", "check", str(out / "catalog-v2.json"), "--from", str(FIX)]) == 0
          and ic.main(["x", "check", str(out / "catalog.json"), "--from", str(FIX)]) == 0, "check: each file against a fresh build")
    # the signature and the strict rules of each file: an H row verifies only as catalog-v2.json
    for name in ("catalog.json", "catalog-v2.json"):
        f = t / "sv" / name
        f.parent.mkdir(exist_ok=True)
        f.write_bytes(ic.dump(dict(ch, serial=51)))
        ic.main(["x", "sign", str(f), "--key", str(t / "k.pk8")])
        rc = ic.main(["x", "verify", str(f), str(f) + ".sig", str(t / "k.x509.pem")])
        check(rc == (0 if name == "catalog-v2.json" else 1), "verify %s with an H row: rc %d" % (name, rc))
    g = t / "sv" / "any.json"
    g.write_bytes(ic.dump(dict(ch, serial=51)))
    ic.main(["x", "sign", str(g), "--key", str(t / "k.pk8")])
    check(ic.main(["x", "verify", str(g), str(g) + ".sig", str(t / "k.x509.pem"), "--v2"]) == 0, "verify --v2 under any name")
    # check reads each file with its own rows (a tree whose build has the H0062 row)
    real = ic.build
    ic.build = lambda serial=None, net=None, published=None: dict(copy.deepcopy(ch), serial=int(serial))
    try:
        k = t / "chk"
        k.mkdir()
        (k / "catalog-v2.json").write_bytes(ic.dump(dict(ch, serial=70)))
        (k / "catalog.json").write_bytes(ic.dump(dict(v1, serial=70)))
        (k / "h.json").write_bytes(ic.dump(dict(ch, serial=70)))
        rc = [ic.main(["x", "check", str(k / n)] + a) for n, a in (("catalog-v2.json", []), ("catalog.json", []), ("h.json", ["--v2"]),
                                                                    ("h.json", []))]
        check(rc == [0, 0, 0, 1], "check: catalog-v2.json with the H0062 row, catalog.json without it, --v2 by flag: %s" % rc)
    finally:
        ic.build = real

    # serial rules per file, each against its own live copy
    live = t / "live"
    live.mkdir()

    def put(v, serial, edit=None):
        x = dict(copy.deepcopy(ic.for_file(c, v)), serial=serial)
        if edit:
            edit(x)
        (live / ic.FILES[v]).write_bytes(ic.dump(x))

    def run(serial, *outs):
        try:
            return ic.main(["x", "build", "--serial", str(serial), "--from", str(FIX), "--live", str(live)] + list(outs))
        except SystemExit as e:
            return e.code
    o1, o2 = ["--out", str(t / "o1.json")], ["--out-v2", str(t / "o2.json")]
    put(1, 60)
    put(2, 60)
    check(run(60, *o1, *o2) == 0, "live: the same rows at the same serial are taken")
    check(run(59, *o1) == 2 and run(59, *o2) == 2, "live: an older serial stops the build, per file")
    put(2, 60, lambda x: x["models"].pop())
    check(run(60, *o2) == 2 and run(61, *o2) == 0, "live: changed rows need a newer serial")
    put(1, 10)
    put(2, 90)
    check(run(50, *o1) == 0 and run(50, *o2) == 2 and run(95, *o1, *o2) == 0,
          "live: each file against its own serial (catalog.json 10, catalog-v2.json 90)")


def live_cases(c, t):
    """Lumen Installer 1.0.15 knows no model and no maker: in catalog-v3.json every row carries its match rules and its
    stock system's facts from vendors/<vendor>/live.conf, and the catalog its makers; catalog.json and catalog-v2.json
    stay exactly what the older apps read (no live keys, no makers), and a projector of another maker (JMGO KD11CN) is
    a row of catalog-v3.json only"""
    xg = ic.live_conf("xgimi")
    check({k: xg[k] for k in ic.LEGACY} == ic.LEGACY and set(xg) == set(ic.LEGACY),
          "LEGACY = vendors/xgimi/live.conf (the facts apps 1.0.3 to 1.0.14 have in code)")
    v3 = ic.for_file(c, 3)
    g = builds(v3, "G0130")[1]
    check(g["match"] == [{"all": [{"prop": "ro.boot.xgimi.modelname", "equals": "G0130"}]},
                         {"all": [{"prop": "ro.xgimi.modelname", "equals": "G0130"}]}]
          and g["maker"] == "XGIMI" and g["stock_prop"] == "ro.vendor.build.version.incremental"
          and g["root"] == {"route": "service", "cmd_prop": "vendor.xgimi.system.debug.cmd", "service": "debugserver",
                            "trigger_prop": "vendor.xgimi.system.debugserver"}
          and g["product_prop"] == "ro.vendor.xgimi.product.name" and g["config_file"] == "/mnt/vendor/xgimiconfig/G0130/system.ini",
          "catalog-v3.json: an XGIMI row says its match rules, maker, stock property, root route, product and config file")
    check("config_file" not in builds(v3, "G0082")[1], "no config file for a row without config_check")
    check([m["maker"] for m in v3.get("makers", [])] == ["JMGO", "XGIMI"] and "makers" not in ic.for_file(c, 2)
          and "makers" not in ic.for_file(c, 1), "makers: every live.conf, in catalog-v3.json only")
    for v in (1, 2):
        x = ic.for_file(c, v)
        check(all(not any(k in e for k in ic.LIVE_KEYS) for e in x["models"]), "catalog file %d: no live keys" % v)
    check([e["model"] for e in v3["models"]] == [e["model"] for e in ic.for_file(c, 2)["models"]]
          and [{k: x for k, x in e.items() if k not in ic.LIVE_KEYS} for e in v3["models"]] == ic.for_file(c, 2)["models"],
          "catalog-v3.json = catalog-v2.json plus the live keys while no other maker is published")
    ic.strict(v3, 3)
    # a JMGO row: catalog-v3.json only
    kd = ic.registry.get(str(G), "kd11cn")
    conf = ic.read_conf(G / "devices" / "kd11cn" / "catalog.conf")
    jl = ic.live_keys(ic.live_conf("jmgo"), "KD11CN", False)
    check(jl == {"match": [{"all": [{"prop": "ro.boot.jmgo.device", "equals": "KD11CN"}]}], "maker": "JMGO",
                 "stock_prop": "ro.vendor.build.version.incremental", "root": {"route": "adb"}},
          "live keys of KD11CN: its own property, its maker, its stock adb: %s" % jl)
    note = ic.notes_of(conf)
    check(list(note) == ["en", "ru"] and "JMGO" in note["en"] and kd["hardware"] == "mt9952", "KD11CN note en first, board mt9952")
    j = copy.deepcopy(builds(c, "G0155")[1])
    j.update(model="KD11CN", name="JMGO N5S Ultra Max", board="mt9952", stock=[{"version": "1.1.52.6", "install": False}], **jl)
    j["note"] = note
    for b in j["builds"]:
        b.update(stock=["1.1.52.6"], install=False, clears_leftovers=False)
    c3 = dict(c, models=c["models"] + [j])
    w1, w2, w3 = (ic.for_file(c3, v) for v in (1, 2, 3))
    check("KD11CN" not in [e["model"] for e in w1["models"] + w2["models"]] and w3["models"][-1] == j
          and w1 == ic.for_file(c, 1) and w2 == ic.for_file(c, 2), "files: the KD11CN row in catalog-v3.json only, the older files unchanged")
    ic.strict(w3, 3)
    # an XGIMI code with other live facts, or a note: catalog-v3.json only
    x = copy.deepcopy(builds(v3, "G0155")[1])
    x["root"] = {"route": "adb"}
    y = copy.deepcopy(builds(v3, "G0155")[1])
    y["note"] = {"en": "x"}
    check(ic.needs(builds(v3, "G0155")[1]) == 1 and ic.needs(builds(v3, "H0062")[1]) == 2 and ic.needs(x) == 3 and ic.needs(y) == 3
          and ic.needs(j) == 3, "needs: XGIMI G row 1, H row 2, other root or a note 3, KD11CN 3")
    for what, cat, v in (("KD11CN in catalog-v2.json", c3, 2), ("KD11CN in catalog.json", c3, 1)):
        try:
            ic.strict(cat, v)
            check(False, "strict: %s taken" % what)
        except ValueError:
            check(True, "strict: %s refused" % what)
    for k, bad in (("root", {"route": "su"}), ("root", {"route": "service", "service": "x"}), ("maker", "<b>"),
                   ("match", []), ("match", [{"all": [{"prop": "ro.boot.jmgo.device", "equals": "KD12CN"}]}]),
                   ("match", [{"all": [{"prop": "ro boot", "equals": "KD11CN"}]}]),
                   ("match", [{"all": [{"prop": "ro.a.b", "equals": "KD11CN", "matches": "K.*"}]}]),
                   ("match", [{"all": [{"prop": "ro.a.b", "equals": "KD11CN"}, {"prop": "ro.c.d", "matches": "("}]}]),
                   ("config_file", "/mnt/../x"), ("note", {"ru": "x"}), ("note", {"en": "x" * 401}),
                   ("model", "KD1"), ("model", "kd11cn"), ("model", "KD11CNKD11CNK")):
        z = copy.deepcopy(w3)
        z["models"][-1][k] = bad
        try:
            ic.strict(z, 3)
            check(False, "strict catalog-v3.json takes %s=%r" % (k, bad))
        except ValueError:
            check(True, "strict catalog-v3.json refuses %s=%r" % (k, bad))
    # a code with a small letter, even with its own rule that names it (Catalog.java CODE: capitals and digits)
    for code in ("kd11cn", "Kd11CN", "KD11cN"):
        z = copy.deepcopy(w3)
        z["models"][-1].update(model=code, match=[{"all": [{"prop": "ro.boot.jmgo.device", "equals": code}]}])
        try:
            ic.strict(z, 3)
            check(False, "strict catalog-v3.json takes the code %r with its own rule" % code)
        except ValueError:
            check(True, "strict catalog-v3.json refuses the code %r with its own rule" % code)
        check(ic.needs(z["models"][-1]) > 3, "needs: no file takes the code %r" % code)
    # a stock version without its v (another maker's form, 1.1.52.6): catalog-v3.json only, the apps before 1.0.15
    # read XGIMI's v1.1.42 form only
    nv = copy.deepcopy(ic.for_file(c, 2))
    r = builds(nv, "G0155")[1]
    r["stock"] = [dict(s, version=s["version"].lstrip("vV")) for s in r["stock"]]
    for b in r["builds"]:
        b["stock"] = [s.lstrip("vV") for s in b["stock"]]
    check(ic.needs(r) == 3 and ic.needs(builds(ic.for_file(c, 2), "G0155")[1]) == 1,
          "needs: a G row with stock %s only in catalog-v3.json, with its v in catalog.json" % [s["version"] for s in r["stock"]])
    for v in (1, 2):
        try:
            ic.strict(nv, v)
            check(False, "strict file %d takes a stock version without its v" % v)
        except ValueError:
            check(True, "strict file %d refuses a stock version without its v" % v)
    nocf = copy.deepcopy(w3)
    del builds(nocf, "G0130")[1]["config_file"]
    try:
        ic.strict(nocf, 3)
        check(False, "strict catalog-v3.json takes a config_check row without its config_file")
    except ValueError:
        check(True, "strict catalog-v3.json refuses a config_check row without its config_file")
    ok_rules = copy.deepcopy(w3)
    ok_rules["models"][-1]["match"] = [{"all": [{"prop": "ro.boot.jmgo.device", "equals": "KD11CN"},
                                                {"prop": "ro.build.fingerprint", "matches": "JMGO/KD11CN.*"}]}]
    ic.strict(ok_rules, 3)
    real = ic.registry.vendor_conf
    ic.registry.vendor_conf = lambda path: dict(real(path), root="su")
    try:
        check(dies(lambda: ic.live_conf("jmgo"), "root"), "a live.conf root the app does not know stops the build")
    finally:
        ic.registry.vendor_conf = real
    for lines, why in (("tag=a-{version}\nimage=s.img\nnote.ru=x\n", "a note without English"),
                       ("tag=a-{version}\nimage=s.img\nnote.en=%s\n" % ("x" * 401), "a note over 400 characters"),
                       ("tag=a-{version}\nimage=s.img\nnotes.en=x\n", "an unknown key")):
        f = t / "note.conf"
        f.write_text(lines)
        check(dies(lambda: ic.read_conf(f)), "catalog.conf: %s stops the build" % why)
    # build writes the three files; check and verify read catalog-v3.json by its name or --v3
    out = t / "out3"
    check(ic.main(["x", "build", "--serial", "52", "--from", str(FIX), "--out-dir", str(out)]) == 0
          and json.loads((out / "catalog-v3.json").read_text()) == dict(v3, serial=52)
          and json.loads((out / "catalog-v2.json").read_text()) == dict(ic.for_file(c, 2), serial=52)
          and ic.main(["x", "check", str(out / "catalog-v3.json"), "--from", str(FIX)]) == 0, "build --out-dir: catalog-v3.json too")
    f = t / "sv3" / "catalog-v3.json"
    f.parent.mkdir(exist_ok=True)
    f.write_bytes(ic.dump(dict(w3, serial=53)))
    ic.main(["x", "sign", str(f), "--key", str(t / "k.pk8")])
    g2 = t / "sv3" / "catalog-v2.json"
    g2.write_bytes(ic.dump(dict(w3, serial=53)))
    ic.main(["x", "sign", str(g2), "--key", str(t / "k.pk8")])
    check(ic.main(["x", "verify", str(f), str(f) + ".sig", str(t / "k.x509.pem")]) == 0
          and ic.main(["x", "verify", str(g2), str(g2) + ".sig", str(t / "k.x509.pem")]) == 1,
          "verify: the KD11CN row and the live keys only as catalog-v3.json")
    check(ic.version_of("x.json", ["--v3"]) == 3 and ic.version_of("a/catalog-v3.json", []) == 3 and ic.version_of("a/catalog-v2.json", []) == 2
          and ic.version_of("a/catalog.json", []) == 1, "version_of: names and flags")


# the TITAN betas in FIX: the trial-only beta1 of 2026-11-13 (system_dsu.img, no longer a build: catalog.conf names the
# updates release image since beta-1129b) and the first updates releases of 2026-11-29 (image, full OTA, the beta channel
# on the x50 tag): code, name, release, image sha256, device folder, stock product
TITAN = (("H0061", "XGIMI TITAN Noir", "titannoir-1.0.10-beta15", "9f5b703e015df372f2b96074e26f4d49f4b2a5afc4261f30e6f8ca57bae4b36d", "h0061", "Product_dianahy"),
         ("H0062", "XGIMI TITAN Noir Pro", "titanpro-1.0.10-beta16", "444b2876b8a282dd655f8bc455c01a9c03212444a1a8d0a1658372a2af21002f", "h0062", "Product_dianahypro"),
         ("H0063", "XGIMI TITAN Noir Max", "titanmax-1.0.10-beta16", "e0b8b9f37d7f900b4d494f343ecb5c108a58f00ee82b56a866d59d601e497f76", "h0063", "Product_dianahymax"))


def titan_cases(c, t):
    """the TITAN Noir, Noir Pro and Noir Max (model codes H0061, H0062, H0063): rows in catalog-v2.json only, the X50 way:
    the stock product check, install open on v1.3.38 and v1.3.44 only (the LIVE rows), the updates release image named by the beta
    channel, each release verified with its own model's certificates from installer.conf"""
    v1, v2 = ic.for_file(c, 1), ic.for_file(c, 2)
    check([e["model"] for e in v1["models"]] == [e["model"] for e in c["models"] if e["model"][0] == "G"],
          "TITAN: catalog.json is the build without them")
    check(sorted(e["model"] for e in v2["models"] if e["model"][0] != "G") == ["H0061", "H0062", "H0063"],
          "TITAN: catalog-v2.json = the G rows plus H0061, H0062 and H0063")
    for code, name, tag, sha, folder, prod in TITAN:
        got, e = builds(v2, code)
        pems = [(G / "devices" / folder / "certs" / n).read_text() for n in ("ota.x509.pem", "ota_next.x509.pem")]
        stock = [{"version": "v1.2.99", "install": False}, {"version": "v1.2.54", "install": False}, {"version": "v1.3.38", "install": True},
                 {"version": "v1.3.44", "install": True}]
        check(e is not None and e["name"] == name and e["board"] == "mt9681" and e["platform"] == "mt5877" and e["product"] == prod
              and not e["config_check"] and e["stock"] == stock and e["certs"] == pems and "refused" not in e,
              "TITAN %s entry: board, product %s, install on v1.3.38 and v1.3.44 only, its own certificates" % (code, prod))
        b = (got or {}).get("beta")
        ver = tag.split("-", 1)[1]
        img = "lumen-os-%s-nogms-system.img" % tag
        check(set(got or {}) == {"beta"} and b["version"] == ver and b["image"] == GH + tag + "/" + img
              and b["size"] == 1086758912 and b["sha256"] == sha and b["sums"] == GH + tag + "/SHA256SUMS" and b["way"] == "trial"
              and b["install"] and b["clears_leftovers"] and b["stock"] == ["v1.2.99", "v1.2.54", "v1.3.38"],
              "TITAN %s beta %s from %s (the updates release image, its install clears the XGIMI update leftovers)" % (code, ver, tag))
    try:
        ic.strict(v2, 2)
        check(True, "TITAN: catalog-v2.json with both rows passes the strict format")
    except ValueError as x:
        check(False, "TITAN: catalog-v2.json with the three rows passes the strict format: %s" % x)
    # each TITAN release is signed with its own model's key: the Max's SHA256SUMS under the Pro's tag stops the build
    d = t / "titan_swap"
    shutil.copytree(FIX, d)
    for n in ("SHA256SUMS", "SHA256SUMS.sig"):
        shutil.copy(d / "files" / TITAN[1][2] / n, d / "files" / TITAN[0][2] / n)
    check(dies(lambda: build_from(d)), "TITAN: the Max's signed SHA256SUMS under the Pro's release stops the build")


def dlp_cases(c):
    """the published DLP controller (Lumen OS Live 1.0.14 shows it on its Firmware versions card, the app names no
    model): the row of every model whose registry entry has dlp_controller carries it, word for word, no other row has
    the key, and the strict format refuses what Catalog.java's NAME rule refuses"""
    want = {m: d["dlp_controller"] for d in ic.registry.load(str(G)).values() if "dlp_controller" in d for m in d["models"]}
    got = {e["model"]: e["dlp_controller"] for e in c["models"] if "dlp_controller" in e}
    check(got == {m: p for m, p in want.items() if m in {e["model"] for e in c["models"]}} and got.get("H0063") == "TI DLPC8455"
          and got.get("G0111") == "TI DLPC8455" and "G0082" not in got and "G0130" not in got,
          "dlp: the rows of the models with a published controller carry the registry's, no other row: %s" % got)
    for bad in ("", "<b>TI</b>", "TI\nDLPC8455", "TI\x7fDLPC", "x" * 81, 8455, None):
        x = copy.deepcopy(c)
        x["models"][[e["model"] for e in x["models"]].index("H0063")]["dlp_controller"] = bad
        try:
            ic.strict(x, 2)
            check(False, "dlp: strict refuses dlp_controller %r" % (bad,))
        except ValueError:
            check(True, "dlp: strict refuses dlp_controller %r" % (bad,))
    x = copy.deepcopy(c)
    x["models"][[e["model"] for e in x["models"]].index("H0063")]["dlp_controller"] = "2 x TI DLPC8555 (" + "y" * 62 + ")"
    try:
        ic.strict(x, 2)
        check(len(x["models"][[e["model"] for e in x["models"]].index("H0063")]["dlp_controller"]) == 80, "dlp: 80 characters taken")
    except ValueError as e:
        check(False, "dlp: strict takes 80 plain characters: %s" % e)


def index_cases(t):
    """installer_index reads model codes of any capital letter"""
    import installer_index as ii
    old = {m["model"]: m for m in ii.build(serial=1)["models"]}
    g = old.get("G0118", {})
    check(g.get("status") == "supported" and g.get("name") == "XGIMI Z9X Flagship (G0118)"
          and g.get("product") == "Product_dapenghm" and g.get("stock") == [{"version": "v6.17.12", "trial": True, "install": True}]
          and [r["version"] for r in g.get("refused", [])] == ["v6.16.24"],
          "devices.json (Lumen Installer 1.0 to 1.0.2 read it): G0118 on 6.17.12 as the G0148, its own name: %s"
          % {k: v for k, v in g.items() if k != "certs"})
    conf = t / "installer.conf"
    conf.write_text("status=supported\nrefused_H0062_v1.2.64_en=The X50 Ultra firmware\nrefused_H0062_v1.2.64_ru=Прошивка X50 Ultra\n")
    check(not dies(lambda: ii.read_conf(conf)) and ii.read_conf(conf).get("refused_H0062_v1.2.64_en") == "The X50 Ultra firmware",
          "installer.conf: refused_ keys of an H model code")
    conf.write_text("refused_h0062_v1.2.64_en=x\n")
    check(dies(lambda: ii.read_conf(conf)), "installer.conf: a lower-case model code is an unknown key")
    # the decisions of a model are the lines of its own file, in their order. A word that is none stops the list
    root = t / "tree"
    (root / "devices" / "h0062").mkdir(parents=True)
    said = root / "devices" / "h0062" / "model.toml"
    entry = {"codename": "h0062", "models": ["H0062"], "vendor_firmware": ["v1.2.99", "v1.3.38"], "name": "XGIMI TITAN Noir Pro", "product": "Product_dianahypro"}

    def decided(*lines):
        said.write_text("[device]\nmodels = 'H0062'\n[release]\ninstall = [\n%s]\n" % "".join("    '%s',\n" % x for x in lines))
        g, ii.G = ii.G, root
        try:
            return ii.table(entry)
        except SystemExit:
            return "refused"
        finally:
            ii.G = g
    got = decided("H0062 v1.2.99 dry nobody has read it yet", "H0062 v1.3.38 live")
    check(got == [("dry", "H0062", "v1.2.99"), ("live", "H0062", "v1.3.38")], "[release] install of an H model code, with a reason and without: %s" % (got,))
    for bad in ("H0062 v1.3.38 open", "H0062 v1.3.39 live", "H0063 v1.3.38 live", "H0062 v1.3.38"):
        got = decided(bad)
        check(got == "refused", "[release] install: %r is refused: %s" % (bad, got))
    # a model with refused stock versions only (the G0118 until 2026-12-01, MODELS_NOT_YET empty since) is
    # listed as not yet supported, never left out: every model of today has an open one, so this one is made
    real = ii.table

    def refuse_only(d):
        return [("refuse" if m == "G0118" else verdict, m, v) for verdict, m, v in real(d)]
    ii.table = refuse_only
    try:
        ny = {m["model"]: m for m in ii.build(serial=1)["models"]}.get("G0118", {})
    finally:
        ii.table = real
    check(ny.get("status") == "not_yet" and ny.get("name") == "XGIMI Z9X Flagship (G0118)" and ny.get("board")
          and "stock" not in ny and "builds" not in ny,
          "devices.json: a model with REFUSE rows only is not_yet, with its name and board: %s" % ny)


# the way back (catalog.conf restore_*): model -> stock -> (official version, size), the guides and release notes
WAY_BACK = {
    "G0082": {"v6.15.19": ("v6.15.19", 2589266736), "v6.15.58": ("v6.15.62", 2656047920),
              "v6.15.62": ("v6.15.62", 2656047920)},
    "G0130": {"v6.16.24": ("v6.16.24", 2160464496), "v6.17.12": ("v6.17.12", 2178814576)},
    "G0148": {"v6.17.12": ("v6.17.12", 2178814576)},
    "G0058": {"v1.7.116": ("v1.7.116", 2051543712), "v1.8.127": ("v1.8.127", 2115834528)},
    "G0111": {"v1.2.64": ("v1.2.64", 2693993312), "v1.2.54": ("v1.2.54", 2693731168), "v1.3.38": ("v1.3.38", 2867991104),
              "v1.2.66": ("v1.2.66", 2694058848)},
    "G0100": {"v1.2.54": ("v1.2.54", 2693731168), "v1.2.64": ("v1.2.64", 2693993312), "v1.3.38": ("v1.3.38", 2867991104),
              "v1.2.66": ("v1.2.66", 2694058848)},
    "H0061": {"v1.2.99": ("v1.2.99", 2519405360), "v1.3.38": ("v1.3.38", 2734101008), "v1.3.44": ("v1.3.44", 2734101008)},
    "H0062": {"v1.2.99": ("v1.2.99", 2519405360), "v1.3.38": ("v1.3.38", 2734101008), "v1.3.44": ("v1.3.44", 2734101008)},
    "H0063": {"v1.2.99": ("v1.2.99", 2519405360), "v1.3.38": ("v1.3.38", 2734101008), "v1.3.44": ("v1.3.44", 2734101008)},
    "G0155": {"v1.2.28": ("v1.2.28", 2442924800), "v1.1.42": ("v1.1.42", 2357924560), "v1.1.78": ("v1.1.78", 2360873728), "v1.1.66": ("v1.1.66", 2360939264)},
}
STICKS = {"G0082": "XGIMI_HORSEPOPULAR_XR03D.bin", "G0130": "XGIMI_GOATELEGANT_XR03D.bin",
          "G0148": "XGIMI_GOATELEGANT_XR03D.bin", "G0058": "XGIMI_DRAGONHEALTHY_XN03C.bin",
          "G0111": "XGIMI_HORSEPOPULAR_XR04E.bin", "G0100": "XGIMI_HORSEPOPULAR_XR03E.bin",
          "H0061": "XGIMI_HORSEPOPULAR_XR06EOS.bin", "H0062": "XGIMI_HORSEPOPULAR_XR04EOS.bin",
          "H0063": "XGIMI_HORSEPOPULAR_XR03EOS.bin", "G0155": "XGIMI_HORSEPOPULAR_XR08C.bin"}


def restore_cases(c):
    got = {e["model"]: {f["stock"]: (f["version"], f["size"]) for f in e["restore"]["files"]}
           for e in c["models"] if "restore" in e}
    check(got == WAY_BACK, "way back: every model's stock versions with the official file each goes back with: %s" % got)
    check({e["model"]: e["restore"]["file"] for e in c["models"] if "restore" in e} == STICKS,
          "way back: the stick file name of each model")
    check(all(f["url"].startswith(ic.XGIMI_FIRMWARE + "release/") and f["url"].endswith("/" + e["restore"]["file"])
              for e in c["models"] if "restore" in e for f in e["restore"]["files"]),
          "way back: every file on XGIMI's release server under the stick name")
    check(all("restore" in e for e in c["models"]),
          "way back: every model of the catalog has its official file (the RS30 Ultra Max Flagship since its v1.1.42 one)")
    # Read the guides the computer installer links, not its profile IDs as directory names.
    conf = (G / "installer/lib/devices.conf").read_text(encoding="utf-8")
    guide_paths = dict(line.split(".GUIDE=", 1) for line in conf.splitlines() if not line.startswith("#") and ".GUIDE=" in line)
    docs = {m: (G / "docs/install" / guide_paths[profile] / "en.md").read_text(encoding="utf-8")
            for m, profile in (("G0082", "z9x"), ("G0130", "hb"), ("G0148", "hb"), ("G0058", "play6"))}
    check(all(f["url"] in docs[e["model"]] for e in c["models"] if e["model"] in docs for f in e["restore"]["files"]),
          "way back: every official address of the Z9X, HB and Play 6 is the one their guide links")
    play6 = next(e for e in c["models"] if e["model"] == "G0058")["restore"]
    check("play6.RESTORE_BIN=" + play6["file"] in conf and all(
        "%s:%s" % (f["version"].upper(), f["url"]) in conf for f in play6["files"]),
          "way back: the Play 6 files are the computer installer's RESTORE_BIN and RESTORE_URL")
    check("x50.RESTORE_BIN=" + STICKS["G0111"] in conf, "way back: the X50 Ultra stick name is the computer installer's")
    check(all(ic.stock_key(f["version"]) >= ic.stock_key(f["stock"])
              for e in c["models"] if "restore" in e for f in e["restore"]["files"]),
          "way back: no stock goes back with an older file (the stick may refuse it)")

    d = {"codename": "x", "models": ["G0082"], "vendor_firmware": ["v6.15.58", "v6.15.62", "v6.15.19", "v6.15.9"]}
    stick = "XGIMI_HORSEPOPULAR_XR03D.bin"

    def at(v, built, name=stick):
        return "%srelease/A/B/X_%s_%s/%s" % (ic.XGIMI_FIRMWARE, v, built, name)
    url, url19 = at("6.15.62", "20260325-154151"), at("6.15.19", "20251014-012201")
    ok = {"restore_file": stick, "restore_files": "v6.15.62:5:" + url, "restore_stock": "G0082:v6.15.58>v6.15.62"}
    check(ic.restore_of(d, ok)["G0082"] == {"file": stick, "files": [
        {"stock": "v6.15.58", "version": "v6.15.62", "size": 5, "url": url}]}, "restore_of: one model, one row")
    check(ic.restore_of(d, {}) == {}, "restore_of: none without the keys")
    by_number = {"restore_files": "v6.15.10:5:" + at("6.15.10", "20260101-000000"), "restore_stock": "G0082:v6.15.9>v6.15.10"}
    check(not dies(lambda: ic.restore_of(d, dict(ok, **by_number))),
          "restore_of: versions compare by number (V6.15.10 is newer than V6.15.9)")
    both = "v6.15.19:5:%s v6.15.62:6:%s" % (url19, url)
    check([r["version"] for r in ic.restore_of(d, dict(ok, restore_files=both, restore_stock="G0082:v6.15.19>v6.15.19,"
                                                                                          "v6.15.62>v6.15.62"))["G0082"]["files"]]
          == ["v6.15.19", "v6.15.62"], "restore_of: each stock with its own file")
    for what, edit in (
            ("only some of the keys", {"restore_stock": ""}),
            ("an odd stick name", {"restore_file": "../XGIMI_X.bin"}),
            ("a stick name of another kind", {"restore_file": "update.bin",
                                              "restore_files": "v6.15.62:5:" + at("6.15.62", "20260325-154151", "update.bin")}),
            ("another file name in the address", {"restore_files": "v6.15.62:5:" + url.replace("XR03D", "XR04E")}),
            ("an address off XGIMI's server", {"restore_files": "v6.15.62:5:https://example.com/X_6.15.62_20260325-154151/" + stick}),
            ("an address with ..", {"restore_files": "v6.15.62:5:" + url.replace("/A/", "/../")}),
            ("size 0", {"restore_files": "v6.15.62:0:" + url}),
            ("no size", {"restore_files": "v6.15.62:" + url}),
            ("a file twice", {"restore_files": "v6.15.62:5:%s v6.15.62:6:%s" % (url, url)}),
            ("a model of another projector", {"restore_stock": "G0130:v6.15.58>v6.15.62"}),
            ("a stock the projector never had", {"restore_stock": "G0082:v6.15.50>v6.15.62"}),
            ("a version without a file", {"restore_stock": "G0082:v6.15.58>v6.15.19"}),
            ("a stock twice", {"restore_stock": "G0082:v6.15.58>v6.15.62,v6.15.58>v6.15.62"}),
            ("a file older than the stock", {"restore_files": "v6.15.19:5:" + url19, "restore_stock": "G0082:v6.15.58>v6.15.19"}),
            ("a newer file while the stock has its own", {"restore_files": both, "restore_stock": "G0082:v6.15.19>v6.15.62"}),
            ("an address without the version", {"restore_files": "v6.15.62:5:" + url19}),
            ("an address without a build time", {"restore_files": "v6.15.62:5:" + url.replace("_20260325-154151", "")}),
            ("a higher version built earlier", {"restore_files": "v6.15.19:5:%s v6.15.62:6:%s"
                                                                  % (at("6.15.19", "20260401-000000"), url),
                                                "restore_stock": "G0082:v6.15.19>v6.15.19"})):
        check(dies(lambda: ic.restore_of(d, dict(ok, **edit))), "restore_of refuses " + what)
    # a model on its own XGIMI line under its own stick name (Play 6 Speed Edition G0080: XN03C01 v1.1.10 beside the
    # Play 6 G0058: XN03C), each model only with the files of its own name, build order per name
    p6 = {"codename": "p", "models": ["G0058", "G0080"], "vendor_firmware": ["v1.7.116", "v1.8.127", "v1.1.10"]}
    xc, xc01 = "XGIMI_DRAGONHEALTHY_XN03C.bin", "XGIMI_DRAGONHEALTHY_XN03C01.bin"
    u116, u127 = at("1.7.116", "20251125-162039", xc), at("1.8.127", "20260410-175145", xc)
    u110 = at("1.1.10", "20250516-135436", xc01)
    p6ok = {"restore_file": xc + " G0080:" + xc01, "restore_files": "v1.7.116:5:%s v1.8.127:6:%s v1.1.10:7:%s" % (u116, u127, u110),
            "restore_stock": "G0058:v1.7.116>v1.7.116,v1.8.127>v1.8.127 G0080:v1.1.10>v1.1.10"}
    r6 = ic.restore_of(p6, p6ok)
    check(r6["G0080"] == {"file": xc01, "files": [{"stock": "v1.1.10", "version": "v1.1.10", "size": 7, "url": u110}]}
          and r6["G0058"]["file"] == xc and [f["version"] for f in r6["G0058"]["files"]] == ["v1.7.116", "v1.8.127"],
          "restore_of: a model with its own stick name gets its own file, the others the first name")
    later = dict(p6ok, restore_files="v1.7.116:5:%s v1.1.10:7:%s" % (u116, at("1.1.10", "20260601-000000", xc01)),
                 restore_stock="G0058:v1.7.116>v1.7.116 G0080:v1.1.10>v1.1.10")
    check(not dies(lambda: ic.restore_of(p6, later)), "restore_of: the build order is checked per stick name")
    for what, edit in (
            ("a model offered another model's file", {"restore_stock": "G0058:v1.7.116>v1.7.116 G0080:v1.1.10>v1.7.116"}),
            ("a model offered the file of the other name", {"restore_stock": "G0058:v1.1.10>v1.1.10"}),
            ("an own name for a code of another projector", {"restore_file": xc + " G0130:" + xc01}),
            ("an own name twice", {"restore_file": xc + " G0080:" + xc01 + " G0080:" + xc01}),
            ("an own name equal to the first", {"restore_file": xc + " G0080:" + xc}),
            ("an odd own name", {"restore_file": xc + " G0080:update.bin"}),
            ("a file of no listed name", {"restore_file": xc}),
            ("an unused file of no listed name", {"restore_files": p6ok["restore_files"] + " v1.9.1:8:"
                                                   + at("1.9.1", "20260601-000000", "XGIMI_DRAGONHEALTHY_XN03D.bin")})):
        check(dies(lambda: ic.restore_of(p6, dict(p6ok, **edit))), "restore_of refuses " + what)
    check(dies(lambda: ic.restore_of(d, dict(ok, restore_file=stick + " G0130:XGIMI_GOATELEGANT_XR03D.bin"))),
          "restore_of refuses an own name for a code the entry does not have")
    z = copy.deepcopy(next(e for e in c["models"] if e["model"] == "G0082"))
    for what, edit in (("a file off XGIMI's server", lambda r: r["files"][0].update(url="https://example.com/x/" + r["file"])),
                       ("a string size", lambda r: r["files"][0].update(size="5")),
                       ("a stock twice", lambda r: r["files"].append(dict(r["files"][0]))),
                       ("an odd stick name", lambda r: r.update(file="x.bin")),
                       ("a file older than its stock", lambda r: r["files"][1].update(version="v6.15.19"))):
        x = copy.deepcopy(c)
        e = next(e for e in x["models"] if e["model"] == "G0082")
        edit(e["restore"])
        try:
            ic.strict(x, 2)
            ok_strict = False
        except ValueError:
            ok_strict = True
        check(ok_strict, "strict refuses a way back with " + what)
    check(z["restore"]["files"][1]["stock"] == "v6.15.58", "strict: the real way back passes")


def trial_cases(c, t):
    """a trial starts from the newest beta, and only from a build whose image carries the reader of the projector's
    own vendor files (the shared one or the X50 family's older one), else the build stops"""
    def b(ch, way, *stock):
        return {"channel": ch, "way": way, "version": ch, "stock": list(stock)}
    for what, got, want in (
            ("stable and beta on the same stock versions: the beta only",
             [b("stable", "trial", "v1", "v2"), b("beta", "trial", "v1", "v2")], [b("beta", "trial", "v1", "v2")]),
            ("a stable on stock versions no beta takes: the stable for those only",
             [b("stable", "trial", "v1", "v2", "v3"), b("beta", "trial", "v2")], [b("stable", "trial", "v1", "v3"), b("beta", "trial", "v2")]),
            ("a stable only", [b("stable", "trial", "v1")], [b("stable", "trial", "v1")]),
            ("a beta only", [b("beta", "trial", "v1")], [b("beta", "trial", "v1")]),
            ("computer builds keep both", [b("stable", "computer", "v1"), b("beta", "computer", "v1")],
             [b("stable", "computer", "v1"), b("beta", "computer", "v1")]),
            ("a computer beta leaves a trial stable", [b("stable", "trial", "v1"), b("beta", "computer", "v1")],
             [b("stable", "trial", "v1"), b("beta", "computer", "v1")])):
        before = copy.deepcopy(got)
        out = ic.trial_from_beta(got)
        check(out == want and got == before, "trial from the beta: %s: %s" % (what, out))

    class Net:
        def __init__(self, ans):
            self.ans, self.asked = ans, []

        def reader(self, tag, name, sha):
            self.asked.append(tag)
            return self.ans.get(tag, "")

    def entry(*bs):
        return {"model": "G0000", "builds": [{"channel": ch, "way": way, "version": "1.0." + tag[-1], "sha256": "0" * 64,
                                              "image": GH + tag + "/x.img"} for ch, way, tag in bs]}
    n = Net({"t-b": "shared reader"})
    check(not dies(lambda: ic.check_readers(entry(("stable", "computer", "t-c"), ("beta", "trial", "t-b")), n)) and n.asked == ["t-b"],
          "reader guard: a trial build with the shared reader passes, a computer build is not looked up: %s" % n.asked)
    check(not dies(lambda: ic.check_readers(entry(("beta", "trial", "t-x")), Net({"t-x": "x50 reader"}))),
          "reader guard: the X50 family's older reader passes")
    check(dies(lambda: ic.check_readers(entry(("stable", "trial", "t-s"), ("beta", "trial", "t-b")), Net({"t-b": "shared reader"})),
               "G0000: stable 1.0.s (t-s) has no reader"), "reader guard: a stable trial build without the reader stops the build")
    check(dies(lambda: ic.check_readers(entry(("beta", "trial", "t-n")), Net({})), "G0000: beta 1.0.n (t-n) has no reader"),
          "reader guard: a beta trial build without the reader stops the build")

    # the snapshot: every trial build was looked up and has a reader, computer builds and left-out stables never are
    rd = json.loads((FIX / ic.READERS).read_text())
    trial = {x["sha256"] for e in c["models"] for x in e["builds"] if x["way"] == "trial"}
    other = {x["sha256"] for e in c["models"] for x in e["builds"] if x["way"] != "trial"}
    check(trial and set(rd) == trial and all(rd[h] for h in trial) and not other & set(rd),
          "snapshot: readers.json holds the trial builds only, each with a reader: %s" % sorted(set(rd.values())))
    check(sorted(rd[x["sha256"]] for e in c["models"] if e["model"][0] == "H" for x in e["builds"]) == ["shared reader"] * 3,
          "snapshot: the TITAN updates releases carry the shared reader")

    def with_readers(src, name, edit):
        d = t / name
        shutil.copytree(src, d)
        r = json.loads((d / ic.READERS).read_text())
        edit(r)
        (d / ic.READERS).write_text(json.dumps(r))
        return d
    sha = {e["model"]: x["sha256"] for e in c["models"] for x in e["builds"]}
    d = with_readers(FIX, "rd_none", lambda r: r.update({sha["G0082"]: ""}))
    check(dies(lambda: build_from(d), "G0082: beta 1.0.11-beta9 (z9x-1.0.11-beta9) has no reader"),
          "snapshot: the Z9X beta without the reader stops the build")
    d = with_readers(FIX, "rd_gone", lambda r: r.pop(sha["G0130"]))
    check(dies(lambda: build_from(d), "no recorded vendor file reader lookup"), "snapshot: a trial build never looked up stops the build")
    left = {"c236c1fb14877eb1c61fd414393f326c87aadcaade770244ed340033a982b0b9": "",
            "67fc9430c38c205ff7fa88bca118f09d2b09907f3979e2457d830aedba03ba90": ""}
    d = with_readers(FIX, "rd_left", lambda r: r.update(left))
    try:
        same = build_from(d) == c
    except SystemExit:
        same = False
    check(same, "snapshot: the left-out stables Z9X 1.0.10 and HB 1.0.9 (no reader, looked up 2026-11-15) are no trial builds")
    # 2026-11-13: the betas a trial then started from had no reader
    check(dies(lambda: build_from(OLD), "G0130: beta 1.0.10-beta12 (z9x-hb-1.0.10-beta12) has no reader"),
          "2026-11-13 snapshot: the HB 1.0.10-beta12 trial without the reader stops the build")
    hb12 = "19e934c08dbad1cbbe8fe21cbda4b61ab54570efccb4a7afe20e754a667d783f"
    d = with_readers(OLD, "old_hb", lambda r: r.update({hb12: "shared reader"}))
    (d / ic.MODELS).write_text(json.dumps(dict(json.loads((d / ic.MODELS).read_text()), **{hb12: ["G0130", "G0148"]})))
    check(dies(lambda: build_from(d), "G0082: beta 1.0.11-beta3 (z9x-1.0.11-beta3) has no reader"),
          "2026-11-13 snapshot: the Z9X 1.0.11-beta3 trial without the reader stops the build")
    d = with_readers(OLD, "old_ok", lambda r: r.update({k: "shared reader" for k, v in r.items() if not v}))
    # and as if they named the models of their day (ro.lumen.models came with the reader on 2026-11-14, the G0118 on
    # 2026-12-01)
    md = {}
    for e in ic.build(serial=1, net=ic.Net(str(d)), trial_rules=False)["models"]:
        for x in e["builds"]:
            if x["way"] == "trial" and e["model"] != "G0118":
                md.setdefault(x["sha256"], []).append(e["model"])
    (d / ic.MODELS).write_text(json.dumps(md))
    try:
        o = build_from(d)
        got = {(e["model"], x["channel"]): x["version"] for e in o["models"] for x in e["builds"]}
    except SystemExit as x:
        got = "exit %s" % x.code
    check(got == {("G0058", "stable"): "1.0.7", ("G0058", "beta"): "1.0.10-beta4", ("G0082", "beta"): "1.0.11-beta3",
                  ("G0100", "beta"): "1.0.10-beta3", ("G0111", "beta"): "1.0.10-beta3", ("G0130", "beta"): "1.0.10-beta12",
                  ("G0148", "beta"): "1.0.10-beta12", ("G0155", "beta"): "1.0.10-beta1"},
          "2026-11-13 snapshot with readers: Z9X and HB from the beta, Play 6 (computer) keeps both: %s" % (got,))
    # the app's host tests of the Version choice (apps/installer/test/run.sh): every newest build, no lookup
    try:
        a = ic.build(serial=1, net=ic.Net(str(with_readers(OLD, "old_none", lambda r: r.clear()))), trial_rules=False)
        got = {(e["model"], x["channel"]): x["version"] for e in a["models"] for x in e["builds"] if e["model"] in ("G0082", "G0130")}
    except SystemExit as x:
        got = "exit %s" % x.code
    check(got == {("G0082", "stable"): "1.0.10", ("G0082", "beta"): "1.0.11-beta3", ("G0130", "stable"): "1.0.9",
                  ("G0130", "beta"): "1.0.10-beta12"},
          "without the trial rules (the app's Version choice tests): stable and beta, no reader looked up: %s" % (got,))


def reader_cases(t, mk):
    """the reader lookup over HTTP ranges against mkfs.erofs images, its readers.json cache and record"""
    imgs = {}
    for name, files in (("shared", ("system/etc/lumen/lumen_blobs.sh", "system/etc/lumen/blobs.conf")),
                        ("x50", ("system/etc/lumen/x50_blobs.sh", "system/etc/lumen/blobs_stock_dsu.sh")),
                        ("both", ("system/etc/lumen/blobs_stock_dsu.sh", "system/etc/lumen/blobs.conf")),
                        ("none", ("system/etc/lumen/lumen_blobs.sh", "system/etc/init/lumen_blobs.rc")),
                        ("legacy", (ic.LEGACY_ETC + "blobs.conf",)),
                        ("noprop", ("system/etc/lumen/blobs.conf",))):
        src = t / ("rd_" + name)
        for f in files + (() if name == "noprop" else ("system/build.prop",)):
            (src / f).parent.mkdir(parents=True, exist_ok=True)
            (src / f).write_text(f + "\n")
        subprocess.run([mk, "-zlz4hc", "-T", "1230768000", str(t / (name + ".img")), str(src)], check=True, capture_output=True)
        imgs[name] = (t / (name + ".img")).read_bytes()
    imgs["junk"] = bytes(70000)
    reads = []

    def rng(url, off, n):
        reads.append(url)
        return imgs[url.rsplit("/", 1)[1]][off:off + n]
    net = ic.Net(cache=str(t / "rc" / "handover.json"), record=str(t / "rrec"))
    net._range = rng
    names = ("shared", "x50", "both", "none", "legacy")
    got = {k: net.reader("tag-" + k, k, "%064x" % i) for i, k in enumerate(names)}
    check(got == {"shared": "shared reader", "x50": "x50 reader", "both": "shared reader", "none": "",
                  "legacy": "shared reader"}
          and all(u.startswith(GH + "tag-") for u in reads), "reader over ranges: shared, X50 family, both, none, an image of the old folder: %s" % got)
    for k in ("junk", "noprop"):
        check(dies(lambda: net.reader("tag-" + k, k, "f" * 64), "cannot be read"), "reader over ranges: %s image stops the build" % k)
    want = {"%064x" % i: got[k] for i, k in enumerate(names)}
    check(json.loads((t / "rc" / ic.READERS).read_text()) == want and json.loads((t / "rrec" / ic.READERS).read_text()) == want,
          "readers.json next to the cache and in the record: the five answers, nothing for the unreadable images")
    again = ic.Net(cache=str(t / "rc" / "handover.json"))
    again._range = lambda url, off, n: (_ for _ in ()).throw(OSError("read again"))
    check(again.reader("tag-x50", "x50", "%064x" % 1) == "x50 reader", "readers.json answers the next run without reading the image")


def models_cases(t, mk):
    """the model codes an image is for (ro.lumen.models of its build.prop files) read over HTTP ranges from erofs
    images of the real packer: plain, inline and LZ4 compressed files, the last build.prop wins, the models.json cache
    and record"""
    import random
    rnd = random.Random(118)
    blobs = {"one": b"x", "b4095": b"a" * 4095, "b4096": bytes(range(256)) * 16, "b4097": b"ab" * 2048 + b"c",
             "text": "".join("ro.some.key.%05d=value number %d\n" % (i, i * 7) for i in range(900)).encode(),
             "noise": bytes(rnd.getrandbits(8) for _ in range(20000)),
             "mixed": (b"z" * 9000 + bytes(rnd.getrandbits(8) for _ in range(5000))) * 2}
    src = t / "mf_files"
    for k, v in blobs.items():
        (src / "system/etc/f").mkdir(parents=True, exist_ok=True)
        (src / "system/etc/f" / k).write_bytes(v)
    (src / "system/build.prop").write_text("ro.lumen.version=1\n")
    img = t / "mf_files.img"
    subprocess.run([mk, "-zlz4hc,9", "-T", "1230768000", "--mount-point=/", str(img), str(src)], check=True, capture_output=True)
    data = img.read_bytes()
    e = ic.Erofs(lambda off, n: data[off:off + n])
    lay = {k: e.inode(e.lookup("/system/etc/f/" + k))["layout"] for k in blobs}
    check(all(e.read_file("/system/etc/f/" + k) == v for k, v in blobs.items()) and {1, 3} & set(lay.values()),
          "erofs: files read back byte for byte over ranges (layouts %s)" % lay)
    check(e.read_file("/system/etc/f/none") is None and e.read_file("/system/etc/f") is None,
          "erofs: no file, or a directory: nothing read")
    pad = "".join("ro.lumen.pad.%04d=%s\n" % (i, "q" * (i % 17)) for i in range(400))
    imgs = {}
    for name, files in (
            ("hb", {"system/build.prop": "ro.lumen.device=x\n",
                    "system/product/etc/build.prop": pad + "ro.lumen.models=G0130 G0148 G0118\n"}),
            ("system", {"system/build.prop": "ro.lumen.models= G0111 \n"}),
            ("last", {"system/build.prop": "ro.lumen.models=G0001\n", "system/system_ext/etc/build.prop": "ro.lumen.models=G0002\n",
                      "system/product/etc/build.prop": "# ro.lumen.models=G0009\nro.lumen.models=G0003 G0004\n"}),
            ("none", {"system/build.prop": pad + "ro.lumen.device=x\n", "system/product/etc/build.prop": "ro.lumen.modelsx=G0005\n"}),
            ("empty", {"system/build.prop": "ro.lumen.models=\n"}),
            ("noprop", {"system/product/etc/build.prop": "ro.lumen.models=G0006\n"})):
        d = t / ("mf_" + name)
        for f, text in files.items():
            (d / f).parent.mkdir(parents=True, exist_ok=True)
            (d / f).write_text(text)
        subprocess.run([mk, "-zlz4hc,9", "-T", "1230768000", "--mount-point=/", str(t / (name + ".img")), str(d)], check=True,
                       capture_output=True)
        imgs[name] = (t / (name + ".img")).read_bytes()
    imgs["junk"] = bytes(70000)
    got = {k: ic.image_models(lambda off, n, k=k: imgs[k][off:off + n]) for k in imgs}
    check(got == {"hb": ["G0130", "G0148", "G0118"], "system": ["G0111"], "last": ["G0003", "G0004"], "none": [], "empty": [],
                  "noprop": None, "junk": None},
          "image models: product build.prop (compressed), system only, the last file wins, none, empty, unreadable: %s" % got)
    reads = []

    def rng(url, off, n):
        reads.append(url)
        return imgs[url.rsplit("/", 1)[1]][off:off + n]
    net = ic.Net(cache=str(t / "mc" / "handover.json"), record=str(t / "mrec"))
    net._range = rng
    names = ("hb", "system", "none")
    got = {k: net.models("tag-" + k, k, "%064x" % i) for i, k in enumerate(names)}
    check(got == {"hb": ["G0130", "G0148", "G0118"], "system": ["G0111"], "none": []} and all(u.startswith(GH + "tag-") for u in reads),
          "image models over ranges: %s" % got)
    for k, h in (("junk", "e" * 64), ("noprop", "f" * 64)):
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            r = net.models("tag-" + k, k, h)
        check(r is None and "cannot be read" in err.getvalue(), "image models over ranges: a %s image is unknown (None), "
              "the build goes on: %r" % (k, r))
    want = {"%064x" % i: got[k] for i, k in enumerate(names)}
    check(json.loads((t / "mc" / ic.MODELS).read_text()) == want
          and json.loads((t / "mrec" / ic.MODELS).read_text()) == dict(want, **{"e" * 64: None, "f" * 64: None}),
          "models.json: the three answers next to the cache (an unreadable image is read again next time), the record "
          "keeps the unreadable ones as null")
    again = ic.Net(cache=str(t / "mc" / "handover.json"))
    again._range = lambda url, off, n: (_ for _ in ()).throw(OSError("read again"))
    check(again.models("tag-hb", "hb", "%064x" % 0) == ["G0130", "G0148", "G0118"],
          "models.json answers the next run without reading the image")


def guard_cases(c, t):
    """a trial build is offered to a model only when its image names the model (ro.lumen.models): a model the registry
    lists before its first image (G0118 on HB 1.0.10-beta16) gets no row, every other row stays"""
    md = json.loads((FIX / ic.MODELS).read_text())
    trial = {x["sha256"] for e in c["models"] for x in e["builds"] if x["way"] == "trial"}
    other = {x["sha256"] for e in c["models"] for x in e["builds"] if x["way"] != "trial"}
    check(trial and trial == set(md) and all(md[h] for h in trial) and not other & set(md),
          "snapshot: models.json holds every trial build, each naming its models, no computer build and no left-out "
          "stable: %s" % sorted({" ".join(v) for v in md.values()}))
    hb = {x["sha256"] for e in c["models"] if e["model"] == "G0130" for x in e["builds"]}
    check(ic.registry.by_model(str(G), "G0118") is not None and builds(c, "G0118")[0] is None and hb
          and all("G0118" not in md[h] for h in hb),
          "the registry's G0118 gets no row: the HB beta16 image is not for it (%s)" % sorted({" ".join(md[h]) for h in hb}))

    def with_models(name, edit):
        d = t / name
        shutil.copytree(FIX, d)
        r = json.loads((d / ic.MODELS).read_text())
        edit(r)
        (d / ic.MODELS).write_text(json.dumps(r))
        return d
    sha = {e["model"]: x["sha256"] for e in c["models"] for x in e["builds"]}
    d = with_models("md_g0130", lambda r: r.update({sha["G0148"]: ["G0130"]}))
    err = io.StringIO()
    with contextlib.redirect_stderr(err):
        o = build_from(d)
    check(builds(o, "G0148")[0] is None and builds(o, "G0130")[1] == builds(c, "G0130")[1]
          and "G0148: beta 1.0.10-beta16 (z9x-hb-1.0.10-beta16) is not for this model" in err.getvalue(),
          "an image for G0130 only: the G0148 row goes, the G0130 row stays, a note says why")
    # names of the rows: the entry's name for its first code, with the code for the others, a code's own stock
    # edition name (G0118: the Flagship) once its image names it
    d = with_models("md_g0118", lambda r: r.update({sha["G0148"]: ["G0130", "G0148", "G0118"]}))
    with contextlib.redirect_stderr(io.StringIO()):
        o = build_from(d)
    nm = {e["model"]: e["name"] for e in o["models"] if e["model"] in ("G0130", "G0148", "G0118")}
    check(nm == {"G0130": "XGIMI Z9X HB", "G0148": "XGIMI Z9X HB (G0148)", "G0118": "XGIMI Z9X Flagship (G0118)"}
          and builds(o, "G0118")[0]["beta"]["sha256"] == sha["G0148"],
          "an HB image that names G0118: its row, under its own stock edition name: %s" % nm)
    # the same names for a model with no installer.conf row (the certificates in catalog.conf)
    hb = ic.registry.by_model(str(G), "G0118")
    ents = ic.entries_of(hb, {"certs": "devices/g0130/certs/ota.x509.pem"}, {}, {})
    check([(x["model"], x["name"]) for x in ents] == [("G0130", "XGIMI Z9X HB"), ("G0148", "XGIMI Z9X HB (G0148)"),
                                                      ("G0118", "XGIMI Z9X Flagship (G0118)")],
          "a model without installer rows: the same names: %s" % [(x["model"], x["name"]) for x in ents])
    # an image that names no model (built before the prop) or cannot be read (null in the record): it keeps exactly the
    # rows the published catalog gives it and is no new row for anyone; with no published catalog it is left out
    pub = ic.published_rows(c)
    for what, val in (("names no model", []), ("cannot be read", None)):
        d = with_models("md_unknown_" + str(val), lambda r, val=val: r.update({sha["G0082"]: val, sha["G0148"]: val}))
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            o = build_from(d)
        check(builds(o, "G0082")[0] is None and builds(o, "G0148")[0] is None
              and [e["model"] for e in o["models"]] == [e["model"] for e in c["models"] if e["model"] not in ("G0082", "G0130", "G0148")]
              and "the image %s and the published catalog does not offer it to this model, left out" % what in err.getvalue(),
              "an image that %s, no published catalog: offered to none: %s" % (what, [e["model"] for e in o["models"]]))
        with contextlib.redirect_stderr(io.StringIO()):
            o = ic.build(serial=1, net=ic.Net(str(d)), published=pub)
        check(o == c and builds(o, "G0118")[0] is None,
              "an image that %s: the published rows stay as they are (Z9X, HB G0130 and G0148), the registry's G0118 "
              "gets no new row from it" % what)
        # only the same model with the same image and sha256 counts as published
        other = {m: set(v) for m, v in pub.items()}
        other["G0148"] = {(i, "0" * 64) for i, _ in pub["G0148"]}
        other["G0082"] = set()
        other["G0111"] = other["G0111"] | set(pub["G0082"])
        with contextlib.redirect_stderr(io.StringIO()):
            o = ic.build(serial=1, net=ic.Net(str(d)), published=other)
        check(builds(o, "G0082")[0] is None and builds(o, "G0148")[0] is None and builds(o, "G0118")[0] is None
              and builds(o, "G0130")[0] == builds(c, "G0130")[0],
              "an image that %s: another sha256, another model's row or no row is not published: %s"
              % (what, sorted(e["model"] for e in o["models"])))
        # the command line: build --live DIR and check FILE take the published rows from those files
        live = t / ("md_live_" + str(val))
        live.mkdir()
        for v in ic.FILES:
            (live / ic.FILES[v]).write_bytes(ic.dump(ic.for_file(c, v)))
        out = t / ("md_out_" + str(val))
        with contextlib.redirect_stderr(io.StringIO()), contextlib.redirect_stdout(io.StringIO()):
            rb = ic.main(["x", "build", "--serial", "2", "--from", str(d), "--out-dir", str(out), "--live", str(live)])
            rc = [ic.main(["x", "check", str(live / ic.FILES[v]), "--from", str(d)]) for v in ic.FILES]
            rn = ic.main(["x", "build", "--serial", "2", "--from", str(d), "--out-dir", str(t / ("md_bare_" + str(val)))])
        same = all(json.loads((out / ic.FILES[v]).read_text()) == dict(ic.for_file(c, v), serial=2) for v in ic.FILES)
        bare = json.loads((t / ("md_bare_" + str(val)) / ic.FILES[2]).read_text()) if rn == 0 else {}
        check(rb == 0 and same and rc == [0] * len(ic.FILES) and builds(bare, "G0082")[0] is None,
              "an image that %s: build --live keeps the live rows (0 changed), check of the live files passes, a build "
              "without --live leaves it out (%s %s %s %s)" % (what, rb, same, rc, rn))
    d = with_models("md_gone", lambda r: r.pop(sha["G0111"]))
    check(dies(lambda: build_from(d), "no recorded model lookup"), "snapshot: a trial build never looked up stops the build")
    # the app's host tests of the Version choice (trial_rules=False) look nothing up, as for the reader
    d = with_models("md_clear", lambda r: r.clear())
    try:
        a = ic.build(serial=1, net=ic.Net(str(d)), trial_rules=False)
        got = sorted(e["model"] for e in a["models"])
    except SystemExit as x:
        got = "exit %s" % x.code
    check(isinstance(got, list) and "G0082" in got, "without the trial rules no model lookup: %s" % (got,))


def with_app(t, name, assets):
    """the snapshot plus app files on X50 releases: {(tag, file name): (bytes, size the release lists)}"""
    d = t / name
    shutil.copytree(FIX, d)
    rels = json.loads((d / "releases.json").read_text())
    for (tag, n), (data, size) in assets.items():
        r = [x for x in rels if x["tag_name"] == tag]
        if not r:
            r = [{"tag_name": tag, "prerelease": True, "draft": False, "assets": []}]
            rels.append(r[0])
        r[0]["assets"].append({"name": n, "size": size})
        (d / "files" / tag).mkdir(parents=True, exist_ok=True)
        (d / "files" / tag / n).write_bytes(data)
    (d / "releases.json").write_text(json.dumps(sorted(rels, key=lambda x: x["tag_name"])))
    return d


def app_update_cases(c, t):
    """app_update of catalog.conf (Lumen Installer 1.0.6): the X50 row comes from the newest x50 release that carries
    the file, package and version code read from the APK, which must be signed with the X50 platform certificate"""
    plat = ic.apkinfo.der_sha256_of_pem(str(G / "devices" / "g0111" / "certs" / "platform.x509.pem"))
    fake = {"facts": {"package": "org.lumen.updater", "versionCode": 2}, "signer": plat}
    real = (ic.apkinfo.manifest_bytes, ic.apkinfo.signer_sha256)
    ic.apkinfo.manifest_bytes = lambda b: dict(fake["facts"])
    ic.apkinfo.signer_sha256 = lambda b: fake["signer"]
    apk = b"PK fake updater 2"
    name3 = "lumen-updater-x50-1.0.10-beta3.apk"
    try:
        x = build_from(with_app(t, "app_none", {("x50-1.0.10-beta3", "other.apk"): (apk, len(apk))}))
        check(x == c, "app update: no release carries the file, no row, the catalog as before")
        x = build_from(with_app(t, "app_b3", {("x50-1.0.10-beta3", name3): (apk, len(apk))}))
        rows = {e["model"]: e.get("app_updates") for e in x["models"]}
        want = [{"package": "org.lumen.updater", "version_code": 2, "apk": GH + "x50-1.0.10-beta3/" + name3, "size": len(apk),
                 "sha256": ic.hashlib.sha256(apk).hexdigest(), "signer": plat, "lumen": ["1.0.10-beta5", "1.0.10-beta6"]}]
        check(rows.get("G0111") == want and all(v is None for k, v in rows.items() if k != "G0111"),
              "app update: the G0111 row from x50-1.0.10-beta3, no other model gets one: %s" % rows.get("G0111"))
        for v in (1, 2):
            try:
                ic.strict(ic.for_file(x, v), v)
                check(True, "app update: the row passes the strict format of file %d" % v)
            except ValueError as e:
                check(False, "app update: the row passes the strict format of file %d: %s" % (v, e))
        newer = b"PK fake updater 3"
        fake["facts"]["versionCode"] = 3
        x = build_from(with_app(t, "app_b9", {("x50-1.0.10-beta3", name3): (apk, len(apk)),
                                               ("x50-1.0.10-beta9", "lumen-updater-x50-1.0.10-beta9.apk"): (newer, len(newer))}))
        a = [e for e in x["models"] if e["model"] == "G0111"][0]["app_updates"][0]
        check(a["apk"].endswith("/x50-1.0.10-beta9/lumen-updater-x50-1.0.10-beta9.apk") and a["version_code"] == 3
              and a["sha256"] == ic.hashlib.sha256(newer).hexdigest(), "app update: the newest release that carries the file: %s" % a["apk"])
        fake["facts"]["versionCode"] = 2
        for what, edit in (("another signer", lambda: fake.update(signer="0" * 64)),
                           ("no package", lambda: fake["facts"].update(package=None)),
                           ("an odd package", lambda: fake["facts"].update(package="Org.Lumen")),
                           ("version code 0", lambda: fake["facts"].update(versionCode=0))):
            keep = (dict(fake["facts"]), fake["signer"])
            edit()
            check(dies(lambda: build_from(with_app(t, "app_bad_" + what.replace(" ", "_"), {("x50-1.0.10-beta3", name3): (apk, len(apk))}))),
                  "app update: %s stops the build" % what)
            fake["facts"], fake["signer"] = keep
        check(dies(lambda: build_from(with_app(t, "app_size", {("x50-1.0.10-beta3", name3): (apk, len(apk) + 1)}))),
              "app update: a file of another size than the release lists stops the build")
        ic.apkinfo.signer_sha256 = real[1]
        check(dies(lambda: build_from(with_app(t, "app_unsigned", {("x50-1.0.10-beta3", name3): (apk, len(apk))}))),
              "app update: a file that is no signed APK stops the build")
    finally:
        ic.apkinfo.manifest_bytes, ic.apkinfo.signer_sha256 = real
    conf = t / "catalog.conf"
    for line, good in (("app_update=u-{version}.apk 1.0.10-beta5", True), ("app_update=u.apk 1.0.10-beta5", False),
                       ("app_update=u-{version}.zip 1.0.10-beta5", False), ("app_update=u-{version}.apk", False),
                       ("app_update=u-{version}.apk beta5", False), ("app_update=u-{version}.apk 1.0.10-beta5 1.0.10-beta5", False),
                       ("app_update=u-{version}-{version}.apk 1.0.10-beta5", False)):
        conf.write_text("tag=x50-{version}\nimage=i-{version}.img\n" + line + "\n")
        check(dies(lambda: ic.read_conf(conf)) != good, "catalog.conf %s: %s" % (line, "taken" if good else "refused"))
    row = {"package": "org.lumen.updater", "version_code": 2, "apk": GH + "x50-1.0.10-beta7/u.apk", "size": 10, "sha256": "a" * 64,
           "signer": "b" * 64, "lumen": ["1.0.10-beta5"]}
    for k, v in (("apk", "http://github.com/u.apk"), ("apk", GH + "x/u.zip"), ("size", 0), ("size", (64 << 20) + 1), ("sha256", "xyz"),
                 ("signer", "B" * 64), ("package", "updater"), ("version_code", 0), ("version_code", "2"), ("lumen", []),
                 ("lumen", ["beta5"]), ("lumen", ["1.0.10-beta5", "1.0.10-beta5"])):
        y = copy.deepcopy(c)
        [e for e in y["models"] if e["model"] == "G0111"][0]["app_updates"] = [dict(row, **{k: v})]
        try:
            ic.strict(y, 2)
            check(False, "strict refuses an app row with %s=%r" % (k, v))
        except ValueError:
            check(True, "strict refuses an app row with %s=%r" % (k, v))
    real_apk = os.environ.get("LI_REAL_UPDATER_APK")
    if real_apk:
        b = Path(real_apk).read_bytes()
        f = ic.apkinfo.manifest_bytes(b)
        check(f["package"] == "org.lumen.updater" and isinstance(f["versionCode"], int) and ic.apkinfo.signer_sha256(b) == plat,
              "a real X50 LumenUpdater: package, version code %r, the X50 platform certificate" % f["versionCode"])


def stock_install_cases():
    import installer_index
    rows = {e["model"]: e["stock"] for e in installer_index.build(serial=1)["models"] if e["status"] == "supported"}
    for models, allowed, trial in (
        ("G0100 G0111", "v1.2.66 v1.3.38", "v1.2.54 v1.2.64"),
        ("H0061 H0062 H0063", "v1.3.38 v1.3.44", "v1.2.54 v1.2.99"),
        ("G0114 G0115 G0124 G0125", "v1.1.47 v1.2.27", ""),
        ("G0155", "v1.1.66 v1.1.78 v1.2.28", "v1.1.42"),
        ("G0168 G0170", "v1.2.5", ""),
        ("G0169", "v1.1.78 v1.2.11 v1.2.28", "v1.1.66"),
        ("G0171", "v1.2.11 v1.2.28", "v1.1.66 v1.1.78"),
    ):
        for model in models.split():
            stock = rows[model]
            check(all(r["trial"] for r in stock) and sorted(r["version"] for r in stock if r["install"]) == allowed.split()
                  and sorted(r["version"] for r in stock if not r["install"]) == trial.split(),
                  "%s: permanent installation on %s, trial only on %s" % (model, allowed, trial or "none"))


def live_alone_cases(c):
    """a model with updates in the registry whose only release has the trial image (images_before): nobody installs it for good"""
    class Carries(ic.Net):   # an image that has the installer in it, which such a release may have
        def install(self, tag, name, sha):
            return 1
    again = ic.build(serial=1, net=Carries(str(FIX)))
    for what, cat in (("as recorded", c), ("with the installer in its image", again)):
        got, e = builds(cat, "G0155")
        check(got["beta"]["image"].endswith("/system_dsu.img") and not got["beta"]["install"] and not got["beta"]["clears_leftovers"]
              and not any(s["install"] for s in e["stock"]) and all("live_alone" not in b for b in e["builds"]),
              "G0155 %s: a release of Lumen OS Live alone offers no install, on no stock version" % what)
    check([s["install"] for s in builds(again, "G0082")[1]["stock"]] == [True, True, False] and builds(again, "G0082")[0]["beta"]["install"],
          "G0082: a release with updates keeps its install")


def main():
    stock_install_cases()
    rels = json.loads((FIX / "releases.json").read_text())
    c = build_from(FIX)
    c1 = ic.for_file(c, 1)
    ic.strict(c1)
    ic.strict(c, 2)
    ic.strict(ic.for_file(c, 3), 3)
    published_cases(c, rels, True)
    live_alone_cases(c)
    _, z = builds(c, "G0082")
    check(z["stock"] == [{"version": "v6.15.58", "install": True}, {"version": "v6.15.62", "install": True},
                         {"version": "v6.15.19", "install": False}] and z["product"] == "Product_dapeng" and not z["config_check"],
          "G0082 stock rows from its decisions (6.15.19 trial only), product")
    _, h48 = builds(c, "G0148")
    clears = {(e["model"], b["channel"]): b["clears_leftovers"] for e in c["models"] for b in e["builds"]}
    check(clears == {("G0082", "beta"): True, ("G0130", "beta"): True, ("G0148", "beta"): True, ("G0111", "beta"): False,
                     ("G0100", "beta"): False, ("G0155", "beta"): False, ("G0058", "stable"): False, ("H0061", "beta"): True,
                     ("H0062", "beta"): True, ("H0063", "beta"): True},
          "leftovers cleared by the Z9X, HB and TITAN betas only: %s" % clears)
    check(h48["refused"][0]["version"] == "v6.16.24" and "6.17.12" in h48["refused"][0]["message"]["en"] and h48["config_check"],
          "G0148 on 6.16.24 refused with its text")
    _, rs = builds(c, "G0155")
    # since 2026-12-16 the RS models install for good
    check(rs["board"] == "mt9681" and rs["platform"] == "mt5877" and rs["product"] == "Product_athena35ultramax"
          and len(rs["certs"]) == 2, "G0155 entry: board, platform, the product of its stock, its own two certificates")
    check(json.loads(ic.dump(c)) == c and ic.dump(build_from(FIX)) == ic.dump(c), "the build is stable (same snapshot, same bytes)")
    want = ["https://stats.lumen-os.net/lumen/v1/report"]
    check(ic.report_urls() == want and c.get("reports") == want,
          "report addresses: our server only, a name under lumen-os.net: %s" % c.get("reports"))
    with tempfile.TemporaryDirectory() as t:
        def listed(*lines):
            p = Path(t) / "reports.txt"
            p.write_text("# a comment\n" + "\n".join(lines) + "\n")
            return str(p)
        check(ic.report_urls(listed("https://b.lumen-os.net/lumen/v1/report", "https://stats.lumen-os.net/lumen/v1/report"))
              == ["https://b.lumen-os.net/lumen/v1/report", "https://stats.lumen-os.net/lumen/v1/report"],
              "report addresses: names under lumen-os.net, in their order")
        for bad in ("https://old.example/lumen/v1/report", "https://lumen-os.net.old.example/lumen/v1/report",
                    "https://evil-lumen-os.net/lumen/v1/report", "http://stats.lumen-os.net/lumen/v1/report"):
            check(dies(lambda: ic.report_urls(listed(bad)), "not a name under lumen-os.net"),
                  "report addresses: a new list refuses %s" % bad)
        # strict: https only, lumen-os.net or valid DNS labels under it, port absent or 443, no user part, the one path
        l63 = "a" * 63
        for good in ("https://lumen-os.net/lumen/v1/report", "https://stats.lumen-os.net:443/lumen/v1/report",
                     "https://a-b.c1.lumen-os.net/lumen/v1/report", "https://%s.lumen-os.net/lumen/v1/report" % l63,
                     "https://0.lumen-os.net/lumen/v1/report"):
            check(ic.ours_report_url(good) and ic.report_urls(listed(good)) == [good], "report addresses: taken %s" % good)
        for bad in ("https://foo-.lumen-os.net/lumen/v1/report", "https://-foo.lumen-os.net/lumen/v1/report",
                    "https://a.-b.lumen-os.net/lumen/v1/report", "https://a..lumen-os.net/lumen/v1/report",
                    "https://.lumen-os.net/lumen/v1/report", "https://%s.lumen-os.net/lumen/v1/report" % (l63 + "a"),
                    "https://stats.lumen-os.net:99999/lumen/v1/report", "https://stats.lumen-os.net:8446/lumen/v1/report",
                    "https://stats.lumen-os.net:0/lumen/v1/report", "https://stats.lumen-os.net:0443/lumen/v1/report",
                    "https://stats.lumen-os.net:/lumen/v1/report",
                    "http://stats.lumen-os.net/lumen/v1/report", "HTTPS://stats.lumen-os.net/lumen/v1/report",
                    "https://user@stats.lumen-os.net/lumen/v1/report", "https://u:p@stats.lumen-os.net/lumen/v1/report",
                    "https://stats.lumen-os.net@evil.example/lumen/v1/report",
                    "https://evil.example#@stats.lumen-os.net/lumen/v1/report",
                    "https://stats.lumen-os.net", "https://stats.lumen-os.net/", "https://stats.lumen-os.net/lumen/v1/report/",
                    "https://stats.lumen-os.net/lumen/v1/report?x=1", "https://stats.lumen-os.net/lumen/v1/report#x",
                    "https://stats.lumen-os.net/lumen/v1/report\n", "https://STATS.lumen-os.net/lumen/v1/report",
                    "https://stats.lumen-os.net./lumen/v1/report", "https://stats.lumen-os.net\\@evil.example/lumen/v1/report",
                    "https://st\u0430ts.lumen-os.net/lumen/v1/report", "https://lumen-os.net.evil.example/lumen/v1/report",
                    "https://xlumen-os.net/lumen/v1/report", " https://stats.lumen-os.net/lumen/v1/report", "", None, 7):
            check(not ic.ours_report_url(bad), "report addresses: ours_report_url takes %r" % (bad,))
            if isinstance(bad, str) and bad == bad.strip() and bad and "\n" not in bad and "#" not in bad:
                check(dies(lambda: ic.report_urls(listed(bad)), "not a name under lumen-os.net"),
                      "report addresses: a new list refuses %s" % bad)
        # a catalog this script builds carries only our addresses; `verify` still reads one published before
        c3 = ic.for_file(c, 3)
        ic.strict(dict(c3, reports=["https://old.example:8446/lumen/v1/report"]), 3)
        for bad in ("https://old.example:8446/lumen/v1/report", "https://foo-.lumen-os.net/lumen/v1/report",
                    "https://stats.lumen-os.net:8446/lumen/v1/report"):
            try:
                ic.strict(dict(c3, reports=[bad]), 3, ours=True)
                check(False, "strict(ours=True) signs a catalog with %s" % bad)
            except ValueError:
                pass
        ic.strict(dict(c3, reports=["https://stats.lumen-os.net/lumen/v1/report"]), 3, ours=True)
    restore_cases(c)
    dlp_cases(c)

    with tempfile.TemporaryDirectory() as t:
        def variant(edit):
            d = Path(t) / ("v%d" % len(os.listdir(t)))
            shutil.copytree(FIX, d)
            r = json.loads((d / "releases.json").read_text())
            edit(d, r)
            (d / "releases.json").write_text(json.dumps(r))
            return d

        def rel(r, tag):
            return [x for x in r if x["tag_name"] == tag][0]

        d = variant(lambda d, r: shutil.copy(d / "files/play6-1.0.10/SHA256SUMS.sig", d / "files/z9x-1.0.11-beta9/SHA256SUMS.sig"))
        check(dies(lambda: build_from(d)), "a release whose SHA256SUMS is signed with another key stops the build")
        d = variant(lambda d, r: (d / "files/rs30-1.0.10-beta6/SHA256SUMS").write_text("0" * 64 + "  system_dsu.img\n"))
        check(dies(lambda: build_from(d)), "SHA256SUMS changed after signing stops the build")
        d = variant(lambda d, r: r.remove(rel(r, "z9x-hb-1.0.10-beta16")))
        check(dies(lambda: build_from(d), "the beta channel manifest names 1.0.10-beta16"),
              "a channel manifest naming another build than the newest release stops the build")

        def no_image(d, r):
            for x in r:
                if x["tag_name"].startswith("rs30-"):
                    x["assets"] = [a for a in x["assets"] if a["name"] != "system_dsu.img"]
        d = variant(no_image)
        cc = build_from(d)
        check(builds(cc, "G0155")[0] is None, "a release without its image is not a build (RS30 then absent)")

        def odd_size(d, r):
            for a in rel(r, "rs30-1.0.10-beta6")["assets"]:
                if a["name"] == "system_dsu.img":
                    a["size"] += 512
        d = variant(odd_size)
        check(dies(lambda: build_from(d)), "an image that is not whole 4 KiB blocks stops the build")

        def draft(d, r):
            for x in r:
                if x["tag_name"].startswith("rs30-"):
                    x["draft"] = True
        d = variant(draft)
        check(builds(build_from(d), "G0155")[0] is None, "a draft release is never a build")

    check([ic.version_key(v) for v in ("1.0.9", "1.0.10-beta1", "1.0.10-beta12", "1.0.10-rc1", "1.0.10", "1.0.11-beta3")]
          == sorted(ic.version_key(v) for v in ("1.0.9", "1.0.10-beta1", "1.0.10-beta12", "1.0.10-rc1", "1.0.10", "1.0.11-beta3")),
          "version order: 1.0.10-beta12 after beta1, rc after beta, final after rc")

    bad = [("unknown way", lambda x: x["models"][0]["builds"][0].update(way="usb")),
           ("plain http image", lambda x: x["models"][0]["builds"][0].update(image="http://example.org/a.img")),
           ("build stock outside the model", lambda x: x["models"][0]["builds"][0]["stock"].append("v9.9.9")),
           ("install on a computer build", lambda x: [b.update(install=True) for e in x["models"] for b in e["builds"] if b["way"] == "computer"]),
           ("model twice", lambda x: x["models"].append(copy.deepcopy(x["models"][0]))),
           ("odd size", lambda x: x["models"][0]["builds"][0].update(size=4097)),
           ("no builds", lambda x: x["models"][0].update(builds=[])),
           ("other kind", lambda x: x.update(kind="lumen-installer-devices")),
           ("clears leftovers without install", lambda x: [b.update(clears_leftovers=True) for e in x["models"] for b in e["builds"] if not b["install"]])]
    for what, edit in bad:
        x = copy.deepcopy(c1)
        edit(x)
        try:
            ic.strict(x)
            check(False, "strict format refuses: " + what)
        except (ValueError, KeyError, TypeError):
            check(True, "strict format refuses: " + what)

    with tempfile.TemporaryDirectory() as t:
        t = Path(t)
        subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-out", str(t / "k.pem")], check=True,
                       capture_output=True)
        subprocess.run(["openssl", "pkcs8", "-topk8", "-inform", "PEM", "-outform", "DER", "-nocrypt", "-in", str(t / "k.pem"),
                        "-out", str(t / "k.pk8")], check=True)
        subprocess.run(["openssl", "req", "-new", "-x509", "-key", str(t / "k.pem"), "-days", "2", "-subj", "/CN=t", "-out",
                        str(t / "k.x509.pem")], check=True, capture_output=True)
        f = t / "catalog.json"
        f.write_bytes(ic.dump(c1))
        ok = ic.main(["x", "sign", str(f), "--key", str(t / "k.pk8")]) == 0
        ok = ok and ic.main(["x", "verify", str(f), str(f) + ".sig", str(t / "k.x509.pem")]) == 0
        f.write_bytes(ic.dump(c1).replace(b'"v1.1.42"', b'"v1.1.43"'))
        check(ok and ic.main(["x", "verify", str(f), str(f) + ".sig", str(t / "k.x509.pem")]) != 0, "sign and verify, a changed catalog fails")
        files_cases(c, t)
        live_cases(c, t)
        titan_cases(c, t)
        app_update_cases(c, t)
        index_cases(t)
        trial_cases(c, t)
        guard_cases(c, t)

        if shutil.which("mkfs.erofs"):
            reader_cases(t, shutil.which("mkfs.erofs"))
            models_cases(t, shutil.which("mkfs.erofs"))
            for name, inst in (("plain", 0), ("handover", 1)):
                src = t / ("src_" + name)
                (src / "system/etc/init").mkdir(parents=True)
                (src / "system/etc/many").mkdir(parents=True)
                (src / "system/build.prop").write_text("ro.lumen.version=1\n")
                for i in range(300):
                    (src / ("system/etc/many/file_with_a_long_name_%03d.txt" % i)).write_text("x%d" % i)
                if inst:
                    (src / "system/priv-app/LumenDsuInstall").mkdir(parents=True)
                    (src / "system/priv-app/LumenDsuInstall/LumenDsuInstall.apk").write_text("PK")
                    (src / "system/etc/init/lumen_dsu_install.rc").write_text("on x\n")
                img = t / (name + ".img")
                subprocess.run(["mkfs.erofs", "-zlz4hc", "-T", "1230768000", str(img), str(src)], check=True, capture_output=True)
                data = img.read_bytes()
                reads = []
                got = ic.handover(lambda off, n: reads.append(n) or data[off:off + n])
                check(got == inst, "erofs over ranges: %s image -> %d (%d reads, %d bytes)" % (name, got, len(reads), sum(reads)))
                e = ic.Erofs(lambda off, n: data[off:off + n])
                check(e.exists("/system/etc/many/file_with_a_long_name_299.txt") and not e.exists("/system/etc/many/file_with_a_long_name_300.txt"),
                      "erofs: a 300-entry directory over several blocks")
            check(ic.handover(lambda off, n: bytes(n)) == -1, "erofs: not an erofs image -> cannot tell")
        else:
            check(False, "mkfs.erofs missing (erofs lookup not tested)")

    if os.environ.get("LI_CATALOG_LIVE") == "1":
        with tempfile.TemporaryDirectory() as t:
            net = ic.Net(record=t, cache=str(Path(t) / "h.json"))
            live = ic.build(serial=1, net=net)
            ic.strict(live, 2)
            published_cases(live, json.loads((Path(t) / "releases.json").read_text()), False)

    print("%d failed" % len(FAILED))
    for f in FAILED:
        print("  - " + f)
    return 1 if FAILED else 0


if __name__ == "__main__":
    sys.exit(main())
