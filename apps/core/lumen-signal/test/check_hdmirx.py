#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The HDMI receiver bridge may only ever read the node or write the exact bytes "help" (2026-11-18): every other
command of /proc/utopia_mdb/HDMIRX (fixedeq, hdmiloglevel, hpddelay, rst, ptg, set_edid) and its conf node write the
hardware. Checks the script, its rc, the app side and the model data that ship it. test/run.sh runs it."""
import glob
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.dirname(HERE)
G = os.path.abspath(os.path.join(MOD, "..", "..", ".."))
bad = []


def ok(what, cond):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        bad.append(what)


def read(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def code_of(java):
    """Java source without comments (a comment may name the node, code may not)."""
    return re.sub(r"//[^\n]*", "", re.sub(r"/\*.*?\*/", "", java, flags=re.S))


sh = read(os.path.join(MOD, "image/lumen_hdmirx.sh"))
code = [l for l in sh.splitlines() if l.strip() and not l.lstrip().startswith("#")]
ok("script: one HELP constant, exactly help", [l for l in code if l.startswith("HELP=")] == ["HELP=help"])
ok("script: NODE is the receiver node", [l for l in code if l.startswith("NODE=")] == ["NODE=$R/proc/utopia_mdb/HDMIRX"])
ok("script: utopia_mdb named only in NODE", [l for l in code if "utopia_mdb" in l] == ["NODE=$R/proc/utopia_mdb/HDMIRX"])
writes = [l.strip() for l in code if re.search(r'>>?\s*"?\$NODE', l) or ("$NODE" in l and "tee" in l)]
ok("script: the only write to the node is printf '%s' \"$HELP\"",
   writes == ['printf \'%s\' "$HELP" > "$NODE" 2>/dev/null'])
reads = [l.strip() for l in code if "$NODE" in l and not l.startswith("NODE=")]
ok("script: the node is otherwise only tested and read",
   sorted(reads) == sorted(['[ -e "$NODE" ] || answer none', 'cat "$NODE" > /dev/null 2>&1',
                             'printf \'%s\' "$HELP" > "$NODE" 2>/dev/null']))
WRITE_CMDS = re.compile(r"\b(fixedeq|hdmiloglevel|hpddelay|rst|ptg|set_edid|output=|riuinfo|WordW|dd)\b")
ok("script: no receiver write command outside comments", not any(WRITE_CMDS.search(l) for l in code))
ok("script: the floor between dumps is 0.9 s", "MIN_GAP_CS=90" in code)
# the models the script serves: every registry model whose signal.tsv (its own or its family's) lists hdmi_format and
# that has an image recipe (not image=none), so a new model is data only
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import devices as _devices  # noqa: E402
import layered as _layered  # noqa: E402
want_models = set()
for _c, _d in _devices.load(G).items():
    _t = _layered.find(os.path.join(G, "devices", _c, "device.conf"), "signal.tsv")
    if _d.get("image") != "none" and _t and re.search(r"^hdmi_format\t", read(_t), re.M):
        want_models |= set(_d["models"])
_m = [l for l in code if l.startswith('MODELS="')]
have_models = set(_m[0].split("=", 1)[1].strip('"').split()) if len(_m) == 1 else None
# plus the codes an image puts on the list itself at compose (derive addcodes, var.ADD_CODE: tools/devices/layered.py)
if have_models is not None:
    have_models |= set(_layered.added_codes(G))
ok("script: MODELS = the registry models with hdmi_format and an image (%s)" % " ".join(sorted(want_models ^ (have_models or set()))),
   have_models == want_models)
ok("script: token checked before use", code.index('case "$req" in \'\'|*[!0-9a-z-]*) exit 0 ;; esac') < 
   min(i for i, l in enumerate(code) if "answer()" in l))
rc = read(os.path.join(MOD, "image/lumen_hdmirx.rc"))
rcc = [l.rstrip() for l in rc.splitlines() if l.strip() and not l.startswith("#")]
ok("rc: exact content", rcc == ["on boot", "    mkdir /dev/lumen_hdmirx 0755 root system",
                               "on property:sys.lumen.hdmirx.req=* && property:sys.boot_completed=1",
                               "    start lumen_hdmirx",
                               "service lumen_hdmirx /system/bin/sh /system/etc/lumen/lumen_hdmirx.sh",
                               "    user root", "    group root system log", "    seclabel u:r:su:s0", "    oneshot",
                               "    disabled"])
java = code_of(read(os.path.join(MOD, "src/org/lumen/signal/HdmiRxBridge.java")))
ok("app side: never touches the node itself", "utopia_mdb" not in java and "/proc/" not in java)
for j in [j for top in ("apps", "vendors", "support/apps") for j in glob.glob(os.path.join(G, top, "**/*.java"), recursive=True)]:
    if "/test/" in j:
        continue
    t = code_of(read(j))
    if "utopia_mdb" in t:
        bad.append("names the receiver node: " + os.path.relpath(j, G))
ok("no app code opens /proc/utopia_mdb", not [b for b in bad if b.startswith("names the receiver node")])
# model data: hdmi_format only where the image ships the bridge
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402  (a model's data: its own file, else its family's, devices/README.md)
for c in sorted(os.listdir(os.path.join(G, "devices"))):
    dconf = os.path.join(G, "devices", c, "device.conf")
    tsv = layered.find(dconf, "signal.tsv") if layered.exists(dconf) else None
    if not tsv or layered.effective(dconf).get("image") == "none":   # image=none: no image recipe yet
        continue
    has = re.search(r"^hdmi_format\t", read(tsv), re.M) is not None
    conf = os.path.join(G, "devices", c, "build.conf")
    cf = layered.text(conf) if layered.exists(conf) else ""
    # the steps file the build.conf names (the X50 family shares devices/g0111/image/steps.tsv)
    m = re.search(r"^steps=(\S+)", cf, re.M)
    steps = os.path.join(G, m.group(1) if m else "devices/%s/image/steps.tsv" % c)
    st = read(steps) if os.path.exists(steps) else ""
    # the tar recipe (Z9X: tar_add PATH FILE MODE), the tree recipe (HB: install MODE FILE {sys}/PATH) or the place
    # recipe (X50 family: place FILE {sys}/PATH MODE)
    ships = "apps/core/lumen-signal/image/lumen_hdmirx.rc" in cf and "apps/core/lumen-signal/image/lumen_hdmirx.sh" in cf \
        and ("system/etc/init/lumen_hdmirx.rc\tlumen_hdmirx.rc" in st
             or "\tinstall\t0644\tlumen_hdmirx.rc\t{sys}/etc/init/lumen_hdmirx.rc" in st
             or "\tplace\tlumen_hdmirx.rc\t{sys}/etc/init/lumen_hdmirx.rc\t0644\t" in st) \
        and ("system/etc/lumen/lumen_hdmirx.sh\tlumen_hdmirx.sh\t755" in st
             or "\tinstall\t0755\tlumen_hdmirx.sh\t{sys}/etc/lumen/lumen_hdmirx.sh" in st
             or "\tplace\tlumen_hdmirx.sh\t{sys}/etc/lumen/lumen_hdmirx.sh\t0755\t" in st)
    ok("%s: hdmi_format %s and the image %s the bridge" % (c, "listed" if has else "not listed",
                                                           "ships" if ships else "does not ship"), has == ships)
    if has:
        ok("%s: hdmi_format names its port map" % c, re.search(r"^hdmi_format\t[^\t]*\bports=\d:\d(,\d:\d)*\b", read(tsv), re.M)
           is not None)
print(("ok   " if not bad else "FAIL ") + "check_hdmirx: %d problems" % len(bad))
sys.exit(1 if bad else 0)
