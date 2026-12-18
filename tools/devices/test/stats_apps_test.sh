#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# stats_apps_test.sh: every image carries exactly its statistics consent app list (ro.lumen.stats.apps, read by
# apps/core/lumen-privacy StatisticsConsent), derived from what its plan installs, and tools/build/build.py check
# (imageCheck in every app) refuses any other value:
#   1. every variant plan of every descriptor: the list it writes (props.py apply/check STATSAPPS=, props.py write
#      stats_apps=; an --image-only plan: the value its stage plan writes) is exactly the consent apps the plan
#      installs, found here on their own (the APKs the plan's steps put under system/app or system/priv-app whose
#      recipe takes a module with consent=statistics, by their manifest's package), and build.py check finds no
#      problem; the known images (kd11cn and g0058 without the updater, g0111 with and without it, g0130 OTA test,
#      the g0082 self-build) give the lists they ship;
#   2. rule "listed = installed": each plan with one package added to or taken from its written list is refused;
#   3. rule "the self-build's product tail": the self-build without the tar_resub that writes the tail, without the
#      join's text part, without the spec row, or with another row naming the key is refused;
#   4. rule "one row, no override", with the real build.py check of one descriptor (check_device) on a tree of links
#      whose files are copies: green as in the tree; red with a second row in the list file (an invalid one after the
#      valid one), a hand-written value in it, a row of the key in another prop file of the descriptor or in a part of
#      the self-build's product tail, the self-build's tail write removed, the recipe's props.py apply step removed, or
#      a hand-written STATSAPPS= word;
#   5. the finished artefact (tools/build/engine.py stats_check, run by op_tar_patch on the patched tar and by op_pack
#      on the tree or tar it packs): the self-build's tail made by its own ops (join, tar_resub, tar_patch) passes with
#      the one line and stops with a second text part in the same join, a malformed or other value, no line, or an
#      unknown derived list; a tree stops the pack with two lines in one file or in two prop files, a spaced line or
#      none, and passes with the one line (an empty list for an image without consent apps too).
# Mutants of the three rules and of the consent declaration: tools/devices/test/stats_apps_mutate.py.
#   bash tools/devices/test/stats_apps_test.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/stats_apps_test.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
python3 -B - "$G" "$W" <<'EOF'
import functools, os, re, shutil, subprocess, sys
G, W = sys.argv[1], sys.argv[2]
sys.path[:0] = [os.path.join(G, "tools", "build"), os.path.join(G, "tools", "devices")]
import build, recipe, assemble_app
bad = []


def ok(name, cond, detail=""):
    if not cond:
        print("FAIL " + name + "  | " + str(detail)[-500:])
        bad.append(name)
    return cond


# ---- what a plan installs and which of it takes part, found here on their own
APK = re.compile(r"(?:^|/)system/(?:priv-)?app/([^/]+)/\1\.apk$")
PLACING = {"install", "place", "tar_add", "tar_replace", "copy"}


@functools.lru_cache(maxsize=None)
def consent_of(c, app):
    """the package of the device's app when a module its recipe takes says consent=statistics, else None"""
    r = subprocess.run([sys.executable, "-B", os.path.join(G, "tools/devices/assemble_app.py"), "--root", G,
                        "--device", c, "--app", app, "--modules"], capture_output=True, text=True)
    mods = r.stdout.split() if r.returncode == 0 else []
    if not any(re.search(r"(?m)^consent=statistics$", open(os.path.join(G, m, "module.conf")).read()) for m in mods):
        return None
    m = assemble_app.manifest_path(G, c, app)
    return re.search(r'<manifest\b[^>]*?\bpackage="([^"]+)"', open(os.path.join(G, m)).read(), re.S).group(1)


def installed_consent(c, d, v, steps):
    names = {os.path.basename(f): f for f in build.stage_files(G, d)}
    apks = set()
    for _, op, a in build.plan_steps(G, names, v, steps):
        if op in PLACING:
            apks |= {m.group(1) for m in map(APK.search, a) if m}
    return ",".join(sorted({p for p in (consent_of(c, x) for x in apks) if p}))


def written(steps):
    """the list words of the plan's prop steps"""
    out = []
    for _, op, a in steps:
        if op in ("run", "run_root") and a[:1] == ["props.py"] and a[1:2] in (["apply"], ["check"], ["write"]):
            out += [x.split("=", 1)[1] for x in a if x.startswith(("STATSAPPS=", "stats_apps="))]
    return out


def swap(steps, f):
    return [(n, op, [("%s=%s" % (x.split("=", 1)[0], f(x.split("=", 1)[1])) if x.startswith(("STATSAPPS=", "stats_apps="))
                      else x) for x in a]) for n, op, a in steps]


# ---- 1, 2: every plan
devices = build.registry(G).load(G)
plans, lists, no_updater, refused = 0, {}, 0, 0
for c in sorted(devices):
    if not recipe.layered.exists(os.path.join(G, "devices", c, "build.conf")):
        continue
    d = build.descriptor(G, c)
    opts = d.options()
    for vname, args in build.variants(d):
        for s in d.raw.get("samples", "").split():
            try:
                v, steps = build.plan_variant(d, s, args, G)
            except build.RecipeError:
                continue
            plans += 1
            what = "%s %s %s" % (c, vname, s)
            packs = build.packs_only(d, args)
            p = build.stats_apps_problems(G, d, v, steps, packs)
            ok(what + ": build.py check finds no problem", p == [], p)
            if packs:
                stage = [a for a in args if opts.get(a) != "image"] + [o for o, x in opts.items() if x == "stage" and o not in args]
                sv, ssteps = build.plan_variant(d, s, stage, G)
                listed, want = v.vals["stats_apps"], installed_consent(c, d, sv, ssteps)
                ok(what + ": packs its stage plan's list", written(ssteps) and set(written(ssteps)) == {listed}, (written(ssteps), listed))
            else:
                w = written(steps)
                ok(what + ": writes one list", len(set(w)) == 1, w)
                listed, want = (w or ["<none>"])[0], installed_consent(c, d, v, steps)
                # rule 2: a package more, a package less
                p = build.stats_apps_problems(G, d, v, swap(steps, lambda x: x + ",org.lumen.store" if x else "org.lumen.store"))
                r = ok(what + ": a listed package the plan does not install is refused",
                       any("org.lumen.store, which the plan does not install" in x for x in p), p)
                if want:
                    first = want.split(",")[0]
                    p = build.stats_apps_problems(G, d, v, swap(steps, lambda x: ",".join(y for y in x.split(",") if y != first)))
                    r = ok(what + ": an installed consent app left out is refused",
                           any("does not list %s" % first in x for x in p), p) and r
                refused += r
            ok(what + ": the list is the consent apps the plan installs", listed == want, (listed, want))
            lists.setdefault(c, set()).add(listed)
            no_updater += bool(want) and "org.lumen.updater" not in want.split(",")
    st = build.self_steps(d)
    if st:
        lists.setdefault(c + " self", set()).add(build.self_stats_apps_of(G, d))
ok("plans checked", plans >= 100 and refused >= plans // 2, "%d plans, %d refused both ways" % (plans, refused))
own = consent_of("g0111", "LumenProjector")   # the g0111 family's own projector package (its manifest)
ok("the g0111 projector app has its own package", own and own != "org.lumen.projector", own)
for key, want in (("kd11cn", {"org.lumen.projector"}), ("g0058", {"org.lumen.projector"}),
                  ("g0111", {"org.lumen.updater," + str(own), str(own)}),
                  ("g0082 self", {"org.lumen.projector,org.lumen.updater"})):
    ok("the lists of %s" % key, lists.get(key) == want, lists.get(key))
ok("HB OTA test lists the updater", "org.lumen.projector,org.lumen.updater" in lists.get("g0130", set()), lists.get("g0130"))
ok("plans without the updater list none", no_updater >= 20, no_updater)
print("ok   %d variant plans write exactly the consent apps they install (%d without the updater); %d refused with a "
      "package added and one left out" % (plans, no_updater, refused))

# ---- 3: the self-build's product tail
d = build.descriptor(G, "g0082")
st = build.self_steps(d)
rows = list(recipe.read_steps(os.path.join(G, st)))
ok(st + ": writes the list", build.self_stats_apps_problems(G, rows) == [], build.self_stats_apps_problems(G, rows))
tail = next(a[0] for _, _, op, a in rows if op == "join" and "text:ro.lumen.stats.apps={stats_apps}" in a)
for name, gone, why in (
        ("the tail write", lambda r: r[2] == "tar_resub" and "@file(%s)" % tail in "\t".join(r[3]), "never reaches the image"),
        ("the join's text part", lambda r: r[2] == "join" and r[3][:1] == [tail], "join rows take"),
        ("the spec row", lambda r: r[2] == "spec" and r[3][2:3] == ["ro.lumen.stats.apps={stats_apps}"], "no spec")):
    left = [r for r in rows if not gone(r)]
    p = build.self_stats_apps_problems(G, left)
    ok(st + ": refused without " + name, len(left) == len(rows) - 1 and any(why in x for x in p), p)
extra = rows + [(9999, "!members", "line", ["{t}/ota_props.txt", "ro.lumen.stats.apps=org.lumen.projector"])]
p = build.self_stats_apps_problems(G, extra)
ok(st + ": refused with another row of the key", any("outside the product tail" in x for x in p), p)

# ---- 4: build.py check of g0082 on a tree of links, the files copies
cp = os.path.join(W, "tree")
SELF, RECIPE, LIST = "devices/g0082/image/selfbuild.tsv", "devices/g0082/image/steps.tsv", \
    "apps/core/lumen-privacy/image/stats_apps_prop.txt"
PROPF, TAILF = "devices/g0082/image/z9x_prop.txt", "devices/g0082/image/product_prop_v1.txt"
COPIES = {SELF, RECIPE, LIST, PROPF, TAILF}


def linked(rel):
    os.makedirs(os.path.join(cp, rel), exist_ok=True)
    for n in os.listdir(os.path.join(G, rel)):
        r = os.path.join(rel, n) if rel else n
        if r in COPIES:
            shutil.copy2(os.path.join(G, r), os.path.join(cp, r))
        elif any(x.startswith(r + "/") for x in COPIES):
            linked(r)
        elif n != ".git":
            os.symlink(os.path.join(G, r), os.path.join(cp, r))


linked("")
orig = {f: open(os.path.join(G, f), encoding="utf-8").read() for f in COPIES}


def check(f=None, old=None, new=None):
    for x in COPIES:
        open(os.path.join(cp, x), "w", encoding="utf-8").write(orig[x])
    if f:
        if old is None:
            text = orig[f] + new
        elif not ok("anchor %r once in %s" % (old.strip()[:60], f), orig[f].count(old) == 1, orig[f].count(old)):
            return -1, ""
        else:
            text = orig[f].replace(old, new, 1)
        open(os.path.join(cp, f), "w", encoding="utf-8").write(text)
    code = ("import sys; root = sys.argv[1]; sys.path.insert(0, root + '/tools/build'); import build\n"
            "errs = []\nbuild.check_device(root, 'g0082', build.registry(root).load(root)['g0082'], errs)\n"
            "print('\\n'.join('ERROR ' + e for e in errs)); sys.exit(1 if errs else 0)")
    r = subprocess.run([sys.executable, "-B", "-c", code, cp], capture_output=True, text=True, cwd=cp)
    return r.returncode, r.stdout + r.stderr


def red(name, why, *edit):
    rc, out = check(*edit)
    ok("build.py check refuses " + name, rc == 1 and why in out, out)


rc, out = check()
ok("build.py check g0082 on the copy: green as in the tree", rc == 0, out)
ROW = "+ro.lumen.stats.apps=@STATSAPPS@"
red("an invalid row after the valid one", "not exactly the one", LIST, None, "+ro.lumen.stats.apps=!invalid!\n")
red("a valid-looking second row", "not exactly the one", LIST, None, "+ro.lumen.stats.apps=org.lumen.projector\n")
red("a hand-written value in the list file", "not exactly the one", LIST, ROW, "+ro.lumen.stats.apps=org.lumen.projector")
red("a row of the key in another prop file", "only apps/core/lumen-privacy/image/stats_apps_prop.txt sets it", PROPF, None,
    "+ro.lumen.stats.apps=org.lumen.projector\n")
red("a row of the key in a part of the self-build's product tail", "a part of the product tail", TAILF, None,
    "ro.lumen.stats.apps=org.lumen.projector\n")
tail_row = next(l for l in orig[SELF].splitlines(True) if "\ttar_resub\tsystem/product/etc/build.prop\t" in l
                and "@file(%s)" % tail in l)
red("the self-build without its product tail write", "never reaches the image", SELF, tail_row, "")
apply_row = next(l for l in orig[RECIPE].splitlines(True) if "\tprops.py\tapply\t" in l)
red("the recipe without its props.py apply step", "no step writes", RECIPE, apply_row, "")
red("a hand-written STATSAPPS= word", "does not list org.lumen.updater", RECIPE, "STATSAPPS={stats_apps}",
    "STATSAPPS=org.lumen.projector")

# ---- 5: the finished artefact (tools/build/engine.py stats_check: op_pack on the tree or tar, op_tar_patch on the
# patched tar): exactly one ro.lumen.stats.apps line over all prop files, equal to the derived list
import engine, io, tarfile
A = os.path.join(W, "artefact")
os.makedirs(A)
LIST = "org.lumen.projector,org.lumen.updater"


class D:
    raw = {"root": "user", "pack": "erofs"}

    def __init__(self, base):
        self.base = base

    def pick(self, key, flags):
        return {"base": "tar " + self.base, "pack_tool": os.path.join(A, "no-tools")}[key]


class V:
    def __init__(self, want, base=""):
        self.d, self.flags = D(base), set()
        self.vals = {"t": A, "ts": "1700000000", "img": os.path.join(A, "system.img")}
        if want is not None:
            self.vals["stats_apps"] = want

    def expand(self, s):
        return s


def base_tar(path, product):
    with tarfile.open(path, "w") as t:
        for name, text in (("system/build.prop", "ro.build.type=userdebug\n"), ("system/product/etc/build.prop", product)):
            data = text.encode()
            m = tarfile.TarInfo(name)
            m.size, m.mode = len(data), 0o644
            t.addfile(m, io.BytesIO(data))
    return path


def stops(fn):
    try:
        fn()
        return ""
    except engine.BuildError as e:
        return str(e)


def self_tail(parts, want=LIST):
    """the self-build's product tail as its rows make it (join, tar_resub of the product build.prop, tar_patch)"""
    base = base_tar(os.path.join(A, "base.tar"), "ro.product.name=x\n# end of file\n")
    e = engine.Engine(V(want, base), A)
    tail = os.path.join(A, "product_tail.txt")
    e.op_join(tail, os.path.join(A, "part.txt"), *parts)
    e.op_tar_resub("system/product/etc/build.prop", r"^# end of file$", "@file(%s)\\n# end of file" % tail)
    out = os.path.join(A, "unsigned.tar")
    return stops(lambda: e.op_tar_patch(out)), out


open(os.path.join(A, "part.txt"), "w").write("ro.lumen.report.url=\n")
why, out = self_tail(["text:ro.lumen.stats.apps=" + LIST])
ok("tar: the self-build's tail with the one line passes", why == "", why)
got = [l for _, t in engine.prop_texts(out) for l in t.split("\n") if l.startswith("ro.lumen.stats.apps")]
ok("tar: the patched tar has the line", got == ["ro.lumen.stats.apps=" + LIST], got)
# the reviewer's case: a second text part in the same join, the tar gets both lines
why, _ = self_tail(["text:ro.lumen.stats.apps=" + LIST, "text:ro.lumen.stats.apps=!invalid!"])
ok("tar: a second line in the same join stops the build", "2 ro.lumen.stats.apps lines" in why, why)
why, _ = self_tail(["text:ro.lumen.stats.apps=!invalid!"])
ok("tar: a malformed value stops the build", "not the derived" in why, why)
why, _ = self_tail(["text:ro.lumen.stats.apps=org.lumen.projector"])
ok("tar: a value other than the derived list stops the build", "not the derived" in why, why)
why, _ = self_tail([])
ok("tar: no line stops the build", "0 ro.lumen.stats.apps lines" in why, why)
why, _ = self_tail(["text:ro.lumen.stats.apps=" + LIST], want=None)
ok("tar: an unknown derived list stops the build", "derived list is unknown" in why, why)
why, _ = self_tail(["text:ro.lumen.stats.apps=org.lumen.projector,!x"], want="org.lumen.projector,!x")
ok("tar: a malformed derived list stops the build", "no list of package ids" in why, why)
# the pack takes the signed tar of the self-build too
why, out = self_tail(["text:ro.lumen.stats.apps=" + LIST, "text:ro.lumen.stats.apps=!invalid!"])
why = stops(lambda: engine.Engine(V(LIST), A).op_pack(out))
ok("pack: a tar with two lines stops before the image", "2 ro.lumen.stats.apps lines" in why, why)


def tree(name, files):
    root = os.path.join(A, name)
    for rel, text in files.items():
        os.makedirs(os.path.dirname(os.path.join(root, rel)), exist_ok=True)
        open(os.path.join(root, rel), "w").write(text)
    return root


def pack(root, want=LIST):
    return stops(lambda: engine.Engine(V(want), A).op_pack(root))


GOOD = {"system/build.prop": "ro.build.type=user\n", "system/product/etc/build.prop": "ro.lumen.stats.apps=%s\n" % LIST}
why = pack(tree("good", GOOD))
ok("tree: the one line passes on to the pack", "no host tool" in why and "ro.lumen.stats.apps" not in why, why)
ok("tree: an empty list for an image without consent apps passes",
   "no host tool" in pack(tree("empty", {"system/product/etc/build.prop": "ro.lumen.stats.apps=\n"}), ""), "")
for name, files, why_ in (
        ("two lines in one file", {"system/product/etc/build.prop": "ro.lumen.stats.apps=%s\nro.lumen.stats.apps=!invalid!\n" % LIST},
         "2 ro.lumen.stats.apps lines"),
        ("a line in a second prop file", dict(GOOD, **{"system/build.prop": "ro.lumen.stats.apps=org.lumen.projector\n"}),
         "2 ro.lumen.stats.apps lines"),
        ("a line in a prop.default", dict(GOOD, **{"system/etc/prop.default": "ro.lumen.stats.apps=\n"}), "2 ro.lumen.stats.apps lines"),
        ("a spaced line", {"system/product/etc/build.prop": "ro.lumen.stats.apps = %s\n" % LIST}, "not the derived"),
        ("no line", {"system/build.prop": "ro.build.type=user\n"}, "0 ro.lumen.stats.apps lines")):
    why = pack(tree(name.replace(" ", "_"), files))
    ok("tree: %s stops the pack" % name, why_ in why, why)
ok("tree: a list other than the derived stops the pack", "not the derived" in pack(tree("good2", GOOD), "org.lumen.projector"), "")
locked = tree("locked", GOOD)
os.chmod(os.path.join(locked, "system/product/etc/build.prop"), 0)
why = pack(locked) if os.geteuid() != 0 else "cannot read (root reads all)"
ok("tree: a prop file the check cannot read stops the pack", "cannot read" in why, why)
print("ok   the artefact check: tar and tree refused for every wrong ro.lumen.stats.apps")
print("stats_apps_test: %s" % ("all green" if not bad else "%d failed" % len(bad)))
sys.exit(1 if bad else 0)
EOF
