#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""hb_menu_mutate.py: mutation check of the HB side of the shared projector menu (apps/core/lumen-menu): the gates of
panel/HbMenuGates (per model, per feature.xml key, the game menu items), the HB wire tables, the light range without
the Boost step, the adapter's entry gates and refusals (panel/AidlMenuFeatures), the game menu io (panel/HbGameIo), the
owner (panel/HbMenu), the keys, App and the HB profile. Each mutant breaks one rule in a scratch copy (apps/LumenProjector,
the module's profile parser, devices/g0130/{menu.json, recipe, forks.tsv}, the Z9X and module strings);
apps/LumenProjector/test/menu/run.sh must turn red, and the unmutated copy must pass.
  python3 tools/devices/test/hb_menu_mutate.py   (MUT_ONLY="gt_ mf_" to filter)"""
import os, shutil, subprocess, sys, tempfile

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import menu_layers  # noqa: E402  (menu profiles have one reader, devices/README.md)
P = "src/org/lumen/projector/panel/"
GT, MF, GI, HM, QP = P + "HbMenuGates.java", P + "AidlMenuFeatures.java", P + "HbGameIo.java", P + "ProjectorMenu.java", \
    P + "QuickPanelController.java"
MF_HbGeneralRows = 'src/org/lumen/projector/panel/HbGeneralRows.java'
MF_HbHdmiRows = 'src/org/lumen/projector/panel/HbHdmiRows.java'
MF_HbPictureRows = 'src/org/lumen/projector/panel/HbPictureRows.java'
# APP: the gmpf families' module list (ONE_PROJECTOR step 5: App asks Family.startModules, they run GmpfModules)
KR, APP = "src/org/lumen/projector/KeyReceiver.java", "src/org/lumen/projector/GmpfModules.java"
FAM = "src/org/lumen/projector/Family.java"
PROF = "@G/devices/g0130/menu.json"
# the model's picture tables: their reader, the image model's data, the line recipe; ANY = the one source that holds
# the anchor (found by what it holds)
PT, PTD, REC, ANY = P + "PictureTables.java", "@G/devices/g0130/hal/picture_modes.tsv", \
    "@G/" + "vendors/xgimi/lines/hb/app/LumenProjector.layers", "*"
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
    ("mf_items_ungated", MF, "return HbMenuGates.gameItems(f -> AidlFeatures.on(AidlFeatures.F.valueOf(f)));", "return HbMenuGates.gameItems(f -> true);"),
    # ---- game menu io
    ("gi_sr_written", GI, "            default:\n                // sr / snd",
     "            case GmModel.SR: return g2.getSuperResolution() ? 1 : 0;\n            default:\n                // sr / snd"),
    ("gi_vrr_ungated", GI, '                if (!AidlFeatures.on(AidlFeatures.F.GAME_VRR)) throw new IllegalStateException("GAME_VRR off");\n', ""),
    ("gi_no_port_check", GI, "        onPort(g, port);\n        switch (key) {", "        switch (key) {"),
    ("gi_vrr_kept_leaving_top", GI, 'if (g2.getVrr(port)) Log.i(TAG, "145(0) before leaving top speed -> " + g2.setVrr(false, port));',
     'Log.i(TAG, "no 145(0)");'),
    # ---- owner, keys, App, the profile
    # the menu owner is the core's panel/ProjectorMenu since step 2c, the HB game io gate is the family's (Family.gameIo)
    ("hm_game_always", HM, 'p.gameMenu() && "game_menu".equals(p.gearLong()) ? Family.gameIo(c) : null', "Family.gameIo(c)"),
    ("hm_no_items_check", FAM, "org.lumen.projector.panel.AidlMenuFeatures.gameItems().isEmpty() ? null : new org.lumen.projector.panel.HbGameIo(c)",
     "new org.lumen.projector.panel.HbGameIo(c)"),
    # the gear long press of the HB is its family's (KeyReceiver calls Family.gearLong since step 3b part 4)
    ("kr_game_bar", "src/org/lumen/projector/Family.java",
     "org.lumen.projector.panel.ProjectorMenu.gearLong(ctx, fallback);", "org.lumen.projector.game.GameBar.gearLong(ctx, fallback);"),
    ("app_no_install", APP, "try { org.lumen.projector.panel.ProjectorMenu.installGameMenu(app); }", "try { }"),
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
    # ---- the picture tables are the model's data (PictureTables)
    ("pt_token_twice", PT, "if (m.put(w[1], v) != null) throw", "m.put(w[1], v); if (false) throw"),
    ("pt_value_twice", PT, "if (m.containsValue(v)) throw", "if (false) throw"),
    ("pt_unknown_table", PT, "if (m == null) throw new IllegalArgumentException(at + \"no picture table \" + w[0]);", "if (m == null) continue;"),
    ("pt_half_read", PT, "        String[] lines = text.split(\"\\n\", -1);\n", "        rows = out;\n        String[] lines = text.split(\"\\n\", -1);\n"),
    ("pt_negative", PT, "[0-9]{1,4}", "-?[0-9]{1,4}"),
    ("pt_view_frozen", PT, "return rows(feature).entrySet(); }", "return FROZEN.entrySet(); }\n            final Map<String, Integer> FROZEN = rows(feature);"),
    ("pt_columns", PT, "w.length < 3 || w.length > 4", "w.length < 3"),
    ("ptd_standard_value", PTD, "picture.mode\tstandard\t1\t", "picture.mode\tstandard\t2\t"),
    ("ptd_order", PTD, "picture.mode\tai\t10\timage_mode_ai\npicture.mode\tstandard\t1\timage_mode_standard\n",
     "picture.mode\tstandard\t1\timage_mode_standard\npicture.mode\tai\t10\timage_mode_ai\n"),
    ("ptd_base_value", PTD, "picture.custom_base\tsport\t9\t", "picture.custom_base\tsport\t8\t"),
    ("ptd_color_token", PTD, "picture.color_temp\tmovie\t16\t", "picture.color_temp\tcinema\t16\t"),
    ("gt_mode_in_code", GT, "static final Table PICTURE_MODE = new Table(FeatureId.PICTURE_MODE);",
     "static final Table PICTURE_MODE = new Table(FeatureId.PICTURE_MODE, \"ai\", 10);"),
    ("rec_no_tables", REC, "file      {device}/hal/picture_modes.tsv assets/lumen_hal/picture_modes.tsv\n", ""),
    ("start_no_tables", ANY, "PictureTables.load(new String(in.readAllBytes(), StandardCharsets.UTF_8));", "in.close();"),
    ("pr_own_vivid_rule", MF_HbPictureRows, '        if (raw != null && PictureMode.fromWire(raw) == m) return null;\n        if (gameModeOn(g, raw)) return "blocked_game";',
     '        if (raw != null && PictureMode.fromWire(raw) == m) return null;\n        if (m == PictureMode.HDR_VIVID && g.getHdrType() != 6) return EXPLAINED;\n        if (gameModeOn(g, raw)) return "blocked_game";'),
]


def tree(dst):
    # the HB family adapter and the core: most HB menu sources live there now
    for rel in ("vendors/xgimi/hal/aidl-gmpf", "vendors/xgimi/hal/gmpf",
                "apps/LumenProjector/core/src", "apps/LumenProjector/core/test/menu"):
        shutil.copytree(os.path.join(G, rel), os.path.join(dst, rel), ignore=shutil.ignore_patterns("build"))
    shutil.copytree(os.path.join(G, "apps/core/lumen-menu/src"), os.path.join(dst, "apps/core/lumen-menu/src"))
    shutil.copytree(os.path.join(G, "apps/core/lumen-menu/res/values"), os.path.join(dst, "apps/core/lumen-menu/res/values"))
    shutil.copytree(os.path.join(G, "apps/LumenProjector/core/res/values"), os.path.join(dst, "apps/LumenProjector/core/res/values"))
    for rel in ("apps/LumenProjector/core/src/org/lumen/projector/SettingsDevice.java",       # the shared settings rows' sources
                "apps/LumenProjector/core/src/org/lumen/projector/voice/VoiceSettings.java"):
        os.makedirs(os.path.dirname(os.path.join(dst, rel)), exist_ok=True)
        shutil.copy2(os.path.join(G, rel), os.path.join(dst, rel))
    # the model's files and the line recipe of its app (vendors/xgimi/lines/hb/app: every model of the line builds it)
    os.makedirs(os.path.join(dst, "devices/g0130"))
    for f in ("menu.json", "forks.tsv"):
        shutil.copy2(os.path.join(G, "devices/g0130", f), os.path.join(dst, "devices/g0130", f))
    os.makedirs(os.path.join(dst, "devices/g0130/hal"))
    shutil.copy2(os.path.join(G, "devices/g0130/hal/picture_modes.tsv"), os.path.join(dst, "devices/g0130/hal/picture_modes.tsv"))
    os.makedirs(os.path.join(dst, "vendors/xgimi/lines/hb/app"))
    shutil.copy2(os.path.join(G, "vendors/xgimi/lines/hb/app/LumenProjector.layers"),
                 os.path.join(dst, "vendors/xgimi/lines/hb/app/LumenProjector.layers"))
    # the profile flat (its layers are not copied) and the one reader of profiles the HB checks import
    menu_layers.copy_profile(os.path.join(G, "devices/g0130/menu.json"), os.path.join(dst, "devices/g0130/menu.json"))
    os.makedirs(os.path.join(dst, "tools/devices"), exist_ok=True)
    for f in ("menu_layers.py", "layered.py"):
        shutil.copy2(os.path.join(G, "tools/devices", f), os.path.join(dst, "tools/devices", f))
    os.makedirs(os.path.join(dst, "tools/i18n"), exist_ok=True)
    shutil.copy2(os.path.join(G, "tools/i18n/res_strings.py"), os.path.join(dst, "tools/i18n/res_strings.py"))
    # the shared texts the HB strings alias (res_strings resolves them)
    shutil.copytree(os.path.join(G, "apps/core/lumen-common-strings/res"), os.path.join(dst, "apps/core/lumen-common-strings/res"))


SRC_BASES = ("vendors/xgimi/hal/aidl-gmpf", "vendors/xgimi/hal/gmpf", "apps/LumenProjector/core")


def path(root, rel):
    """A source of the HB app as its recipe layers it: the aidl-gmpf adapter, the gmpf families' shared part, the core."""
    if rel.startswith("@G/"): return os.path.join(root, rel[3:])
    if rel == "*": return rel   # run(): the one source of SRC_BASES that holds the mutant's anchor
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
        f = path(t, rel)
        if f == "*":
            hits = [os.path.join(d, n) for b in SRC_BASES for d, _, ns in os.walk(os.path.join(t, b)) for n in ns
                    if n.endswith(".java") and old in open(os.path.join(d, n), encoding="utf-8").read()]
            f = hits[0] if len(hits) == 1 else os.path.join(t, "no-single-source")
            if len(hits) != 1:
                print("BROKEN mutant %s: anchor found in %d sources" % (name, len(hits))); sys.exit(2)
        s = open(f, encoding="utf-8").read()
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
