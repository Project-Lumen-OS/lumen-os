#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""assert_parity.py: prove that a module's JUnit 5 + Truth tests check exactly what its old main() harnesses checked
("Migrating a module"). Nothing dropped, nothing changed, nothing run fewer times.

    python3 tools/gradle/assert_parity.py --base REV --module apps/core/<m> \\
        --pair OLD_REL=NEW_REL [--pair ...] [--run] [--prop KEY=PATH ...] [--report FILE]

  OLD_REL / NEW_REL  test files relative to the module (old: read from git at REV; new: the working tree)
  static   (always) every assertion call site of the old file (ok(what, cond), eq(what, want, got)) and of the new
           one (assertWithMessage(what).that(x).isTrue() / .isEqualTo(want)) is read with its message and expressions
           (whitespace normalised); the two lists must be equal in order: same messages, same conditions, same
           expected and actual expressions. Per method counts on both sides are reported.
  --run    runtime: each call site's message is wrapped in a counter (tools/gradle/parity/Parity.java) in copies of
           both files, the old harness runs as before (its main) and the new class runs on the JUnit Platform
           (ParityLauncher); every call site must run the same number of times. Needs ./gradlew (it asks the module's
           testClasspath task for the compiled classes and the JUnit and Truth jars). --prop sets a -D for both runs
           (a fixture path; relative to the gsi tree).
Exit 0 on parity, 1 on any difference, 2 usage.
"""
import argparse
import collections
import os
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import javasrc as J  # noqa: E402
import legacy2junit  # noqa: E402

G = os.path.abspath(os.path.join(HERE, "..", ".."))


def git_show(rev, path):
    return subprocess.run(["git", "-C", G, "show", "%s:%s" % (rev, path)], check=True, capture_output=True,
                          text=True).stdout


def class_name(src):
    pkg = next((l.split()[1].rstrip(";") for l in src.splitlines() if l.startswith("package ")), "")
    import re
    cls = re.search(r"\bclass\s+(\w+)", src).group(1)
    return (pkg + "." if pkg else "") + cls


def instrument(src, asserts, first):
    """The source with the message of the i-th assertion wrapped as Parity.m(first + i, message)."""
    for i, d in sorted(enumerate(asserts), key=lambda x: -x[1]["what_span"][0]):
        a, b = d["what_span"]
        src = src[:a] + "org.lumen.parity.Parity.m(%d, %s)" % (first + i, src[a:b]) + src[b:]
    return src


def java_home():
    jh = os.environ.get("JAVA_HOME")
    if jh:
        return jh
    if os.path.exists("/usr/libexec/java_home"):
        return subprocess.run(["/usr/libexec/java_home", "-v", "21"], capture_output=True, text=True).stdout.strip()
    sys.exit("set JAVA_HOME")


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--base", required=True)
    ap.add_argument("--module", required=True)
    ap.add_argument("--pair", action="append", required=True)
    ap.add_argument("--run", action="store_true")
    ap.add_argument("--prop", action="append", default=[])
    ap.add_argument("--report")
    a = ap.parse_args(argv)
    lines, bad = [], 0

    def say(s=""):
        lines.append(s)
        print(s)

    files, k = [], 0
    for pair in a.pair:
        old_rel, new_rel = pair.split("=", 1)
        old = git_show(a.base, os.path.join(a.module, old_rel))
        new = open(os.path.join(G, a.module, new_rel), encoding="utf-8").read()
        oa = J.old_asserts(old, legacy2junit.eq_order(old))
        na = J.new_asserts(new)
        ok_keys, nk_keys = [J.key(d) for d in oa], [J.key(d) for d in na]
        say("## %s -> %s" % (old_rel, new_rel))
        say("call sites: old %d, new %d" % (len(oa), len(na)))
        if ok_keys != nk_keys:
            bad += 1
            sm = collections.Counter(ok_keys) - collections.Counter(nk_keys)
            sp = collections.Counter(nk_keys) - collections.Counter(ok_keys)
            for x in list(sm)[:20]:
                say("  MISSING in new: %s" % (x,))
            for x in list(sp)[:20]:
                say("  EXTRA in new:   %s" % (x,))
            if not sm and not sp:
                say("  ORDER differs (same assertions, another order)")
        else:
            say("static: the %d assertions are equal in order (message, condition / expected, actual)" % len(oa))
        per_old = collections.Counter(d["method"] for d in oa)
        per_new = collections.Counter(d["method"] for d in na)
        say("old methods: " + ", ".join("%s %d" % kv for kv in per_old.items()))
        say("new methods: " + ", ".join("%s %d" % kv for kv in per_new.items()))
        files.append({"old": old, "new": new, "oa": oa, "na": na, "first": k, "old_rel": old_rel, "new_rel": new_rel})
        k += max(len(oa), len(na))
        say()

    if a.run and not bad:
        bad += run(a, files, say)
    say("PARITY OK" if not bad else "PARITY FAILED (%d)" % bad)
    if a.report:
        with open(a.report, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    return 1 if bad else 0


def run(a, files, say):
    name = os.path.basename(a.module.rstrip("/"))
    jh = java_home()
    env = dict(os.environ, JAVA_HOME=jh)
    r = subprocess.run([os.path.join(G, "gradlew"), "-p", G, "--console=plain", "-q", ":%s:test" % name,
                        ":%s:testClasspath" % name], env=env, capture_output=True, text=True)
    if r.returncode:
        say("gradle failed: " + (r.stdout + r.stderr)[-2000:])
        return 1
    cp_file = os.path.join(G, "build/gradle", name, "test-classpath.txt")
    cp = [l for l in open(cp_file, encoding="utf-8").read().splitlines() if l]
    main_dirs = [p for p in cp if os.path.isdir(p) and "/classes/java/main" in p]
    jars = [p for p in cp if p.endswith(".jar")]
    props = []
    for p in a.prop:
        kk, v = p.split("=", 1)
        props.append("-D%s=%s" % (kk, v if os.path.isabs(v) else os.path.join(G, v)))
    tmp = tempfile.mkdtemp(prefix="parity_")
    try:
        for side in ("old", "new"):
            os.makedirs(os.path.join(tmp, side, "src"))
            os.makedirs(os.path.join(tmp, side, "classes"))
        srcs = {"old": [], "new": []}
        for f in files:
            for side, key in (("old", "oa"), ("new", "na")):
                text = instrument(f[side], f[key], f["first"])
                d = os.path.join(tmp, side, "src", str(f["first"]))
                os.makedirs(d, exist_ok=True)
                p = os.path.join(d, os.path.basename(f[side + "_rel"]))
                open(p, "w", encoding="utf-8").write(text)
                srcs[side].append(p)
        par = [os.path.join(HERE, "parity", "Parity.java")]
        javac = os.path.join(jh, "bin", "javac")
        java = os.path.join(jh, "bin", "java")
        oc = os.path.join(tmp, "old", "classes")
        nc = os.path.join(tmp, "new", "classes")
        subprocess.run([javac, "-encoding", "UTF-8", "-nowarn", "-proc:none", "-d", oc, "-cp",
                        os.pathsep.join(main_dirs)] + par + srcs["old"], check=True)
        subprocess.run([javac, "-encoding", "UTF-8", "-nowarn", "-proc:none", "-d", nc, "-cp",
                        os.pathsep.join(main_dirs + jars)] + par + [os.path.join(HERE, "parity", "ParityLauncher.java")]
                       + srcs["new"], check=True)
        old_hits, new_hits = collections.Counter(), collections.Counter()
        for f in files:
            cls = class_name(f["old"])
            out = os.path.join(tmp, "old_%d.txt" % f["first"])
            r = subprocess.run([java] + props + ["-Dparity.out=" + out, "-cp", os.pathsep.join([oc] + main_dirs), cls],
                               capture_output=True, text=True)
            say("old %s: rc %d, %s" % (cls, r.returncode, (r.stdout.strip().splitlines() or [""])[-1]))
            if r.returncode:
                return 1
            old_hits.update(read_hits(out))
        out = os.path.join(tmp, "new.txt")
        classes = [class_name(f["new"]) for f in files]
        r = subprocess.run([java] + props + ["-Dparity.out=" + out, "-cp", os.pathsep.join([nc] + main_dirs + jars),
                            "org.lumen.parity.ParityLauncher"] + classes, capture_output=True, text=True)
        say("new %s: rc %d, %s" % (" ".join(c.rsplit(".", 1)[-1] for c in classes), r.returncode,
                                   (r.stdout.strip().splitlines() or [""])[-1]))
        if r.returncode:
            say(r.stdout[-3000:])
            return 1
        new_hits.update(read_hits(out))
        bad = 0
        say()
        for f in files:
            n = max(len(f["oa"]), len(f["na"]))
            ks = range(f["first"], f["first"] + n)
            o_total = sum(old_hits[x] for x in ks)
            n_total = sum(new_hits[x] for x in ks)
            diff = [x for x in ks if old_hits[x] != new_hits[x]]
            say("runtime %s: executed assertions old %d, new %d; call sites run a different number of times: %d"
                % (f["new_rel"], o_total, n_total, len(diff)))
            for x in diff[:20]:
                d = f["na"][x - f["first"]]
                say("  DIFF %s: old %d, new %d (%s)" % (d["method"], old_hits[x], new_hits[x], J.norm(d["what"])[:80]))
            per = collections.OrderedDict()
            for i, d in enumerate(f["na"]):
                per.setdefault(d["method"], [0, 0])
                per[d["method"]][0] += 1
                per[d["method"]][1] += new_hits[f["first"] + i]
            say("  per method (call sites / executed): " + ", ".join("%s %d/%d" % (m, s, e) for m, (s, e) in per.items()))
            bad += 1 if diff else 0
        return bad
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def read_hits(path):
    c = collections.Counter()
    if os.path.exists(path):
        for l in open(path, encoding="utf-8"):
            kk, v = l.split()
            c[int(kk)] += int(v)
    return c


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
