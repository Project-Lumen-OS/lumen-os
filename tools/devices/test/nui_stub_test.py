#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The native-UI fifo stub (vendors/xgimi/image/nui_fifo.sh) answers "ok" only on the models whose mask Lumen draws, and refuses
on every other model, above all the X50 family, whose vendor expects the stock nativeui to draw the mask.

The models are not listed here: they are those whose image has the stub and whose menu has the row of eye protection. So a
row of a model that the stub refuses (the switch would be refused for ever) is red, and so is an answer "ok" on a model
without the row. Each rule must also fail on a broken copy of the script.

  python3 tools/devices/test/nui_stub_test.py
"""
import os
import re
import sys

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "../../.."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402  the descriptors: a file, else its table in the folder's TOML
sys.path.insert(0, os.path.join(G, "tools", "apps"))
import lumen_apps  # noqa: E402  the finished menu of a model
NUI = os.path.join(G, "vendors/xgimi/image/nui_fifo.sh")
PLANS = os.path.join(G, "image-plan/layer/plans")


def registry_models(codename):
    for line in layered.open_text(os.path.join(G, "devices", codename, "device.conf")):
        if line.startswith("models="):
            return set(line.split("=", 1)[1].split())
    return set()


def drawn_models():
    """The codes of the models whose image has the stub and whose menu has eye protection."""
    out = set()
    for name in sorted(os.listdir(PLANS)):
        with open(os.path.join(PLANS, name), encoding="utf-8") as f:
            if "\tetc/xgimi/lumen_nui_fifo.sh\t" not in f.read():
                continue
        codename = name[:-len(".tsv")]
        if "eye" in lumen_apps.menu(os.path.join(G, "devices", codename, "menu.json"))["features"]:
            out |= registry_models(codename)
    return out


def family_models():
    src = open(os.path.join(G, "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModel.java"), encoding="utf-8").read()
    return set(re.findall(r'\("g0\d+", "(G\d+)"', src))


def problems(text, want):
    bad = []
    m = re.search(r"case \$\(getprop ro\.boot\.xgimi\.modelname\) in\n\s*([A-Z0-9|]+)\) OWN=1 ;;\n\s*\*\) OWN=0 ;;", text)
    if not m:
        return ["no model switch: OWN=1 for a list of models, OWN=0 for every other"]
    acked = set(m.group(1).split("|")) | set(layered.added_codes(G))   # the codes an image adds at compose
    if acked - want:
        bad.append("ok for %s, whose menu has no eye protection" % sorted(acked - want))
    if want - acked:
        bad.append("the menu offers eye protection on %s, where every request is refused" % sorted(want - acked))
    foreign = acked & (family_models() - want)                # the family models that draw with the stock nativeui
    if foreign:
        bad.append("an X50 family model gets the ack: %s" % sorted(foreign))
    body = text[m.end():]
    ok_reply = body.find('print -nr -- "$a;$g;ok;0" >&4')
    ready = body.find("setprop sys.lumen.nui_fifo ready")
    card = body.find("setprop sys.lumen.eyecard 1")              # the app's own eye card (RS30 3.5, 2026-12-07)
    if body.count("if [ $OWN = 1 ]; then") != 3:
        bad.append("the ready prop, the ok reply and the eye card prop are not each behind OWN=1")
    for what, at in (("ok reply", ok_reply), ("ready prop", ready), ("eye card prop", card)):
        gate = body.rfind("if [ $OWN = 1 ]; then", 0, at)
        if at < 0 or gate < 0 or "else" in body[gate:at] or "fi\n" in body[gate:at]:
            bad.append("the %s is not inside the OWN=1 branch" % what)
    refusals = re.findall(r'else\n\s*print -nr -- "([^"]*)" >&4', body)
    if len(refusals) != 1:
        bad.append("no refusal reply for the other models")
    elif ";0" in refusals[0].replace("$a", "1") or "ok" in refusals[0]:
        bad.append("the refusal %r reads as a success to the vendor (';0')" % refusals[0])
    if 'setprop sys.lumen.nui_fifo refused' not in body:
        bad.append("sys.lumen.nui_fifo does not say refused on another model")
    return bad


def main():
    text = open(NUI, encoding="utf-8").read()
    want = drawn_models()
    fails = 0
    got = problems(text, want)
    for b in got:
        print("FAIL " + b)
    fails += bool(got)
    if not got:
        print("ok   lumen_nui_fifo.sh acks only the stub models " + ", ".join(sorted(want)))
    mutants = {
        "ack everywhere": ("  *) OWN=0 ;;", "  *) OWN=1 ;;"),
        "x50 acked": ("G0082|G0130", "G0082|G0111|G0130"),
        "play 6 dropped": ("|G0058|", "|"),
        "eye card for everyone": ("  if [ $OWN = 1 ]; then                        # the vendor's eye card", "  if true; then  # the vendor's eye card"),
        "refusal says ok": ('"$a;none;refused;1"', '"$a;none;ok;0"'),
        "ready for everyone": ("  setprop sys.lumen.nui_fifo refused", "  setprop sys.lumen.nui_fifo ready"),
        "ok reply ungated": ('  if [ $OWN = 1 ]; then                        # reply first', '  if true; then  # reply first'),
    }
    for name, (old, new) in mutants.items():
        if text.count(old) != 1:
            print("FAIL mutant %s: edit not applied" % name)
            fails += 1
            continue
        if problems(text.replace(old, new), want):
            print("ok   red on %s" % name)
        else:
            print("FAIL mutant %s survived" % name)
            fails += 1
    print("nui_stub_test: %s" % ("OK" if not fails else "%d failed" % fails))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
