#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The network API's inputs (POST /v1/input/hdmiN) on every family: home and the HDMI
ports the Source key steps through (the TV input list), never the power-on source row. The MT9681 menu has no such row
(its platform menu file removes it), so hdmi1..3 answered 404 on the X50 (Lumen 1.0.10-beta32), and Play 6
names its one port "hdmi". MenuRemote and SourceKey are Android classes: this checks their exact lines.
  python3 check.py GSI_ROOT"""
import os
import sys

G = sys.argv[1]
FAILS = []


def read(*p):
    with open(os.path.join(G, *p), encoding="utf-8") as f:
        return f.read()


def check(what, ok):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILS.append(what)


mr = read("apps", "core", "lumen-menu", "src", "org", "lumen", "projector", "panel", "MenuRemote.java")
start = mr.find("public List<String> inputs()")
body = mr[start:mr.find("\n    }\n", start)] if start >= 0 else ""
check("MenuRemote.inputs: home first", "out.add(HOME);" in body)
check("MenuRemote.inputs: every port of the TV input list as hdmiN (SourceKey.ports)",
      "for (int p : SourceKey.ports(app)) out.add(HDMI + p);" in body)
check("MenuRemote.inputs: not the power-on source options", "HdmiPorts.BOOT_SOURCE" not in body)
check("MenuRemote.input(id): an hdmiN id opens port N through SourceKey.openPort",
      "Integer.parseInt(input.substring(HDMI.length()))" in mr and "SourceKey.openPort(app, port, WHY)" in mr)
key = read("apps", "core", "lumen-source", "src", "org", "lumen", "source", "SourceKey.java")
check("SourceKey.ports: the ports of the TV input list, as the Source key and openPort read them",
      "public static int[] ports(Context c)" in key and "return SourceInputs.read(c).ports();" in key)
print(("ok   " if not FAILS else "FAIL ") + "remote_inputs: %d red" % len(FAILS))
sys.exit(1 if FAILS else 0)
