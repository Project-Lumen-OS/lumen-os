#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# version_code_test.sh: every release image says its version code (ro.lumen.version_code in the product build.prop,
# the file init reads last). Lumen Core hands that code to the Store, which keeps every catalog build whose
# min_os_code is above it from the unit, and the updater compares it: an image that says 0 or nothing shows every
# module greyed or not at all, for good. Three parts:
#   op       the image check's version-code op (build-logic/image/verify.py) on scratch trees: the O1 code of the
#            release passes; 0, no line, another release's code, a later line that says 0 and a test version fail
#   recipes  every image check recipe (each verify.tsv of devices/ and vendors/) runs the op on the product
#            build.prop, so a family recipe cannot leave it out
#   plans    every release plan of every model (the models, release versions and variants tools/devices/test/
#            adb_release_guard.py walks): the prop edits it applies (props.py apply) give the product file the O1 code
#            of the version, a props.tsv recipe (props.py write) writes a ro.lumen.version_code line that is not 0;
#            mutants: each prop file those plans apply, its row set to 0 and taken out, turns exactly its plans red
#   bash tools/devices/test/version_code_test.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/version_code.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
python3 -B - "$G" "$W" <<'EOF'
import os, re, subprocess, sys
G, W = sys.argv[1], sys.argv[2]
sys.path.insert(0, os.path.join(G, "tools", "devices", "test"))
import adb_release_guard as arg
build, props, recipe = arg.load(G)
KEY = "ro.lumen.version_code"
PROD = "system/product/etc/build.prop"
bad = []


def ok(name, cond, detail=""):
    print(("ok   " if cond else "FAIL ") + name + ("" if cond else "  | " + str(detail)[-400:]))
    if not cond:
        bad.append(name)


# ---- op: verify.py version-code on scratch trees
rcp = os.path.join(W, "verify.tsv")
open(rcp, "w").write("*\tneed\tnew\tv\n*\tversion-code\t%s\t{v}\n" % PROD)


def verify(name, lines, v):
    new = os.path.join(W, name)
    os.makedirs(os.path.join(new, os.path.dirname(PROD)))
    open(os.path.join(new, PROD), "w").write("".join(l + "\n" for l in ["ro.lumen.device=test"] + lines))
    r = subprocess.run([sys.executable, "-I", os.path.join(G, "build-logic", "image", "verify.py"), rcp, "new=" + new,
                        "v=" + v], capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


for name, lines, v, want, text in (
        ("op_beta", [KEY + "=1001014"], "1.0.10-beta14", 0, "version code 1001014 = the O1 code of 1.0.10-beta14"),
        ("op_rc", [KEY + "=1001052"], "1.0.10-rc2", 0, "verify: OK"),
        ("op_release", [KEY + "=1001099"], "1.0.10", 0, "verify: OK"),
        ("op_zero", [KEY + "=0"], "1.0.10-beta14", 1, "ro.lumen.version_code='0', the release 1.0.10-beta14 needs its O1 code 1001014"),
        ("op_none", [], "1.0.10-beta14", 1, "ro.lumen.version_code=None"),
        ("op_other_release", [KEY + "=1001013"], "1.0.10-beta14", 1, "ro.lumen.version_code='1001013'"),
        ("op_last_line_wins", [KEY + "=1001014", KEY + "=0"], "1.0.10-beta14", 1, "ro.lumen.version_code='0'"),
        ("op_later_right_line", [KEY + "=0", KEY + "=1001014"], "1.0.10-beta14", 0, "verify: OK"),
        ("op_test_version", [KEY + "=0"], "t3", 1, "t3 is no release version")):
    rc, out = verify(name, lines, v)
    ok(name, rc == want and text in out, out)

# ---- recipes: every image check recipe runs the op on the product build.prop
files = subprocess.run(["git", "-C", G, "ls-files", "devices", "vendors"], capture_output=True, text=True,
                       check=True).stdout.split()
recipes = sorted(f for f in files if os.path.basename(f) == "verify.tsv")
ok("recipes_found", len(recipes) >= 5, recipes)
for f in recipes:
    rows = [l.rstrip("\n").split("\t") for l in open(os.path.join(G, f), encoding="utf-8")
            if l.strip() and not l.startswith("#")]
    hit = [r for r in rows if len(r) == 4 and r[1] == "version-code" and r[2] == PROD]
    ok("recipe " + f, len(hit) == 1, "no single row WHEN<TAB>version-code<TAB>%s<TAB>{version}" % PROD)


# ---- plans: what every release plan writes into the product file
def plan_code(files, v, steps):
    """(the product value of KEY the plan's prop steps leave or None, what wrote it, the props.py apply edits file)"""
    got, src, edits = None, "no props.py apply or write step", None
    for _, a in arg.prop_steps(steps):
        if a[1] == "apply":
            w, subs = props.split_subs(["apply"] + a[2:])
            subs.pop("MARK", None)
            edits = files.get(os.path.basename(w[1]))
            if not edits:
                return None, "prop edits %s are not staged" % w[1], None
            try:
                e = props.read_edits(edits, w[5], "202601010000", subs)
            except SystemExit:
                return None, "props.py cannot read %s for %s" % (os.path.basename(edits), w[5]), edits
            for op, k, val in e["product"]:
                if k == KEY:
                    got = None if op == "del" else val
            src = "props.py apply " + os.path.basename(edits)
        else:
            rp = files.get(os.path.basename(a[2]))
            if not rp:
                return None, "props recipe %s is not staged" % a[2], None
            for _, when, op, x in recipe.read_steps(rp):
                if op == "line" and x and x[0].startswith(KEY + "=") and recipe.holds(when, v.flags):
                    got = x[0].split("=", 1)[1]
            src, edits = "props.py write " + os.path.basename(rp), None
    return got, src, edits


def plans(root, override=None):
    """{(model, version, variant): (ok, note, the props.py apply edits file or None)} over every release plan"""
    out = {}
    models = sorted(c for c in os.listdir(os.path.join(root, "devices"))
                    if recipe.layered.exists(os.path.join(root, "devices", c, "build.conf")))
    for c in models:
        d = build.descriptor(root, c)
        files = arg.staged_paths(build, root, d)
        files.update(override or {})
        for kind, ver in arg.release_versions(d):
            planned = []
            for name, args in build.variants(d):
                try:
                    v, steps = build.plan_variant(d, ver, args, root)
                except recipe.RecipeError:
                    continue
                planned.append((name, v, arg.with_includes(recipe, files, steps, v.flags)))
            # the image pass of a two-pass recipe packs the tree its stage pass wrote the props into
            writes = any(arg.prop_steps(s) for _, _, s in planned)
            for name, v, steps in planned:
                if writes and not arg.prop_steps(steps):
                    continue
                got, src, edits = plan_code(files, v, steps)
                code = str(props.version_code(ver))
                # a props.tsv recipe writes {vcode}, its own words: its require row and its image check pin the value
                good = got not in (None, "", "0") if src.startswith("props.py write") else got == code
                out[(c, ver, name)] = (good, "%s: product %s=%s, %s needs %s" % (src, KEY, got, ver, code), edits)
    return out


real = plans(G)
ok("plans_found", len(real) >= 20, len(real))
for (c, ver, name), (good, note, _) in sorted(real.items()):
    ok("plan %s %s %s" % (c, ver, name), good, note)
    if good:
        print("     " + note)

# ---- mutants: each prop file the release plans apply, its row set to 0 and taken out: exactly its plans go red
ROW = "+%s=@VC@\n" % KEY
users = {}
for key, (_, _, edits) in real.items():
    if edits:
        users.setdefault(os.path.realpath(edits), set()).add(key)
ok("mutant_files", len(users) >= 5, sorted(users))
for edits, keys in sorted(users.items()):
    rel = os.path.relpath(edits, os.path.realpath(G))
    t = open(edits, encoding="utf-8").read()
    if t.count(ROW) != 1:
        ok("mutant " + rel, False, "%s says %r not exactly once (the O1 code of the release: @VC@)" % (rel, ROW))
        continue
    for what, new in (("0", "+%s=0\n" % KEY), ("no row", "")):
        m = os.path.join(W, "mutant", os.path.basename(edits))
        os.makedirs(os.path.dirname(m), exist_ok=True)
        open(m, "w", encoding="utf-8").write(t.replace(ROW, new))
        red = {k for k, (good, _, _) in plans(G, {os.path.basename(edits): m}).items() if not good}
        ok("mutant %s %s: %d plans red" % (rel, what, len(keys)), red == keys,
           "red %s, want %s" % (sorted(red), sorted(keys)))
print("version_code_test: %d failed" % len(bad))
sys.exit(1 if bad else 0)
EOF
