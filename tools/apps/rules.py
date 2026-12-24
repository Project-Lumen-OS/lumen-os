#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""What has to hold for the sources of an app before a package is made of them, and for the classes in a finished one.

  rules.py --sources DIR [--packages DIR] [KEY...]

DIR is what assembleApps leaves (image-plan/build/app-sources). KEY is a package of image-plan/apps/packages.tsv, without one all that
are there are asked. ./gradlew runs it before every package, see image-plan/gradle/apps.gradle.kts.

1. A list of global keys is one that Android can read. A mistake in it would take keys of the remote away without a word.
2. A menu names only rows that the menu has. With an unknown one a projector shows no menu at all.
3. An app talks to the vendor interface of a projector only as the table of the model allows (hal_check in devices/<model>/model.toml):
   every call is one that somebody has reviewed for this firmware, and no banned one can be sent. Each app that a model names has to
   be found, so the question cannot get lost.
With --packages, a directory with <KEY>.apk, the third question is asked about the compiled classes too.
Exit 0 is good, 1 is not, with every problem named.
"""
import argparse
import collections
import concurrent.futures
import os
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(ROOT, "tools", "devices"))
import check_hal  # noqa: E402
import devices  # noqa: E402


def table(path):
    with open(path, encoding="utf-8") as f:
        head, *rows = [line.rstrip("\n").split("\t") for line in f]
    return [dict(zip(head, r)) for r in rows]


def own_questions(key, tree):
    """The commands that need no model."""
    keys = os.path.join(tree, "res/xml/global_keys.xml")
    if os.path.isfile(keys):
        yield key, [os.path.join(ROOT, "apps/check_global_keys.py"), keys]
    menu, ids = os.path.join(tree, "assets/lumen_menu/menu.json"), os.path.join(tree, "src/org/lumen/menu/FeatureId.java")
    if os.path.isfile(menu) and os.path.isfile(ids):
        yield key, [os.path.join(ROOT, "apps/core/lumen-menu/tools/menu_ids.py"), ids, menu]


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--sources", required=True)
    ap.add_argument("--packages")
    ap.add_argument("keys", nargs="*")
    a = ap.parse_args(argv)
    trees, reports = os.path.join(a.sources, "trees"), os.path.join(a.sources, "reports")
    known = {r["key"]: r for r in table(os.path.join(reports, "trees.tsv")) if r["key"] != "-"}
    names = {k: r["tree"] for k, r in known.items()}
    keys = a.keys or sorted(names)
    unknown = [k for k in keys if k not in names]
    if unknown:
        print("rules: no sources of %s in %s" % (", ".join(unknown), a.sources))
        return 1
    origins = {k: {r["origin"] for r in table(os.path.join(reports, "lists", names[k] + ".tsv"))} for k in keys}
    users = collections.defaultdict(set)
    for r in table(os.path.join(reports, "models.tsv")):
        users[r["key"]].add(r["model"])

    # The lists of allowed calls are each for one app, which the check knows by the name of its directory. So it gets the sources under that name.
    with tempfile.TemporaryDirectory(prefix="rules.") as scratch:
        return ask_all(a, keys, known, trees, origins, users, scratch)


def ask_all(a, keys, known, trees, origins, users, scratch):
    jobs, problems, unasked = collections.OrderedDict(), [], collections.defaultdict(list)
    if not a.packages:
        for k in keys:
            for key, cmd in own_questions(k, os.path.join(trees, k)):
                jobs.setdefault(tuple(cmd), [key, []])
    registry = devices.load(ROOT)
    asked = {m for k in keys for m in users[k]}
    for m in sorted(asked):
        d = registry[m]
        if d["hal_check"] == "none":
            continue
        for app, allowed in check_hal.entries(d):
            found = [k for k in keys if m in users[k] and any(o.startswith(app.rstrip("/") + "/") for o in origins[k])]
            if len(found) != 1:
                if not a.keys:
                    problems.append("%s: %s talks to the vendor interface and is in %s" % (m, app, " and ".join(found) or "no package of the model"))
                continue
            tables = [d["hal_codes"]] if d["hal_check"] == "play6-hidl" else []
            lacks = [t for t in tables if not os.path.isfile(os.path.join(ROOT, t))]
            if lacks:
                unasked[(found[0], "it needs %s, which is not in this repository" % lacks[0])].append(m)
                continue
            dex = None
            if a.packages:
                if d["hal_check"] != "aidl-table":
                    continue
                dex = os.path.join(a.packages, found[0] + ".apk")
            sources = os.path.join(scratch, found[0], known[found[0]]["app"])
            if not os.path.islink(sources):
                os.makedirs(os.path.dirname(sources))
                os.symlink(os.path.abspath(os.path.join(trees, found[0])), sources)
            cmd = check_hal.command(ROOT, d, dex, sources, allowed, app)
            jobs.setdefault(tuple(cmd), [found[0], []])[1].append(m)

    def ask(job):
        cmd, (key, models) = job
        r = subprocess.run([sys.executable, "-B"] + list(cmd), capture_output=True, text=True, cwd=ROOT)
        said = (r.stdout + r.stderr).strip()
        return None if r.returncode == 0 else "%s%s: %s\n%s" % (key, " of " + " ".join(models) if models else "", os.path.basename(cmd[0]), said)

    with concurrent.futures.ThreadPoolExecutor(min(8, os.cpu_count() or 1)) as pool:
        problems += [p for p in pool.map(ask, jobs.items()) if p]
    for (key, why), models in sorted(unasked.items()):
        print("rules: the calls of %s (%s) are not asked: %s" % (key, " ".join(models), why))
    for p in problems:
        print("rules: " + p)
    print("rules: %d questions about %d apps, %d problems" % (len(jobs), len(keys), len(problems)))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
