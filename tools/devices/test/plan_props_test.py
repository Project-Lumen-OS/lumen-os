#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""What the plan of every model writes into the product build.prop, the file that init reads last (tools/devices/image_plan.py). image_plan_test.py asks
whether a plan forgets something, and this one reads the lines themselves:

1. ro.adb.secure is 1 and nothing else. The vendors set 0, so a plan that says nothing is an error. Debugging over USB is off, and no line
   opens a port for adb. The lines of a test image are in the same files, and a wrong condition would bring them back.
2. The version code is the one of the version. The Store and the updater compare it, and with 0 or without one a projector would lose every
   module. Not every recipe asks its finished image for it.

Both are also asked of plans and files with a mistake.   python3 -B tools/devices/test/plan_props_test.py
"""
import copy
import os
import re
import sys

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import image_plan  # noqa: E402

PRODUCT = "product/etc/build.prop"
KEYS = ("ro.adb.secure", "persist.sys.usb.config", "ro.lumen.version_code")


def text(rel, changed):
    if rel in changed:
        return changed[rel]
    with open(os.path.join(G, rel), encoding="utf-8", errors="replace") as f:
        return f.read()


def holds(when, flags):
    """A condition of a recipe with conditions: all of a,b and one of a|b, and ! is not."""
    return when == "*" or all(any((t[1:] not in flags) if t.startswith("!") else t in flags for t in term.split("|")) for term in when.split(","))


def lines(p, changed):
    """The lines that the plan writes into the product build.prop."""
    out = [r["value"] for r in p.has("line", path=PRODUCT)]
    for r in p.has("edit"):
        files = [f for f in r["source"].split(",") if f not in ("", "-")]
        if r["by"] in ("props-block", "props-play6"):      # a recipe with conditions, and the texts that it takes lines of
            names = {os.path.basename(f): f for f in files}
            names.update({"{PROPF}": files[1], "{LPROPF}": files[2]})
            for row in (x.split("\t") + [""] * 4 for x in text(files[0], changed).splitlines() if x and not x.startswith("#")):
                if not holds(row[0], p.flags):
                    continue
                if row[1] == "line":
                    out.append(row[2])
                elif row[1] in ("rows", "text"):
                    drop = re.compile(row[3]) if row[3] else None
                    out += [x for x in text(names[row[2]], changed).splitlines() if x and not x.startswith("#") and not (drop and drop.search(x))]
        elif r["by"].startswith("props") and r["path"] == PRODUCT:      # one edit in each line, + is a line that is added
            out += [x[1:] for f in files for x in text(f, changed).splitlines() if x.startswith("+")]
    return out


def problems(p, changed):
    said = lines(p, changed)
    values = {k: [x.split("=", 1)[1] for x in said if x.startswith(k + "=")] for k in KEYS}
    secure, usb, code = (values[k] for k in KEYS)
    out = []
    if set(secure) != {"1"}:
        out.append("ro.adb.secure is %s" % (secure or "not said"))
    if not usb or any("adb" in v for v in usb):
        out.append("persist.sys.usb.config is %s" % (usb or "not said"))
    out += ["%s opens a port" % x for x in said if re.match(r"(service|persist)\.adb\.tcp\.port=", x)]
    if not code or any(v not in ("@VC@", "{vcode}") for v in code):
        out.append("the version code is %s" % (code or "not said"))
    return out


def main():
    plans, bad = {m: image_plan.plan(m) for m in image_plan.models()}, []
    for m, p in plans.items():
        bad += ["%s: %s" % (m, x) for x in problems(p, {})]
    x50, hb, play6 = "devices/g0111/image/x50_prop_pub.txt", "devices/g0130/image/props.tsv", "devices/g0058/image/props.tsv"
    for model, file, old, new, want in (
            ("g0111", x50, "+ro.adb.secure=1", "+ro.adb.secure=0", "ro.adb.secure is ['0']"),
            ("g0111", x50, "+ro.adb.secure=1\n", "", "ro.adb.secure is not said"),
            ("g0111", x50, "+persist.sys.usb.config=none", "+persist.sys.usb.config=adb", "persist.sys.usb.config is ['adb']"),
            ("g0111", x50, "+ro.lumen.version_code=@VC@", "+ro.lumen.version_code=0", "the version code is ['0']"),
            ("g0130", hb, "|service\\.adb\\.tcp\\.port=.*)$", ")$", "opens a port"),
            ("g0130", hb, "lumen\tline\tro.lumen.version_code={vcode}\n", "", "the version code is not said"),
            ("g0058", play6, "rel\tline\tro.adb.secure=1\n", "", "ro.adb.secure is not said")):
        before = text(file, {})
        if old not in before:
            bad.append("the mistake for %s does not fit: %r" % (model, old))
        elif not any(want in x for x in problems(plans[model], {file: before.replace(old, new, 1)})):
            bad.append("not refused: %s with %r in %s" % (model, new, file))
    for model in ("g0058", "g0130"):       # without this flag it is the plan of a test image
        q = copy.deepcopy(plans[model])
        q.flags.discard("rel")
        if not any("opens a port" in x for x in problems(q, {})):
            bad.append("not refused: %s as a test image" % model)
    for x in bad:
        print("FAIL " + x)
    print("plan_props_test: %d plans, %d failed" % (len(plans), len(bad)))
    return 1 if bad or len(plans) < 26 else 0


if __name__ == "__main__":
    sys.exit(main())
