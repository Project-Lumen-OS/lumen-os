#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Repository checks of the XGIMI side in Settings > About (run by test/run.sh):
  1. strings: every res/values*/lumen_strings_about.xml has the keys of the English base, the same placeholders and
     plain text (no semicolon, no em or en dash), 18 files; the Russian file is a translation, not the English text;
  2. every projector app recipe (devices/*/app/*Projector.layers) names lumen-qr and lumen-about, lumen-qr first, and
     lumen-about depends on lumen-qr;
  3. every projector app manifest those recipes build declares the provider org.lumen.about and the screen, both
     exported, and the internet permission the catalog needs;
  4. the contract with the TvSettings fix (tools/base_patch/tvsettings_about): authority, method, the Bundle keys,
     row keys that start with lumen_, the screen named by its class;
  5. the list certificate is Lumen Installer's own, the catalog address is the one Lumen Installer reads;
  6. read only and data only: no command, no property or partition write, no reboot or recovery call, files written
     only into the app's own folder (the kept catalog), no model code, firmware version or official address written
     into the code (they come from the projector and the signed catalog);
  7. the TvSettings fix is in the signers of every image (sign_device for HB, RS30, Titan, the X50 base signer, the
     Play 6 signer, the Z9X recipe).
    python3 apps/core/lumen-about/test/check_repo.py GSI_ROOT"""
import glob
import os
import re
import sys

G = sys.argv[1]
sys.path.insert(0, os.path.join(G, "tools", "devices"))
from assemble_app import app_dir  # noqa: E402  apps/<app>, or its renamed folder (apps/app_dirs.tsv)
M = os.path.join(G, "apps/core/lumen-about")
S = os.path.join(M, "src/org/lumen/about")
bad = []


def fail(msg):
    bad.append(msg)
    print("FAIL " + msg)


def read(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


# 1. strings
STR = re.compile(r'<string name="([a-z0-9_]+)">(.*?)</string>', re.S)
PH = re.compile(r"%\d\$[sd]")
base = dict(STR.findall(read(os.path.join(M, "res/values/lumen_strings_about.xml"))))
files = sorted(glob.glob(os.path.join(M, "res/values*/lumen_strings_about.xml")))
if len(files) != 18:
    fail("strings: %d locale files, want 18" % len(files))
for f in files:
    loc = os.path.basename(os.path.dirname(f))
    s = dict(STR.findall(read(f)))
    if set(s) != set(base):
        fail("strings %s: keys differ: %s" % (loc, sorted(set(s) ^ set(base))))
    for k, v in s.items():
        if not k.startswith("lumen_about_"):
            fail("strings %s: key %s outside lumen_about_" % (loc, k))
        if k in base and sorted(PH.findall(v)) != sorted(PH.findall(base[k])):
            fail("strings %s: %s placeholders %s, base %s" % (loc, k, PH.findall(v), PH.findall(base[k])))
        if re.search("[;\u2014\u2013]", v):
            fail("strings %s: %s is not plain text: %r" % (loc, k, v))
ru = dict(STR.findall(read(os.path.join(M, "res/values-ru/lumen_strings_about.xml"))))
# names that stay the same in Russian: a format of one placeholder, the brands Android and Wi-Fi
KEEP = ("lumen_about_back_summary_file", "lumen_about_android", "lumen_about_wifi")
same = [k for k in base if k not in KEEP and ru.get(k) == base[k]]
if same:
    fail("strings ru: still English: %s" % same)
for k in ("lumen_about_back_summary_file",):
    if base[k].count("%1$s") != 1:
        fail("strings: %s needs exactly one %%1$s (AboutRows formats it)" % k)

# 2. recipes
conf = read(os.path.join(M, "module.conf"))
if not re.search(r"^depends=.*\blumen-qr\b", conf, re.M):
    fail("module.conf: lumen-about must depend on lumen-qr")
import assemble_app  # noqa: E402  (the recipes each model builds, its own or its family's: devices/README.md)
built = [(c, p) for c, a, p in assemble_app.all_recipes(G) if a.endswith("Projector")]
layers = sorted({p for _, p in built})
if len({c for c, _ in built}) < 8:
    fail("recipes: %d models build a projector app, want every model (8)" % len({c for c, _ in built}))
apps = set()
for p in layers:
    text = read(p)
    # a recipe's include lines bring the module list of the projector apps (apps/LumenProjector/app.modules)
    for inc in re.findall(r"^include\s+(\S+)\s*$", text, re.M):
        text += "\n" + read(os.path.join(G, inc))
    mods = re.findall(r"^module\s+(\S+)\s*$", text, re.M)
    app = re.search(r"^app\s+(\S+)\s*$", text, re.M)
    rel = os.path.relpath(p, G)
    if "lumen-about" not in mods or "lumen-qr" not in mods:
        fail("%s: lumen-qr and lumen-about missing" % rel)
    elif mods.index("lumen-qr") > mods.index("lumen-about"):
        fail("%s: lumen-qr must come before lumen-about" % rel)
    if app:
        apps.add(app.group(1))

# 3. manifests (an app without its own manifest file has the one its recipe assembles: the HB, core + patch)


def manifest_of(c, rec):
    """the manifest the recipe REC builds for model C: the app's own file, the one model data file the recipe takes
    (the Play 6), or the assembled one (the HB, core + patch)"""
    for line in open(os.path.join(G, rec) if not os.path.isabs(rec) else rec, encoding="utf-8"):
        w = line.split("#", 1)[0].split()
        if len(w) == 3 and w[0] == "file" and w[2] == "AndroidManifest.xml":
            return os.path.join(G, w[1])
    files, _st, _w, errs = assemble_app.assemble(G, rec, codename=c)
    if not errs and "AndroidManifest.xml" in files:
        return files["AndroidManifest.xml"]
    app = re.search(r"^app\s+(\S+)\s*$", read(rec if os.path.isabs(rec) else os.path.join(G, rec)), re.M)
    return os.path.join(G, app_dir(G, app.group(1)) if app else "", "AndroidManifest.xml")


def dropped(rec):
    """the recipe REC takes the Back to the XGIMI system screen out by its manifest patch"""
    for line in open(os.path.join(G, rec) if not os.path.isabs(rec) else rec, encoding="utf-8"):
        w = line.split("#", 1)[0].split()
        if len(w) == 2 and w[0] == "patch" and os.path.isfile(os.path.join(G, w[1])) and re.search(
                r'^-\s+android:name="org\.lumen\.about\.XgimiSystemActivity"', read(os.path.join(G, w[1])), re.M):
            return True
    return False


# one projector app (LumenProjector) is built from several recipes: check the manifest of EVERY recipe, not one per
# app name (after the merge of the five projector apps a set of names checked only the first family's manifest)
units = sorted({rec: c for c, rec in built}.items())
for rec, c in units:
    a = os.path.relpath(rec, G) if os.path.isabs(rec) else rec
    p = manifest_of(c, rec)
    if not os.path.isfile(p):
        fail("%s: no manifest" % a)
        continue
    m = read(p)
    prov = re.search(r'<provider\s[^>]*android:name="org\.lumen\.about\.AboutProvider"[^>]*>', m, re.S)
    if not prov or 'android:authorities="org.lumen.about"' not in prov.group(0) or \
            'android:exported="true"' not in prov.group(0):
        fail("%s: the exported provider org.lumen.about (AboutProvider) is missing" % a)
    act = re.search(r'<activity\s[^>]*android:name="org\.lumen\.about\.XgimiSystemActivity"[^>]*>', m, re.S)
    if not act and dropped(rec):
        pass   # a model with no XGIMI system to go back to (JMGO KD11CN): its recipe's manifest patch takes the screen out
    elif not act or 'android:exported="true"' not in act.group(0):
        fail("%s: the exported screen XgimiSystemActivity is missing" % a)
    if 'android:name="android.permission.INTERNET"' not in m:
        fail("%s: no internet permission (the catalog)" % a)
    if m.count('android:authorities="org.lumen.about"') != 1:
        fail("%s: org.lumen.about declared %d times" % (a, m.count('android:authorities="org.lumen.about"')))

# 4. contract with the TvSettings fix
fix = read(os.path.join(G, "tools/base_patch/tvsettings_about/AboutFragment.java"))
prov = read(os.path.join(S, "AboutProvider.java"))
want = {"AUTHORITY": "org.lumen.about", "METHOD_ROWS": "rows", "ROWS": "rows", "KEY": "key", "TITLE": "title",
        "SUMMARY": "summary", "SCREEN": "screen"}
for k, v in want.items():
    if not re.search(r'\b%s = "%s"' % (k, re.escape(v)), prov):
        fail("AboutProvider: %s must be \"%s\" (the TvSettings fix reads it)" % (k, v))
if 'LUMEN_ABOUT = "org.lumen.about"' not in fix or 'LUMEN_ROWS = "rows"' not in fix:
    fail("tvsettings_about: authority or method differs from AboutProvider")
for k in ("key", "title", "summary", "screen"):
    if 'r.getString("%s")' % k not in fix:
        fail("tvsettings_about: does not read the row's %s" % k)
cases = re.findall(r"case ([A-Z_]+): return R\.string\.([a-z_]+);", prov)
enum = re.findall(r"^\s*([A-Z_]+),?\s*$", re.sub(r"/\*.*?\*/|//[^\n]*", "", read(os.path.join(S, "RowText.java")),
                                                  flags=re.S), re.M)
if sorted(c for c, _ in cases) != sorted(set(enum)) or any(r != "lumen_about_" + c.lower() for c, r in cases):
    fail("AboutProvider.text: each RowText X must give R.string.lumen_about_x: %s" % cases)
if "XgimiSystemActivity.class.getName()" not in prov:
    fail("AboutProvider: the screen must be named by its class")
# the old screen is only the address: it asks this app's menu for its page (lumen-menu XgimiSystemPage) and closes
scr = read(os.path.join(S, "XgimiSystemActivity.java"))
menu = read(os.path.join(G, "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java"))
req = read(os.path.join(G, "apps/core/lumen-menu/src/org/lumen/menu/MenuRequest.java"))
if "setContentView" in scr or "TextView" in scr or 'PLACE = "settings.xgimi_system"' not in scr \
        or 'sendBroadcast(new Intent(SHOW_PANEL).setPackage(getPackageName()).putExtra("section", PLACE)' not in scr:
    fail("XgimiSystemActivity: must only redirect to the menu page settings.xgimi_system (no screen of its own)")
if 'XGIMI_SYSTEM = "settings.xgimi_system"' not in req \
        or "if (MenuRequest.XGIMI_SYSTEM.equals(section)) { showXgimiSystem(); return; }" not in menu:
    fail("lumen-menu: the place settings.xgimi_system does not open Back to the XGIMI system")
if "confirm(s(R.string.lumen_about_back), s(R.string.lumen_about_erases), s(R.string.lumen_continue)" not in menu:
    fail("lumen-menu: Back to the XGIMI system must ask the erase warning first")
for rec, c in units:
    a = os.path.relpath(rec, G) if os.path.isabs(rec) else rec
    m = read(manifest_of(c, rec))
    act = re.search(r'<activity\s[^>]*android:name="org\.lumen\.about\.XgimiSystemActivity"[^>]*>', m, re.S)
    if act and 'android:theme="@android:style/Theme.NoDisplay"' not in act.group(0):
        fail("%s: XgimiSystemActivity must have no window (Theme.NoDisplay)" % a)
rows = read(os.path.join(S, "AboutRows.java"))
keys = re.findall(r'KEY_[A-Z_]+ = "([a-z_]+)"', rows)
if len(keys) != 14 or len(set(keys)) != 14 or not all(k.startswith("lumen_") for k in keys):
    fail("AboutRows: fourteen row keys that start with lumen_ (the TvSettings fix drops others): %s" % keys)

# 4b. Lumen Installer shows the same rows: it takes the plain classes and the text files of this module in exactly the
# languages the app itself is in (one language per screen: a row text in a language the app lacks would mix), no copy
inst_layers = read(os.path.join(G, "apps/installer/app.layers"))
lst = "apps/installer/lumen-about.files"
if not re.search(r"^base\s+apps/core/lumen-about\s+%s\s*$" % re.escape(lst), inst_layers, re.M):
    fail("apps/installer/app.layers: no 'base apps/core/lumen-about %s' line" % lst)
else:
    listed = set(l.strip() for l in read(os.path.join(G, lst)).splitlines() if l.strip() and not l.startswith("#"))
    inst_res = os.path.join(G, "apps/installer/res")
    want_files = set("res/%s/lumen_strings_about.xml" % d for d in os.listdir(inst_res)
                     if d.startswith("values") and os.path.isfile(os.path.join(inst_res, d, "strings.xml")))
    for f in sorted(want_files - set(os.path.relpath(f, M) for f in files)):
        fail("Lumen Installer is in a language this module has no texts for: %s" % f)
    want_files |= set("src/org/lumen/about/%s.java" % c for c in
                      ("XgimiFacts", "LightEngine", "FirmwareParts", "AboutRow", "AboutRows", "RowText", "UsageHours"))
    if listed != want_files:
        fail("%s: lists %s, want %s" % (lst, sorted(listed ^ want_files), "the plain row classes and the text files of the app's languages"))
for c in glob.glob(os.path.join(G, "apps/installer/src/org/lumen/about/*.java")):
    fail("Lumen Installer keeps its own copy of %s" % os.path.basename(c))

# 4b. the About hours: every projector app's Application answers them through the one body UsageHours.read (the X50
# host from its Gmpf, the core App from its family: the Z9X / RS 20 / HB IGmpf2 client, NONE where the stock HAL has no
# counter: Play 6, JMGO)
HOURS = (
    ("apps/LumenProjector/core/src/org/lumen/projector/App.java",
     ("implements org.lumen.about.AboutHost", "return Family.usageHours(this);")),
    ("apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java",
     ("UsageHours.read(() -> hal().machineMinutes(), () -> hal().lightUsageInfo(),",)),
    ("vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/Family.java",
     ("UsageHours.read(g2::machineMinutes, g2::lightUsageInfo,", "HalController.get(app).client2()")),
    ("vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/Family.java",
     ("UsageHours.read(g2::machineMinutes, g2::lightUsageInfo,", "HalController.get(app).client2()")),
    ("vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/Family.java", ("UsageHours usageHours(Context app)",)),
    ("vendors/jmgo/hal/jmgo-hidl/src/org/lumen/projector/Family.java", ("UsageHours usageHours(Context app)",)),
)
for rel, needles in HOURS:
    p = os.path.join(G, rel)
    text = read(p) if os.path.isfile(p) else ""
    for n in needles:
        if n not in text:
            fail("%s: the About hours wiring lacks %r" % (rel, n))

# 5. certificate and address
cert = os.path.join(M, "assets/lumen_about/index.x509.pem")
inst = os.path.join(G, "apps/installer/assets/index/index.x509.pem")
if not os.path.isfile(cert) or read(cert) != read(inst):
    fail("assets/lumen_about/index.x509.pem must be Lumen Installer's list certificate")
if 'CERT_ASSET = "lumen_about/index.x509.pem"' not in read(os.path.join(S, "CatalogSource.java")):
    fail("CatalogSource: the certificate asset name changed")
# the catalog is read through CatalogHttp (the shared request: redirects by hand), with the app's rule on EVERY hop:
# https, and the switch "No contact with Lumen servers" (the host test runs CatalogHttp with its own rule)
catalog_src = read(os.path.join(S, "CatalogSource.java"))
if 'u -> "https".equals(u.getProtocol()) && org.lumen.privacy.NoContact.allows(c, u.toString())' not in catalog_src \
        or "CatalogHttp.get(address, max, " not in catalog_src:
    fail("CatalogSource must read through CatalogHttp with https and NoContact.allows on every hop")
if "ParallelDownload.request(" not in read(os.path.join(S, "CatalogHttp.java")):
    fail("CatalogHttp must go over ParallelDownload.request (no redirect of the JDK)")
if "lumen-download" not in read(os.path.join(M, "module.conf")):
    fail("module.conf: lumen-about depends on lumen-download (CatalogHttp)")
engine = read(os.path.join(G, "apps/installer/src/org/lumen/installer/core/Engine.java"))
addr = re.search(r'ADDRESS =\s*"([^"]+)"', read(os.path.join(S, "RestoreCatalog.java")))
if not addr or "/releases/download/index/catalog-v2.json" not in addr.group(1) or \
        "Project-Lumen-OS/lumen-installer" not in addr.group(1) or "catalog-v2.json" not in engine:
    fail("RestoreCatalog.ADDRESS must be Lumen Installer's catalog-v2.json on the release index")

# 6. read only, data only
FORBID = (
    (r"Runtime\.getRuntime\(\)|ProcessBuilder", "runs a command"),
    (r"SystemProperties\.set", "writes a property"),
    (r"/dev/block|/dev/|by-name", "touches a partition"),
    (r"RecoverySystem|PowerManager|\breboot\b|ACTION_REBOOT|installPackage", "reboots or installs"),
    (r"\bG0\d{3}\b|\bH0\d{3}\b", "names a model code in the code"),
    (r"\b[vV]?\d+\.\d+\.\d+\b", "names a firmware version in the code"),
    (r"XGIMI_[A-Z0-9][A-Z0-9_]*\.bin", "names a firmware file in the code"),
    (r"product-library\.static\.xgimi\.com/firmware/[A-Za-z]", "names an official address in the code"),
)
# the one table of model data is data: assets/lumen_about/dlp_parts.tsv, written from the registry's dlp_controller
# keys by tools/devices/dlp_parts.py (run.sh checks it equals the registry); no class names a model code
table = os.path.join(M, "assets/lumen_about/dlp_parts.tsv")
if not os.path.isfile(table) or not read(table).startswith("# Written by tools/devices/dlp_parts.py"):
    fail("assets/lumen_about/dlp_parts.tsv is not the table tools/devices/dlp_parts.py writes")
dlp_tool = read(os.path.join(G, "tools/devices/dlp_parts.py"))
if 'TABLE = "lumen_about/dlp_parts.tsv"' not in read(os.path.join(S, "DlpParts.java")) or \
        'TABLE = "apps/core/lumen-about/assets/lumen_about/dlp_parts.tsv"' not in dlp_tool:
    fail("DlpParts.TABLE must name the asset tools/devices/dlp_parts.py writes")
# the page's Android side, which no host test runs: the provider reads the table from the app's assets and hands it
# to the facts, which ask it with the unit's own model code
prov_code = re.sub(r"/\*.*?\*/|//[^\n]*", "", prov, flags=re.S)
if "UnitFacts.read(this::dlpImageLine, dlpParts())" not in prov_code or "getAssets().open(DlpParts.TABLE)" not in prov_code:
    fail("AboutProvider must hand the asset table DlpParts.TABLE to UnitFacts.read")
if "code -> DlpParts.of(dlpParts, code)" not in read(os.path.join(S, "UnitFacts.java")):
    fail("UnitFacts must ask the table with the unit's model code")
for p in sorted(glob.glob(os.path.join(S, "*.java"))):
    code = read(p)
    body = re.sub(r"/\*.*?\*/|//[^\n]*", "", code, flags=re.S)  # comments may name examples
    for rx, what in FORBID:
        if re.search(rx, body):
            fail("%s %s" % (os.path.basename(p), what))
    if os.path.basename(p) != "XgimiFacts.java" and re.search(r'"/[A-Za-z]', body):
        fail("%s names a path of the system (only XgimiFacts reads the stock config)" % os.path.basename(p))
    if re.search(r"FileOutputStream|Files\.write|\.delete\(\)|renameTo", body):
        if os.path.basename(p) != "CatalogSource.java" or "getFilesDir()" not in body:
            fail("%s writes a file outside the app's own folder" % os.path.basename(p))
prov_body = re.sub(r"/\*.*?\*/|//[^\n]*", "", prov, flags=re.S)
for meth, ret in (("insert", "null"), ("delete", "0"), ("update", "0"), ("query", "null")):
    m = re.search(r"public \w+ %s\([^)]*\) \{\s*return (\w+);\s*\}" % meth, prov_body)
    if not m or m.group(1) != ret:
        fail("AboutProvider.%s must do nothing (return %s)" % (meth, ret))

# 7. the TvSettings fix reaches every image
pt = read(os.path.join(G, "tools/base_patch/patches.tsv"))
tv = [r.split("\t") for r in pt.splitlines() if r and not r.startswith("#") and "/TvSettingsTwoPanel.apk\t" in r]
outs = {r[4] for r in tv if len(r) > 4}
chains = [r for r in tv if len(r) > 4 and r[3] not in outs]   # one chain per base TvSettings dex
about = [r for r in tv if r[1] == "tvsettings_about" and r[2] == "Lcom/android/tv/settings/about/AboutFragment;"]
if not about or len(about) < len(chains):
    fail("patches.tsv: %d TvSettings chain(s) but %d tvsettings_about row(s)" % (len(chains), len(about)))
for rel, needle in (("tools/devices/sign_device.py", "base_patch.patched_apk("),
                    ("devices/g0111/image/sign_x50_base.py", "resign_input"),
                    ("tools/sign/sign_play6.py", "base_patch.patched_apk("),
                    # the Z9X on the arm64 source base: sign_tar.py --base-signed applies the fixes to the base file
                    ("tools/sign/sign_tar.py", '"base_patch.py"), "apply"')):
    p = os.path.join(G, rel)
    if not os.path.isfile(p) or needle not in read(p):
        fail("%s: the TvSettings fixes are not signed in (%s)" % (rel, needle))

print("check_repo: %d layers, %d apps, %d string files, %d failed" % (len(layers), len(apps), len(files), len(bad)))
sys.exit(1 if bad else 0)
