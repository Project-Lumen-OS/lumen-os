#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""inventory.py: every module with host tests and its migration state ("Modules").

    python3 tools/gradle/inventory.py [--md]

A module is a folder whose test/ folder holds a run.sh or Java tests (apps/core/<m>, apps/<App>, the projector core
suites apps/LumenProjector/core/test/<suite>, and the other test folders under apps/, tools/, lineage/, docs/).
Columns: legacy Java harnesses (a main()), JUnit classes, assertion call sites of the harnesses (their
(String what, value) helpers such as ok / eq / check, the testkit Check, else AssertionError throws), script checks (*.py, *.sh besides run.sh), hand-written mutators, whether run.sh compiles against
android.jar, and whether the module is on Gradle (test/build.gradle.kts).
"""
import os
import re
import subprocess
import sys

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
import javasrc as J  # noqa: E402


def assert_sites(t):
    """Assertion call sites of a harness: calls of its checking helpers (a method of 1 to 3 parameters whose body
    reports a FAIL or counts a failure, such as ok / eq / check), the testkit Check's ok / eq, else AssertionError
    throws."""
    names = set()
    for name, params, _s, b, e, _i in J.methods(t):
        n = len([x for x in params.split(",") if x.strip()])
        if 1 <= n <= 3 and name != "main" and re.search(r"FAIL|fail(s|ed)?\s*\+\+|failed\s*\+=", t[b:e]):
            names.add(name)
    if "testkit.Check" in t or "new Check(" in t:
        names |= {"ok", "eq"}
    if names:
        alt = "|".join(map(re.escape, sorted(names)))
        calls = len(J.code_positions(t, re.compile(r"(?<![\w$])(?:\w+\.)?(?:%s)\s*\(" % alt)))
        defs = len(re.findall(r"(?:void|boolean|int)\s+(?:%s)\s*\(" % alt, t))
        return calls - defs
    return len(re.findall(r"throw new AssertionError|\bassert\s", t))


def tracked():
    return subprocess.run(["git", "-C", G, "ls-files"], capture_output=True, text=True, check=True).stdout.split("\n")


def module_of(path):
    """The module folder of a test file: the folder above its test/ folder (or the suite folder of the projector)."""
    parts = path.split("/")
    if "test" not in parts:
        return None
    i = parts.index("test")
    if parts[:3] == ["apps", "LumenProjector", "core"] and i == 3 and len(parts) > 5:
        return "/".join(parts[:5])
    return "/".join(parts[:i]) or None


def scan():
    mods = {}
    for p in tracked():
        if not p or "/test/" not in "/" + p:
            continue
        m = module_of(p)
        if not m or m.startswith(("tools/gradle", "docs/repo/hold/")):
            continue
        d = mods.setdefault(m, {"legacy": 0, "junit": 0, "asserts": 0, "scripts": 0, "mutators": 0, "android": False,
                                "gradle": False, "runsh": False})
        base = os.path.basename(p)
        full = os.path.join(G, p)
        if base == "build.gradle.kts":
            d["gradle"] = True
        elif base == "run.sh":
            d["runsh"] = True
            if "android.jar" in open(full, encoding="utf-8", errors="replace").read():
                d["android"] = True
        elif base.endswith(".java"):
            t = open(full, encoding="utf-8", errors="replace").read()
            if "org.junit" in t:
                d["junit"] += 1
            elif re.search(r"static\s+void\s+main\s*\(", t):
                d["legacy"] += 1
                d["asserts"] += assert_sites(t)
        elif "mutat" in base:
            d["mutators"] += 1
        elif base.endswith((".py", ".sh")):
            d["scripts"] += 1
    return {m: d for m, d in mods.items() if d["runsh"] or d["legacy"] or d["junit"] or d["gradle"]}


def main(argv):
    mods = scan()
    rows = sorted(mods.items(), key=lambda kv: (kv[1]["gradle"], -kv[1]["asserts"], kv[0]))
    print("| module | state | legacy Java tests | JUnit classes | assertion sites | script checks | mutators |"
          " android.jar |")
    print("|---|---|---:|---:|---:|---:|---:|---|")
    tot = {"legacy": 0, "junit": 0, "asserts": 0, "scripts": 0, "mutators": 0}
    for m, d in rows:
        for k in tot:
            tot[k] += d[k]
        state = "Gradle" if d["gradle"] else ("run.sh" if d["runsh"] else "other runner")
        print("| %s | %s | %d | %d | %d | %d | %d | %s |" % (m, state, d["legacy"], d["junit"], d["asserts"],
                                                         d["scripts"], d["mutators"], "yes" if d["android"] else ""))
    print("| **%d modules** | %d on Gradle | %d | %d | %d | %d | %d | |" % (
        len(rows), sum(1 for _, d in rows if d["gradle"]), tot["legacy"], tot["junit"], tot["asserts"], tot["scripts"],
        tot["mutators"]))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
