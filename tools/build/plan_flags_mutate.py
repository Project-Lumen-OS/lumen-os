#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""plan_flags_mutate.py: the mutants of the planner's exclusive flags rule (tools/build/build.py EXCLUSIVE_FLAGS,
resolve(), flag_conflicts()); tools/build/plan_flags_test.py must kill each one, and pass on the unmutated copy.

Every anchor must be found exactly once in build.py before anything runs: a moved or gone anchor stops the mutator
(exit 2, each such mutant named), so no mutant is ever dropped. Each mutant runs on a scratch tree: every top folder of the tree linked, tools/ linked but for tools/build, a copy
with the one edit of build.py (the real tree is never written).

  python3 -B tools/build/plan_flags_mutate.py      (MUT_ONLY="pair_ check_" to filter by name prefix)"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(HERE, "..", ".."))
BP = "build.py"

MUTANTS = [
    # the planner resolves without the rule
    ("plan_no_rule",
     '    v = resolve(d, version, args, env={"LUMEN_UTCMIN": "UTCMIN"}, home="~", out="~/" + d.raw["remote_dir"])\n'
     '    steps = v.steps(steps_path(root, d))\n',
     '    v = d.resolve(version, args, env={"LUMEN_UTCMIN": "UTCMIN"}, home="~", out="~/" + d.raw["remote_dir"])\n'
     '    steps = v.steps(steps_path(root, d))\n'),
    # compose on the build host resolves without the rule
    ("compose_no_rule", '    env = dict(os.environ)\n    v = resolve(d, argv[0], argv[1:], env=env, out=out, indir=indir)\n',
     '    env = dict(os.environ)\n    v = d.resolve(argv[0], argv[1:], env=env, out=out, indir=indir)\n'),
    # one pair gone
    ("pair_no_install", 'EXCLUSIVE_FLAGS = (("liveonly", "ota"), ("liveonly", "install"))',
     'EXCLUSIVE_FLAGS = (("liveonly", "ota"),)'),
    ("pair_no_ota", 'EXCLUSIVE_FLAGS = (("liveonly", "ota"), ("liveonly", "install"))',
     'EXCLUSIVE_FLAGS = (("liveonly", "install"),)'),
    # one flag of a pair is enough: plain liveonly (and plain ota, plain install) would be refused
    ("pair_any_flag", 'if set(p) <= set(v.flags)]', 'if set(p) & set(v.flags)]'),
    # resolve() drops the refusal
    ("resolve_passes", '    return exclusive_flags(d, d.resolve(version, args, **kw))',
     '    return d.resolve(version, args, **kw)'),
    # build.py check does not report the conflicting plans
    ("check_silent", '    for e in flag_conflicts(d):\n        err(e)\n', '    for e in flag_conflicts(d):\n        pass\n'),
    # the sweep finds nothing
    ("sweep_empty", '                    out.append("%s%s" % (e,', '                    0 and out.append("%s%s" % (e,'),
    # build.py files stages the inputs of a descriptor with a refused plan
    ("files_no_rule", '    bad = flag_conflicts(d)\n    if bad:\n        raise FlagConflict("; ".join(bad))\n    for f in stage_files',
     '    bad = flag_conflicts(d)\n    for f in stage_files'),
    # the conflict is an ordinary refusal: build.py check's variant loop and the sweep treat it as any refused plan
    ("conflict_plain_refusal", 'class FlagConflict(RecipeError):', 'class FlagConflict(Exception):'),
]


def tree(dst):
    for e in os.listdir(G):
        if e not in ("tools", ".git"):
            os.symlink(os.path.join(G, e), os.path.join(dst, e))
    os.makedirs(os.path.join(dst, "tools"))
    for e in os.listdir(os.path.join(G, "tools")):
        if e != "build":
            os.symlink(os.path.join(G, "tools", e), os.path.join(dst, "tools", e))
    shutil.copytree(HERE, os.path.join(dst, "tools", "build"), ignore=shutil.ignore_patterns("__pycache__"))


def run(root):
    r = subprocess.run([sys.executable, "-B", os.path.join(root, "tools", "build", "plan_flags_test.py")],
                       capture_output=True, text=True, cwd=root)
    last = (r.stdout.strip().split("\n") or [""])[-1]
    return r.returncode == 0, last


only = os.environ.get("MUT_ONLY", "").split()
todo = [m for m in MUTANTS if not only or any(m[0].startswith(o) for o in only)]
src = open(os.path.join(HERE, BP), encoding="utf-8").read()
lost = [(name, src.count(old)) for name, old, _ in todo if src.count(old) != 1]
for name, k in lost:
    print("FAIL %s: its anchor is found %d times in tools/build/%s (want once): re-anchor it" % (name, k, BP))
if lost:
    print("plan_flags_mutate: %d of %d anchors not found once: no mutant run" % (len(lost), len(todo)))
    sys.exit(2)
if not todo:
    sys.exit("plan_flags_mutate: MUT_ONLY=%s names no mutant" % " ".join(only))
w = tempfile.mkdtemp(prefix="planflags_mut.")
bad = 0
try:
    clean = os.path.join(w, "clean")
    os.makedirs(clean)
    tree(clean)
    good, last = run(clean)
    print("%s unmutated copy (%s)" % ("ok  " if good else "FAIL", last))
    if not good:
        sys.exit("plan_flags_mutate: the unmutated copy fails")
    killed = survived = 0
    for name, old, new in todo:
        t = os.path.join(w, name)
        os.makedirs(t)
        tree(t)
        p = os.path.join(t, "tools", "build", BP)
        s = open(p, encoding="utf-8").read()
        if s.count(old) != 1:
            print("FAIL %s: anchor found %d times" % (name, s.count(old)))
            bad += 1
            continue
        open(p, "w", encoding="utf-8").write(s.replace(old, new))
        passed, last = run(t)
        if passed:
            survived += 1
            print("SURVIVED %s" % name)
        else:
            killed += 1
            print("killed   %s (%s)" % (name, last))
        shutil.rmtree(t)
    print("plan_flags_mutate: %d killed, %d survived, %d not run, of %d mutants" % (killed, survived, bad, len(todo)))
    sys.exit(1 if survived or bad or killed != len(todo) else 0)
finally:
    shutil.rmtree(w)
