#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""stats_apps_mutate.py: mutants of the three build.py check rules of ro.lumen.stats.apps, of its derivation and of the
check of the finished artefact (engine.py stats_check on the patched tar and the packed tree); each must turn
tools/devices/test/stats_apps_test.sh red. The file is edited in place and restored after each mutant.
  python3 -B tools/devices/test/stats_apps_mutate.py"""
import os
import subprocess
import sys

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
BUILD = "tools/build/build.py"
ENGINE = "tools/build/engine.py"
MUTANTS = [
    # rule 1: listed = installed
    (BUILD, "a listed package must be installed", "for p in sorted(listed - have)]", "for p in []]"),
    (BUILD, "an installed consent app must be listed", "for p in sorted(have - listed)]", "for p in []]"),
    (BUILD, "the list is derived from the plan",
     'return ",".join(consent_apps(root, d.codename, installed_apks(root, d, v, steps)))',
     'return "org.lumen.projector,org.lumen.updater"'),
    (BUILD, "only installed APK paths count", 'APK_PATH = re.compile(r"(?:^|/)(?:priv-)?app/([^/]+)/\\1\\.apk$")',
     'APK_PATH = re.compile(r"(?:^|/)app/([^/]+)/\\1\\.apk$")'),
    # rule 2: the self-build's product tail
    (BUILD, "the self-build's tail write", 'if not any(op == "tar_resub" and a[:1] == [SELF_PRODUCT]',
     'if False and not any(op == "tar_resub" and a[:1] == [SELF_PRODUCT]'),
    (BUILD, "no other self-build row names the key",
     'if n != jn and not (op == "spec" and a == spec) and any(STATS_KEY in x for x in a):',
     'if False:'),
    (BUILD, "no part of the tail names the key", 'if not x.startswith("text:") and "{" not in x and os.path.isfile(',
     'if False and os.path.isfile('),
    # rule 3: one row, no override
    (BUILD, "the list file has exactly the one row", "if rows != [STATS_ROW]:", "if STATS_ROW not in rows:"),
    (BUILD, "no other prop file names the key", "        if key_rows(os.path.join(root, f)):\n", "        if False:\n"),
    (BUILD, "no hand-written list word", "out += stats_list_diff(\"step %d: props.py %s %s=\" % (n, a[1], STATS_WORD), got, want)",
     "pass"),
    # the finished artefact (engine.py stats_check): the tar and the tree, exactly one line, the derived value
    (ENGINE, "the pack checks what it packs", "        self.stats_check(src)   # the artefact itself", "        pass  #"),
    (ENGINE, "the tar patch checks the patched tar", "        self.stats_check(out)\n", ""),
    (ENGINE, "exactly one line", "    if len(lines) != 1:\n", "    if not lines:\n"),
    (ENGINE, "the line is the derived list", 'if lines[0][1] != "%s=%s" % (STATS_KEY, want):', "if False:"),
    (ENGINE, "every prop file counts", "for n, t in texts for m in STATS_LINE.finditer(t)]",
     "for n, t in texts[-1:] for m in STATS_LINE.finditer(t)]"),
    (ENGINE, "prop.default counts", 'PROP_FILES = ("build.prop", "default.prop", "prop.default")', 'PROP_FILES = ("build.prop",)'),
    (ENGINE, "an unknown list stops", "    if want is None:\n", "    if False:\n"),
    (ENGINE, "a malformed derived list stops", "if want and not all(STATS_PACKAGE.match(x) for x in want.split(\",\")):",
     "if False:"),
]


def main():
    alive = 0
    for f, name, old, new in MUTANTS:
        path = os.path.join(G, f)
        orig = open(path, encoding="utf-8").read()
        if orig.count(old) != 1:
            print("BROKEN %s: anchor found %d times" % (name, orig.count(old)))
            alive += 1
            continue
        try:
            open(path, "w", encoding="utf-8").write(orig.replace(old, new, 1))
            r = subprocess.run(["bash", os.path.join(G, "tools/devices/test/stats_apps_test.sh")], capture_output=True,
                               text=True, cwd=G)
        finally:
            open(path, "w", encoding="utf-8").write(orig)
        if r.returncode == 0:
            alive += 1
            print("ALIVE  %s" % name)
        else:
            print("killed %s  (%s)" % (name, next((l for l in r.stdout.splitlines() if l.startswith("FAIL")), "rc=%d" % r.returncode)[:160]))
    print("stats_apps mutate: %d killed, %d alive" % (len(MUTANTS) - alive, alive))
    return 1 if alive else 0


if __name__ == "__main__":
    sys.exit(main())
