#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""What sign_apps.py refuses before it looks for a key. Made-up packages, no key and no signature."""
import hashlib
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import sign_apps  # noqa: E402

HEAD = "key\tapp\tpackage\tcode\tversion\tmodels\tsize\tsha256\ttmdb\n"
bad = 0


def package(top, rows, change=None):
    os.makedirs(top)
    lines = []
    for key, app, models, content, tmdb in rows:
        with open(os.path.join(top, key + ".apk"), "wb") as f:
            f.write(change if change and key == "Home" else content)
        lines.append("\t".join([key, app, "p", "1", "1.0", models, str(len(content)), hashlib.sha256(content).hexdigest(), tmdb]))
    with open(os.path.join(top, "apps.tsv"), "w") as f:
        f.write(HEAD + "\n".join(lines) + "\n")
    return top


def ask(name, want, top, model, apps, *more):
    global bad
    try:
        got = {a: os.path.basename(p) for a, p in sign_apps.listed(top, model, apps, *more).items()}
    except SystemExit as e:
        got = str(e)
    good = want in got if isinstance(want, str) and isinstance(got, str) else got == want
    print("%s %s%s" % ("ok  " if good else "FAIL", name, "" if good else ": " + str(got)))
    bad += not good


with tempfile.TemporaryDirectory() as t:
    rows = [("Home", "LumenHome", "m1,m2", b"home", "tmdb_key"), ("S1", "LumenSetup", "m1", b"one", "-"), ("S2", "LumenSetup", "m2", b"two", "-")]
    top = package(os.path.join(t, "a"), rows)
    ask("each model gets its own package of an app", {"LumenHome": "Home.apk", "LumenSetup": "S2.apk"}, top, "m2", ["LumenHome", "LumenSetup"])
    ask("an app without a package for the model", "m3 signs LumenSetup, and no package", top, "m3", ["LumenSetup"])
    ask("another file than the list says", "is not the package of its list", package(os.path.join(t, "b"), rows, b"other"), "m1", ["LumenHome"])
    ask("one that is signed", "is signed already", package(os.path.join(t, "c"), [("Home", "LumenHome", "m1", b"x APK Sig Block 42 x", "tmdb_key")]), "m1", ["LumenHome"])
    bare = package(os.path.join(t, "d"), [("Home", "LumenHome", "m1", b"home", "-")])
    ask("a Home without posters", "no key of the film database", bare, "m1", ["LumenHome"])
    ask("unless that is meant", {"LumenHome": "Home.apk"}, bare, "m1", ["LumenHome"], True)
    ask("no list", "./gradlew apps makes it", os.path.join(t, "none"), "m1", ["LumenHome"])
print("sign_apps_test: %s" % ("%d FAILED" % bad if bad else "all good"))
sys.exit(1 if bad else 0)
