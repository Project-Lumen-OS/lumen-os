#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""plan_flags_test.py: the planner's exclusive flags (tools/build/build.py EXCLUSIVE_FLAGS: liveonly never with ota,
never with install), on the descriptors of the registry, no model named here.

- Plain plans pass: every descriptor has no conflicting plan (flag_conflicts), every variant x sample of a model whose
  plans carry liveonly, or ota, or install resolves, and build.py check of those models reports no conflict; the
  registry has a model with liveonly plans and one with ota plans and one with install plans.
- Conflicts are refused: a liveonly model's descriptor made to derive ota, or install, for the plans that have
  liveonly, and an ota (install) model's descriptor made to derive liveonly for every plan: every such plan is refused
  by the planner (plan_variant -> FlagConflict, a RecipeError; build.py plan exits 1), build.py check of that
  descriptor reports it (check_device), build.py files --no-built of it refuses and lists nothing (the plain models
  list their inputs), and compose on the staged inputs (build.py compose --dry-run in a flat folder
  as the build host has it) exits 1 with the same refusal. A plan of the same descriptor without the pair still
  resolves.

  python3 -B tools/build/plan_flags_test.py"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
import build  # noqa: E402
import recipe  # noqa: E402
import layered  # noqa: E402

n = bad = 0


def ok(what, cond):
    global n, bad
    n += 1
    if not cond:
        bad += 1
        print("FAIL " + what)


def plans(d):
    for name, args in build.variants(d):
        for s in d.raw.get("samples", "").split():
            yield name, s, args


def flags_of(d, s, args):
    try:
        return set(build.plan_variant(d, s, args, G)[0].flags)
    except build.FlagConflict:
        raise
    except recipe.RecipeError:
        return None


devs = build.registry(G).load(G)
descs = {}
for c in sorted(os.listdir(os.path.join(G, "devices"))):
    if layered.exists(os.path.join(G, "devices", c, "build.conf")):
        descs[c] = build.descriptor(G, c)

# 1. plain plans pass
have = {"liveonly": [], "ota": [], "install": []}
for c, d in sorted(descs.items()):
    ok("%s: no conflicting plan %s" % (c, build.flag_conflicts(d)[:1]), not build.flag_conflicts(d))
    for name, s, args in plans(d):
        try:
            f = flags_of(d, s, args)
        except build.FlagConflict as e:
            ok("%s %s %s: resolves (%s)" % (c, name, s, e), False)
            continue
        for k in have:
            if f and k in f and c not in have[k]:
                have[k].append(c)
for k, cs in sorted(have.items()):
    ok("the registry has a model with %s plans" % k, bool(cs))
picked = sorted({cs[0] for cs in have.values() if cs})
r = subprocess.run([sys.executable, "-B", os.path.join(HERE, "build.py"), "check"] + picked, cwd=G,
                   capture_output=True, text=True)
ok("build.py check %s: no conflict reported" % " ".join(picked), "EXCLUSIVE_FLAGS" not in r.stdout + r.stderr
   and "build.py check:" in r.stdout)


def mutated(c, extra):
    d = build.descriptor(G, c)
    d.raw["derive"] = (d.raw.get("derive", "") + " " + extra).strip()
    return d


def check_errors(c, d):
    errs, real = [], build.descriptor
    build.descriptor = lambda root, codename: d
    try:
        build.check_device(G, c, devs[c], errs)
    finally:
        build.descriptor = real
    return [e for e in errs if "EXCLUSIVE_FLAGS" in e]


def files_out(c, d):
    """build.py files C --no-built in this process with the descriptor D: (rc or the FlagConflict text, printed lines)"""
    import contextlib
    import io
    real, buf = build.descriptor, io.StringIO()
    build.descriptor = lambda root, codename: d
    try:
        with contextlib.redirect_stdout(buf), contextlib.redirect_stderr(io.StringIO()):
            got = build.cmd_files([c, "--no-built"])
    except build.FlagConflict as e:
        got = str(e)
    finally:
        build.descriptor = real
    return got, [l for l in buf.getvalue().split("\n") if l.strip()]


def compose(c, d, s, args):
    """build.py compose --dry-run on a flat folder: the build tools and the descriptor D as one build.conf"""
    w = tempfile.mkdtemp(prefix="planflags.")
    try:
        ind = os.path.join(w, "in")
        os.makedirs(ind)
        for f in ("build.py", "recipe.py", "engine.py"):
            shutil.copy(os.path.join(HERE, f), ind)
        shutil.copy(os.path.join(G, "tools", "devices", "layered.py"), ind)
        text = layered.text(os.path.join(G, "devices", c, "build.conf")).split("\n")
        text = [l for l in text if not l.startswith("derive=")] + ["derive=" + d.raw.get("derive", "")]
        open(os.path.join(ind, "build.conf"), "w", encoding="utf-8").write("\n".join(text) + "\n")
        env = dict(os.environ, LUMEN_IMAGE_DIR=w, LUMEN_UTCMIN="UTCMIN")
        env.pop("LUMEN_CODENAME", None)
        r = subprocess.run([sys.executable, "-B", os.path.join(ind, "build.py"), "compose", s] + args + ["--dry-run"],
                           cwd=w, capture_output=True, text=True, env=env)
        return r.returncode, r.stdout + r.stderr
    finally:
        shutil.rmtree(w)


# 2. conflicts are refused
cases = []
for c in have["liveonly"][:1]:
    cases += [(c, "ota:liveonly", "liveonly with ota"), (c, "install:liveonly", "liveonly with install")]
for k in ("ota", "install"):
    for c in [x for x in have[k] if x not in have["liveonly"]][:1]:
        cases.append((c, "liveonly:*", "liveonly with %s" % k))
ok("conflict cases for both pairs from the registry (%d)" % len(cases), len(cases) >= 3)
for c, extra, pair in cases:
    d = mutated(c, extra)
    refused = passed = 0
    for name, s, args in plans(d):
        base = flags_of(build.descriptor(G, c), s, args)
        if base is None:
            continue
        other = pair.split(" with ")[1]
        # liveonly:* gives every plan liveonly, so the plans with ota (install) conflict; ota:liveonly (install:liveonly)
        # gives ota (install) to the plans with liveonly
        want = other in base if extra == "liveonly:*" else "liveonly" in base
        try:
            build.plan_variant(d, s, args, G)
            got = False
        except build.FlagConflict as e:
            got = True
            ok("%s +%s %s %s: the refusal names the pair (%s)" % (c, extra, name, s, e), pair in str(e))
        ok("%s +%s %s %s: %s" % (c, extra, name, s, "refused" if want else "still resolves"), got == want)
        refused += got
        passed += not got
        if want and refused == 1:
            rc, out = compose(c, d, s, args)
            ok("%s +%s %s %s: compose on the staged inputs exits 1 with the refusal (rc %d: %s)" % (
                c, extra, name, s, rc, out.strip()[-160:]), rc == 1 and "EXCLUSIVE_FLAGS" in out)
    ok("%s +%s: some plan refused" % (c, extra), refused > 0)
    print("%s +%s: %d plans refused, %d still resolve" % (c, extra, refused, passed))
    errs = check_errors(c, d)
    ok("%s +%s: build.py check reports the conflict (%d)" % (c, extra, len(errs)), bool(errs))
    got, lines = files_out(c, d)
    ok("%s +%s: build.py files --no-built refuses it and lists nothing (%s, %d paths)" % (c, extra, str(got)[:120],
       len(lines)), isinstance(got, str) and "EXCLUSIVE_FLAGS" in got and not lines)
    # the CLI plan of the tree's own descriptor (the mutation is in memory only) resolves
    rcs = [subprocess.run([sys.executable, "-B", os.path.join(HERE, "build.py"), "plan", c, s] + args, cwd=G,
                          capture_output=True, text=True).returncode
           for name, s, args in plans(d) if flags_of(build.descriptor(G, c), s, args) is not None][:1]
    ok("%s: build.py plan of the tree's descriptor exits 0 (%s)" % (c, rcs), rcs == [0])

# build.py files --no-built of the plain liveonly, ota and install models lists their inputs
for k in ("liveonly", "ota", "install"):
    for c in have[k][:1]:
        got, lines = files_out(c, build.descriptor(G, c))
        ok("%s: plain %s model: build.py files --no-built lists its inputs (%s, %d paths)" % (c, k, got, len(lines)),
           not isinstance(got, str) and len(lines) > 0)

# the staged compose of a plain liveonly plan and a plain ota plan
for k in ("liveonly", "ota"):
    for c in have[k][:1]:
        d = build.descriptor(G, c)
        for name, s, args in plans(d):
            f = flags_of(d, s, args)
            if f and k in f:
                rc, out = compose(c, d, s, args)
                ok("%s %s %s: plain %s plan composes (dry run, rc %d: %s)" % (c, name, s, k, rc, out.strip()[-160:]),
                   rc == 0)
                break

if bad:
    print("plan_flags_test: %d of %d FAILED" % (bad, n))
    sys.exit(1)
print("plan_flags_test: %d checks passed" % n)
