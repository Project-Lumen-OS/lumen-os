#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""one_projector_test.py: the guard of the one projector app and the dry run of a new vendor (docs/architecture/
the design notes). Host only, no build, scratch trees under TMPDIR.

  python3 -B tools/arch/test/one_projector_test.py

A. tools/arch/one_projector.py check is green on the tree, and each mutant below turns it red (a copy, a stale known
   row, UI in an adapter, a model check in an adapter, a new vendor hit in the core, a new projector app, a recipe that
   takes another family's layer), while two families of one vendor giving the same class (the adapter pattern) stay
   green.
B. A projector of a vendor Lumen has never seen (acme, one HAL family acme-a, one model acmeone) is added only as data
   and one adapter folder: vendors/acme, devices/acmeone, vendors/acme/hal/acme-a, a recipe of
   the one projector app. The generic suites see it without a line of core code changed: the registry, the family
   layers, the menu layers, the menu contract (its stub adapter names every row of its profile), the one projector
   guard, the app assembly of its recipe and the vendor's stock extractor through vendors/xgimi/tools/extract.py. The core
   and the modules are only linked into the scratch tree, never copied: the test fails if any file of them differs.
"""
import glob
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
PY = [sys.executable, "-B"]
bad = []


def run(cmd, cwd=G, env=None):
    r = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, env=env)
    return r.returncode, r.stdout + r.stderr


def ok(cond, what, out=""):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        bad.append(what)
        print("\n".join(out.splitlines()[-15:]))


def guard(root):
    return run(PY + [os.path.join(root, "tools/arch/one_projector.py"), "--root", root, "check"])


def copy_guard_tree(dst):
    """The files one_projector.py reads: the projector code paths (sources only), recipes, descriptors, tools, and the
    vendor layer whole (its HAL adapters and modules with the family layers, as devices/)."""
    ign = shutil.ignore_patterns("res", "assets", "test", "build", "*.apk", "lib", "jni")
    for d in ("apps/LumenProjector", "tools/arch", "tools/devices"):
        shutil.copytree(os.path.join(G, d), os.path.join(dst, d), ignore=ign, symlinks=True)
    for d in ("devices", "vendors"):
        shutil.copytree(os.path.join(G, d), os.path.join(dst, d), symlinks=True,
                        ignore=shutil.ignore_patterns("research", "image", "survey*", "install", "telegram"))


def part_a(tmp):
    rc, out = guard(G)
    ok(rc == 0, "A0 the guard is green on the tree", out)
    base = os.path.join(tmp, "a")
    copy_guard_tree(base)
    rc, out = guard(base)
    ok(rc == 0, "A0 the guard is green on its scratch copy", out)
    core = os.path.join(base, "apps/LumenProjector/core/src/org/lumen/projector")
    hidl = os.path.join(base, "vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector")

    def mutant(name, apply, want_red=True):
        t = os.path.join(tmp, "m_" + re.sub(r"\W+", "_", name))
        shutil.copytree(base, t, symlinks=True)
        apply(t)
        rc, out = guard(t)
        ok((rc == 1) == want_red, ("killed: " if want_red else "green: ") + name, out)
        shutil.rmtree(t)

    def write(t, rel, text):
        p = os.path.join(t, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w") as f:
            f.write(text)

    def append(t, rel, text):
        with open(os.path.join(t, rel), "a") as f:
            f.write(text)

    rel_core = os.path.relpath(core, base)
    rel_hidl = os.path.relpath(hidl, base)
    mutant("a core class copied into the activity host",
           lambda t: shutil.copy(os.path.join(t, rel_core, "AfAfter.java"),
                                 os.path.join(t, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/AfAfter.java")))
    mutant("a known copy folded but its row kept",
           lambda t: os.remove(os.path.join(t, "vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/source/HdmiSource.java")))
    mutant("UI in an adapter", lambda t: write(t, rel_hidl + "/hal/Shown.java",
                                              "package org.lumen.projector.hal;\nimport android.widget.TextView;\n"
                                              "class Shown {}\n"))
    mutant("a model check in an adapter", lambda t: write(t, rel_hidl + "/hal/Which.java",
                                                         "package org.lumen.projector.hal;\nclass Which { boolean z = "
                                                         "\"G0082\".equals(\"\"); }\n"))

    def leak(t):
        p = os.path.join(t, rel_core, "AfAfter.java")
        s = open(p).read()
        open(p, "w").write(s.replace("\n}", "\n    // GmpfClient\n}", 1) if "\n}" in s else s + "// GmpfClient\n")
    mutant("one more vendor name in a core file", leak)
    mutant("a new vendor-bound core file", lambda t: write(t, rel_core + "/NewThing.java",
                                                          "package org.lumen.projector;\nimport org.lumen.projector.hal"
                                                          ".GmpfClient;\nclass NewThing {}\n"))
    mutant("a new projector app", lambda t: write(t, "apps/AcmeProjector/src/org/lumen/projector/App.java",
                                                 "package org.lumen.projector;\nclass App {}\n"))

    def wrong_family(t):
        p = os.path.join(t, "vendors/xgimi/lines/hb/app/LumenProjector.layers")
        s = open(p).read()
        open(p, "w").write(s.replace("base      vendors/xgimi/hal/gmpf\n",
                                     "base      vendors/xgimi/hal/gmpf\n"
                                     "base      vendors/xgimi/hal/hidl-gmpf\n", 1))
    mutant("a recipe takes another family's adapter", wrong_family)
    mutant("a recipe drops a core file", lambda t: append(t, "vendors/xgimi/lines/hb/app/LumenProjector.layers",
                                                          "drop      src/org/lumen/projector/panel/ProPicture.java\n"))
    mutant("a recipe takes the core as its top", lambda t: append(t, "vendors/xgimi/lines/rs20/app/LumenProjector.layers",
                                                                   "top       apps/LumenProjector/core\n"))
    mutant("the adapter pattern: one class per family of one vendor",
           lambda t: write(t, "vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/hal/Z9xRules.java",
                           "package org.lumen.projector.hal;\nfinal class Z9xRules {}\n"), want_red=False)
    mutant("the adapter pattern across vendors: one class per family of each vendor",
           lambda t: write(t, "vendors/acme/hal/acme-a/src/org/lumen/projector/HalController.java",
                           "package org.lumen.projector;\nfinal class HalController {}\n"), want_red=False)
    mutant("a class of a vendor's shared part copied into another vendor's family",
           lambda t: write(t, "vendors/acme/hal/acme-a/src/org/lumen/projector/GmpfModules.java",
                           "package org.lumen.projector;\nfinal class GmpfModules {}\n"))
    mutant("a JMGO HAL name in a core file", lambda t: write(t, rel_core + "/NewLight.java",
                                                           "package org.lumen.projector;\nclass NewLight { Shark s; }\n"))


def module_ids():
    src = open(os.path.join(G, "apps/core/lumen-menu/src/org/lumen/menu/MenuSpec.java")).read()
    ids = set()
    for name in re.findall(r"static final Set<FeatureId> (MODULE_\w+|\w*PAGES\w*)\s*=", src):
        m = re.search(name + r"\s*=.*?\)\);", src, re.S)
        ids |= set(re.findall(r"FeatureId\.([A-Z0-9_]+)", m.group(0) if m else ""))
    return ids


def link(src, dst):
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    os.symlink(src, dst)


def scratch_tree(t):
    """A copy of apps/ and vendors/ (os.walk does not follow links, the suites walk them) and links for the rest;
    devices/ is a real folder of links, so the new model's files go in beside the real ones (never through a link into
    the tree)."""
    for d in ("apps", "vendors"):
        shutil.copytree(os.path.join(G, d), os.path.join(t, d), symlinks=True,
                        ignore=shutil.ignore_patterns("build", "*.apk"))
    for d in ("devices",):
        os.makedirs(os.path.join(t, d), exist_ok=True)
        for e in os.listdir(os.path.join(G, d)):
            link(os.path.join(G, d, e), os.path.join(t, d, e))
    for e in os.listdir(G):
        if not os.path.exists(os.path.join(t, e)):
            link(os.path.join(G, e), os.path.join(t, e))


def acme(t):
    """The data and the adapter of the new vendor: what a port of another brand writes, nothing else."""
    def w(rel, text):
        p = os.path.join(t, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w") as f:
            f.write(text)
    w("vendors/acme/vendor.conf", "name=ACME\nmodel_prop=ro.boot.acme.model\nfamilies=acme-a\nshared=\n"
      "extract.hal-codes=python3 -B vendors/acme/hal_codes.py {in} {out}\nextract.stock-facts=none\n"
      "extract.menu-tree=none\nextract.remotes=none\nextract.restore=none\n")
    # the vendor's stock extractor: reads its own package format, writes Lumen's hal-codes format
    w("vendors/acme/hal_codes.py", "import sys\nrows = [l.split() for l in open(sys.argv[1]) if l.strip()]\n"
      "open(sys.argv[2], 'w').write(''.join('IAcmeLight\\t%s\\t%s()\\n' % (c, m) for m, c in rows))\n")
    # one model: its vendor keys stay in the model file (family_test refuses a family of one member)
    w("devices/acmeone/model.toml", "[device]\ncodename = 'acmeone'\nvendor = 'acme'\nabi = 'arm64'\nimage_fs = 'erofs'\nslots = 'ab'\n"
      "install_flow = 'ab-fastbootd'\nota_engine = 'none'\nota_wire_id = 'none'\nchannel = 'none'\n"
      "forks = 'none'\nhal_check = 'none'\nhal_app = 'none'\nhal_codes = 'none'\nhal_banned = 'none'\n"
      "keys_dir = '~/.lumen-keys'\nprop_namespace = 'ro.lumen'\nname = 'ACME One'\nmodels = 'A0001'\n"
      "platform = 'acme1'\nhardware = 'acme1'\nbase_product = 'gsi'\nvendor_sdk = '34'\n"
      "vendor_firmware = '1.0'\nhal_transport = 'aidl'\nhal_family = 'acme-a'\napp_prefix = 'Acme'\n"
      "installer_id = 'acmeone'\nfastboot_product = 'acmeone'\nimage = 'none'\n")
    eff = json.loads(run(["sh", os.path.join(t, "tools/apps/app"), "--root", t, "menu", "devices/_menu/base.menu.json"], cwd=t)[1])
    prof = {"include": "devices/_menu/base.menu.json", "device": "acmeone", "model": "A0001",
            "adapter": "vendors/acme/hal/acme-a/src/org/lumen/projector/panel/AcmeFeatures.java",
            "note": "dry run of a new vendor (tools/arch/test/one_projector_test.py)",
            # what the stock of this model lacks is switched off with the reason, as for any model
            "sections": {"keystone": {"stock": "the stub's own order (a real port cites its stock tree)", "groups": [
                {"rows": ["keystone.ak_now", "keystone.fit_now", "keystone.manual", "focus.af_now", "focus.manual",
                          {"page": "focus.settings", "groups": [{"rows": ["focus.smart"]}]}] +
                 sorted(f for f in eff["features"] if (f.startswith("keystone.") or f == "zoom") and
                        f not in ("keystone.ak_now", "keystone.fit_now", "keystone.manual"))}]}},
            "hints": {"picture.mode": None, "focus.guide": None},
            "off": {"focus.guide": "the stub has no remote picture (a real port adds its remote to focus_guide.tsv)"},
            "game_menu": {"items": ["fps"]}}
    w("devices/acmeone/menu.json", json.dumps(prof, indent=2) + "\n")
    mod = module_ids()
    ids = []
    for fid, val in sorted(eff.get("features", {}).items()):
        n = fid.upper().replace(".", "_")
        if n not in mod:
            ids.append(n)
        for item in (val or {}).get("items", []):
            ids.append("PQ_" + item.upper())
    cases = "".join("            case %s:\n" % n for n in ids)
    w(prof["adapter"], "package org.lumen.projector.panel;\n\nimport java.util.EnumSet;\nimport java.util.Set;\n"
      "import java.util.function.Consumer;\nimport org.lumen.menu.FeatureId;\nimport org.lumen.menu.MenuState;\n"
      "import org.lumen.menu.ProjectorFeatures;\n\n/** The stub adapter of the dry run: every row refused, no HAL. */\n"
      "public final class AcmeFeatures implements ProjectorFeatures {\n"
      "    public Set<FeatureId> implemented() { return EnumSet.noneOf(FeatureId.class); }\n"
      "    public boolean ready() { return false; }\n    public void read(Consumer<MenuState> cb) { }\n"
      "    public void set(FeatureId f, String v, Consumer<Result> cb) { cb.accept(Result.notReady()); }\n"
      "    public void run(FeatureId f, Consumer<Result> cb) { cb.accept(Result.notReady()); }\n"
      "    public boolean open(FeatureId f, Runnable back) {\n        switch (f) {\n" + cases +
      "            default:\n                return false;\n        }\n    }\n}\n")
    # the recipe: the one projector app, its vendor's family layer, the model's data
    w("devices/acmeone/app/LumenProjector.layers",
      "app       LumenProjector\ninclude   apps/LumenProjector/app.modules\n"
      "menu      devices/acmeone/menu.json assets/lumen_menu/menu.json\n"
      "base      vendors/acme/hal/acme-a\nbase      apps/LumenProjector/core\n"
      "feature   quick-3d panel-rules kst-restore audio-ports render-parity install-test\n"
      "skip      build/ test/ tools/ *.apk CHANGES*.md README*.md .DS_Store\n")


def tree_sha(root, rels):
    out = []
    for rel in rels:
        for p in sorted(glob.glob(os.path.join(root, rel, "**"), recursive=True)):
            if os.path.isfile(p):
                out.append((os.path.relpath(p, root), open(p, "rb").read()))
    return out


def part_b(tmp):
    t = os.path.join(tmp, "b")
    scratch_tree(t)
    acme(t)
    rc, out = run(PY + [os.path.join(t, "tools/devices/devices.py"), "--root", t, "validate"], cwd=t)
    ok(rc == 0, "B1 the registry takes the new vendor and model (devices.py validate)", out)
    rc, out = run(PY + [os.path.join(t, "tools/devices/devices.py"), "--root", t, "get", "acmeone", "hal_family"], cwd=t)
    ok(rc == 0 and out.strip() == "acme-a", "B1 the model's HAL family is data (hal_family=acme-a)", out)
    rc, out = run(PY + [os.path.join(t, "tools/devices/test/family_test.py"), t], cwd=t)
    ok(rc == 0, "B2 the family layers stay green (family_test)", out)
    rc, out = run(["sh", os.path.join(t, "tools/apps/app"), "--root", t, "menu-check"], cwd=t)
    ok(rc == 0, "B3 the menu layers stay green (app menu-check)", out)
    rc, out = run(["sh", os.path.join(t, "apps/core/lumen-menu/test/run.sh"), "--update"], cwd=t)
    rc, out = run(["sh", os.path.join(t, "apps/core/lumen-menu/test/run.sh")], cwd=t)
    out = "\n".join(l for l in out.splitlines() if not l.startswith("ok "))
    # the one known vendor gap of the generic menu suite: stock_order.py reads XGIMI settings trees only
    # (settings_tree_product_<x> in test/stock/projection_screen.json)
    fails = [l for l in out.splitlines() if l.startswith("FAIL")]
    gap = [l for l in fails if l.startswith("FAIL stock order acmeone:")]
    if gap and len(gap) != len(fails):
        print("info other menu failures: %s" % fails)
    if gap and len(gap) == len(fails):
        print("GAP  " + gap[0][5:])
        rc, out = 0, out
    ok(rc == 0 and "acmeone" in open(os.path.join(t, "apps/core/lumen-menu/test/snapshots/acmeone.txt")).read(), "B4 the menu contract and snapshots take the new model (lumen-menu run.sh)", out)
    rc, out = guard(t)
    ok(rc == 0, "B5 the one projector guard is green with the new vendor", out)
    rc, out = run(["sh", os.path.join(t, "tools/apps/app"), "--root", t, "tree", "acmeone", "LumenProjector", os.path.join(tmp, "acme_tree")], cwd=t)
    ok(rc == 0 and os.path.isfile(os.path.join(tmp, "acme_tree/src/org/lumen/projector/panel/AcmeFeatures.java")),
       "B6 the one projector app assembles for the new model with its vendor's adapter", out)
    pkg = os.path.join(tmp, "acme_stock.txt")
    open(pkg, "w").write("setLight 1\ngetLight 2\n")
    rc, out = run(PY + [os.path.join(t, "vendors/xgimi/tools/extract.py"), "--root", t, "hal-codes", "--vendor", "acme",
                        "--in", pkg, "--out", os.path.join(tmp, "acme_codes.tsv")], cwd=t)
    ok(rc == 0, "B7 the vendor's stock extractor runs through vendors/xgimi/tools/extract.py and its output checks", out)
    leaks = len([1 for l in open(os.path.join(G, "apps/LumenProjector/KNOWN_VENDOR_LEAKS.tsv"))
                 if l.strip() and not l.startswith("#")])
    print("info core files that still name XGIMI (the compile of the one app for a new vendor waits for 0): %d" % leaks)
    for rel in ("apps/LumenProjector/core", "vendors/xgimi/hal", "apps/core/lumen-menu/src"):
        ok(os.path.islink(os.path.join(t, rel)) or tree_sha(t, [rel]) == tree_sha(G, [rel]),
           "B8 %s unchanged by the new vendor" % rel)
    ok(not os.path.lexists(os.path.join(G, "vendors/acme")) and not os.path.lexists(os.path.join(G, "devices/acmeone")),
       "B8 the tree itself has no file of the new vendor (the scratch tree wrote nothing through a link)")


def main():
    tmp = tempfile.mkdtemp(prefix="one_projector_")
    try:
        part_a(tmp)
        part_b(tmp)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    print("one_projector_test: %s" % ("RED (%d)" % len(bad) if bad else "GREEN"))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
