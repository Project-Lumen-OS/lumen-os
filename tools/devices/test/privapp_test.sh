#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# privapp_test.sh: the privapp allow-list rule of every image (tools/build/check_privapp.py, tools/build/build.py
# check). The JMGO KD11CN vendor sets ro.control_privapp_permissions=enforce: its 1.0.10-beta4 looped in system_server
# because LumenProjector had no allow-list and Lumen Home only the base's 1.0.9 one, and no build step looked.
#   1. every variant plan of every descriptor runs check_privapp.py's check on its tree, image or tar (build.py
#      has_privapp_check; a plan without it is refused), and every recipe that composes on a base with this tree's
#      priv-apps makes their list with check_privapp.py gen;
#   2. the check and gen on scratch trees and a tar: binary manifests from privapp/*.xml: the
#      privileged flag and signatureOrSystem count, signature and normal do not, uses-permission-sdk-23 counts, a list
#      counts only in its own partition (etc/permissions and etc/sysconfig), deny-permission counts and gen keeps it,
#      gen lists only the stage's apps, refuses one outside the system partition and a stage with none of them;
#   3. mutants of check_privapp.py and of the build.py rule: each must turn part 2 (or the rule case) red.
#   bash tools/devices/test/privapp_test.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/privapp_test.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
python3 -B - "$G" "$W" <<'EOF'
import importlib.util, io, os, shutil, subprocess, sys, tarfile, zipfile
G, W = sys.argv[1], sys.argv[2]
FIX = os.path.join(G, "tools", "devices", "test", "privapp")
TOOL = os.path.join(G, "tools", "build", "check_privapp.py")
sys.path[:0] = [os.path.join(G, "tools", "build")]
import build
bad = []
# The export installs the public workflow instead of the private suite runner. Missing inputs
# must never switch a source checkout to the export contract.
PUBLIC = (os.path.isfile(os.path.join(G, ".github", "workflows", "host-tests.yml")) and
          not os.path.isfile(os.path.join(G, "tools", "arch", "suites.sh")))


def ok(name, cond, detail=""):
    print(("ok   " if cond else "FAIL ") + name + ("" if cond else "  | " + str(detail)[-500:]))
    if not cond:
        bad.append(name)


# ---- 1. the rule over every descriptor (red on the main of 2026-12-08: the recipes of the MT9681 family with the
# KD11CN, of RS 20, of the RS30 lines and of the Z9X, and the HB t1 variants ran no check)
devs = sorted(c for c in os.listdir(os.path.join(G, "devices"))
              if build.recipe.layered.exists(os.path.join(G, "devices", c, "build.conf")))
ok("every_family_has_a_descriptor", {"g0082", "g0130", "g0058", "g0111", "g0100", "g0155", "g0087", "kd11cn"} <= set(devs), devs)
for c in devs:
    d = build.descriptor(G, c)
    ok("stages_check_privapp_%s" % c, any(f.endswith("/check_privapp.py") for f in build.stage_files(G, d)))
    plans = 0
    for name, args in build.variants(d):
        for s in d.raw.get("samples", "").split():
            try:
                v, steps = build.plan_variant(d, s, args, G)
            except build.RecipeError:
                continue
            plans += 1
            ok("checks_privapp_%s_%s_%s" % (c, name, s), build.has_privapp_check(steps))
            stripped = [st for st in steps if st[2][:1] != ["check_privapp.py"]]
            ok("refused_without_check_%s_%s_%s" % (c, name, s), not build.has_privapp_check(stripped))
            # a plan that places an app of the stage into a priv-app folder over a base makes the list of the stage's
            # apps (the recipes that install or tar_add them place their apps' own list files)
            if any(op == "place" and len(a) > 1 and "/priv-app/" in a[1] and "stage/" in a[0] for _, op, a in steps):
                ok("gen_%s_%s_%s" % (c, name, s), any(op == "run" and a[:2] == ["check_privapp.py", "gen"]
                                                      for _, op, a in steps))
    ok("planned_%s" % c, plans > 0)

# ---- 1b. a recipe that lists its priv-apps by hand (no gen step: the HB line) has an entry for every priv-app of this
# tree that asks for READ_PRIVILEGED_PHONE_STATE (signature|privileged: the statistics unit reads the serial).
# The HB projector uses the system uid and its manifest patch removes the request. Check unpatched manifests here.
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import xml.etree.ElementTree as ET
import assemble_app
SERIAL = "android.permission.READ_PRIVILEGED_PHONE_STATE"
A_NAME = "{http://schemas.android.com/apk/res/android}name"
seen = set()
for c in devs:
    d = build.descriptor(G, c)
    overlay = {os.path.basename(p): p.replace("{codename}", c) for p in d.raw.get("overlays", "").split()}
    for name, args in build.variants(d):
        for s in d.raw.get("samples", "").split():
            try:
                v, steps = build.plan_variant(d, s, args, G)
            except build.RecipeError:
                continue
            if any(op == "run" and a[:2] == ["check_privapp.py", "gen"] for _, op, a in steps):
                continue
            entries = {}      # package -> permissions of the lists this plan installs
            for _, op, a in steps:
                if op == "install" and len(a) == 3 and "/etc/permissions/" in a[2] and a[1] in overlay:
                    for pp in ET.parse(os.path.join(G, overlay[a[1]])).getroot().iter("privapp-permissions"):
                        entries.setdefault(pp.get("package"), set()).update(p.get("name") for p in pp)
            for _, op, a in steps:
                if not (op == "install" and len(a) == 3 and "/priv-app/" in a[2] and a[1].startswith("signed_stage/apps/")):
                    continue
                app = os.path.basename(a[1])[:-len(".apk")]
                rec = assemble_app.find_recipe(G, c, app)
                m = assemble_app.manifest_path(G, c, app)
                if not rec or not m or assemble_app.parse(G, rec, c, strict=False)["patches"]:
                    continue
                root = ET.parse(os.path.join(G, m)).getroot()
                if SERIAL in {e.get(A_NAME) for e in root.iter("uses-permission")}:
                    seen.add((c, app))
                    ok("hand_list_%s_%s_%s_%s" % (c, name, s, app), SERIAL in entries.get(root.get("package"), set()),
                       "%s (%s) asks for %s: no privapp-permissions entry in the lists the plan installs" % (
                           app, root.get("package"), SERIAL))
ok("hand_list_reads_the_installer_of_g0130", ("g0130", "LumenDsuInstall") in seen, sorted(seen))


def rule_cases(mod):
    gen_only = [(1, "run", ["check_privapp.py", "gen", "{sys}", "{in}/stage", "x.xml"])]
    return [n for n, cond in (
        ("rule_gen_alone_is_no_check", not mod.has_privapp_check(gen_only)),
        ("rule_tree_check", mod.has_privapp_check([(1, "run_root", ["check_privapp.py", "/s/system", ">l"])])),
        ("rule_tar_check", mod.has_privapp_check([(1, "run", ["check_privapp.py", "--tar", "/t.tar"])])),
        ("rule_other_tool", not mod.has_privapp_check([(1, "run", ["first_start.py", "check", "/s"])])),
        ("rule_no_place_op", not mod.has_privapp_check([(1, "place", ["check_privapp.py", "/x"])]))) if not cond]


f = rule_cases(build)
ok("rule_cases", not f, f)


# ---- 2. the check and gen
# Build binary XML in memory from the four small manifests. The exported tests need neither
# aapt2 nor a precompiled APK. Compare the same fields against aapt2 in the source checkout.
sys.path[:0] = [os.path.join(G, "tools", "base_patch"), os.path.join(G, "tools", "lumen")]
import axml
import apkinfo
import struct


def binary_manifest(path):
    levels = {"normal": 0, "signature": 2, "signatureOrSystem": 3,
              "signature|privileged": 18, "signature|privileged|development": 50}
    strings = []

    def index(s):
        if s not in strings:
            strings.append(s)
        return strings.index(s)

    def element(node):
        tag = index(node.tag)
        attrs = bytearray()
        for key, value in node.items():
            ns = index(axml.ANDROID_NS) if key.startswith("{" + axml.ANDROID_NS + "}") else axml.NONE
            name = key.split("}")[-1]
            if name == "protectionLevel":
                raw, kind, data = axml.NONE, 0x11, levels[value]  # TYPE_INT_HEX
            else:
                raw, kind, data = index(value), axml.T_STRING, index(value)
            attrs += struct.pack("<IIIHBBI", ns, index(name), raw, 8, 0, kind, data)
        start = struct.pack("<HHIII", axml.XML_START_EL, 16, 36 + len(attrs), 1, axml.NONE)
        start += struct.pack("<IIHHHHHH", axml.NONE, tag, 20, 20, len(node.attrib), 0, 0, 0)
        end = struct.pack("<HHIIIII", axml.XML_END_EL, 16, 24, 1, axml.NONE, axml.NONE, tag)
        return start + attrs + b"".join(element(child) for child in node) + end

    nodes = element(ET.parse(path).getroot())
    body = axml._write_pool(strings, 0) + nodes
    return struct.pack("<HHI", axml.RES_XML, 8, 8 + len(body)) + body


def fields(data):
    return [(depth, tag, {k: v for k, v in attrs.items() if k in ("package", "name", "protectionLevel")})
            for depth, tag, attrs in apkinfo.parse_axml(data)]


manifests = {}
for name in ("framework", "app", "base", "product"):
    data = binary_manifest(os.path.join(FIX, name + ".xml"))
    if not PUBLIC:
        with open(os.path.join(FIX, name + ".bin"), "rb") as f:
            linked = f.read()
        ok("manifest_matches_aapt2_" + name, fields(data) == fields(linked))
        data = linked
    manifests[name] = data


def apk(path, name, extra=b""):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with zipfile.ZipFile(path, "w") as z:      # fixed times: the same APK has the same bytes in every tree
        z.writestr(zipfile.ZipInfo("AndroidManifest.xml", (2009, 1, 1, 0, 0, 0)), manifests[name])
        z.writestr(zipfile.ZipInfo("classes.dex", (2009, 1, 1, 0, 0, 0)), b"dex\n" + extra)


def lists(path, rows):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    body = "".join('  <privapp-permissions package="%s">\n%s  </privapp-permissions>\n' % (
        pkg, "".join('    <%s name="%s"/>\n' % (tag, p) for tag, p in perms)) for pkg, perms in rows)
    open(path, "w").write("<?xml version='1.0' encoding='utf-8'?>\n<permissions>\n%s</permissions>\n" % body)


def tree(name, perm=None, sysconfig=None, product=None):
    s = os.path.join(W, name, "system")
    shutil.rmtree(os.path.join(W, name), ignore_errors=True)
    apk(os.path.join(s, "framework", "framework-res.apk"), "framework")
    apk(os.path.join(s, "priv-app", "App", "App.apk"), "app")
    apk(os.path.join(s, "priv-app", "Base", "Base.apk"), "base")
    apk(os.path.join(s, "product", "priv-app", "P", "P.apk"), "product")
    apk(os.path.join(s, "app", "Plain", "Plain.apk"), "app", b"plain")      # not a priv-app: no list needed
    os.makedirs(os.path.join(s, "priv-app", "App", "lib"))
    open(os.path.join(s, "priv-app", "App", "lib", "junk.apk"), "w").write("not a zip")   # below the app folder
    for rel, rows in (("etc/permissions/a.xml", perm), ("etc/sysconfig/b.xml", sysconfig),
                      ("product/etc/permissions/p.xml", product)):
        if rows is not None:
            lists(os.path.join(s, rel), rows)
    return s


def tar_of(s):
    t = s + ".tar"
    v = os.path.join(os.path.dirname(s), "vendor_app.apk")
    apk(v, "app", b"vendor")
    with tarfile.open(t, "w") as z:
        z.add(s, arcname="system")
        z.add(v, arcname="vendor/priv-app/V/V.apk")      # outside system/: not this check's
    return t


def run(tool, *a):
    r = subprocess.run([sys.executable, "-B", tool] + list(a), capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def errs(out):
    return sorted(l.split("ERROR ", 1)[1] for l in out.splitlines() if " ERROR " in l)


GOOD_SYS = [("org.test.app", [("permission", "test.PRIV"), ("deny-permission", "test.SOS")])]
GOOD_CFG = [("org.test.base", [("permission", "test.PRIV_DEV")])]
GOOD_PROD = [("org.test.product", [("permission", "test.PRIV")])]
WANT_RED = [
    "priv-app/App/App.apk (org.test.app, system partition): 2 privileged permission(s) in no system privapp-permissions "
    "entry: test.PRIV, test.SOS",
    "priv-app/Base/Base.apk (org.test.base, system partition): 1 privileged permission(s) in no system "
    "privapp-permissions entry: test.PRIV_DEV",
    "product/priv-app/P/P.apk (org.test.product, product partition): 1 privileged permission(s) in no product "
    "privapp-permissions entry: test.PRIV"]
GEN_WANT = ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Lumen OS: /system/etc/permissions/privapp-permissions-lumen.xml (0644, root:root, system_file), made\n'
            '     by tools/build/check_privapp.py gen: every privileged permission (framework-res) that the manifest of\n'
            '     this tree\'s own app in /system/priv-app requests. The image build writes it: do not edit. -->\n'
            '<permissions>\n'
            '    <privapp-permissions package="org.test.app">\n'
            '        <permission name="test.PRIV"/>\n'
            '        <permission name="test.SOS"/>\n'
            '    </privapp-permissions>\n'
            '</permissions>\n')


def cases(tool):
    fails = []

    def want(name, cond):
        if not cond:
            fails.append(name)
    s = tree("red")
    rc, out = run(tool, s)
    want("red_rc", rc == 1)
    want("red_rows", errs(out) == WANT_RED)
    rc, out = run(tool, "--tar", tar_of(s))
    want("red_tar", rc == 1 and errs(out) == WANT_RED)
    s = tree("green", GOOD_SYS, GOOD_CFG, GOOD_PROD)
    rc, out = run(tool, s)
    want("green", rc == 0 and "check_privapp: OK" in out and "3 priv-app(s) checked" in out)
    rc, out = run(tool, "--tar", tar_of(s))
    want("green_tar", rc == 0 and "check_privapp: OK" in out)
    s = tree("part", GOOD_SYS + GOOD_PROD, GOOD_CFG, None)
    rc, out = run(tool, s)
    want("partition", rc == 1 and errs(out) == WANT_RED[2:])
    s = tree("nodeny", [("org.test.app", [("permission", "test.PRIV")])], GOOD_CFG, GOOD_PROD)
    rc, out = run(tool, s)
    want("deny_absent_is_missing", rc == 1 and errs(out) == [
        "priv-app/App/App.apk (org.test.app, system partition): 1 privileged permission(s) in no system "
        "privapp-permissions entry: test.SOS"])
    # gen: the stage holds App's bytes and an APK that is in no priv-app folder
    st = os.path.join(W, "stage")
    shutil.rmtree(st, ignore_errors=True)
    os.makedirs(st)
    s = tree("gen", None, GOOD_CFG, GOOD_PROD)
    shutil.copy(os.path.join(s, "priv-app", "App", "App.apk"), os.path.join(st, "App.apk"))
    apk(os.path.join(s, "priv-app", "Quiet", "Quiet.apk"), "framework")    # a stage app with no privileged request
    shutil.copy(os.path.join(s, "priv-app", "Quiet", "Quiet.apk"), os.path.join(st, "Quiet.apk"))
    apk(os.path.join(st, "Other.apk"), "base", b"other")
    out_xml = os.path.join(W, "gen.xml")
    rc, out = run(tool, "gen", s, st, out_xml)
    text = open(out_xml).read() if os.path.isfile(out_xml) else ""
    want("gen_rc", rc == 0)
    want("gen_text", text == GEN_WANT)
    if text:
        os.makedirs(os.path.join(s, "etc", "permissions"), exist_ok=True)
        shutil.copy(out_xml, os.path.join(s, "etc", "permissions", "privapp-permissions-lumen.xml"))
    rc, out = run(tool, s)
    want("gen_then_green", rc == 0 and "check_privapp: OK" in out)
    s = tree("gendeny", [("org.test.app", [("deny-permission", "test.SOS")])], GOOD_CFG, GOOD_PROD)
    os.remove(out_xml)
    rc, out = run(tool, "gen", s, st, out_xml)
    want("gen_keeps_deny", rc == 0 and os.path.isfile(out_xml) and "test.SOS" not in open(out_xml).read()
         and "test.PRIV" in open(out_xml).read())
    s = tree("genprod", None, GOOD_CFG, None)
    shutil.copy(os.path.join(s, "product", "priv-app", "P", "P.apk"), os.path.join(st, "P.apk"))
    rc, out = run(tool, "gen", s, st, out_xml)
    want("gen_refuses_product", rc == 1 and "org.test.product" in out and "product partition" in out)
    os.remove(os.path.join(st, "P.apk"))
    os.remove(os.path.join(st, "App.apk"))
    rc, out = run(tool, "gen", s, st, out_xml)
    want("gen_refuses_no_stage_app", rc == 1 and "no priv-app of the tree is an APK of" in out)
    rc, out = run(tool, os.path.join(W, "nothing"))
    want("usage", rc == 2)
    return fails


f = cases(TOOL)
ok("check_and_gen_cases", not f, f)

# ---- 3. mutants: each must turn a case red
MUT = [
    ("privileged_flag_ignored", "lvl & FLAG_PRIVILEGED or ", ""),
    ("signature_or_system_ignored", " or lvl & 0xf == SIGNATURE_OR_SYSTEM", ""),
    ("partitions_mixed", 'allow[part].get(pkg, {})', 'allow["system"].get(pkg, {})'),
    ("sdk23_ignored", '("uses-permission", "uses-permission-sdk-23")', '("uses-permission",)'),
    ("deny_not_counted", "if p.tag in LIST_TAGS and", 'if p.tag == "permission" and'),
    ("sysconfig_not_read", 'for sub in ("sysconfig", "permissions"):', 'for sub in ("permissions",):'),
    ("every_request_counted", "p for p in want & priv if", "p for p in want if"),
    ("gen_not_only_the_stage", "hexdigest() not in own:", "hexdigest() in set():"),
    ("gen_overrules_deny", "update((want & priv) - denied)", "update(want & priv)"),
    ("gen_any_partition", 'if part != "system":', "if False:"),
    ("gen_empty_entries", "if (want & priv) - denied:", "if True:"),
    ("gen_empty_stage_ok", "if not found and not errors:", "if False:"),
    ("tar_glob_crosses_folders", '"[^/]*" if c == "*"', '".*" if c == "*"'),
    ("tar_other_root", 'n.startswith("system/")', 'n.startswith("")'),
]
src = open(TOOL).read()
for name, old, new in MUT:
    if src.count(old) != 1:
        ok("mutant_%s_applies" % name, False, "%d matches of %r" % (src.count(old), old))
        continue
    d = os.path.join(W, "mut_" + name)
    os.makedirs(d)
    shutil.copy(os.path.join(G, "tools", "lumen", "apkinfo.py"), d)
    open(os.path.join(d, "check_privapp.py"), "w").write(src.replace(old, new))
    f = cases(os.path.join(d, "check_privapp.py"))
    ok("mutant_%s_killed" % name, bool(f), "no case went red")
bsrc = open(os.path.join(G, "tools", "build", "build.py")).read()
for name, old, new in (("rule_gen_counts", ' and a[1:2] != ["gen"]', ""),
                       ("rule_any_op", 'op in ("run", "run_root") and a[:1] == ["check_privapp.py"]',
                        'a[:1] == ["check_privapp.py"]')):
    if bsrc.count(old) != 1:
        ok("mutant_%s_applies" % name, False, "%d matches" % bsrc.count(old))
        continue
    d = os.path.join(W, "bmut_" + name)
    shutil.copytree(os.path.join(G, "tools", "build"), d, ignore=shutil.ignore_patterns("__pycache__"))
    open(os.path.join(d, "build.py"), "w").write(bsrc.replace(old, new))
    spec = importlib.util.spec_from_file_location("build_" + name, os.path.join(d, "build.py"))
    m = importlib.util.module_from_spec(spec)
    sys.path.insert(0, d)
    spec.loader.exec_module(m)
    sys.path.remove(d)
    ok("mutant_%s_killed" % name, bool(rule_cases(m)), "no rule case went red")
print("privapp_test: %d failed" % len(bad))
sys.exit(1 if bad else 0)
EOF
