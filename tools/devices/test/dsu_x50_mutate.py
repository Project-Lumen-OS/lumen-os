#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dsu_x50_mutate.py: mutants of the X50 family's install from the trial (apps/live-installer: the rules of
Revisions, the layout Profile.x50 of the X50 Ultra, the Ultra Max and the three TITAN Noir, the eye and
stock-vbmeta rules of Engine, the write guard of vbmeta_s, the image check). Each mutant breaks one rule in a scratch copy of the app; the "x50" cases of DsuTests (X50Tests.java and the
X50 cases of DsuTests.java, -Donly=x50) must turn red for every one of them. Never touches the tree it reads.

    python3 tools/devices/test/dsu_x50_mutate.py              every mutant
    MUT_ONLY=rev_ python3 tools/devices/test/dsu_x50_mutate.py   only mutants whose name starts so
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dsu_z9x_mutate  # noqa: E402  (the runner: scratch copy, javac, DsuTests, kill count)

S = "src/org/lumen/dsuinstall/"
R, P, E = S + "Revisions.java", S + "Profile.java", S + "Engine.java"
XP = 'return ownImage(id, model, name, true, 16 << 20, ALLOW_WITH_EYE, true, "x50");'
# the shared XGIMI set (vendors/xgimi/modules/lumen-fwcopy), named relative to the app copy
FWM = dsu_z9x_mutate.FWCOPY_SRC + "FwModel.java"

# name, file, old, new (one anchor each, must occur exactly once)
MUTANTS = [
    # ---- the rules of the table. What it says of each model is its table [release], and InstallModels.java is made of it
    ("rev_any_version", R, 'if (!v.isEmpty() && r.version.equals(v)) return r;', 'if (!v.isEmpty()) return r;'),
    ("rev_unknown_version", R, 'if (!v.isEmpty() && r.version.equals(v)) return r;', 'if (v.isEmpty() || r.version.equals(v)) return r;'),
    ("rev_no_row_is_dry", R, 'known.label, "", RevisionVerdict.REFUSE, null, null,', 'known.label, "", RevisionVerdict.DRY, known.product, known.blobsSet,'),
    # ---- the profiles
    ("prof_no_eye", P, XP, XP.replace("ALLOW_WITH_EYE, true,", "ALLOW_WITH_EYE, false,")),
    ("set_x50_keeps_mboot", FWM, 'MT5877_PAIRS,\n            list(""), null, "G0111', 'MT5877_PAIRS,\n            list("mboot"), null, "G0111'),
    ("set_x50_no_h0063", FWM, 'list("G0111,G0100,H0061,H0062,H0063")', 'list("G0111,G0100,H0061,H0062")'),
    ("set_x50_no_h0061", FWM, 'list("G0111,G0100,H0061,H0062,H0063")', 'list("G0111,G0100,H0062,H0063")'),
    ("prof_share_no_product", P, 'Arrays.asList("vendor", "product", "system_ext"));', 'Arrays.asList("vendor", "system_ext"));'),
    ("prof_blobs_4m", P, XP, XP.replace("16 << 20", "4 << 20")),
    ("prof_arm32", P, XP, XP.replace("name, true, 16", "name, false, 16")),
    ("prof_family_image_any", P, "if (!image.equals(dev) || ", "if (false || "),
    ("prof_family_not_x50_build", P, "if (imageFamily != null && !imageFamily.equals(family))", "if (false)"),
    ("prof_image_ultra", P, "model.toLowerCase(Locale.ROOT), imageFamily,", '"g0111", imageFamily,'),
    # ---- the engine
    ("eng_eye_by_id", E, "        if (p.profile.eyeSwitch) {", '        if ("x50".equals(p.profile.id)) {'),
    ("eng_eye_off", E, "        if (p.profile.eyeSwitch) {", "        if (false) {"),
    ("eng_stock_vbmeta_never", E, "p.vbmetaStockNew = p.vbmetaFlagsStock != Avb.flags(p.vbmetaNew) ? p.vbmetaNew : null;", "p.vbmetaStockNew = null;"),
    ("eng_dry_row_writes", E, "        if (r.verdict != RevisionVerdict.LIVE)\n", "        if (r.verdict == RevisionVerdict.REFUSE)\n"),
    ("eng_other_product", E, "else if (!prod.equals(p.rev.product)) {", "else if (false) {"),
    ("eng_no_gate", E, "            String gate = writeGate(p.profile);\n", "            String gate = null;\n"),
    ("guard_vbmeta_s_unplanned", E, ': p.vbmetaStockNew == null ? "vbmeta" + p.s + " of stock is not in the plan', ': false ? "vbmeta" + p.s + " of stock is not in the plan'),
]


if __name__ == "__main__":
    sys.exit(dsu_z9x_mutate.main(MUTANTS, "x50"))
