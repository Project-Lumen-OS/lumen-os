#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Targeted mutants of Quick 3D (the 3D tile, the network round button, the 3D popup, the stock calls, the remote's
3D request): every mutant must turn test/threed, lumen-menu test/run.sh, test/qpd or test/render red. Works on a
hard-linked scratch copy of the tree, never in place (a mutated file is written as a new file, its link broken).

  python3 apps/LumenProjector/core/test/threed/mutate.py
  python3 apps/LumenProjector/core/test/threed/mutate.py --anchors   every anchor found once, no test run

A mutant of devices/<codename>/menu.json edits the one layer of that model's chain whose file holds the text
(tools/devices/menu_layers.py layer_with: the layers the build merges), so it follows a row that moved between the
model, its family and the base.
test/render compares with the committed ref-1.0.10.tgz (release/z9x-1.0.10 acf6b2f0), which every clone has; only with
Z9X_REF=<git ref> set does it read that ref instead, and then the ref must be a commit of this clone.
"""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(HERE, "..", "..", "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import menu_layers  # noqa: E402  (menu profiles have one reader, devices/README.md)
M = "apps/core/lumen-menu/src/org/lumen/menu/"
P = "apps/core/lumen-menu/src/org/lumen/projector/panel/"
Z = "apps/LumenProjector/core/src/org/lumen/projector/"
TESTS = ["apps/LumenProjector/core/test/threed/run.sh", "apps/core/lumen-menu/test/run.sh",
         "apps/core/lumen-menu/test/qpd/run.sh", "apps/LumenProjector/core/test/render/run.sh"]
MUTANTS = [
    # ---- the stock call of each mode (ThreeDCall) and the mode table (ThreeDMode)
    ("as 2D sent as enable3D", Z + "display/ThreeDCall.java", "if (m == null || m.to2d) return null;", "if (m == null) return null;"),
    ("as 2D top and bottom swapped", Z + "display/ThreeDCall.java", "return m.format == Mode3D.TOP_BOTTOM.wire;",
     "return m.format != Mode3D.TOP_BOTTOM.wire;"),
    ("off is never sent", Z + "display/ThreeDCall.java", "if (x.wire == m.format) return x;",
     "if (x.wire == m.format && x != Mode3D.OFF) return x;"),
    ("frame packing sent on the Z9X", Z + "display/ThreeDCall.java", "if (x.wire == m.format) return x;\n        return null;",
     "if (x.wire == m.format) return x;\n        return Mode3D.SIDE_BY_SIDE;"),
    ("ThreeD sends enable3D for every mode", Z + "display/ThreeD.java", "boolean ok = m != null ? g.set3DMode(m) : g.set3DTo2D(tb);",
     "boolean ok = g.set3DMode(m != null ? m : Mode3D.SIDE_BY_SIDE);"),
    ("top and bottom as 2D has the side by side byte", M + "ThreeDMode.java", 'TB_2D("tb_2d", 3, true)', 'TB_2D("tb_2d", 2, true)'),
    ("side by side is not a 2D mode flag", M + "ThreeDMode.java", 'SBS_2D("sbs_2d", 2, true)', 'SBS_2D("sbs_2d", 2, false)'),
    ("read-back: 3D to 2D format swapped", M + "ThreeDMode.java", "case 2: return to2d ? SBS_2D : SBS;",
     "case 2: return to2d ? TB_2D : SBS;"),
    ("read-back: 3D to 2D ignored on side by side", M + "ThreeDMode.java", "case 2: return to2d ? SBS_2D : SBS;",
     "case 2: return SBS;"),
    ("read-back: 3D to 2D ignored on top and bottom", M + "ThreeDMode.java", "case 3: return to2d ? TB_2D : TB;",
     "case 3: return TB;"),
    # stock get3dModeToResult reads the flag only for 2 and 3 (z9xfb and x50fb PictureRepository, the same code)
    ("read-back: the 3D to 2D flag decides first (quick-3d c963639e)", M + "ThreeDMode.java", "        switch (format) {",
     "        if (to2d) return format == 3 ? TB_2D : SBS_2D;\n        switch (format) {"),
    ("read-back: frame packing reads as off", M + "ThreeDMode.java", "case 4: return FRAME_PACKING;", "case 4: return OFF;"),
    ("read-back: an unread flag guessed", M + "ThreeDMode.java", "if (format == null || to2d == null) return null;",
     "if (format == null) return null;\n        if (to2d == null) to2d = false;"),
    ("read-back: an unknown format reads as side by side", M + "ThreeDMode.java", "default: return OFF;", "default: return SBS;"),
    # ---- the card: 3D in the network place, network up
    ("network never goes up", M + "MenuSpec.java", "PUSHES_UP = {{FeatureId.PICTURE_3D, FeatureId.NETWORK}};",
     "PUSHES_UP = {};"),
    ("network on top without 3D", M + "MenuSpec.java", "if (p[1] == f && there.test(p[0]) && there.test(f)) return true;",
     "if (p[1] == f && there.test(f)) return true;"),
    ("round network stays while 3D is not usable", M + "MenuSpec.java",
     "            if (t.feature != null && pushTarget(t.feature) && !pushedUp(t.feature, o -> usable.test(String.valueOf(o)))) continue;\n", ""),
    ("network keeps its card place before 3D", M + "MenuSpec.java", "{SMALL, FeatureId.PICTURE_3D, FeatureId.NETWORK}",
     "{SMALL, FeatureId.NETWORK, FeatureId.PICTURE_3D}"),
    ("network right of the gear", M + "MenuSpec.java", "ROUND_TILES = {FeatureId.NETWORK, THEME, GENERAL};",
     "ROUND_TILES = {THEME, GENERAL, FeatureId.NETWORK};"),
    ("3D not a Picture row", M + "MenuSpec.java", "FeatureId.PICTURE_ANTI_RBE_MODE, FeatureId.PICTURE_3D,\n",
     "FeatureId.PICTURE_ANTI_RBE_MODE,\n"),
    # the controller's card is QuickDefaults.of(spec, tilePresent) since the quick menu editor
    ("the controller ignores the runtime round row", M + "quick/QuickDefaults.java",
     "for (MenuSpec.Tile t : spec.roundRow(usable)) {",
     "for (MenuSpec.Tile t : spec.round) if (usable.test(t.id)) {"),
    # ---- the popup and the tile state
    ("no 3D popup", P + "MenuController.java", "        if (has(FeatureId.PICTURE_3D)) threeDPopup();\n", ""),
    ("the popup marks nothing", P + "MenuController.java", "td.get(i).setChecked(opts.get(i).equals(now));",
     "td.get(i).setChecked(false);"),
    ("the mode on now is sent again", P + "MenuController.java", "if (state != null && o.equals(state.get(f))) return;", ""),
    ("the tile shows no mode", P + "MenuController.java",
     "td.setState(m == null || !m.on() ? null : optionLabel(FeatureId.PICTURE_3D, m.token));", "td.setState(null);"),
    ("the dot also while off", P + "MenuController.java", "td.setActive(m != null && m.on());", "td.setActive(m != null);"),
    ("a small tile shows its title in 3D", P + "QpdTile.java",
     "CharSequence title = state != null && state.length() > 0 ? state : this.title;", "CharSequence title = this.title;"),
    ("motion while animations are off", P + "QpdStyle.java", "            if (!motion()) return;", "            if (false) return;"),
    ("off labelled with the menu's Off", P + "MenuLabels.java", 'case "picture.3d|off": return R.string.lumen_m_3d_off;',
     'case "picture.3d|off": return R.string.lumen_m_panel_off;'),
    ("the 2D labels swapped", P + "MenuLabels.java", 'case "picture.3d|tb_2d": return R.string.lumen_m_3d_tb_2d;',
     'case "picture.3d|tb_2d": return R.string.lumen_m_3d_sbs_2d;'),
    # ---- the Z9X adapter
    ("Z9X never reads 3D", "apps/LumenProjector/vendor/xgimi/hidl-gmpf/src/org/lumen/projector/panel/Z9xMenuRules.java", "if (m3d != null) b.put(FeatureId.PICTURE_3D, m3d.token);", ""),
    ("Z9X reads at once (inside the black frame)", "apps/LumenProjector/vendor/xgimi/hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java",
     "}, ThreeD.READBACK_DELAY_MS, in -> {\n", "}, 0, in -> {\n"),
    ("no watch for the end of the video", "apps/LumenProjector/vendor/xgimi/hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java",
     "                    ThreeD.watchIfOn(now);\n", ""),
    # ---- the remote's 3D request
    ("the 3D key opens the card", M + "MenuRequest.java", "        if (QUICK_3D.equals(action)) return FeatureId.PICTURE_3D.id;\n", ""),
    ("the receiver ignores the 3D key", M + "MenuRequest.java", "        return QUICK_3D.equals(action) || PICTURE_PRO.equals(action)",
     "        return PICTURE_PRO.equals(action)"),
    ("the 3D popup is no panel place", Z + "panel/QuickPanelController.java",
     "        if (Family.HAS_3D && FeatureId.PICTURE_3D.id.equals(section)) return section;     // the 3D popup (MenuRequest.QUICK_3D)\n", ""),
    ("the Z9X receiver does not take the 3D key", "apps/LumenProjector/core/AndroidManifest.xml",
     '                <action android:name="org.lumen.projector.action.QUICK_3D" />\n', ""),
    # ---- the professional settings and iris key actions (qmenu-fix-1130)
    ("the Professional settings action opens the whole picture page again", M + "MenuRequest.java",
     "        if (PICTURE_PRO.equals(action)) return PRO_PAGE;\n", "        if (PICTURE_PRO.equals(action)) return PAGE + MenuSpec.PICTURE;\n"),
    ("the iris action opens the card", M + "MenuRequest.java",
     "        if (IRIS.equals(action)) return ROW + FeatureId.PICTURE_IRIS.id;\n", ""),
    ("the iris action is no key place", M + "MenuRequest.java", " || PRO_PAGE.equals(place) || place.startsWith(ROW));",
     " || PRO_PAGE.equals(place));"),
    ("the receiver ignores the iris action", M + "MenuRequest.java", " || GAME_MENU.equals(action) || IRIS.equals(action);",
     " || GAME_MENU.equals(action);"),
    ("the menu does not answer the professional settings place", "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java",
     "        if (MenuRequest.PRO_PAGE.equals(section)) { showProPage(); return; }\n", ""),
    ("BACK from the professional settings page loses its row",
     "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java",
     "        for (Page p : open) v.push(p);                          // before the window exists: no slide\n"
     "        PageAccess.setFocusIndex(under, underRow);\n",
     "        for (Page p : open) v.push(p);                          // before the window exists: no slide\n"),
    ("the X50 receiver does not take the iris action", "apps/LumenProjector/host/activity/AndroidManifest.xml",
     '                <action android:name="org.lumen.projector.action.IRIS" />\n', ""),
    # ---- the profiles: the stock list per model
    ("Z9X modes out of stock order", "devices/horse_popular/menu.json", '"off",\n        "sbs",\n        "tb",\n        "sbs_2d",',
     '"off",\n        "tb",\n        "sbs",\n        "sbs_2d",'),
    ("Z9X without 3D to 2D", "devices/horse_popular/menu.json", '"tb",\n        "sbs_2d",\n        "tb_2d"\n', '"tb"\n'),
    ("3D on the HB (no stock 3D)", "devices/goat_elegant/menu.json", '  "features": {\n    "boost": {"level": 11, "summary": "brighter"},',
     '  "features": {\n    "picture.3d": {"options": ["off", "sbs"]},\n    "boost": {"level": 11, "summary": "brighter"},'),
]


def files():
    out = subprocess.run(["git", "-C", G, "ls-files", "-z", "-co", "--exclude-standard"], capture_output=True, check=True).stdout
    return [f for f in out.decode().split("\0") if f and os.path.isfile(os.path.join(G, f))]


def red(root):
    for t in TESTS:
        r = subprocess.run(["sh", os.path.join(root, t)], capture_output=True, text=True, cwd=root)
        if r.returncode != 0:
            why = next((l for l in (r.stdout + r.stderr).splitlines() if "FAIL" in l or "error" in l), "red")
            return "%s: %s" % (os.path.basename(os.path.dirname(t)), why.strip()[:100])
    return None


def base_tree(base):
    """BASE: a copy of the tree (tracked and untracked files, not the ignored ones)."""
    for f in files():
        d = os.path.join(base, f)
        os.makedirs(os.path.dirname(d), exist_ok=True)
        shutil.copy2(os.path.join(G, f), d)


def target(rel, old):
    """The file a mutant edits (a model's profile: the layer of its chain that holds the text) and None, or why the
    text is not found exactly once there."""
    if menu_layers.is_profile(os.path.join(G, rel)):
        try:
            rel = os.path.relpath(menu_layers.layer_with(os.path.join(G, rel), old), G)
        except menu_layers.LayerError as e:
            return rel, str(e)
    p = os.path.join(G, rel)
    n = open(p, encoding="utf-8").read().count(old) if os.path.isfile(p) else -1
    return rel, None if n == 1 else "%s %s" % (rel, "missing" if n < 0 else "text found %d times" % n)


def borrow_ref(base):
    """Z9X_REF set: the scratch tree borrows the repo's objects and that ref, which test/render then reads with
    git archive. Unset: nothing to borrow (test/render reads ref-1.0.10.tgz)."""
    ref = os.environ.get("Z9X_REF", "")
    if not ref:
        return
    r = subprocess.run(["git", "-C", G, "rev-parse", "--verify", "--quiet", ref + "^{commit}"], capture_output=True, text=True)
    if r.returncode != 0:
        print("Z9X_REF=%s is no commit in this clone: fetch it, or unset Z9X_REF to compare with ref-1.0.10.tgz" % ref)
        sys.exit(2)
    subprocess.run(["git", "init", "-q", base], check=True)
    alt = subprocess.run(["git", "-C", G, "rev-parse", "--git-common-dir"], capture_output=True, text=True, check=True).stdout.strip()
    alt = os.path.abspath(os.path.join(G, alt))
    open(os.path.join(base, ".git", "objects", "info", "alternates"), "w").write(os.path.join(alt, "objects") + "\n")
    name = "refs/remotes/" + ref if ref.startswith("origin/") else "refs/heads/" + ref
    subprocess.run(["git", "-C", base, "update-ref", name, r.stdout.strip()], check=True)


def anchors():
    stale = ["%s: %s" % (m[0], target(m[1], m[2])[1]) for m in MUTANTS if target(m[1], m[2])[1]]
    for x in stale:
        print("STALE " + x)
    print("threed anchors: %d mutants, %d stale" % (len(MUTANTS), len(stale)))
    return not stale


def main():
    if "--anchors" in sys.argv[1:]:
        sys.exit(0 if anchors() else 1)
    tmp = tempfile.mkdtemp(prefix="threed_mut.")
    try:
        base = os.path.join(tmp, "base")
        base_tree(base)
        borrow_ref(base)
        why = red(base)
        if why:
            print("the unmutated tree is red already: " + why)
            sys.exit(2)
        killed, survived = 0, []
        for name, rel, old, new in MUTANTS:
            rel, why = target(rel, old)
            if why:
                print("BROKEN mutant (%s): %s" % (why, name))
                survived.append(name)
                continue
            mut = os.path.join(tmp, "m")
            shutil.rmtree(mut, ignore_errors=True)
            subprocess.run(["cp", "-al", base, mut], check=True) if sys.platform != "darwin" else \
                subprocess.run(["cp", "-Rc", base, mut], check=True)
            p = os.path.join(mut, rel)
            src = open(p, encoding="utf-8").read()
            if src.count(old) != 1:
                print("BROKEN mutant (pattern %d times): %s" % (src.count(old), name))
                survived.append(name)
                continue
            os.remove(p)
            open(p, "w", encoding="utf-8").write(src.replace(old, new))
            why = red(mut)
            if why:
                killed += 1
                print("killed   %-50s %s" % (name, why))
            else:
                survived.append(name)
                print("SURVIVED %s" % name)
        print("threed mutants: %d killed, %d survived" % (killed, len(survived)))
        sys.exit(0 if not survived else 1)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()
