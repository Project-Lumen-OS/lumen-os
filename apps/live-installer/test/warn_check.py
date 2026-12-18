#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""warn_check.py: the "dark and quiet" warning of the permanent install (2026-11-29).

After Restart the projector starts the XGIMI wipe (light and fans off: the vendor service that drives them does not run
there), then Lumen OS starts for the first time on empty data and may restart again. A Z9X user took that for a dead
projector. The warning says so BEFORE the install and once more on the Restart screen:

  - what_dark holds the maintainer's text in every language folder of the app (the Russian one word for word);
  - InstallActivity shows it in the ready list next to what_1..what_3, in the erase confirmation after confirm_body
    and on the Restart screen after done_body.

    python3 apps/live-installer/test/warn_check.py [APP_DIR]      exit 0 when everything holds
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

TEXT = {
    "values": "During the install the projector restarts several times and may go dark and quiet for a few minutes. "
              "Do not switch it off.",
    "values-ru": "Во время установки проектор несколько раз перезапустится и может на несколько минут погаснуть и "
                 "затихнуть. Не выключайте его.",
}


def method(src, name):
    """The body of method {@code name} (up to the next method at the same indent)."""
    m = re.search(r"\n    (?:\w[\w<>\[\]]* )+" + name + r"\([^)]*\)[^{;]*\{(.*?)\n    \}", src, re.S)
    return m.group(1) if m else ""


def problems(app):
    out = []
    res = os.path.join(app, "res")
    folders = sorted(d for d in os.listdir(res) if d == "values" or d.startswith("values-"))
    for d in folders:
        p = os.path.join(res, d, "strings.xml")
        if not os.path.exists(p):
            continue
        got = {e.get("name"): (e.text or "") for e in ET.parse(p).getroot().iter("string")}
        if "what_dark" not in got:
            out.append(d + ": no what_dark")
        elif d in TEXT and got["what_dark"] != TEXT[d]:
            out.append(d + ": what_dark is not the maintainer's text: " + got["what_dark"])
    for d in TEXT:
        if d not in folders:
            out.append("no folder " + d)
    src = open(os.path.join(app, "src/org/lumen/dsuinstall/InstallActivity.java"), encoding="utf-8").read()
    ready = method(src, "showChecked")
    if not re.search(r"R\.string\.what_3,\s*R\.string\.what_dark\}", ready):
        out.append("showChecked: what_dark is not in the ready list after what_3")
    conf = method(src, "confirmErase")
    if not re.search(r"setMessage\(getString\(R\.string\.confirm_body\)\s*\+\s*\"\\n\\n\"\s*\+\s*getString\(R\.string\.what_dark\)\)",
                     conf):
        out.append("confirmErase: the confirmation does not end with what_dark")
    done = method(src, "showDone")
    if not re.search(r"body\(getString\(R\.string\.done_body\)\);\s*body\(getString\(R\.string\.what_dark\)\);", done):
        out.append("showDone: what_dark does not follow done_body")
    if done.find("what_dark") > done.find("btn_restart") >= 0:
        out.append("showDone: what_dark after the Restart button")
    return out


def main():
    app = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    bad = problems(app)
    for b in bad:
        print("FAIL " + b)
    print("warn_check: %s" % ("FAIL %d" % len(bad) if bad else "OK"))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
