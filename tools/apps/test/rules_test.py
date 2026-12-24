#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""rules.py on a small made-up set of apps: what it asks about whom, and that nothing it cannot ask gets lost.
The checks behind it have tests of their own (tools/devices/test/check_aidl_hal_test.sh, the suite lumen-menu)."""
import contextlib
import io
import os
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import rules  # noqa: E402

ROOT = rules.ROOT
bad = 0
MODELS = {
    "m1": {"hal_check": "aidl-table", "apps": [("apps/one", "a")], "hal_codes": "none"},
    "m2": {"hal_check": "aidl-table", "apps": [("apps/one", "a")], "hal_codes": "none"},
    "m3": {"hal_check": "none", "apps": [], "hal_codes": "none"},
    "m4": {"hal_check": "play6-hidl", "apps": [("vendors/v/four", "none")], "hal_codes": "no/such/table.tsv"},
}
TREES = {"One": ("AppOne", "apps/one", "m1,m2"), "Four": ("AppFour", "vendors/v/four", "m4"), "Rest": ("AppRest", "apps/rest", "m1,m2,m3,m4")}


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


def sources(top, trees=TREES):
    r = os.path.join(top, "reports")
    write(os.path.join(r, "trees.tsv"), "tree\tkey\tapp\n" + "".join("t%s\t%s\t%s\n" % (k, k, v[0]) for k, v in trees.items()) + "tOther\t-\tAppOne\n")
    write(os.path.join(r, "models.tsv"), "model\tapp\tkey\n" + "".join("%s\t%s\t%s\n" % (m, v[0], k) for k, v in trees.items() for m in v[2].split(",")))
    for k, v in trees.items():
        write(os.path.join(r, "lists", "t%s.tsv" % k), "file\tsize\tsha256\torigin\nsrc/A.java\t1\tx\t%s/src/A.java\n" % v[1])
        write(os.path.join(top, "trees", k, "src/A.java"), "")
    return top


def run(top, *words, fails=()):
    """The exit code, what was said, and the questions that a stand-in for the check of the calls has got."""
    asked = []

    def command(root, d, dex, app, allowed, rel):
        asked.append((os.path.basename(app), os.path.exists(os.path.join(app, "src/A.java")), dex and os.path.basename(dex), rel))
        script = os.path.join(top, "check.py")
        write(script, "import sys\nprint('call 7 is banned')\nsys.exit(int(sys.argv[1] in %r))\n" % (tuple(fails),))
        return [script, rel, dex or "-"]

    rules.devices.load = lambda root: {m: dict(d, name=m) for m, d in MODELS.items()}
    rules.check_hal.entries = lambda d: d["apps"]
    rules.check_hal.command = command
    out = io.StringIO()
    with contextlib.redirect_stdout(out):
        code = rules.main(["--sources", top] + list(words))
    return code, out.getvalue(), asked


def ok(name, good, detail=""):
    global bad
    print("%s %s%s" % ("ok  " if good else "FAIL", name, "" if good else "\n" + str(detail)))
    bad += not good


with tempfile.TemporaryDirectory() as t:
    top = sources(os.path.join(t, "a"))
    code, said, asked = run(top)
    ok("the check gets the sources under the name of the app", code == 0 and asked[0] == ("AppOne", True, None, "apps/one"), (code, said, asked))
    ok("the same question is asked once for two models", "rules: 1 questions about 3 apps, 0 problems" in said, said)
    ok("a table that is not here is named with its app and model", "the calls of Four (m4) are not asked: it needs no/such/table.tsv" in said, said)
    code, said, _ = run(top, fails=["apps/one"])
    ok("a banned call names the app, both models and the call", code == 1 and "One of m1 m2: check.py" in said and "call 7 is banned" in said, said)
    code, said, _ = run(sources(os.path.join(t, "b"), {k: v for k, v in TREES.items() if k != "One"}))
    ok("an app that no package has is a problem", code == 1 and "m1: apps/one talks to the vendor interface and is in no package of the model" in said, said)
    twice = dict(TREES, Two=("AppTwo", "apps/one", "m2"))
    code, said, _ = run(sources(os.path.join(t, "c"), twice))
    ok("so is one that is in two packages of a model", code == 1 and "m2: apps/one talks to the vendor interface and is in One and Two" in said, said)
    code, said, asked = run(top, "Rest")
    ok("only the named package is asked", code == 0 and not asked and "0 questions about 1 apps" in said, (said, asked))
    code, said, _ = run(top, "Nobody")
    ok("an unknown package is refused", code == 1 and "no sources of Nobody" in said, said)
    code, said, asked = run(top, "--packages", os.path.join(t, "p"), "One", "Four", "Rest")
    ok("the finished classes are asked by the same tables", code == 0 and asked and {a[2] for a in asked} == {"One.apk"}, asked)
    # the two questions without a model, by their own programs
    keys = os.path.join(top, "trees/Rest/res/xml/global_keys.xml")
    write(keys, "<global_keys version=\"1\"><key keyCode=\"KEYCODE_NO_SUCH\" component=\"nothing\" /></global_keys>")
    code, said, _ = run(top, "Rest")
    ok("a list of keys that Android would not read", code == 1 and "Rest: check_global_keys.py" in said, said)
    os.remove(keys)
    with open(os.path.join(ROOT, "apps/core/lumen-menu/src/org/lumen/menu/FeatureId.java"), encoding="utf-8") as f:
        write(os.path.join(top, "trees/Rest/src/org/lumen/menu/FeatureId.java"), f.read())
    write(os.path.join(top, "trees/Rest/assets/lumen_menu/menu.json"), "{\"features\": {\"no.such_row\": {}}}")
    code, said, _ = run(top, "Rest")
    ok("a menu with a row that nobody has", code == 1 and "unknown feature \"no.such_row\"" in said, said)
print("rules_test: %s" % ("%d FAILED" % bad if bad else "all good"))
sys.exit(1 if bad else 0)
