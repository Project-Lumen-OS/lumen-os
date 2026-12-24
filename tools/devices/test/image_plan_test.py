#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Rules that hold for the image of every model, asked of the plans of image-plan (tools/devices/image_plan.py).

The build proves that a plan is what its recipe gives, and asks the finished image many things. These rules are about what
a plan forgets, so nothing in the image can show it:

1. An init file that the plan places may name a file below /system/etc only if the plan makes it. An image without
   /system/etc/empty_dir once started and went back to the other slot after 45 seconds, because a bind mount failed.
2. An image that can be installed for good from Lumen OS Live has the four files that add the Google services.
3. Every image has the files that every image needs (EVERY below), each with the content that is meant.
4. A model that is only started from Lumen OS Live has nothing of the updates and nothing of the installation.
5. No image opens adb to the network, and every plan asks its finished image whether adb wants a permission.
6. No row takes compiled files of the framework away: Android would compile them at the first start, before the watchdog
   of the projector is fed.

Each rule is also asked of a plan with the fault in it, and has to refuse it.

  python3 -B tools/devices/test/image_plan_test.py
"""
import copy
import os
import re
import sys

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import image_plan  # noqa: E402

NAMED = re.compile(r"/system/(etc/[^\s;]+)")
INSTALL = "etc/lumen/lumen_dsu_install.sh"
GOOGLE = ("etc/init/lumen_gapps_addon.rc", "etc/lumen/lumen_gapps_addon.sh", "etc/lumen/gapps_allow.txt",
          "etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml")
EVERY = {
    # the report of a user, and what an update from an image with the old names needs
    "etc/init/lumen_report.rc": "apps/core/lumen-report/image/lumen_report.rc",
    "etc/lumen/lumen_report.sh": "apps/core/lumen-report/image/lumen_report.sh",
    "etc/init/lumen_migrate.rc": "platform/image/lumen_migrate.rc",
    "etc/lumen/lumen_migrate.sh": "platform/image/lumen_migrate.sh",
    "etc/lumen/legacy_names.tsv": "platform/image/lumen_legacy_names.tsv",
    # without the watchdog the Store offers no update of Lumen Core
    "etc/init/lumen_core_watch.rc": "platform/image/lumen_core_watch.rc",
    "etc/lumen/lumen_core_watch.sh": "platform/image/lumen_core_watch.sh",
    "etc/init/lumen_nodes.rc": "platform/image/lumen_nodes.rc",
    "etc/lumen/lumen_nodes.sh": "platform/image/lumen_nodes.sh",
    # without it HDMI-CEC sets an absolute volume on a soundbar
    "etc/init/lumen_device_config.rc": "platform/image/lumen_device_config.rc",
    # it keeps the choice of the user in the row Network debugging
    "etc/init/lumen_adb_net.rc": "devices/g0082/image/v1/lumen_adb_net.rc",
}
UPDATES = re.compile(r"(^|/)(lumen_ota[^/]*|ota_gate\.conf|otacerts\.zip|bootctl|lumen_dsu_install[^/]*|LumenUpdater|LumenDsuInstall)(/|$)")
# how a text among the inputs of a check asks for the permission of adb
ADB = re.compile(r"\badb-public\b|\bprop-is\b.*\bro\.adb\.secure\t1\b|\blast-prop\b.*\bro\.adb\.secure:1\b|^\S+\tline\tro\.adb\.secure=1$", re.M)


def text(rel):
    with open(os.path.join(G, rel), encoding="utf-8", errors="replace") as f:
        return f.read()



def problems(p):
    out, files = [], p.files()
    made = {r["path"].strip("/") for r in p.rows if r["operation"] in ("file", "empty", "directory", "link", "edit", "present")}
    for path, source in sorted(files.items()):
        if not path.endswith(".rc"):
            continue
        section = ""
        for line in text(source).splitlines():
            line = line.split("#", 1)[0]
            if line.strip().startswith(("on ", "service ", "import ")):
                section = line.strip()
            if section.startswith("on ") and "property:" in section:
                continue   # the properties of the image decide
            for name in NAMED.findall(line):
                name = name.rstrip("/")
                if name not in made and not any(m.startswith(name + "/") for m in made):
                    out.append("%s names /system/%s, which no row makes" % (source, name))
    if INSTALL in files:
        out += ["the installation has no %s" % f for f in GOOGLE if f not in made]
    out += ["%s is not %s but %s" % (path, want, files.get(path)) for path, want in EVERY.items() if files.get(path) != want]
    placed = [r["path"] for r in p.rows if r["operation"] in ("file", "empty", "link")]
    if "liveonly" in p.flags:
        out += ["Live only, but it has %s" % path for path in placed if UPDATES.search(path)]
    out += ["it opens adb to the network: %s" % path for path in placed if "netadb" in path.lower()]
    asked = any(r["path"] == "product/etc/build.prop" and r["value"] == "ro.adb.secure=1" for r in p.has("line", "final"))
    for r in p.rows:
        if asked or r["operation"] not in ("check", "edit"):
            continue
        for source in r["source"].split(","):
            if source.endswith(".tsv") and os.path.isfile(os.path.join(G, source)):
                rows = [x for x in text(source).splitlines() if x and x[0] != "#"]
                asked = asked or any(ADB.search(x) for x in rows)
    if not asked:
        out.append("nothing asks whether adb wants a permission")
    out += ["it takes compiled files of the framework: %s" % r["path"] for r in p.rows
            if r["operation"] == "remove" and re.search(r"(^|/)framework/oat(/|$)", r["path"])]
    return out


bad = checks = 0


def ok(what, good):
    global bad, checks
    checks += 1
    if not good:
        bad += 1
        print("FAIL " + what)


def main():
    plans = {m: image_plan.plan(m) for m in image_plan.models()}
    ok("there are plans", len(plans) > 25)
    for m, p in plans.items():
        found = problems(p)
        ok("%s: %s" % (m, "; ".join(found)), not found)
    ok("a model that is only started from Lumen OS Live", any("liveonly" in p.flags for p in plans.values()))
    ok("a model that can be installed for good", any(INSTALL in p.files() for p in plans.values()))

    def refused(what, words, change, fits=lambda p: True):
        tried = 0
        for m, p in plans.items():
            if not fits(p):
                continue
            tried += 1
            q = copy.deepcopy(p)
            change(q)
            ok("%s, %s: not refused" % (m, what), any(words in x for x in problems(q)))
        ok("%s: no plan to try it on" % what, tried)

    def without(path):
        def change(p):
            p.rows = [r for r in p.rows if r["path"].strip("/") != path]
        return change

    def more(operation, path):
        def change(p):
            p.rows.append(dict(dict.fromkeys(image_plan.COLUMNS, "-"), operation=operation, path=path, source="made/x"))
        return change

    refused("no empty_dir", "names /system/etc/empty_dir", without("etc/empty_dir"), lambda p: any(r["path"] == "etc/empty_dir" for r in p.rows))
    for path in GOOGLE:
        refused("no " + path, "the installation has no " + path, without(path), lambda p: INSTALL in p.files())
    for path in EVERY:
        refused("no " + path, path + " is not", without(path))
    live = lambda p: "liveonly" in p.flags   # noqa: E731
    for path in ("etc/lumen/ota_gate.conf", "etc/security/otacerts.zip", "bin/bootctl", "etc/init/lumen_ota.rc", INSTALL):
        refused("Live only with " + path, "Live only, but it has " + path, more("file", path), live)
    refused("a file that opens adb", "opens adb to the network", more("file", "etc/init/lumen_netadb.rc"))

    def silent(p):
        p.rows = [r for r in p.rows if r["operation"] not in ("check", "edit") and r["value"] != "ro.adb.secure=1"]
    refused("nobody asks about adb", "nothing asks whether adb", silent)
    refused("compiled files go", "compiled files of the framework", more("remove", "framework/oat/arm64/services.odex"))
    print("image_plan_test: %d plans, %d checks, %d failed" % (len(plans), checks, bad))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
