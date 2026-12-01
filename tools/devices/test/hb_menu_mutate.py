#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""hb_menu_mutate.py: mutation check of the HB side of the shared projector menu (apps/core/lumen-menu): the gates of
panel/HbMenuGates (per model, per feature.xml key, the game menu items), the HB wire tables, the light range without
the Boost step, the adapter's entry gates and refusals (panel/HbMenuFeatures), the game menu io (panel/HbGameIo), the
owner (panel/HbMenu), the keys, App and the HB profile. Each mutant breaks one rule in a scratch copy (apps/HbProjector,
the module's profile parser, devices/goat_elegant/{menu.json, recipe, forks.tsv}, the Z9X and module strings);
apps/HbProjector/test/menu/run.sh must turn red, and the unmutated copy must pass.
  python3 tools/devices/test/hb_menu_mutate.py   (MUT_ONLY="gt_ mf_" to filter)"""
import os, shutil, subprocess, sys, tempfile

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import menu_layers  # noqa: E402  (menu profiles have one reader, devices/README.md)
P = "src/org/lumen/projector/panel/"
GT, MF, GI, HM, QP = P + "HbMenuGates.java", P + "HbMenuFeatures.java", P + "HbGameIo.java", P + "ProjectorMenu.java", \
    P + "QuickPanelController.java"
MF_HbGeneralRows = 'src/org/lumen/projector/panel/HbGeneralRows.java'
MF_HbHdmiRows = 'src/org/lumen/projector/panel/HbHdmiRows.java'
MF_HbPictureRows = 'src/org/lumen/projector/panel/HbPictureRows.java'
KR, APP = "src/org/lumen/projector/KeyReceiver.java", "src/org/lumen/projector/App.java"
FAM = "src/org/lumen/projector/Family.java"
PROF = "@G/devices/goat_elegant/menu.json"
MUT = [
    # ---- the output row lists the rows the HB offers (2026-11-14)
    ("gt_output_tokens_twice", GT, "if (t != null && !out.contains(t)) out.add(t);", "if (t != null) out.add(t);"),
    ("gt_output_tokens_unknown", GT, "if (t != null && !out.contains(t)) out.add(t);", "if (!out.contains(t)) out.add(t);"),
    ("gt_output_tokens_order", GT, "        for (String k : kinds) {\n            String t = outputToken(k);", "        for (String k : new java.util.TreeSet<>(kinds)) {\n            String t = outputToken(k);"),
    ("mf_output_profile_options", MF, "            if (!tokens.isEmpty()) b.options(FeatureId.SOUND_OUTPUT, tokens);\n", ""),
    # ---- gates
    ("gt_boost_ungated", GT, '{FeatureId.BOOST, "BOOST"}', '{FeatureId.BOOST, null}'),
    ("gt_color_temp_ungated", GT, '{FeatureId.PICTURE_COLOR_TEMP, "COLOR_TEMP"}', '{FeatureId.PICTURE_COLOR_TEMP, null}'),
    ("gt_eye_ungated", GT, '{FeatureId.EYE, "EYE_PROTECTION"}', '{FeatureId.EYE, null}'),
    ("gt_earc_ungated", GT, '{FeatureId.SOUND_EARC, "HDMI"}', '{FeatureId.SOUND_EARC, null}'),
    ("gt_ak_wrong_key", GT, '{FeatureId.KEYSTONE_AK_NOW, "AUTO_KEYSTONE"}', '{FeatureId.KEYSTONE_AK_NOW, "CURTAIN_FIT"}'),
    ("gt_implemented_all", GT, "if (g[1] == null || on.test((String) g[1])) out.add((FeatureId) g[0]);", "out.add((FeatureId) g[0]);"),
    ("gt_row_missing", GT, '            {FeatureId.NETWORK, null},\n', ""),
    ("gt_game_sr", GT, '            {"lat", "GAME_MODE"},\n', '            {"lat", "GAME_MODE"},\n            {"sr", "GAME_MODE"},\n'),
    ("gt_game_no_bar_gate", GT, 'if (!on.test("GAME_MODE") || !on.test("GAME_BAR")) return', 'if (!on.test("GAME_MODE")) return'),
    ("gt_vrr_ungated", GT, '{"vrr", "GAME_VRR"}', '{"vrr", "GAME_MODE"}'),
    # ---- wires and ranges
    ("gt_lamp_boost_step", GT, "return v >= LAMP_MIN && v <= LAMP_MAX;", "return v >= LAMP_MIN && v <= BOOST_LEVEL;"),
    ("gt_picture_wire", GT, '"ai", 10, "standard", 1,', '"ai", 10, "standard", 2,'),
    ("gt_edid_game", GT, '"compat", 0, "enhanced", 1);', '"compat", 0, "enhanced", 2);'),
    ("gt_sound_standard", GT, '"sports", 12);', '"sports", 20);'),
    ("gt_rear_keeps_table", GT, "return rear ? (table ? 2 : 3) : (table ? 0 : 1);", "return rear ? 2 : 0;"),
    ("gt_token_order", GT, '"off", 0, "low", 1, "medium", 2, "high", 3);', '"low", 1, "off", 0, "medium", 2, "high", 3);'),
    # ---- adapter
    ("mf_set_ungated", MF, "        if (!ProjectorFeatures.offers(implemented(), feature)) { refuse(cb, null); return; }   // a slider by its row\n", ""),
    ("mf_set_item_gate", MF, "        if (!ProjectorFeatures.offers(implemented(), feature)) { refuse(cb, null); return; }",
     "        if (!implemented().contains(feature)) { refuse(cb, null); return; }"),
    ("mf_open_ungated", MF, "        if (!implemented().contains(screen)) return false;\n", ""),
    ("mf_boost_no_explain", MF_HbPictureRows, "BoostLeave.EXPLAIN_PICTURE_MODE) return boostLocked(pm);", "BoostLeave.EXPLAIN_PICTURE_MODE) { }"),
    ("mf_range_no_hdmi", MF_HbHdmiRows, 'throw new IllegalArgumentException("range " + value);\n                if (!hdmiNow(g)) return "panel_game_hdmi_only";',
     'throw new IllegalArgumentException("range " + value);'),
    ("mf_reason_unknown", MF_HbPictureRows, 'return "blocked_game";\n        if (m == PictureMode.COLOR_ACCURACY',
     'return "blocked_game_x";\n        if (m == PictureMode.COLOR_ACCURACY'),
    ("mf_eye_no_nui", MF_HbGeneralRows, '                if (!GmpfClient.nuiReaderReady()) return "eye_unavailable";   // no NUI fifo reader: nothing sent\n', ""),
    ("mf_items_ungated", MF, "return HbMenuGates.gameItems(f -> HbFeatures.on(HbFeatures.F.valueOf(f)));", "return HbMenuGates.gameItems(f -> true);"),
    # ---- game menu io
    ("gi_sr_written", GI, "            default:\n                // sr / snd",
     "            case GmModel.SR: return g2.getSuperResolution() ? 1 : 0;\n            default:\n                // sr / snd"),
    ("gi_vrr_ungated", GI, '                if (!HbFeatures.on(HbFeatures.F.GAME_VRR)) throw new IllegalStateException("GAME_VRR off");\n', ""),
    ("gi_no_port_check", GI, "        onPort(g, port);\n        switch (key) {", "        switch (key) {"),
    ("gi_vrr_kept_leaving_top", GI, 'if (g2.getVrr(port)) Log.i(TAG, "145(0) before leaving top speed -> " + g2.setVrr(false, port));',
     'Log.i(TAG, "no 145(0)");'),
    # ---- owner, keys, App, the profile
    # the menu owner is the core's panel/ProjectorMenu since step 2c, the HB game io gate is the family's (Family.gameIo)
    ("hm_game_always", HM, 'p.gameMenu() && "game_menu".equals(p.gearLong()) ? Family.gameIo(c) : null', "Family.gameIo(c)"),
    ("hm_no_items_check", FAM, "org.lumen.projector.panel.HbMenuFeatures.gameItems().isEmpty() ? null : new org.lumen.projector.panel.HbGameIo(c)",
     "new org.lumen.projector.panel.HbGameIo(c)"),
    # the gear long press of the HB is its family's (KeyReceiver calls Family.gearLong since step 3b part 4)
    ("kr_game_bar", "src/org/lumen/projector/Family.java",
     "org.lumen.projector.panel.ProjectorMenu.gearLong(ctx, fallback);", "org.lumen.projector.game.GameBar.gearLong(ctx, fallback);"),
    ("app_no_install", APP, "try { org.lumen.projector.panel.ProjectorMenu.installGameMenu(this); }", "try { }"),
    ("qp_hal_call", QP, "void toggle() { ProjectorMenu.get(app).toggle(); }", "void toggle() { org.lumen.projector.Hal.isReady(); ProjectorMenu.get(app).toggle(); }"),
    ("prof_sr_item", PROF, '"items": ["lat", "vrr", "hfr", "pic", "dark", "ar"', '"items": ["lat", "vrr", "hfr", "pic", "dark", "sr", "ar"'),
    ("prof_eye_hint", PROF, '"hints": {"picture.mode": "picture_mode",', '"hints": {"eye": "eye_follow", "picture.mode": "picture_mode",'),
    ("prof_lamp_11", PROF, '"lamp": {"min": 1, "max": 10}', '"lamp": {"min": 1, "max": 11}'),
    # ---- picture modes that follow the content: the stock support lists in the profile, the kind read by the adapter
    ("prof_vivid_on_sdr", PROF, '"hdr_vivid": ["hdr_vivid"]', '"hdr_vivid": ["sdr", "hdr_vivid"]'),
    ("prof_no_support", PROF, ', "support": {"color_accuracy": ["sdr", "hdr", "hdr10"], "hdr_vivid": ["hdr_vivid"]}', ''),
    ("mf_no_picture_lock", MF, "return sn == null ? null : PictureSettingsRule.blocked(PICTURE_PAGES, feature, sn.gameActive55, sn.pictureMode, sn.hdr);",
     "return null;"),
    ("mf_picture_lock_scene", MF, "PictureSettingsRule.blocked(PICTURE_PAGES, feature, sn.gameActive55, sn.pictureMode, sn.hdr)",
     "PictureSettingsRule.blocked(PICTURE_PAGES, feature, sn.gameActive55, sn.pictureMode == null ? null : 10, sn.hdr)"),
    ("mf_picture_lock_no_game", MF, "PictureSettingsRule.blocked(PICTURE_PAGES, feature, sn.gameActive55, sn.pictureMode, sn.hdr)",
     "PictureSettingsRule.blocked(PICTURE_PAGES, feature, null, sn.pictureMode, sn.hdr)"),
    ("mf_picture_lock_no_dv", MF, "PictureSettingsRule.blocked(PICTURE_PAGES, feature, sn.gameActive55, sn.pictureMode, sn.hdr)",
     "PictureSettingsRule.blocked(PICTURE_PAGES, feature, sn.gameActive55, sn.pictureMode, null)"),
    ("mf_picture_pages_basic", MF, "PICTURE_PAGES = PictureSettingsRule.ONE_PAGE;", "PICTURE_PAGES = PictureSettingsRule.BASIC_AND_PRO;"),
    ("mf_press_not_the_look", MF, "        return locked(feature, now);\n", "        return null;\n"),
    ("mf_no_signal", MF, "        b.hdr(HdrFormat.ofHdrType(sn.hdr));", "        b.format(HdrFormat.ofHdrType(sn.hdr));"),
    ("mf_signal_not_live", MF, "hdr -> cb.accept(HdrFormat.ofHdrType(hdr))", "hdr -> cb.accept(null)"),
    ("pr_own_vivid_rule", MF_HbPictureRows, '        if (raw != null && PictureMode.fromWire(raw) == m) return null;\n        if (gameModeOn(g, raw)) return "blocked_game";',
     '        if (raw != null && PictureMode.fromWire(raw) == m) return null;\n        if (m == PictureMode.HDR_VIVID && g.getHdrType() != 6) return EXPLAINED;\n        if (gameModeOn(g, raw)) return "blocked_game";'),
]


def tree(dst):
    # the HB family adapter and the core: most HB menu sources live there now
    for rel in ("apps/LumenProjector/vendor/xgimi/aidl-gmpf", "apps/LumenProjector/vendor/xgimi/gmpf",
                "apps/LumenProjector/core/src", "apps/LumenProjector/core/test/menu"):
        shutil.copytree(os.path.join(G, rel), os.path.join(dst, rel), ignore=shutil.ignore_patterns("build"))
    shutil.copytree(os.path.join(G, "apps/core/lumen-menu/src"), os.path.join(dst, "apps/core/lumen-menu/src"))
    shutil.copytree(os.path.join(G, "apps/core/lumen-menu/res/values"), os.path.join(dst, "apps/core/lumen-menu/res/values"))
    shutil.copytree(os.path.join(G, "apps/LumenProjector/core/res/values"), os.path.join(dst, "apps/LumenProjector/core/res/values"))
    shutil.copytree(os.path.join(G, "apps/common/projector/res/values"), os.path.join(dst, "apps/common/projector/res/values"))
    for rel in ("apps/LumenProjector/core/src/org/lumen/projector/SettingsDevice.java",       # the shared settings rows' sources
                "apps/LumenProjector/core/src/org/lumen/projector/source/BootSource.java",   # check_wiring reads (shared())
                "apps/common/projector/src/org/lumen/projector/voice/VoiceSettings.java"):
        os.makedirs(os.path.dirname(os.path.join(dst, rel)), exist_ok=True)
        shutil.copy2(os.path.join(G, rel), os.path.join(dst, rel))
    os.makedirs(os.path.join(dst, "devices/goat_elegant/app"))
    for f in ("menu.json", "forks.tsv", "app/HbProjector.layers"):
        shutil.copy2(os.path.join(G, "devices/goat_elegant", f), os.path.join(dst, "devices/goat_elegant", f))
    # the profile flat (its layers are not copied) and the one reader of profiles the HB checks import
    menu_layers.copy_profile(os.path.join(G, "devices/goat_elegant/menu.json"), os.path.join(dst, "devices/goat_elegant/menu.json"))
    os.makedirs(os.path.join(dst, "tools/devices"), exist_ok=True)
    for f in ("menu_layers.py", "layered.py"):
        shutil.copy2(os.path.join(G, "tools/devices", f), os.path.join(dst, "tools/devices", f))
    os.makedirs(os.path.join(dst, "tools/i18n"), exist_ok=True)
    shutil.copy2(os.path.join(G, "tools/i18n/res_strings.py"), os.path.join(dst, "tools/i18n/res_strings.py"))
    # the shared texts the HB strings alias (res_strings resolves them)
    shutil.copytree(os.path.join(G, "apps/core/lumen-common-strings/res"), os.path.join(dst, "apps/core/lumen-common-strings/res"))


SRC_BASES = ("apps/LumenProjector/vendor/xgimi/aidl-gmpf", "apps/LumenProjector/core")


def path(root, rel):
    """A source of the HB app as its recipe layers it: the aidl-gmpf adapter, the core."""
    if rel.startswith("@G/"): return os.path.join(root, rel[3:])
    for base in SRC_BASES:
        f = os.path.join(root, base, rel)
        if os.path.exists(f): return f
    return os.path.join(root, SRC_BASES[0], rel)


def run(root):
    env = dict(os.environ, LUMEN_GSI=root)
    r = subprocess.run(["sh", os.path.join(root, "apps/LumenProjector/core/test/menu/run.sh")], capture_output=True, text=True, env=env)
    run.last = (r.stdout + r.stderr)[-1500:]
    return r.returncode == 0


only = os.environ.get("MUT_ONLY", "").split()
w = tempfile.mkdtemp(prefix="hb_menumut.")
try:
    base = os.path.join(w, "base"); tree(base)
    if not run(base):
        print("BROKEN: the unmutated copy fails:\n" + run.last); sys.exit(2)
    killed = survived = 0
    for name, rel, old, new in MUT:
        if only and not any(name.startswith(o) for o in only): continue
        t = os.path.join(w, name); tree(t)
        f = path(t, rel); s = open(f, encoding="utf-8").read()
        if s.count(old) != 1:
            print("BROKEN mutant %s: anchor found %d times" % (name, s.count(old))); sys.exit(2)
        open(f, "w", encoding="utf-8").write(s.replace(old, new))
        if run(t): survived += 1; print("SURVIVED " + name)
        else: killed += 1; print("killed   " + name)
        shutil.rmtree(t)
    print("hb_menu_mutate: %d killed, %d survived" % (killed, survived))
    sys.exit(1 if survived else 0)
finally:
    shutil.rmtree(w, ignore_errors=True)
