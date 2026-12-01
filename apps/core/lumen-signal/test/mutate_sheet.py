#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""mutate_sheet.py: mutants of the signal panel's one Color space row (TITAN report 2026-11-30: "Color space" stood
twice, the receiver's AVI colorimetry and the stock OSD's vendor read of the same colorimetry) and of its HDMI mode on
an FRL link (a TITAN Noir Max user, 2026-11-30: FRL 10 Gbit/s x 4 read "HDMI 2.0"). Each mutant puts one rule back
the old or a wrong way in a scratch copy (the scratch tree of mutate_keys.py), runs test/run.sh on it and must turn
it red. Run: python3 test/mutate_sheet.py
"""
import os
import shutil
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import mutate_keys  # noqa: E402  (scratch tree and suite run)

SHEET = mutate_keys.SIG + "SignalSheet.java"
FMT = mutate_keys.SIG + "SignalFormat.java"
HDR_ROW = "            if (hdr != null) in.add(row(w, SignalText.R_HDR, w.get(hdr), null, RowTone.PLAIN));\n"
HDR_CARD = "        if (hdr != null) s.cardRows.add(row(w, SignalText.R_HDR, w.get(hdr), null, RowTone.PLAIN));\n"
OLD_ROW = ("        Row gamut = hdmi ? menuRow(w, items, SignalItem.COLOR_SPACE, MENU_GAMUT, v.colorSpace) : null;\n")
MUTANTS = [
    ("the vendor's row back after the HDR kind (the reported bug)", SHEET, HDR_ROW,
     HDR_ROW + "            if (v.colorSpace != null && items.contains(SignalItem.COLOR_SPACE)) in.add(menuRow(w, items,"
     " SignalItem.COLOR_SPACE, MENU_GAMUT, v.colorSpace));\n"),
    ("the vendor's line back on the card", SHEET, HDR_CARD,
     HDR_CARD + OLD_ROW + "        if (gamut != null) s.cardRows.add(gamut);\n"),
    ("the vendor's read alone shows nothing", SHEET, "        if (space == null) space = vendorSpace;\n",
     "        if (false) space = vendorSpace;\n"),
    ("the vendor's word wins over the receiver", SHEET, "        if (space == null) space = vendorSpace;\n",
     "        if (vendorSpace != null) space = vendorSpace;\n"),
    ("a disagreement is silent", SHEET, "        else if (vendorSpace != null && !SignalFormat.sameSpace(rx.colorimetry, v.colorSpace)) {",
     "        else if (false) {"),
    ("a note also when both name the same", SHEET, "!SignalFormat.sameSpace(rx.colorimetry, v.colorSpace)", "true"),
    ("the projector's note drops the default note", SHEET,
     "            spaceNote = spaceNote == null ? seen : spaceNote + \", \" + seen;", "            spaceNote = seen;"),
    ("the vendor's read over the projector's apps", SHEET,
     "        String vendorSpace = hdmi && items.contains(SignalItem.COLOR_SPACE)",
     "        String vendorSpace = items.contains(SignalItem.COLOR_SPACE)"),
    ("the vendor's read on a model without the item", SHEET,
     "        String vendorSpace = hdmi && items.contains(SignalItem.COLOR_SPACE)", "        String vendorSpace = hdmi"),
    ("Native counted as BT.709", FMT, "            case \"bt709\": return HdmiRxInfo.BT709.equals(rx);",
     "            case \"native\":\n            case \"bt709\": return HdmiRxInfo.BT709.equals(rx);"),
    ("BT.2020 CL another standard", FMT, " || HdmiRxInfo.BT2020_CL.equals(rx);", ";"),
    ("Adobe RGB not opRGB", FMT, "            case \"adobe\": return HdmiRxInfo.OPRGB.equals(rx);\n", ""),
    ("P3 not the same", FMT, "            case \"p3\": return HdmiRxInfo.P3.equals(rx);\n", ""),
    # an FRL link reads HDMI 2.1 (a TITAN Noir Max user, 2026-11-30: FRL 10 Gbit/s x 4 read "HDMI 2.0")
    ("FRL keeps the setting (the reported bug)", FMT,
     "return HdmiRxInfo.LINK_FRL.equals(link) ? EDID_21 : edidToken;", "return edidToken;"),
    ("every link reads 2.1", FMT,
     "return HdmiRxInfo.LINK_FRL.equals(link) ? EDID_21 : edidToken;", "return link != null ? EDID_21 : edidToken;"),
    ("the sheet ignores the link", SHEET,
     "? SignalFormat.edidKey(SignalFormat.hdmiMode(v.edid, link)) : null;", "? SignalFormat.edidKey(v.edid) : null;"),
    ("a stale report decides", SHEET,
     "String link = rx == null ? null : rx.link;", "String link = v.rx == null ? null : v.rx.link;"),
    ("no HDMI mode without the setting item", SHEET,
     "hdmi && (items.contains(SignalItem.EDID) || HdmiRxInfo.LINK_FRL.equals(link))", "hdmi && items.contains(SignalItem.EDID)"),
    ("HDMI mode over apps", SHEET,
     "hdmi && (items.contains(SignalItem.EDID) || HdmiRxInfo.LINK_FRL.equals(link))",
     "(items.contains(SignalItem.EDID) || HdmiRxInfo.LINK_FRL.equals(link))"),
]


def main():
    tmp = mutate_keys.scratch()
    try:
        rc, why = mutate_keys.suite(tmp)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    if rc != 0:
        print("BROKEN scratch: the unmutated copy is red: %s" % why[:3])
        return 2
    print("ok   unmutated scratch green")
    killed, alive = 0, []
    for name, rel, old, new in MUTANTS:
        tmp = mutate_keys.scratch()
        try:
            p = os.path.join(tmp, rel)
            text = open(p, encoding="utf-8").read()
            if text.count(old) != 1:
                alive.append(name + " (anchor not found once)")
                print("ALIVE   %s (anchor not found once)" % name)
                continue
            open(p, "w", encoding="utf-8").write(text.replace(old, new))
            rc, why = mutate_keys.suite(tmp)
            if rc != 0:
                killed += 1
                print("killed  %-48s %s" % (name, why[0][:90] if why else ""))
            else:
                alive.append(name)
                print("ALIVE   " + name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print("mutate_sheet: %d killed, %d alive" % (killed, len(alive)))
    return 1 if alive else 0


if __name__ == "__main__":
    sys.exit(main())
