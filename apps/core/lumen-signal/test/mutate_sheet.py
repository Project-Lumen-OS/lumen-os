#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""mutate_sheet.py: mutants of the signal panel's one Color space row (TITAN report 2026-11-30: "Color space" stood
twice, the receiver's AVI colorimetry and the stock OSD's vendor read of the same colorimetry), of its HDMI mode on
an FRL link (a TITAN Noir Max user, 2026-11-30: FRL 10 Gbit/s x 4 read "HDMI 2.0") and of its HDR kind (a tester's X50
with a signal generator, 2026-12-01: 10-bit RGB and YUV 4:4:4 HDR10 read SDR, 23.976 and 29.97 Hz read 24 and 30 Hz).
Each mutant puts one rule back the old or a wrong way in a scratch copy (the scratch tree of mutate_keys.py), runs
test/run.sh on it and must turn it red. Run: python3 test/mutate_sheet.py
"""
import os
import shutil
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import mutate_keys  # noqa: E402  (scratch tree and suite run)

SHEET = mutate_keys.SIG + "SignalSheet.java"
FMT = mutate_keys.SIG + "SignalFormat.java"
RATE = mutate_keys.SIG + "SteadyRate.java"
INFO = mutate_keys.SIG + "HdmiRxInfo.java"
X50 = "vendors/xgimi/hal/mt9681-aidl"
X50R = X50 + "/src/org/lumen/x50/projector/X50SignalReader.java"
# the reader's mutant edits a copy, never the linked real tree
mutate_keys.COPIED += (X50,)
HDR_ROW = "            if (hdr != null) in.add(row(w, SignalText.R_HDR, w.get(hdr), hdrNote, RowTone.PLAIN));\n"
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
    # the HDR kind from the receiver's HDR packet where the vendor says SDR (a tester's X50 with a signal generator,
    # 2026-12-01: 10-bit RGB and YUV 4:4:4 HDR10 read SDR on the card while the packet came in)
    ("the vendor's SDR wins over a PQ packet (the reported bug)", FMT,
     "        if (rx.eotf == InfoFrames.EOTF_PQ) return HDR_HDR10;", "        if (false) return HDR_HDR10;"),
    ("an HLG packet ignored", FMT, "        if (rx.eotf == InfoFrames.EOTF_HLG) return HDR_HLG;\n", ""),
    ("the old ternary back: an unread vendor kind unboxed beside a report without PQ or HLG (a crash)", FMT,
     "        if (rx.eotf == InfoFrames.EOTF_HLG) return HDR_HLG;\n"
     "        // the vendor's SDR, or null where its kind is not read yet (never unboxed)\n        return vendor;\n",
     "        return rx.eotf == InfoFrames.EOTF_HLG ? HDR_HLG : vendor;\n"),
    ("an unread vendor kind named SDR", FMT, "        return vendor;\n    }\n\n    public static boolean isDolby",
     "        return vendor == null ? Integer.valueOf(HDR_SDR) : vendor;\n    }\n\n    public static boolean isDolby"),
    ("the packet overrides the vendor's own kind", FMT,
     "        if (rx == null || (vendor != null && vendor != HDR_SDR)) return vendor;",
     "        if (rx == null) return vendor;"),
    ("an unread vendor kind blocks the packet", FMT,
     "        if (rx == null || (vendor != null && vendor != HDR_SDR)) return vendor;",
     "        if (rx == null || vendor == null || vendor != HDR_SDR) return vendor;"),
    ("the HDR gamma EOTF read as HDR10", FMT, "        if (rx.eotf == InfoFrames.EOTF_PQ) return HDR_HDR10;",
     "        if (rx.eotf == InfoFrames.EOTF_PQ || rx.eotf == 1) return HDR_HDR10;"),
    ("the sheet asks the vendor alone", SHEET, "SignalFormat.hdrType(v.hdrType, rx)", "v.hdrType"),
    ("a stale report decides the HDR kind", SHEET, "SignalFormat.hdrType(v.hdrType, rx)",
     "SignalFormat.hdrType(v.hdrType, v.rx)"),
    ("the chip's accent from the vendor", SHEET, "new Chip(w.get(hdr), SignalFormat.isHdr(hdrType))",
     "new Chip(w.get(hdr), SignalFormat.isHdr(v.hdrType))"),
    ("the projector's word left out", SHEET, "w.get(hdr), hdrNote, RowTone.PLAIN", "w.get(hdr), null, RowTone.PLAIN"),
    ("the projector's word also when both agree", SHEET, "!hdr.equals(vendorHdr)", "true"),
    ("mastering rows only with the vendor's HDR", SHEET, "SignalFormat.isHdr(hdrType) && rx.eotf",
     "SignalFormat.isHdr(v.hdrType) && rx.eotf"),
    # the input rate narrowed by the chip read (the same X50, 23.976 and 29.97 Hz read 24 and 30 Hz)
    ("the read as it is (the reported bug)", RATE, "        return near > 1 && fits == 1 ? fit : centi;",
     "        return centi;"),
    ("a full step either side (a read of 60.0 turns 59.94)", RATE, "half = step * 5L", "half = step * 10L"),
    ("the chip read's upper end counted", RATE, "if (k * r < cHi)", "if (k * r <= cHi)"),
    ("a lone table rate replaced", RATE, "return near > 1 && fits == 1", "return fits == 1"),
    ("no whole multiple of the source", RATE, "long k = Math.max(1, (cLo + r - 1) / r);", "long k = 1;"),
    ("the X50 family reader keeps the rounded read", X50R,
     "v.rateCenti = SteadyRate.narrowed(s[RATE], v.rateStepCenti, chipCenti(g), SignalValues.STEP_WHOLE_HZ);",
     "v.rateCenti = s[RATE];"),
    # Auto colour space (a Store module): the row names what Auto stands for, "BT.2020 (Auto)"
    ("Auto names nothing", SHEET, "            space = w.get(SignalText.COLOR_AUTO, autoSpace);\n", ""),
    ("Auto on an app's picture", SHEET, "String autoSpace = hdmi && v.autoColorSpace != null", "String autoSpace = v.autoColorSpace != null"),
    ("the source's own word lost", SHEET, "                spaceNote = spaceNote == null ? src : src + \", \" + spaceNote;\n",
     "                spaceNote = spaceNote;\n"),
    ("a source note also when it agrees", SHEET, "                    && !(rx != null && SignalFormat.sameSpace(rx.colorimetry, v.autoColorSpace))) {",
     "                    ) {"),
    ("the default note lost under Auto", SHEET, "                spaceNote = spaceNote == null ? src : src + \", \" + spaceNote;\n",
     "                spaceNote = src;\n"),
    # the receiver's label of the source for the families without the vendor's call (HdmiRxInfo.colorSpaceLabel)
    ("a default 709 is a label", INFO, "        if (colorimetry == null || colorimetryDefault) return LABEL_NONE;\n",
     "        if (colorimetry == null) return LABEL_NONE;\n"),
    ("BT.2020 CL is no label", INFO, "            case BT2020_CL: return LABEL_BT2020;\n", ""),
    ("DCI-P3 is no label", INFO, "            case P3: return LABEL_P3;\n", ""),
    ("BT.709 is no label", INFO, "            case BT709: return LABEL_BT709;\n", ""),
    ("BT.601 is a BT.709 label", INFO, "            case BT709: return LABEL_BT709;\n", "            case BT601:\n            case BT709: return LABEL_BT709;\n"),
    ("opRGB is a BT.709 label", INFO, "            case BT709: return LABEL_BT709;\n", "            case OPRGB:\n            case BT709: return LABEL_BT709;\n"),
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
