#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""menu_mutate.py: gate mutants of the X50 port onto the shared menu (apps/core/lumen-menu). Each mutant edits one
gate (light level, iris and dynamic black only where the model's stock has them, StockLight, no ambient light / laser current call, the boost setter only as the stock Boost step, eye protection
only through the stock user-row calls, HDMI rows only on HDMI, ALLM only in Auto, the stock confirmations, profile =
adapter) and must turn the fast suite red: Mt9681FeaturesTest, ProPictureTest, ColorTest, check_aidl_hal on the
LumenProjector sources and the lumen-menu snapshots of the MT9681 family profiles. Works on a scratch copy of the tree
(scratch_tree.py), never in place.
  [MUT_SHARD=I/N] python3 apps/LumenProjector/host/activity/test/menu_mutate.py [NAME_PREFIX]
The unmutated run compiles once (javac, and the warm javac of test/WarmJavac.java, which must give the same bytes); a
mutant recompiles only what its files feed, runs every test that reads the tree and stops at its first red step
(suite() below). About 4 s a mutant instead of 14 s; tools/ci/mutants.tsv still splits the 126 mutants in MUT_SHARD
rows so each stays far under the 30 min limit of a mutator on a loaded CI host.
"""
import filecmp
import glob
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import scratch_tree  # noqa: E402

APP = os.path.dirname(HERE)
G = os.path.abspath(os.path.join(APP, "..", "..", "..", ".."))
AD = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Mt9681Features.java"
# the adapter's sections (composition): the tokens, keystone and angles, light and picture, HDMI, eye protection
TOKENS = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50MenuTokens.java"
MODELS = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/ModelMenu.java"
STOCK = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/StockLight.java"
KST = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50KeystoneRows.java"
PIC = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50PictureRows.java"
HDMIROWS = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50HdmiRows.java"
EYEROWS = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50EyeRows.java"
MENU = "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/Menu.java"
GMPF = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Gmpf.java"
GMPFC = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/GmpfCall.java"   # the allow list (top-level enum)
ALLOW = "devices/g0111/research/allowed_lumenprojector.tsv"
P0111 = "devices/g0111/menu.json"
P0100 = "devices/g0100/menu.json"
P0062 = "devices/h0062/menu.json"
P0063 = "devices/h0063/menu.json"
PRO = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50ProPictureRows.java"
COLSEQ = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/ColorSequences.java"
COLROWS = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50ColorRows.java"
SPEC = "apps/core/lumen-menu/src/org/lumen/menu/MenuSpec.java"

# (name, file, old text, new text); a mutant over several files gives tuples of the three
MUTANTS = [
    # ---- 2026-12-24, TITAN beta26: the picture mode after a game
    ("the game picture named for ever", HDMIROWS, "        gameRunning = false;                                             // of an earlier read: the input may be gone since then\n", ""),
    ("a game mode kept by the vendor locks the list on Home", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/HdmiSequences.java",
     "return gameOn(h.gameProp()) && AudioRules.isHdmi(h.currentInputSource());", "return gameOn(h.gameProp());"),
    ("the mode before the game locks the contrast", PRO, "PictureSettingsRule.ONE_PAGE.withGamePicture();", "PictureSettingsRule.ONE_PAGE;"),
    # ---- rs30-menu: the RS30's own rows only on the RS30, its light without the Boost step, its VRR rule
    ('RS30 own row for the X50 too',
     'apps/LumenProjector/host/activity/src/org/lumen/x50/projector/ModelMenu.java',
     'Sequences.PICTURE_MODES, true, Family.with(FeatureId.SETTINGS_HIGH_ALTITUDE,',
     'Sequences.PICTURE_MODES, true, Family.with(FeatureId.ZOOM_MOVE, FeatureId.SETTINGS_HIGH_ALTITUDE,'),
    ("family row written without the profile gate", PIC,
     "boolean extra(FeatureId f) { return features.contains(f) && env.menu.has(f) && env.picture != null; }",
     "boolean extra(FeatureId f) { return env.picture != null; }"),
    ('RS30 light reads the Boost step',
     'apps/LumenProjector/host/activity/src/org/lumen/x50/projector/StockLight.java',
     'RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,',
     'RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,'),
    ('RS30 without its light level',
     'apps/LumenProjector/host/activity/src/org/lumen/x50/projector/StockLight.java',
     'RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,',
     'RS30_IRIS(IRIS_ATHENA3_ULTRA_MAX, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.PICTURE_IRIS,'),
    ('RS30 Ultra without its light level',
     'apps/LumenProjector/host/activity/src/org/lumen/x50/projector/StockLight.java',
     'RS30_SINGLE_IRIS(IRIS_ATHENA3, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS,',
     'RS30_SINGLE_IRIS(IRIS_ATHENA3, new int[]{5, 25, 40}, new FeatureId[]{FeatureId.PICTURE_IRIS,'),
    ('G0168 names 17 warm', MODELS,
     'new String[]{"standard", "movie", "d65", "balanced"}, GmpfModel.G0168),',
     'new String[]{"standard", "movie", "d65", "warm"}, GmpfModel.G0168),'),
    ('G0168 without the light rows of its build', STOCK,
     '"G0114", "G0168")),', '"G0114")),'),
    ('G0168 takes the colour temperature names of the row it copies', MODELS,
     'this(like.tokens, like.ids, like.dolbyModes, like.extras, colorTemps,',
     'this(like.tokens, like.ids, like.dolbyModes, like.extras, like.colorTemps,'),
    ("gamut written in the office mode", PIC,
     "                if (!PictureSequences.gamutAllowed(p.pictureMode())) return Result.refused(R_NOT_OFFICE, readNow());\n", ""),
    ("RS30 rows never read", AD, "        picture.readExtras(b);\n", ""),
    ('g0155 profile without the VRR rule',
     'devices/g0155/menu.json',
     '  "model": "G0155",\n',
     '  "model": "G0155",\n  "game_menu": {"vrr_top_speed": false},\n'),
    ('g0155 profile without the screen displacement',
     'devices/g0155/menu.json',
     '  "model": "G0155",\n',
     '  "model": "G0155",\n  "off": {"zoom.move": "mutant"},\n'),
    ("screen displacement page not opened", AD, "FeatureId.ZOOM, FeatureId.ZOOM_MOVE, FeatureId.FOCUS_MANUAL", "FeatureId.ZOOM, FeatureId.FOCUS_MANUAL"),
    ("lamp for every model", AD,
     "        if (light != null) s.addAll(light.rows());",
     "        s.add(FeatureId.LAMP);\n        if (light != null) s.addAll(light.rows());"),
    ("lamp read / write without the model gate", PIC, "    boolean lamp() { return stock(FeatureId.LAMP); }", "    boolean lamp() { return true; }"),
    ("StockLight lets a model without a stock row in", STOCK,
     "for (StockLight l : values()) for (GmpfModel g : l.models) if (g.model.equals(b)) return l;",
     "for (StockLight l : values()) for (GmpfModel g : l.models) if (g.model.equals(b)) return l;\n        if (b.equals(\"G0082\")) return X50;"),
    ('TITAN Max without its light rows',
     'apps/LumenProjector/host/activity/src/org/lumen/x50/projector/StockLight.java',
     'GmpfModel.TITAN_NOIR_PRO, GmpfModel.TITAN_NOIR_MAX),',
     'GmpfModel.TITAN_NOIR_PRO),\n    TITAN_MAX_BARE(IRIS_DIANA, new int[0], new FeatureId[]{FeatureId.PICTURE_IRIS}, GmpfModel.TITAN_NOIR_MAX),'),
    ('Ultra Max profile loses the lamp',
     'devices/g0100/menu.json',
     '  "model": "G0100",\n',
     '  "model": "G0100",\n  "off": {"lamp": "mutant"},\n'),
    ('RS30 profile loses the lamp',
     'devices/g0155/menu.json',
     '  "model": "G0155",\n',
     '  "model": "G0155",\n  "off": {"lamp": "mutant"},\n'),
    ('TITAN Max profile loses the lamp',
     'devices/h0063/menu.json',
     '  "model": "H0063",\n',
     '  "model": "H0063",\n  "off": {"lamp": "mutant"},\n'),
    ('RS30 profile gets a Boost step',
     'devices/g0155/menu.json',
     '  "features": {\n',
     '  "features": {\n    "boost": {"level": 11},\n'),
    ('Ultra profile loses its Boost step',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "off": {"boost": "mutant"},\n'),
    ('Ultra profile loses its black level tuning',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "off": {"picture.black_tuning": "mutant"},\n'),
    ("lamp sent under a stock Boost", PIC,
     "                int back = free ? IrisLight.lightSend(hal, v, boost()) : Sequences.lightSend(hal, v, boost());",
     "                hal.lightLevelSet(v);\n                int back = v;"),
    ("lamp value invented under Boost", PIC,
     "                if (v >= Hal.LIGHT_MIN && v <= Hal.LIGHT_MAX) x.number(FeatureId.LAMP, v);",
     "                if (v > 0) x.number(FeatureId.LAMP, v);"),
    ("ambient light getter in the transport", GMPFC,
     "    GET_INTERFACE_HASH(null, HalCodes.META_GET_INTERFACE_HASH, \"getInterfaceHash\"),",
     "    GET_INTERFACE_HASH(null, HalCodes.META_GET_INTERFACE_HASH, \"getInterfaceHash\"),\n        GET_AL_ON_OFF(GmpfIface.DISPLAY, 60, \"getALOnOff\"),"),
    ("ambient light getter in transport and allow list", (GMPFC, ALLOW),
     ("    GET_INTERFACE_HASH(null, HalCodes.META_GET_INTERFACE_HASH, \"getInterfaceHash\"),", "DisplayManager\t84\tgetCurrentKeystoneMode"),
     ("    GET_INTERFACE_HASH(null, HalCodes.META_GET_INTERFACE_HASH, \"getInterfaceHash\"),\n        GET_AL_ON_OFF(GmpfIface.DISPLAY, 60, \"getALOnOff\"),",
      "DisplayManager\t60\tgetALOnOff\tboolean()\tmutant\nDisplayManager\t84\tgetCurrentKeystoneMode")),
    ("laser current table call named by the adapter", AD,
     "    @Override public boolean ready() { return hal != null && hdmi != null; }",
     "    @Override public boolean ready() { return hal != null && hdmi != null; }\n    void lumens() { String m = \"setDlpLumensComponentRGBLevel\"; }"),
    ("boost setter named by the adapter", AD,
     "    @Override public boolean ready() { return hal != null && hdmi != null; }",
     "    @Override public boolean ready() { return hal != null && hdmi != null; }\n    void boost() { String m = \"setLensDispMode\"; }"),
    ("eye off without the stock property", EYEROWS,
     "        if (EYE_OFF.equals(value)) return check(!Sequences.eyeSet(hal, env.props, false));",
     "        if (EYE_OFF.equals(value)) { hal.eyeSwitchSet(false); return check(!hal.eyeSwitch()); }"),
    ('eye mode change also toggles the switch',
     'vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50EyeRows.java',
     '        if (!Sequences.eyeSwitch(hal, env.props) && !Sequences.eyeSet(hal, env.props, true)) return check(false);',
     '        Sequences.eyeSet(hal, env.props, true);'),
    ("no confirm before eye off", AD,
     "            if (EYE_OFF.equals(value)) return Boolean.FALSE.equals(eyeOnNow) ? null : \"eye_off_desc\";",
     "            if (EYE_OFF.equals(value)) return null;"),
    ("no confirm before the ceiling", AD,
     "            return putNow != null && !Sequences.ceilingNeedsConfirm(putNow) ? null : \"ceiling_desc\";",
     "            return null;"),
    ("no confirm before top speed", AD,
     "        if (FeatureId.GAME_SPEED == feature && SPEED_TOP.equals(value)) return \"speed_top_confirm\";", ""),
    ('eye protection written without the stock question',
     'vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Mt9681Features.java',
     '                return ask == null ? setNow(feature, value) : Result.ask(question(ask), readNow());',
     '                return setNow(feature, value);'),
    ("the performance mode written without the stock question", AD,
     "\n                || FeatureId.PICTURE_MODE == feature && PM_PERFORMANCE.equals(value)) {", ") {"),
    ("a no to the question still writes", AD,
     "() -> onHal(cb, () -> Result.done(readNow())));", "() -> onHal(cb, () -> setNow(feature, value)));"),
    ("the overlay engine started by the X50 app", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java",
     "    @Override public void onCreate() {\n        super.onCreate();",
     "    @Override public void onCreate() {\n        super.onCreate();\n        org.lumen.projector.ui.OverlayHost.get(this);"),
    ("HDMI range off HDMI", HDMIROWS,
     "                HdmiSequences.needHdmi(hdmi);\n                hdmi.hdmiRangeSet(r);", "                hdmi.hdmiRangeSet(r);"),
    ("ALLM outside Auto", HDMIROWS,
     "                if (!AudioRules.allmShown(HdmiSequences.gameModeRead(hdmi))) return Result.refused(R_UNAVAILABLE, readNow());\n", ""),
    ("ALLM read outside Auto", HDMIROWS,
     "                    if (AudioRules.allmShown(g)) x.put(", "                    if (true) x.put("),
    ("top speed without the corner reset", HDMIROWS,
     "HdmiSequences.gameSpeedTop(hdmi, () -> Sequences.cornerReset(hal));", "HdmiSequences.gameSpeedTop(hdmi, () -> true);"),
    ("a sound value with no X50 node gets a token", TOKENS,
     "        for (int i = 0; i < Sequences.SOUND_MODES.length; i++) if (Sequences.SOUND_MODES[i] == v) return SOUND_TOKENS[i];\n        return null;",
     "        for (int i = 0; i < Sequences.SOUND_MODES.length; i++) if (Sequences.SOUND_MODES[i] == v) return SOUND_TOKENS[i];\n        return \"standard\";"),
    ("a picture id outside the model's list gets a token", MODELS,
     "        for (int i = 0; i < ids.length; i++) if (ids[i] == id) return tokens[i];\n        return null;",
     "        for (int i = 0; i < ids.length; i++) if (ids[i] == id) return tokens[i];\n        return \"ai\";"),
    ("the RS30 takes the X50 picture modes", MODELS,
     "X50ThreeD.FIVE, Family.NONE, GmpfModel.rs30Flagship()),", "X50ThreeD.FIVE, Family.NONE),"),
    # the eye switch or its modes and the lens memory row are
    # the menu layers' (eye options, zoom.memory), not the model table
    # (no RS30 eye layer mutants: both RS30 lines take the base profile's stock on/off switch since an earlier change, no
    # line layer names the eye row any more; the snapshots hold choice eye [off, on] on every RS30)
    ('eye/lens layer: the RS30 Flagships without the lens memory', 'vendors/xgimi/lines/rs30-flagship/rs30-flagship.menu.json',
     '{"header": "smart", "rows": ["keystone.wall_color", "zoom.memory"]}', '{"header": "smart", "rows": ["keystone.wall_color"]}'),
    ('eye/lens layer: the eye modes on any options', TOKENS,
     'return options != null && (options.contains(EYE_FOLLOW) || options.contains(EYE_REST));', 'return options != null;'),
    ('eye/lens layer: the eye modes never', TOKENS,
     'return options != null && (options.contains(EYE_FOLLOW) || options.contains(EYE_REST));', 'return false;'),
    ('eye/lens layer: the adapter forgets the eye options of the profile', AD, 'host, features, this::readNow, eyeOptions);',
     'host, features, this::readNow, null);'),
    ('eye/lens layer: the app passes no eye options', 'apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java',
     'MenuController.profile(app).options(FeatureId.EYE));', 'null);'),
    ('eye/lens layer: the lens memory on every firmware', 'vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50FirmwareRows.java',
     '            case ZOOM_MEMORY:\n                return GmpfFirmware.LENS_MEMORY;\n', ''),
    ('eye/lens layer: the lens memory not on the RS30 Flagships', 'vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfFirmware.java',
     'LENS_MEMORY(GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344, GmpfHash.RS30),',
     'LENS_MEMORY(GmpfHash.X50, GmpfHash.X50_V1254, GmpfHash.X50_V1338, GmpfHash.TITAN_V1299, GmpfHash.TITAN_V1344),'),
    ("the X50 loses the mirroring tile", AD,
     "            FeatureId.NETWORK, FeatureId.MIRRORING, FeatureId.GAME_MODE,", "            FeatureId.NETWORK, FeatureId.GAME_MODE,"),
    ('the RS30 profile without the mirroring tile',
     'devices/g0155/menu.json',
     '  "model": "G0155",\n',
     '  "model": "G0155",\n  "off": {"mirroring": "mutant"},\n'),
    ("the eye switch takes any value as on", EYEROWS,
     "            if (!EYE_ON.equals(value)) throw new IllegalArgumentException(\"eye \" + value);\n", ""),
    ("the eye switch read through the modes", EYEROWS,
     "            if (!env.eyeModes) {\n                x.put(FeatureId.EYE, eyeSwitchToken(on));\n                return;\n            }\n", ""),
    ('an RS30 picture token missing in its profile',
     'vendors/xgimi/lines/rs30/rs30.menu.json',
     '"movie", "color_accuracy", "bright", "performance", "dv_bright"',
     '"movie", "color_accuracy", "performance", "dv_bright"'),
    ('the RS30 profile without its performance mode',
     'vendors/xgimi/lines/rs30/rs30.menu.json',
     '"bright", "performance", "dv_bright"',
     '"bright", "dv_bright"'),
    ('a hint the X50 tree lacks',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "hints": {"keystone.realtime": "game_mode"},\n'),
    ('a stock feature the adapter does not implement',
     'devices/g0100/menu.json',
     '  "features": {\n',
     '  "features": {\n    "picture.ai_contrast": {},\n'),
    ("restore without the lens homes", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Sequences.java",
     "        h.zoomHome();\n", ""),
    # core-menu-x50host: the quick menu D in the activity host, the old menu only over the eye-protection cover
    ("the quick menu opens over the eye-protection cover", MENU,
     "return EYEGUARD_PKG.equals(topPackage) ? GearOpen.COVER : GearOpen.QUICK;", "return GearOpen.QUICK;"),
    ("the old menu everywhere", MENU,
     "        if (o == GearOpen.COVER) return GearAction.COVER_MENU;", "        if (o != GearOpen.NOTHING) return GearAction.COVER_MENU;"),
    ("a menu with an unknown front", MENU,
     "        if (!mayOpenOver(topPackage)) return GearOpen.NOTHING;\n", ""),
    ("long gear over the cover leaves the cover", MENU,
     "        if (o == GearOpen.COVER) return GearAction.COVER_MENU;\n        if (longPress) return GearAction.LONG;",
     "        if (longPress) return GearAction.LONG;\n        if (o == GearOpen.COVER) return GearAction.COVER_MENU;"),
    ("the old menu over the cover not on the eye row", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/KeyReceiver.java",
     "MenuRow row = Menu.rowOver(Menu.EYEGUARD_PKG, asked);", "MenuRow row = asked;"),
    ("the quick menu in the overlay host", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java",
     "        return org.lumen.x50.projector.X50Menu.host(app);", "        return null;"),
    ("the X50 menu builds the overlay host", "apps/LumenProjector/core/src/org/lumen/projector/panel/ProjectorMenu.java",
     "            PanelHost host = Family.menuHost(app);",
     "            PanelHost host = org.lumen.projector.ui.OverlayPanelHost.get(app);"),
    ("the X50 menu not rebuilt in a new locale", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java",
     "    public static final boolean MENU_LOCALE_REBUILD = true;", "    public static final boolean MENU_LOCALE_REBUILD = false;"),
    ("the X50 menu outside the core owner", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java",
     "        return ProjectorMenu.get(c);", "        return new MenuController(c, newFeatures(c), new X50MenuPages(c));"),
    ("the game menu in the overlay host", "apps/LumenProjector/core/src/org/lumen/projector/panel/ProjectorMenu.java",
     "            GameMenu.install(c, io, Family.menuHost(c));", "            GameMenu.install(c, io);"),
    ("the game menu not installed", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/App.java",
     "            X50Menu.installGameMenu(this);", "            if (false) X50Menu.installGameMenu(this);"),
    ("the game menu without the X50 calls", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java",
     "        return new org.lumen.projector.panel.X50GameIo();", "        return null;"),
    ("the quick menu host without the cover gate", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java",
     "public boolean mayShow() { return Menu.menuOver(KeyReceiver.topPackage(app)) == GearOpen.QUICK; }",
     "public boolean mayShow() { return true; }"),
    ("the activity host ignores the gate", "apps/core/lumen-menu/src/org/lumen/projector/ui/ActivityPanelHost.java",
     "        if (!allowed()) {\n            Log.i(TAG, \"not shown now", "        if (false) {\n            Log.i(TAG, \"not shown now"),
    ("a failing gate shows the panel", "apps/core/lumen-menu/src/org/lumen/projector/ui/ActivityPanelHost.java",
     "            Log.w(TAG, \"gate: \" + t);\n            return false;", "            Log.w(TAG, \"gate: \" + t);\n            return true;"),
    ("the overlay permission asked", "apps/LumenProjector/host/activity/AndroidManifest.xml",
     "    <uses-permission android:name=\"android.permission.REAL_GET_TASKS\" />",
     "    <uses-permission android:name=\"android.permission.REAL_GET_TASKS\" />\n    <uses-permission android:name=\"android.permission.SYSTEM_ALERT_WINDOW\" />"),
    ("the menu window activity not declared", "apps/LumenProjector/host/activity/AndroidManifest.xml",
     "android:name=\"org.lumen.projector.ui.PanelActivity\"", "android:name=\".PanelActivity\""),
    ("the performance question opens on Cancel", MENU,
     "        return \"pm_performance_desc\".equals(text);", "        return false;"),
    ("every question opens on OK", MENU,
     "        return \"pm_performance_desc\".equals(text);", "        return text != null;"),
    ("the OK-first page still focuses Cancel", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java",
     "            return p.setInitialFocus(msg != null ? 1 : 0);", "            return p.setInitialFocus(msg != null ? 2 : 1);"),
    ("the OK-first question goes through the Cancel-first confirm", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java",
     "            if (Menu.okFirst(text) && shown instanceof PagedPanel) {", "            if (false && shown instanceof PagedPanel) {"),
    ("a question asked with no menu writes", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java",
     "                Log.i(App.TAG, \"question \" + text + \" not asked: nothing written\");\n                no.run();\n                return;",
     "                yes.run();\n                return;"),
    ("level angles read on every page", KST,
     "        boolean want = live != null && MenuSpec.KEYSTONE.equals(section)", "        boolean want = live != null"),
    ("level angles read without the stock dialog calls", KST,
     "        if (angles.active()) {\n            read(b, x -> {", "        if (true) {\n            read(b, x -> {"),
    ("the angle watch left on after the page", KST,
     "            if (was) env.halThread.execute(this::anglesStop);\n", ""),
    ("no angle heartbeat", KST,
     "        host.later(() -> angleBeat(gen), Sequences.ANGLE_HEARTBEAT_MS);\n    }\n\n    private void anglesStart()",
     "    }\n\n    private void anglesStart()"),
    ("old angle reads go on after the page", KST,
     "        if (gen != angleGen || angleLive == null) return;           // a read of an older page ends here (main)",
     "        if (angleLive == null) return;"),
    ("an invented angle when the vendor has none", TOKENS,
     "        if (a == null || a.length < 2) return null;\n        return MenuState.builder().put(FeatureId.KEYSTONE_ANGLE_H",
     "        if (a == null || a.length < 2) a = new float[]{0f, 0f};\n        return MenuState.builder().put(FeatureId.KEYSTONE_ANGLE_H"),
    ("dynamic black for every model", AD,
     "        if (light != null) s.addAll(light.rows());",
     "        s.add(FeatureId.PICTURE_DYNAMIC_BLACK);\n        if (light != null) s.addAll(light.rows());"),
    ('dynamic black not a stock row of the Ultra',
     'apps/LumenProjector/host/activity/src/org/lumen/x50/projector/StockLight.java',
     'FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,',
     '}, GmpfModel.X50_ULTRA, GmpfModel.X50_ULTRA_MAX,'),
    ("dynamic black read without the model gate", PIC,
     "        if (dynamicBlack() || blackTuning()) {\n            read(b, x -> {\n                int type = hal.dynamicBlack();",
     "        if (true) {\n            read(b, x -> {\n                int type = hal.dynamicBlack();"),
    ("dynamic black sent in office / PC / HDR Vivid", PIC,
     "                if (!Sequences.dynamicBlackAllowed(mode)) return Result.refused(Menu.dynamicBlackBlockedKey(mode), readNow());\n", ""),
    ("dynamic black without the picture mode read", PIC,
     "                int mode = hal.pictureMode();\n                if (!Sequences.dynamicBlackAllowed(mode))",
     "                int mode = 10;\n                if (!Sequences.dynamicBlackAllowed(mode))"),
    # the write guard of 172 stands behind setNow's profile guard (featuresOf has no dynamic black on a model without a
    # StockLight row), so the gate itself is mutated: open for every model, such a model must still never read or write it
    ("dynamic black gate open for every model", PIC,
     "    boolean dynamicBlack() { return stock(FeatureId.PICTURE_DYNAMIC_BLACK); }",
     "    boolean dynamicBlack() { return true; }"),
    ("dynamic contrast without its read back", PIC,
     "                boolean done = Sequences.dynamicContrastSet(hal, want) == want;\n",
     "                hal.dynamicContrastSet(want);\n                boolean done = true;\n"),
    ('Ultra Max profile loses dynamic black',
     'devices/g0100/menu.json',
     '  "model": "G0100",\n',
     '  "model": "G0100",\n  "off": {"picture.dynamic_black": "mutant"},\n'),
    ('TITAN Max profile loses dynamic black',
     'devices/h0063/menu.json',
     '  "model": "H0063",\n',
     '  "model": "H0063",\n  "off": {"picture.dynamic_black": "mutant"},\n'),
    ('an unknown settings row',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "features": {"settings.projector": {}},\n'),
    ("the sleep choices translated anew", "apps/LumenProjector/host/activity/res/values-ru/strings_sleep.xml",
     "</resources>", '    <string name="sleep_minutes">%1$d минут</string>\n</resources>'),
    # ---- x50-iris: the stock iris row on GmTvManager 199 / 200
    ("iris: read / write without the model gate", PIC, "    boolean iris() { return stock(FeatureId.PICTURE_IRIS); }",
     "    boolean iris() { return true; }"),
    ("iris: the adapter offers the light rows of no model", AD, "        if (light != null) s.addAll(light.rows());\n", ""),
    ("iris: sent in the office mode", PIC, "                if (no != null) return Result.refused(no, readNow());\n", ""),
    ("iris: the picture mode rule asked with no model", PIC,
     "Sequences.irisRefusal(hal.pictureMode(), v, env.light)", "Sequences.irisRefusal(hal.pictureMode(), v, null)"),
    ("iris: the RS30 bright mode leaves the row open (the vendor f/2.0 rule not in the lock)", PIC,
     "Sequences.irisLock(mode, env.light)", "Sequences.irisLock(mode, null)"),
    ("iris: the lock ignores the vendor f/2.0 modes", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Sequences.java",
     "return irisRefusal(pictureMode, ANY_IRIS, light);", "return irisRefusal(pictureMode, ANY_IRIS, null);"),
    ("iris: the allow list lets any 199 argument through", GMPFC,
     "\"SetIrisLevel\", \"0;20;30;35;40;50;55;70\")", "\"SetIrisLevel\", \"0..100\")"),
    ("iris: f2 and f3 swapped on the wire", TOKENS,
     "IRIS_TOKENS = {\"dynamic\", \"f2\", \"f3\",", "IRIS_TOKENS = {\"dynamic\", \"f3\", \"f2\","),
    ("iris: a pick without its read back", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Sequences.java",
     "        h.irisLevelSet(level);\n        return h.irisLevel();", "        h.irisLevelSet(level);\n        return level;"),
    ("iris: a read outside the stock map shown as dynamic", TOKENS,
     "return IRIS_TOKENS[i];\n        return null;", "return IRIS_TOKENS[i];\n        return IRIS_TOKENS[0];"),
    ("iris: the light level sent while the iris holds it", PIC,
     "                if (held != null) return Result.refused(held, readNow());\n", ""),
    ("iris: the read skipped", PIC,
     "            x.put(FeatureId.PICTURE_IRIS, irisToken(v));\n", ""),
    ('iris: the Ultra profile loses the row',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "off": {"picture.iris": "mutant"},\n'),
    ('iris: the Ultra profile options out of the stock order',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "features": {"picture.iris": {"options": ["f2", "f3", "f4", "f5_5", "f7", "dynamic"]}},\n'),
    ('iris: Ultra Max profile loses the row',
     'devices/g0100/menu.json',
     '  "model": "G0100",\n',
     '  "model": "G0100",\n  "off": {"picture.iris": "mutant"},\n'),
    ('iris: RS30 profile loses the row',
     'devices/g0155/menu.json',
     '  "model": "G0155",\n',
     '  "model": "G0155",\n  "off": {"picture.iris": "mutant"},\n'),
    ("iris: RS30 profile in the X50 order", "vendors/xgimi/lines/rs30-flagship/rs30-flagship.menu.json",
     "[\"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\", \"dynamic\"]", "[\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]"),
    ('iris: TITAN Pro profile loses the row',
     'devices/h0062/menu.json',
     '  "model": "H0062",\n',
     '  "model": "H0062",\n  "off": {"picture.iris": "mutant"},\n'),
    ("iris: the allow list loses 200", ALLOW, "GmTvManager\t200\tGetIrisLevel", "GmTvManager\t200\tGetIrisLevelX"),
    # ---- quick-3d-x50: each model's 3D options are its stock tree's (profile = X50ThreeD.options)
    ('3d: frame packing on the RS30',
     'devices/g0155/menu.json',
     '  "features": {\n',
     '  "features": {\n    "picture.3d": {"options": ["off", "sbs", "tb", "sbs_2d", "tb_2d", "frame_packing"]},\n'),
    ('3d: the X50 Ultra without 3D',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "off": {"picture.3d": "mutant"},\n'),
    ('3d: the TITAN Noir Pro without frame packing',
     'devices/h0062/menu.json',
     '  "features": {\n',
     '  "features": {\n    "picture.3d": {"options": ["off", "sbs", "tb", "sbs_2d", "tb_2d"]},\n'),
    ('3d: the Ultra Max in another order',
     'devices/g0100/menu.json',
     '  "features": {\n',
     '  "features": {\n    "picture.3d": {"options": ["off", "tb", "sbs", "sbs_2d", "tb_2d", "frame_packing"]},\n'),
    ('3d: the TITAN Noir Max without 3D',
     'devices/h0063/menu.json',
     '  "model": "H0063",\n',
     '  "model": "H0063",\n  "off": {"picture.3d": "mutant"},\n'),
    # ---- rs30-parity-picture: the family picture rows, profile = adapter, the stock rules in the adapter
    ("a family picture row written without the model gate", PRO,
     "boolean has(FeatureId f) { return features.contains(f) && env.menu.has(f) && env.pro != null; }",
     "boolean has(FeatureId f) { return env.pro != null; }"),
    ('the X50 profile without its colour temperature',
     'devices/g0111/menu.json',
     '  "model": "G0111",\n',
     '  "model": "G0111",\n  "off": {"picture.color_temp": "mutant"},\n'),
    ('the Ultra Max offers balanced',
     'devices/g0100/menu.json',
     '  "features": {\n',
     '  "features": {\n    "picture.color_temp": {"options": ["standard", "movie", "d65", "balanced"]},\n'),
    ("colour temperature written in the office mode", PRO,
     "                if (!ProPictureSequences.colorTempAllowed(mode)) return Result.refused(R_NOT_OFFICE, readNow());\n", ""),
    ("tone mapping written for SDR", PRO,
     "                if (!ProPictureSequences.hdrMappingAllowed(type, hal.pictureMode())) return Result.refused(R_HDR10, readNow());\n", ""),
    ("senior colour written in the performance mode", PRO,
     "                if (!ProPictureSequences.elderAllowed(mode)) {", "                if (false) {"),
    ("the gamma choices not following the content", PRO,
     "            read(b, x -> x.options(FeatureId.PICTURE_GAMMA, ProPictureSequences.gammaOptions(p.hdrType())));\n", ""),
    ("another model's colour temperature sent", PRO,
     '                if (!env.menu.colorTemp(value)) throw new IllegalArgumentException("colour temperature " + value);\n', ""),
    ("senior colour back in the eye section", SPEC,
     "{EYE, new Object[][]{{null, FeatureId.EYE}}},", "{EYE, new Object[][]{{null, FeatureId.EYE, FeatureId.EYE_ELDER_COLOR}}},"),
    # the auto mode switch row only in its stock modes (IMAX Enhanced, HDR Vivid, Filmmaker), else only while on
    ('auto mode switch shown in every mode',
     'vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/ColorSequences.java',
     'return !dvShown(hdrType) && (on || contains(AUTO_SWITCH_MODES, pictureMode));',
     'return !dvShown(hdrType);'),
    ('auto mode switch hidden while on in another mode', COLSEQ,
     'return !dvShown(hdrType) && (on || contains(AUTO_SWITCH_MODES, pictureMode));',
     'return !dvShown(hdrType) && contains(AUTO_SWITCH_MODES, pictureMode);'),
    # after a reset the dynamic black of the user is back and the HDR screen metadata goes out again
    ('a colour page reset leaves the dynamic black off', COLROWS, '            blackBack(black);\n', ''),
    ('a colour page reset leaves the level of the dynamic black low', COLROWS,
     '            if (before[1] != Integer.MIN_VALUE && hal.dynamicBlackLevel() != before[1]) hal.dynamicBlackLevelSet(before[1]);\n', ''),
    ('a colour page reset turns a dynamic black on that was off', COLROWS,
     'if (Sequences.dynamicBlackOn(hal.dynamicBlack()) != was) Sequences.dynamicBlackUserSet(hal, was);', 'Sequences.dynamicBlackUserSet(hal, true);'),
    ('the HDR screen metadata not sent after any reset', 'vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50Rows.java',
     '                    && ColorSequences.hdrPageShown(c.hdrType())) ColorSequences.screenAgain(c);   // TV 78, 186, 185\n', '                    ) { }\n'),
    ('a reset of the picture mode does not send the HDR screen metadata', PRO,
     '        if (ok) afterReset(port -> GamePicture.resetInGame(port, env.pro.hdrType()));\n', ''),
    # after a reset (TITAN Noir Max beta25): the HDR screen metadata again, a colour page in game mode through its setters
    ('HDR screen metadata not sent again after a reset', COLSEQ,
     '        h.screenSet(now[0], now[1]);\n        return true;', '        return true;'),
    ('HDR screen metadata sent again with a gain out of range', COLSEQ,
     '        if (now == null || !gain(now[0]) || !contains(HDR_SIZES, now[1])) return false;\n        h.screenSet(now[0], now[1]);',
     '        if (now == null || !contains(HDR_SIZES, now[1])) return false;\n        h.screenSet(now[0], now[1]);'),
    ('2-point reset in game mode sends an out of range value', COLSEQ,
     '                if (!inRange(v)) continue;\n                h.wb2Set(i, v);', '                h.wb2Set(i, v);'),
    ('2-point reset in game mode sends nothing', COLSEQ, '                h.wb2Set(i, v);\n', ''),
    ('11-point reset in game mode sends nothing', COLSEQ, '                h.wbPointSet(level, p[0], p[1], p[2]);\n', ''),
    ('11-point reset in game mode sends a level out of range', COLSEQ,
     '                if (p == null || p.length < 3 || !inRange(p[0]) || !inRange(p[1]) || !inRange(p[2])) continue;',
     '                if (p == null || p.length < 3) continue;'),
    ('colour correction reset in game mode sends nothing', COLSEQ, '                h.hsySet(type, b);\n', ''),
    ('colour correction reset in game mode sends a byte out of range', COLSEQ,
     '                for (byte x : b) ok &= inRange(x);\n', ''),
]

LAYER = r'''set -u
cd "$G"
# the app as its recipe layers it: the activity host with the MT9681 HAL adapter's sources
V=$O/g/apps/LumenProjector
mkdir -p "$V" && for f in "$PWD"/* "$PWD"/apps/*; do [ -e "$O/g/${f#"$PWD"/}" ] || ln -s "$f" "$O/g/${f#"$PWD"/}"; done && cp -R apps/LumenProjector/host/activity/. "$V/" && cp -R vendors/xgimi/hal/mt9681-aidl/src/. "$V/src/"
'''
L = "apps/LumenProjector/host/activity/test"
MENU_SRC = "apps/core/lumen-menu/src/org/lumen/menu"
SNAP = "apps/core/lumen-menu/test/snapshots"
JFLAGS = ["-encoding", "UTF-8", "-nowarn", "-proc:none"]
JH = None            # the JDK (JAVA_HOME, else java_home of macOS 21 / 17)
WARM = None          # the warm javac (test/WarmJavac.java)
BASE = None          # what the unmutated run built: {"x50": (key, classes), "menu": (key, classes), "snap": {model: key}}
BASE_DIR = None      # its class folders


def java_home():
    if os.environ.get("JAVA_HOME"):
        return os.environ["JAVA_HOME"]
    for v in ("21", "17"):
        r = subprocess.run(["/usr/libexec/java_home", "-v", v], capture_output=True, text=True)
        if r.returncode == 0:
            return r.stdout.strip()
    sys.exit("menu_mutate: no JDK (set JAVA_HOME)")


class Warm:
    """javac in one JVM for the whole run (WarmJavac.java): a mutant's compile in ~0.9 s instead of ~3.3 s cold."""

    def __init__(self):
        self.p = subprocess.Popen([os.path.join(JH, "bin", "java"), "-Xmx1g", os.path.join(HERE, "WarmJavac.java")],
                                  stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)

    def javac(self, log, args):
        self.p.stdin.write("\t".join([log] + JFLAGS + args) + "\n")
        self.p.stdin.flush()
        answer = self.p.stdout.readline()
        if not answer.startswith("rc "):
            raise RuntimeError("WarmJavac stopped: %r" % answer)
        return int(answer.split()[1])

    def close(self):
        self.p.stdin.close()
        self.p.wait()


def cold_javac(log, args):
    with open(log, "w") as fh:
        return subprocess.run([os.path.join(JH, "bin", "javac")] + JFLAGS + args, stdout=fh, stderr=fh).returncode


def argfile(path):
    """The source paths of a javac argument file of javac_list.py (one quoted path per line)."""
    out = []
    for line in open(path, encoding="utf-8").read().splitlines():
        if line:
            out.append(line[1:-1].replace('\\"', '"').replace("\\\\", "\\"))
    return out


def key(files, o):
    """The inputs of a compile or a snapshot: each file's path (O left out) and bytes, in order. Same key, same
    class files: the compile of the unmutated run is reused."""
    h = hashlib.sha256()
    for f in files:
        h.update(f.replace(o, "<O>").encode() + b"\0")
        with open(f, "rb") as fh:
            h.update(fh.read() + b"\0")
    return h.hexdigest()


def same_tree(a, b):
    """True when the class folders A and B hold the same files with the same bytes."""
    def files(d):
        return sorted(os.path.relpath(os.path.join(r, f), d) for r, _, fs in os.walk(d) for f in fs)
    fa, fb = files(a), files(b)
    return fa == fb and all(filecmp.cmp(os.path.join(a, f), os.path.join(b, f), shallow=False) for f in fa)


def run(cmd, cwd, out):
    with open(out, "w") as fh:
        return subprocess.run(cmd, cwd=cwd, stdout=fh, stderr=subprocess.STDOUT).returncode


def red_lines(log, n=2):
    """The first FAIL lines of a red test's log on stderr (as the shell suite did)."""
    try:
        sys.stderr.write("".join([ln for ln in open(log, encoding="utf-8", errors="replace") if ln.startswith("FAIL")][:n]))
    except OSError:
        pass


def suite(baseline=False):
    """One run of the suite on the scratch tree G: 0 green, else the step that went red (1 the X50 compile, 2
    Mt9681FeaturesTest, 3 check_aidl_hal, 4 / 5 a menu snapshot invalid / changed, 6 ProPictureTest, 7 ColorTest, 8 the
    menu view). The unmutated run (BASELINE) runs every step and keeps its compiles; a mutant's run stops at its first
    red step (the verdict is any red step) and reruns only the steps whose inputs it changed: the X50 compile when a
    file of the compile list changed, the menu compile when a lumen-menu source changed, a model's snapshot when its
    merged profile or the menu classes changed. The tests and check_aidl_hal read the tree themselves and always run."""
    global BASE
    o = tempfile.mkdtemp(prefix="x50mm.")
    try:
        # the menu profiles as readers see them (the layers merged, devices/README.md), the mutated layers included
        view = os.path.join(o, "view")
        r = subprocess.run(["sh", os.path.join(G, "tools/apps/app"), "--root", G, "menu-view", view], capture_output=True, text=True)
        if r.returncode != 0:
            return 8
        subprocess.run(["sh", "-c", LAYER], env=dict(os.environ, G=view, O=o), check=False)
        v = os.path.join(o, "g/apps/LumenProjector")
        s = os.path.join(v, "src/org/lumen/x50/projector")
        # the compile list of test/run.sh (test/javac_main.txt)
        main = os.path.join(o, "main.txt")
        with open(main, "w") as fh:
            if subprocess.run([sys.executable, "-B", "%s/javac_list.py" % L, "%s/javac_main.txt" % L, "A=" + v,
                               "S=" + s, "G=" + view], cwd=view, stdout=fh).returncode != 0:
                return 1
        x50_key = key(argfile(main), o)
        menu_files = sorted(glob.glob(os.path.join(view, MENU_SRC, "*.java"))) + [
            os.path.join(view, "apps/core/lumen-menu/test/MenuSnapshot.java")]
        menu_key = key(menu_files, o)
        rc = 0
        # check_aidl_hal on the LumenProjector sources
        if run([sys.executable, "-B", "tools/devices/check_aidl_hal.py", "--app", v, "--codes",
                "devices/g0111/research/aidl_codes.tsv", "--banned", "devices/g0130/research/banned.tsv", "--allowed",
                "devices/g0111/research/allowed_lumenprojector.tsv", "--module", "vendors/xgimi/modules/lumen-hal",
                "--unbanned", "devices/g0111/research/unbanned_lumenprojector.tsv",
                "--codes-iface", "vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv"], view, os.path.join(o, "a.log")) != 0:
            rc = 3
            if not baseline:
                return rc
        # the lumen-menu snapshot of every MT9681 family profile (MenuSnapshot reads only the profile it is given)
        if baseline:
            m = os.path.join(BASE_DIR, "menu")
            if cold_javac(os.path.join(o, "m.log"), ["-d", m] + menu_files) != 0 \
                    or WARM.javac(os.path.join(o, "mw.log"), ["-d", os.path.join(o, "mw")] + menu_files) != 0:
                print("menu_mutate: the lumen-menu classes do not compile")
                return 4
            if not same_tree(m, os.path.join(o, "mw")):
                print("menu_mutate: the warm javac's lumen-menu classes differ from javac's")
                return 4
            BASE = {"menu": (menu_key, m), "snap": {}}
        elif menu_key == BASE["menu"][0]:
            m = BASE["menu"][1]
        else:
            m = os.path.join(o, "m")
            if WARM.javac(os.path.join(o, "m.log"), ["-d", m] + menu_files) != 0:
                return 4
        members = subprocess.run([sys.executable, "-B", "tools/devices/layered.py", "--members", ".", "mt9681"],
                                 cwd=view, capture_output=True, text=True).stdout.split()
        for c in members:
            p = os.path.join(view, "devices", c, "menu.json")
            k = key([p], o) if os.path.isfile(p) else None
            if baseline:
                BASE["snap"][c] = k
            elif m == BASE["menu"][1] and k is not None and k == BASE["snap"].get(c):
                continue                    # the same classes on the same profile: the baseline's equal snapshot
            got = os.path.join(o, c + ".txt")
            src = rc
            if run([os.path.join(JH, "bin", "java"), "-cp", m, "org.lumen.menu.MenuSnapshot",
                    "devices/%s/menu.json" % c], view, got) != 0:
                rc = 4
            exp = os.path.join(view, SNAP, c + ".txt")
            if not (os.path.isfile(exp) and filecmp.cmp(got, exp, shallow=False)):
                rc = 5
            if rc != src and not baseline:
                return rc
        # the X50 classes: the compile list, compiled once for the unmutated tree and again only when it changed
        if baseline:
            cls = os.path.join(BASE_DIR, "x50")
            if cold_javac(os.path.join(o, "javac.log"), ["-d", cls, "@" + main]) != 0:
                sys.stderr.write("".join(open(os.path.join(o, "javac.log")).readlines()[:3]))
                return 1
            if WARM.javac(os.path.join(o, "w.log"), ["-d", os.path.join(o, "w"), "@" + main]) != 0 \
                    or not same_tree(cls, os.path.join(o, "w")):
                print("menu_mutate: the warm javac's X50 classes differ from javac's")
                return 1
            BASE["x50"] = (x50_key, cls)
        elif x50_key == BASE["x50"][0]:
            cls = BASE["x50"][1]
        else:
            cls = os.path.join(o, "cls")
            if WARM.javac(os.path.join(o, "javac.log"), ["-d", cls, "@" + main]) != 0:
                sys.stderr.write("".join(open(os.path.join(o, "javac.log")).readlines()[:3]))
                return 1
        java = [os.path.join(JH, "bin", "java"), "-Dlumen.gsi=" + view, "-cp", cls]
        for code, test, args, log in ((2, "Mt9681FeaturesTest", [v, "."], "t.log"), (6, "ProPictureTest", [], "p.log"),
                                      (7, "ColorTest", [v], "c.log")):
            if rc != 0:
                break
            if run(java + ["org.lumen.x50.projector." + test] + args, view, os.path.join(o, log)) != 0:
                red_lines(os.path.join(o, log))
                rc = code
        return rc
    finally:
        shutil.rmtree(o, ignore_errors=True)


def parts(*xs):
    """One mutant's files and texts as parallel tuples (a single-file mutant gives strings)."""
    return [x if isinstance(x, tuple) else (x,) for x in xs]


def main():
    global G, JH, WARM, BASE_DIR
    real = G
    JH = java_home()
    G = scratch_tree.make(real)
    BASE_DIR = tempfile.mkdtemp(prefix="x50mm-base.")
    WARM = Warm()
    try:
        return measure()
    finally:
        WARM.close()
        shutil.rmtree(BASE_DIR, ignore_errors=True)
        scratch_tree.drop(G)
        G = real


def measure():
    t0 = time.time()
    if suite(baseline=True) != 0:
        print("menu_mutate: the unmutated suite is red, nothing to measure")
        return 1
    print("ok       unmutated suite green (%.0f s)" % (time.time() - t0), flush=True)
    # pre-scan: every anchor text must exist exactly once (a broken mutant proves nothing)
    broken = []
    for name, files, old, new in MUTANTS:
        for f, o in zip(*parts(files, old)):
            t = open(os.path.join(G, f), encoding="utf-8").read()
            if t.count(o) != 1:
                broken.append("%s: %s anchor found %d times" % (name, f, t.count(o)))
    if broken:
        print("menu_mutate: BROKEN mutants\n  " + "\n  ".join(broken))
        return 1
    killed, survived = 0, []
    only = sys.argv[1] if len(sys.argv) > 1 else ""     # a name prefix: the targeted mutants of one change
    run_ = [m for m in MUTANTS if m[0].startswith(only)]
    shard = os.environ.get("MUT_SHARD", "")        # I/N: every N-th mutant from the I-th (0-based), N parallel runs
    if shard:
        i, n = (int(x) for x in shard.split("/"))
        run_ = run_[i::n]
    for name, files, old, new in run_:
        t1 = time.time()
        saved = {}
        try:
            for f, o, n in zip(*parts(files, old, new)):
                p = os.path.join(G, f)
                with open(p, encoding="utf-8") as fh:
                    saved[p] = fh.read()
                scratch_tree.write(p, saved[p].replace(o, n, 1))
            rc = suite()
        finally:
            for p, t in saved.items():
                scratch_tree.write(p, t)
        if rc != 0:
            killed += 1
            print("killed   (rc %d, %.1f s) %s" % (rc, time.time() - t1, name), flush=True)
        else:
            survived.append(name)
            print("SURVIVED %s" % name, flush=True)
    print("menu_mutate: %d mutants, %d killed, %d survived (%.0f s)" % (len(run_), killed, len(survived),
                                                                        time.time() - t0))
    return 0 if not survived else 1


if __name__ == "__main__":
    sys.exit(main())
