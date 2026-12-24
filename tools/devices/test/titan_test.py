#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""titan_test.py: the data of the XGIMI TITAN Noir, Noir Pro and Noir Max (devices/h0061, h0062, h0063,
the design notes).

Per model: the registry entry, its own identity apart from the X50 Ultra / Ultra Max, the other TITAN and the Z9X, the
in-trial installer's rows (check and dry run; LIVE on v1.3.38, 2026-11-29, and on v1.3.44), the updates of the X50 family recipe
(wire id = installer id, ota.conf, otacerts.zip, the prop file's update lines), the X50 family table and its hash rule, the menu
profile (the stock dianahypro / dianahymax tree: the X50 Ultra's rows on the Pro, the Ultra Max's on the Max, the
TITAN picture modes on both, the rainbow reduction mode of the stock mode page), the v1.2.99 code table, the model
properties, the build descriptor of the X50 family recipe, and the installer list and catalog the X50 way (beta-1129b, the first TITAN releases with updates): installer.conf
with the beta channel and the model's own OTA certificates, catalog.conf naming the updates release image and the same
beta channel, each entry install open on v1.3.38 only (the LIVE rows), trial on every stock version; only
catalog-v2.json carries the code (Lumen Installer 1.0.3 refuses a whole catalog.json with a code of another letter).
The old list devices.json (Lumen Installer 1.0 to 1.0.2) is built with the entry but not published again. Read only,
no network.

    python3 tools/devices/test/titan_test.py
"""
import json
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

HERE = Path(os.path.abspath(__file__)).parent
G = HERE.parents[2]
sys.path.insert(0, str(G / "tools" / "devices"))
sys.path.insert(0, str(G / "release" / "ota"))
sys.path.insert(0, str(G / "tools" / "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)
sys.path.insert(0, str(HERE))
import devices as registry  # noqa: E402
import dsu_revisions  # noqa: E402
import installer_catalog as ic  # noqa: E402
import installer_index as ix  # noqa: E402
import image_plan  # noqa: E402

# codename, model, installer id, stock product, X50 counterpart (its HumanDetect.ini and laser tables), GmpfModel row,
# update file of xgimiconfig/<model>/system.ini, sha256 of the stock vendor/etc/xgimimodelname/<model>/build.prop
TITANS = (("h0061", "H0061", "titannoir", "Product_dianahy", "g0111", "TITAN_NOIR", "XGIMI_HORSEPOPULAR_XR06EOS.bin",
           "59f03b0e0958df6c4b5ef3a172489d61ad4289ab0c062fafe364f545df8795b3"),
          ("h0062", "H0062", "titanpro", "Product_dianahypro", "g0111", "TITAN_NOIR_PRO", "XGIMI_HORSEPOPULAR_XR04EOS.bin",
           "a75145a19fb35f7133ecbbbc66946b973577c95ca2a896d39a778c84344f9daf"),
          ("h0063", "H0063", "titanmax", "Product_dianahymax", "g0100", "TITAN_NOIR_MAX", "XGIMI_HORSEPOPULAR_XR03EOS.bin",
           "e6ba90c3f999ad4aaf209f85076517de549cbc9402e0253e0372c9feb5f5f64b"))
TITAN_MODES = ["standard", "movie", "sport", "filmmaker", "imax", "isf_day", "isf_night", "performance"]
# image_mode_imax_enhanced (vendor mode 2) is offered for IMAX Enhanced and HDR10 content only, its stock support list
TITAN_IMAX = {"imax": ["imax", "hdr10"]}
# the same stock list (image_mode_4_state of dianahy, dianahypro and dianahymax in v1.2.99 and v1.3.38) ends with
# image_mode_picture_dolby_bright and image_mode_picture_dolby_soft, support DOLBY only, as on the X50 Ultra
TITAN_DV = {"dv_bright": ["dolby"], "dv_dark": ["dolby"]}
# the rainbow reduction mode (Standard / Enhanced) stands only where the stock tree has the mode page: the last column of
# devices/_menu/stock_anti_rbe.tsv per profile (the dianahy* trees of TITAN yes, the X50 dianapro / dianamax no)
RBE_MODE = "picture.anti_rbe_mode"
RBE_PAGE = {}
for _f in (x.split("\t") for x in (G / "devices" / "_menu" / "stock_anti_rbe.tsv").read_text(encoding="utf-8").splitlines()
           if x.strip() and not x.startswith("#")):
    if _f[5] == "open":
        RBE_PAGE[_f[0]] = RBE_PAGE.get(_f[0], False) or _f[7] == "yes"
FAILED = []
HAL = G / "vendors" / "xgimi" / "modules" / "lumen-hal" / "src" / "org" / "lumen" / "hal"


def check(ok, what):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILED.append(what)


def rows_of(p):
    out = {}
    for line in p.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        f = line.split("\t")
        if f[0] == "service":
            continue
        out[(f[0], f[1])] = f[2:]
    return out


def registry_cases(c, mc, iid, prod, twin, row, upd, msha):
    root = str(G)
    errs, _ = registry.validate(root)
    check(not [e for e in errs if c in e], "the registry validates devices/%s: %s" % (c, [e for e in errs if c in e]))
    d = registry.get(root, c)
    check(d["family"] == "horse_popular" and d["models"] == [mc] and d["hardware"] == "mt9681" and d["platform"] == "mt5877",
          "%s: family horse_popular, model %s, mt9681 / mt5877 (the X50 platform)" % (c, mc))
    check(registry.identify(root, "horse_popular", mc)["codename"] == c, "(horse_popular, %s) is %s" % (mc, c))
    for m, cc in (("G0111", "g0111"), ("G0100", "g0100"), ("G0082", "g0082")):
        e = registry.identify(root, "horse_popular", m)
        check(e is not None and e["codename"] == cc, "(horse_popular, %s) is still %s" % (m, cc))
    for m in ("H0060", "H0064", mc.lower()):
        check(registry.identify(root, "horse_popular", m) is None, "%s names no entry" % m)
    others = [x for cc, x in registry.load(root).items() if cc != c]
    check(all(mc not in x["models"] for x in others), "no other entry holds " + mc)
    check(all(x[k] != d[k] for x in others for k in ("installer_id", "app_prefix", "keys_dir")), "own installer id, app prefix, keys")
    check(d["installer_id"] == iid and d["channel"] == [iid + "-nogms", iid + "-test", iid + "-beta"] and d["ota_wire_id"] == iid
          and d["ota_engine"] == "update_engine" and d.get("ota_conf") == "yes" and d["keys_dir"] == "~/.lumen-keys/" + c,
          "%s id, channels and OTA wire id (titan-open-1129: updates as on the X50), its own keys" % iid)
    check(d["vendor_firmware"] == ["v1.2.99", "v1.2.54", "v1.3.38", "v1.3.44"], "stock v1.2.99, v1.2.54 and the overseas v1.3.38 and v1.3.44")
    check("devices/h0062/research/aidl_codes_v1299.tsv" in d["hal_codes_also"], "the v1.2.99 code table is checked too")
    check("devices/g0111/research/aidl_codes_v1338.tsv" in d["hal_codes_also"],
          "the v1.3.38 code table (the X50 one: the overseas v1.3.38 has the same gmpf library) is checked too")
    check("vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv" in d["hal_codes_also"],
          "the v1.3.44 code table (the v1.3.38 one plus 10 appended methods) is checked too")


def revisions_cases(c, mc, iid, prod, *_):
    rows = dsu_revisions.rows(iid)
    # 2026-11-29: the three TITAN install on v1.3.38 (the design notes, sections 1 to 6)
    # v1.3.44 (the design notes: the official FULL OTA and a rooted dump of a TITAN Noir Max on it)
    check(rows == [("dry", mc, "v1.2.99"), ("dry", mc, "v1.2.54"), ("live", mc, "v1.3.38"), ("live", mc, "v1.3.44"), ("refuse", mc, None)],
          "%s in-trial rows: DRY on v1.2.99 and v1.2.54, LIVE on v1.3.38 and v1.3.44, every other version refused: %s" % (mc, rows))
    t = ix.table(iid)
    check([r[3] for r in t] == [prod, prod, prod, prod, None], "the stock product of the rows that run: " + prod)
    check([r[2] for r in t if r[0] == "live"] == ["v1.3.38", "v1.3.44"], "LIVE rows: v1.3.38 and v1.3.44 only")
    fw = registry.get(str(G), c)["vendor_firmware"]
    check(all(r[2] in fw for r in rows if r[2]), "every row version is a registry stock version")
    for p in ("x50", "x50max", "z9x", "hb", "titannoir", "titanpro", "titanmax"):
        if p != iid:
            check(all(m != mc for _, m, _ in dsu_revisions.rows(p)), "%s is in no %s row" % (mc, p))


def hal_cases(c, mc, iid, prod, twin, row, *_):
    model = (HAL / "GmpfModel.java").read_text(encoding="utf-8")
    hashes = (HAL / "GmpfHash.java").read_text(encoding="utf-8")
    check('%s("%s", "%s", GmpfHash.TITAN_RULE, "hd_server2")' % (row, c, mc) in model,
          "the X50 family table names %s / %s with the TITAN rule and hd_server2 (HumanDetect.ini of %s)" % (c, mc, twin))
    check('TITAN_V1299 = "ad74d059b11cf5c5816cff11e285f8ec3bdc9270"' in hashes and 'TITAN_V1299_FIRMWARE = "v1.2.99"' in hashes,
          "the v1.2.99 hash, only on v1.2.99")
    check('TITAN_V1344 = "5eae3414edfad2e275214353aac2a3de4093d9bd"' in hashes and 'TITAN_V1344_FIRMWARE = "v1.3.44"' in hashes
          and "X50_V1338_FIRMWARE, X50_V1338, TITAN_V1344_FIRMWARE, TITAN_V1344);" in hashes,
          "the v1.3.44 hash (research/gsi/H0063_FW_1.3.44.md), only on v1.3.44, in the TITAN rule")
    t = G / "devices" / "h0062" / "research" / "aidl_codes_v1299.tsv"
    check("Interface hash ad74d059b11cf5c5816cff11e285f8ec3bdc9270" in t.read_text(encoding="utf-8"), "the table names its hash")
    a, b = rows_of(G / "devices" / "g0111" / "research" / "aidl_codes.tsv"), rows_of(t)
    check(all(b.get(k) == v for k, v in a.items()), "every X50 v1.2.64 row is the same row on v1.2.99")
    new = sorted(set(b) - set(a))
    check(len(a) == 1199 and len(b) == 1219 and len(new) == 20, "v1.2.99 = the 1199 rows plus 20: %d %d %d" % (len(a), len(b), len(new)))
    allowed = set()
    for f in ("allowed_x50eyeguard.tsv", "allowed_lumenprojector.tsv"):
        for line in (G / "devices" / "g0111" / "research" / f).read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#") and len(line.split("\t")) > 2:
                allowed.add(line.split("\t")[2])
    check(len(allowed) > 50 and not [k for k in new if b[k][0] in allowed], "no call of ours is one of the 20 new methods")


def menu_cases(c, mc, iid, prod, twin, *_):
    D = G / "devices" / c
    m = lumen_apps.menu(str(D / "menu.json"))
    mx = lumen_apps.menu(str(G / "devices" / twin / "menu.json"))
    check(m["device"] == c and m["model"] == mc and m["adapter"] == mx["adapter"], "menu profile of %s / %s, Mt9681Features" % (c, mc))
    pm = m["features"]["picture.mode"]
    check(pm["options"] == TITAN_MODES + list(TITAN_DV), "%s: picture modes of the stock TITAN tree" % c)
    sup = pm.get("support", {})
    check(all(sup.get(k) == v for k, v in TITAN_IMAX.items()), "%s: IMAX Enhanced only with IMAX Enhanced or HDR10 %s" % (c, sup))
    check(all(sup.get(k) == v for k, v in TITAN_DV.items()) and not [k for k in TITAN_MODES if "dolby" in sup.get(k, [])],
          "%s: the Dolby Vision modes only with Dolby Vision, the others never with it %s" % (c, sup))
    a, b = dict(m["features"]), dict(mx["features"])
    a.pop("picture.mode")
    b.pop("picture.mode")
    # motion compensation with the original frame as on the twin, on every TITAN firmware: the stock
    # dianahy* trees list it on v1.2.54, v1.2.99 and v1.3.38; where feature.xml lacks real_cinema_mode (v1.2.54, v1.2.99)
    # stock sends setOutputTiming(6) after toggleFDBoost(0, 1), and so does LumenProjector (RealCinema.timingStep)
    want = b.pop("picture.memc", None)
    check(want is not None and "original" in want.get("options", []) and a.pop("picture.memc", None) == want,
          "%s: motion compensation as on %s, with the original frame" % (c, twin))
    # the stock TITAN trees (dianahypro, dianahymax) have no parental page, the X50 ones do (rs232-parental,
    # Mt9681FeaturesTest holds the same rule); they have no screensaver rows either, but TITAN gets them with Show (Gallery
    # and Photos) as on its X50 twin (2026-12-07: Gallery and Photos on every model)
    for k in ("settings.parental",):
        check(k in b and k not in a, "%s: no %s, as the stock TITAN tree (%s has it)" % (c, k, twin))
        b.pop(k, None)
    for k in ("settings.screensaver_now", "settings.screensaver_delay", "settings.screensaver_show"):
        check(k in a and a.get(k) == b.get(k), "%s: %s as on %s" % (c, k, twin))
    # Based on of a user picture mode lists the model's own stock modes (user-picture-modes, image_mode_custom_base_*)
    base = a.pop("picture.custom_base", {}).get("options", [])
    check(b.pop("picture.custom_base", None) is not None and base and set(base) <= set(TITAN_MODES),
          "%s: Based on lists TITAN picture modes only %s" % (c, base))
    # the hotspot name is each model's own (hotspot, 5b81d69f), everything else of the row as on the X50
    ha, hb = dict(a.pop("network.hotspot", {})), dict(b.pop("network.hotspot", {}))
    check(ha.pop("name", "") in ("Lumen TITAN Noir", "Lumen TITAN Noir Pro", "Lumen TITAN Noir Max") and hb.pop("name", None) and ha == hb,
          "%s: the hotspot row as on %s, with its own TITAN name" % (c, twin))
    # the one row the stock trees differ in: the rainbow reduction mode page (stock_anti_rbe.tsv), Standard / Enhanced
    ra, rb = a.pop(RBE_MODE, None), b.pop(RBE_MODE, None)
    # Standard / Enhanced is an order of its own: LEFT / RIGHT stop at its ends ("ordered", 837d5a4e0)
    rbe = {"options": ["standard", "enhanced"], "ordered": True}
    check(c in RBE_PAGE and twin in RBE_PAGE and ra == (rbe if RBE_PAGE[c] else None) and rb == (rbe if RBE_PAGE[twin] else None),
          "%s: the rainbow reduction mode row iff the stock tree has the mode page (stock_anti_rbe.tsv %s %s, %s %s): %s, %s"
          % (c, c, RBE_PAGE.get(c), twin, RBE_PAGE.get(twin), ra, rb))
    # the short press of the settings button: 661c4a8d1 started it as each model's stock (the TITAN Picture), main
    # since then opens the quick menu on every projector (the TITAN line of CHANGELOG-next); the user picks it in General
    ka, kb = dict(m.get("keys") or {}), dict(mx.get("keys") or {})
    # the settings button opens the quick menu on the TITAN too, as on every other projector (CHANGELOG-next: before it
    # went straight into Picture; the user's own choice is Short press of the settings button)
    ga, gb = ka.pop("gear_short", None), kb.pop("gear_short", None)
    check(ga == gb and ga in (None, "quick_menu"),
          "%s: the settings button opens the quick menu as on %s (%s, %s)" % (c, twin, ga, gb))
    check(a == b and m.get("hints") == mx.get("hints") and ka == kb,
          "%s: every other row, hint and key as on its X50 counterpart %s" % (c, twin))
    check(all(k in a for k in ("lamp", "picture.iris", "picture.dynamic_black")),
          "%s: the light level, the iris and the dynamic black, as the stock tree has them (StockLight)" % c)
    check(a.get("picture.iris", {}).get("options") == ["dynamic", "f2", "f3", "f4", "f5_5", "f7"],
          "%s: the iris in the order of the stock node picture_iris_ring_adjustment_diana" % c)
    lay = lumen_apps.ask(str(G), "recipe", c, "LumenProjector")
    check("devices/%s/menu.json assets/lumen_menu/menu.json" % c in lay and not re.search(r"devices/(g0100|g0111|h006[0-9])/menu", lay.replace("devices/%s/" % c, "")),
          "the menu app carries the %s profile" % c)


def image_cases(c, mc, iid, prod, twin, row, upd, msha):
    D = G / "devices" / c
    p = (D / "image" / ("%s_model_prop.txt" % c)).read_text(encoding="utf-8").splitlines()
    kv = [x for x in p if x and not x.startswith("#")]
    keys = [x.split("=", 1)[0] for x in kv]
    ident = {"ro.product.device", "ro.product.model", "ro.product.brand", "ro.product.manufacturer", "ro.product.board",
             "ro.product.name", "ro.build.product"}
    check(not (set(keys) & ident) and not [k for k in keys if k.startswith("persist.sys.")], "model props keep no identity key")
    check("ro.product.locale" not in keys, "%s: no language of its own (the shared first-start default)" % c)
    other = "dianahymax" if prod.endswith("pro") else "dianahypro"
    check("ro.xgimi.product.name=" + prod in kv and "tv.series.model=" + prod in kv
          and not [x for x in kv if re.search(r"diana(pro|max)\b", x) or other in x],
          "%s: its own product, never the X50 or the other TITAN one" % c)
    check(not [x for x in kv if x.startswith(("ro.lumen.", "ro.lumen."))], "no Z9X or Lumen identity in the stock model props")
    check(len(keys) == len(set(keys)) == 25, "25 lines, each key once: %d" % len(keys))
    pub = [x for x in (D / "image" / ("%s_prop_pub.txt" % c)).read_text(encoding="utf-8").splitlines() if x and not x.startswith("#")]
    url = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-%s-test.json" % iid
    for need in ("+ro.lumen.device=" + c, "+ro.lumen.model=" + mc, "+ro.lumen.image_family=x50", "+ro.lumen.version=@V@",
                 "+ro.lumen.build_id=lumen-%s-@V@-@BID@" % iid, "+ro.lumen.version_code=@VC@", "+ro.lumen.ota.gate=1",
                 "+ro.lumen.ota.device=" + iid, "+ro.lumen.ota.manifest_url=" + url,
                 "+ro.product.ab_ota_partitions=boot,bootdata,dtbo,mboot,optee,owl,satf,tvconfig,tvservice,vbmeta_system",
                 # the arm64 base built from source has none of these keys, so every line adds (+) (x50_props.py)
                 "+ro.lumen.ota.last_copy=xgimiconfig"):
        check(need in pub, "%s prop file: %s" % (c, need))
    # the updates of the X50 family recipe: the build derives the ota flag for the public image, the
    # OTA data names this model's wire id, channels and package tag, otacerts.zip is the model's own two certificates
    import ota_conf
    oc = ota_conf.device(str(G), c)["ota"]
    check(oc["wire_id"] == iid and oc["manifest_tag"] == "x50" and oc["package_tag"] == iid + "-{version}"
          and oc.get("stage_channel") == iid + "-test", "%s ota.conf: wire id, tag x50, package tag, stage channel %s" % (c, oc))
    check("+ro.lumen.ota.manifest_url=https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-%s-test.json" % iid in pub,
          "%s prop file: the public image reads %s-test" % (c, iid))
    # the build makes otacerts.zip (./gradlew otaCerts), here the same program makes it for this model alone
    with tempfile.TemporaryDirectory() as tmp:
        made = Path(tmp) / "otacerts.zip"
        r = subprocess.run([sys.executable, "-B", str(G / "release/ota/make_otacerts.py"), "--device", c, "--root", str(G), "--out", str(made)],
                           capture_output=True, text=True)
        got = []
        if r.returncode == 0:
            with zipfile.ZipFile(made) as z:
                got = [z.read(n) for n in z.namelist()]
        check(got == [(D / "certs" / n).read_bytes() for n in ("ota.x509.pem", "ota_next.x509.pem")],
              "%s otacerts.zip = its ota + ota_next certificates: %s" % (c, (r.stdout + r.stderr).strip()[-200:]))
    check(not [x for x in pub if re.search(r"adb\.tcp|adb\.secure=0|G0100|G0111|x50max|dianamax|dianapro", x)], "%s prop file: public, no X50 name" % c)
    plan = image_plan.plan(c)
    check(plan.words["recipe"] == "x50" and plan.words["MODEL"] == mc and plan.words["PREFIX"] == iid,
          "%s takes the recipe of the X50 family with its own identity: %s" % (c, plan.words))
    check(plan.words["MPROPF"] == "devices/%s/image/%s_model_prop.txt" % (c, c), "%s: the stock %s file" % (c, mc))
    pem = D / "certs" / "platform.x509.pem"
    import base64
    import hashlib
    der = base64.b64decode("".join(x for x in pem.read_text().splitlines() if x and not x.startswith("-----")))
    check(plan.words["PCERT"] == hashlib.sha256(der).hexdigest(), "%s: PCERT is its own platform certificate" % c)
    check(not list(D.rglob("*.pk8")) and not list(D.rglob("*.pem.key")), "%s: no private key in the tree" % c)
    others = [image_plan.plan(o).words.get("PCERT") for o in image_plan.models() if o != c]
    check(plan.words["PCERT"] not in others, "%s: no other X50 family model shares its platform certificate" % c)


def catalog_cases(c, mc, iid, prod, *_):
    D = G / "devices" / c
    conf = ic.read_conf(D / "catalog.conf")
    chan = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-%s-beta.json" % iid
    check(conf.get("tag") == iid + "-{version}" and conf.get("image") == "lumen-os-%s-{version}-nogms-system.img" % iid
          and conf.get("beta_manifest") == chan and "certs" not in conf,
          "%s catalog: its own tag, the updates release image, its own beta channel (certificates in installer.conf)" % c)
    inst = ix.read_conf(D / "installer.conf") if registry.layered.exists(str(D / "installer.conf")) else {}
    check(inst.get("status") == "supported" and inst.get("profile") == iid and inst.get("beta_manifest") == chan
          and inst.get("beta_channel") == iid + "-beta" and inst.get("beta_device") == iid
          and inst.get("beta_image") == "lumen-os-%s-{version}-nogms-system.img" % iid
          and inst.get("certs") == "devices/%s/certs/ota.x509.pem devices/%s/certs/ota_next.x509.pem" % (c, c)
          and not any(k.startswith("stable_") for k in inst),
          "%s installer.conf: supported, profile %s, a beta channel only, its own OTA certificates" % (c, iid))
    idx = ix.build(serial=1)
    st = [e.get("stock") for e in idx["models"] if e["model"] == mc]
    check(len(st) == 1 and [(x["version"], x["install"]) for x in st[0]] == [("v1.2.99", False), ("v1.2.54", False), ("v1.3.38", True),
                                                                            ("v1.3.44", True)],
          "the installer list has one %s entry, install on v1.3.38 and v1.3.44 only: %s" % (mc, st))
    cat = ic.build(serial=1, net=ic.Net(str(HERE / "catalog_fixture")), trial_rules=False)
    v1, v2 = ic.for_file(cat, 1), ic.for_file(cat, 2)
    check(all(e["model"] != mc for e in v2["models"]), "nothing published in the fixture: catalog-v2.json has no " + mc)
    bad = json.loads(ic.dump(v1))
    bad["models"].append(dict(bad["models"][0], model=mc))
    check(raises(lambda: ic.strict(bad, 1)), "catalog.json (read by Lumen Installer 1.0.3) refuses a row " + mc)
    check(not raises(lambda: ic.strict(bad, 2)), "catalog-v2.json (Lumen Installer 1.0.4 and later) reads a row " + mc)
    for code in (mc.lower(), "HX0" + mc[3:], mc + "1", mc[1:]):
        b2 = json.loads(ic.dump(v1))
        b2["models"].append(dict(b2["models"][0], model=code))
        check(raises(lambda: ic.strict(b2, 2)), "catalog-v2.json still refuses %r" % code)
    d = registry.get(str(G), c)
    e = ic.entries_of(d, conf, ic.model_rows([d]), ix.installer_conf())
    check(len(e) == 1 and e[0]["model"] == mc and e[0]["board"] == "mt9681" and e[0]["platform"] == "mt5877",
          "one %s entry, board mt9681" % mc)
    check(e and e[0]["stock"] == [{"version": "v1.2.99", "install": False}, {"version": "v1.2.54", "install": False},
                                  {"version": "v1.3.38", "install": True}, {"version": "v1.3.44", "install": True}],
          "trial on v1.2.99, v1.2.54, v1.3.38 and v1.3.44, install open on v1.3.38 and v1.3.44 only: %s" % (e[0]["stock"] if e else None))
    check(e and len(e[0]["certs"]) == 2, "its two OTA certificates")


def raises(fn):
    try:
        fn()
    except (ValueError, AssertionError, SystemExit):
        return True
    return False


def main():
    for t in TITANS:
        for case in (registry_cases, revisions_cases, hal_cases, menu_cases, image_cases, catalog_cases):
            case(*t)
    print("titan_test: %s" % ("all passed" if not FAILED else "%d FAILED" % len(FAILED)))
    return 1 if FAILED else 0


if __name__ == "__main__":
    sys.exit(main())
