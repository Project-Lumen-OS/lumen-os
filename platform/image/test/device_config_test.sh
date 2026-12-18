#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Host test of the DeviceConfig values of every image (platform/image/lumen_device_config.rc): absolute volume over
# HDMI-CEC (AVB) cannot start on any model (2026-12-15: none, as stock).
#   sh platform/image/test/device_config_test.sh          (DEVICE_CONFIG_ROOT=DIR: a copy of the tree, the mutants)
# Red when any link of the chain is gone:
#   1. the rc stores hdmi_control/enable_numeric_soundbar_volume_ui_on_tv = false as the key's default at every boot
#      completed, as root through /system/bin/device_config, and no other file an image is built from names that key
#      (rc, sh, xml, prop, conf and Java files, base patches and image recipes under platform/, vendors/, devices/ and
#      lineage/patches/, the recipes' check of the rc's line aside; test folders, test scripts and research notes are
#      not image files, nor is anything under tools/, such as service_oom's EXEC table); the namespace and key are
#      the ones LineageOS 21 reads (frameworks/base services/core/java/com/android/server/hdmi: Constants
#      DEVICE_CONFIG_FEATURE_FLAG_TV_NUMERIC_SOUNDBAR_VOLUME_UI, DeviceConfigWrapper NAMESPACE_HDMI_CONTROL, default true
#      in HdmiControlService.initService and its listener);
#   2. lineage/patches/hdmi/0003 still turns both ways AVB starts on a TV (the <Set Audio Volume Level> query and
#      startNewAvbAudioStatusAction) into "the soundbar does not support <Set Audio Volume Level>" without starting the
#      action, so only the adjust-only kind remains, which the flag of 1 gates;
#   3. every model with an image takes a base that carries the hdmi patch set: the [base] table its base pin names in its
#      source line (kt base-origin) lists hdmi in its patches, or (an old base, build.conf framework=) the image takes
#      the services.jar fix of tools/base_patch (framework.tsv rows of that base, built from every lineage/patches/hdmi
#      patch); a model with neither is red;
#   4. every image recipe checks the rc's line and places it at /system/etc/init/lumen_device_config.rc
#      (tools/build/build.py DEVICE_CONFIG checks each device's variants).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
G=${DEVICE_CONFIG_ROOT:-$(cd "$HERE/../../.." && pwd)}
python3 -B - "$G" <<'PY'
import os
import re
import subprocess
import sys

G = sys.argv[1]
RC = "platform/image/lumen_device_config.rc"
PATCH = "lineage/patches/hdmi/0003-hdmi-no-set-audio-volume-level.patch"
NS, KEY = "hdmi_control", "enable_numeric_soundbar_volume_ui_on_tv"
LINE = "    exec_background u:r:su:s0 root root -- /system/bin/device_config put %s %s false default" % (NS, KEY)
DEST = "{sys}/etc/init/lumen_device_config.rc"
fails, oks = [], 0


def ok(what, cond):
    global oks
    if cond:
        oks += 1
    else:
        fails.append(what)


def read(rel):
    p = os.path.join(G, rel)
    return open(p, encoding="utf-8").read() if os.path.isfile(p) else ""


def layered(*args):
    r = subprocess.run([sys.executable, "-B", os.path.join(G, "tools/devices/layered.py")] + list(args), cwd=G,
                       capture_output=True, text=True)
    return r.returncode, r.stdout


# 1. the rc
rc = read(RC)
lines = [l for l in rc.split("\n") if l.strip() and not l.lstrip().startswith("#")]
ok("rc: one action, on property:sys.boot_completed=1, with the one line", lines == ["on property:sys.boot_completed=1", LINE])
# the one place: no other file an image is built from names the key (a second writer, a staged prop, a recipe row that
# runs device_config, a base patch); read from the files, not from git, so the mutants' copy is checked the same way
IMAGE_TOPS = ("platform", "vendors", "devices", "lineage/patches")
IMAGE_EXT = (".rc", ".sh", ".xml", ".prop", ".conf", ".patch", ".diff", ".java")
NOT_IMAGE = {"test", "tests", "research", "build", "__pycache__", ".git"}
RC_CHECK = re.compile(r"^[^\t]*\tline\tlumen_device_config\.rc\t")


def image_file(d, f):
    if re.search(r"_(test|mutate)\.\w+$", f):
        return False
    return f.endswith(IMAGE_EXT) or "prop" in f or (os.path.basename(d) == "image" and f.endswith(".tsv"))


others, scanned = [], 0
for top in IMAGE_TOPS:
    for d, ds, fs in os.walk(os.path.join(G, top)):
        ds[:] = sorted(x for x in ds if x not in NOT_IMAGE)
        for f in sorted(fs):
            p = os.path.join(d, f)
            rel = os.path.relpath(p, G)
            if rel == RC or not os.path.isfile(p) or not image_file(d, f):
                continue
            scanned += 1
            with open(p, encoding="utf-8", errors="replace") as fh:
                for n, l in enumerate(fh, 1):
                    if KEY in l and not RC_CHECK.match(l):
                        others.append("%s:%d: %s" % (rel, n, l.strip()))
ok("image files scanned (%d)" % scanned, scanned >= 100)
ok("no other image file names %s/%s: %s" % (NS, KEY, others), not others)

# 2. patch 0003: both ways in, marked unsupported, neither starts the action
p = read(PATCH)
added = "\n".join(l[1:] for l in p.split("\n") if l.startswith("+") and not l.startswith("+++"))
q = re.search(r"void querySetAudioVolumeLevelSupport\(int targetAddress\) \{(.*?)\n    \}", added, re.S)
s = re.search(r"void startNewAvbAudioStatusAction\(int targetAddress\) \{(.*?)\n    \}", added, re.S)
ok("0003: the TV overrides querySetAudioVolumeLevelSupport", q is not None)
ok("0003: the query marks the soundbar unsupported and starts no discovery",
   q is not None and "setAudioVolumeLevelUnsupported(targetAddress)" in q.group(1) and "super." not in q.group(1)
   and "Action(" not in q.group(1))
ok("0003: the TV overrides startNewAvbAudioStatusAction", s is not None)
ok("0003: a soundbar that reports support is marked unsupported and the action is not started",
   s is not None and re.search(r"if \(setAudioVolumeLevelUnsupported\(targetAddress\)\) \{\s*"
                               r"mService\.checkAndUpdateAbsoluteVolumeBehavior\(\);\s*return;\s*\}", s.group(1)) is not None)
ok("0003: the mark is FEATURE_NOT_SUPPORTED", ".setSetAudioVolumeLevelSupport(FEATURE_NOT_SUPPORTED)" in added)

# 3. every model with an image: a base with the hdmi patch set
names = subprocess.run([sys.executable, "-B", os.path.join(G, "tools/devices/devices.py"), "names"], cwd=G,
                       capture_output=True, text=True).stdout.split("\n")
codes = sorted({l.split("\t")[0].lower() for l in names if l.strip()})
ok("devices.py names lists the models", len(codes) >= 20)
models = 0
for c in codes:
    conf = "devices/%s/build.conf" % c
    if layered("--exists", conf)[0] != 0:
        continue                        # no image of its own (a registry row only)
    rcode, out = layered(conf)
    vals = dict(l.split("=", 1) for l in out.split("\n") if "=" in l)
    pin, fw = vals.get("base_pin", ""), vals.get("framework", "")
    models += 1
    if fw:
        fwt = read("tools/base_patch/framework.tsv")
        ok("%s: services.jar fix of base %s pinned" % (c, fw),
           re.search(r"^file\t%s\tsystem/framework/services\.jar\t" % re.escape(fw), fwt, re.M) is not None)
        ok("%s: the services.jar fix is built from lineage/patches/hdmi" % c,
           "lineage/patches/hdmi" in read("tools/base_patch/services.py"))
        continue
    m = re.search(r"^source\s+(\S+)\s+[0-9a-f]{64}\s*$", read(pin), re.M) if pin and pin != "none" else None
    ok("%s: its base pin %r names the [base] table it was built from" % (c, pin), m is not None)
    if m is None:
        continue
    d = m.group(1)
    toml = os.path.join(d, os.path.basename(d) + ".toml")
    if os.path.isfile(os.path.join(G, toml)):
        t = re.search(r"^patches\s*=\s*'([^']*)'", read(toml), re.M)
        patches = t.group(1).split() if t else []
    else:
        patches = dict(l.split("=", 1) for l in layered(os.path.join(d, "base.conf"))[1].split("\n")
                       if "=" in l).get("patches", "").split()
    ok("%s: the base table of %s carries the hdmi patch set (%s)" % (c, d, " ".join(patches)), "hdmi" in patches)
ok("models with an image checked (%d)" % models, models >= 20)

# 4. every image recipe checks and places the rc
recipes = sorted(os.path.relpath(os.path.join(d, f), G) for top in ("devices", "vendors")
                 for d, _, fs in os.walk(os.path.join(G, top)) for f in fs
                 if f == "steps.tsv" and os.path.basename(d) == "image")
ok("image recipes found (%d)" % len(recipes), len(recipes) >= 6)
for r in recipes:
    rows = [l.split("\t") for l in read(r).split("\n") if l and not l.startswith("#")]
    placed = any(len(f) >= 4 and ((f[1] == "install" and f[3:5] == ["lumen_device_config.rc", DEST]) or
                                  (f[1] == "place" and f[2:4] == ["lumen_device_config.rc", DEST]))
                 for f in rows)
    checked = any(len(f) == 4 and f[1] == "line" and f[2] == "lumen_device_config.rc" and f[3] == LINE for f in rows)
    ok("%s: places lumen_device_config.rc at %s" % (r, DEST), placed)
    ok("%s: checks the rc's line" % r, checked)

for f in fails:
    print("FAIL " + f)
print("device_config: %d ok, %d failed" % (oks, len(fails)))
sys.exit(1 if fails else 0)
PY
