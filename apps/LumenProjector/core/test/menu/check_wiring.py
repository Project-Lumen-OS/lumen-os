#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""HB menu wiring (source level): the HB adapter of the shared menu (panel/AidlMenuFeatures) gates every entry with
implemented() = HbMenuGates read against AidlFeatures, refuses Boost without a vendor call where the picture mode holds
it, never sends the Boost step as a light level, re-checks HDMI before the HDMI-only setters, gives only refusal notes
that exist as strings; the game menu io (panel/HbGameIo) never writes super resolution or game sound and puts every
gated item behind its AidlFeatures key; HbMenu installs the game menu only with the profile and the unit; the keys, App,
the recipe and the dropped HB menu code.  python3 test/menu/check_wiring.py <app root>"""
import glob, os, re, sys

HB = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

# the one projector app: an HB source is in this folder (or the assembled tree of
# build.sh), in the HB family adapter or in the core
GSI_ROOT = os.environ.get("LUMEN_GSI") or os.path.abspath(os.path.join(HB, "..", ".."))
SRC_BASES = (HB, os.path.join(GSI_ROOT, "vendors/xgimi/hal/aidl-gmpf"), os.path.join(GSI_ROOT, "vendors/xgimi/hal/gmpf"),
             os.path.join(GSI_ROOT, "apps/LumenProjector/core"))


def src_of(rel):
    for base in SRC_BASES:
        f = os.path.join(base, "src", rel)
        if os.path.exists(f):
            return f
    return os.path.join(HB, "src", rel)


def src_glob(pattern):
    seen = {}
    for base in SRC_BASES:
        for f in glob.glob(os.path.join(base, "src", pattern)):
            seen.setdefault(os.path.basename(f), f)
    return list(seen.values())

GSI = os.environ.get("LUMEN_GSI") or os.path.abspath(os.path.join(HB, "..", ".."))
sys.path.insert(0, os.path.join(GSI, "tools", "devices"))
sys.path.insert(0, os.path.join(GSI, "tools", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)
P = src_of("org/lumen/projector")
n = bad = 0


def ok(what, cond):
    global n, bad
    n += 1
    if not cond:
        bad += 1
        print("FAIL " + what)


def body(src, sig):
    i = src.find(sig)
    if i < 0: return ""
    j = src.find("{", i); depth = 0
    for k in range(j, len(src)):
        if src[k] == "{": depth += 1
        elif src[k] == "}":
            depth -= 1
            if depth == 0: return src[i:k + 1]
    return ""


def read(p):
    return lumen_apps.read_text(p) if os.path.exists(p) else ""


# the adapter and its sections (panel/Hb*Rows) with their HAL reads, read as one text
mf = "\n".join(read(f) for f in [src_of("org/lumen/projector/panel/AidlMenuFeatures.java")] + sorted(src_glob("org/lumen/projector/panel/Hb*Rows.java"))
               + [src_of("org/lumen/projector/utils/HbHalReads.java")])
gi = read(src_of("org/lumen/projector/panel/HbGameIo.java"))
hm = read(src_of("org/lumen/projector/panel/ProjectorMenu.java"))     # the one menu owner (it replaced HbMenu)
fam = read(src_of("org/lumen/projector/Family.java"))
qp = read(src_of("org/lumen/projector/panel/QuickPanelController.java"))
kr = read(src_of("org/lumen/projector/KeyReceiver.java"))
ap = read(src_of("org/lumen/projector/App.java"))
ok("adapter present", bool(mf) and bool(gi) and bool(hm))

# ---- gates at every entry
imp = body(mf, "public Set<FeatureId> implemented()")
ok("implemented() = HbMenuGates read against AidlFeatures", "HbMenuGates.implemented(" in imp and "AidlFeatures.on(" in imp)
# set(): a picture slider passes by its picture.pq row (ProjectorFeatures.offers): the gate on the item itself refused
# every slider step unseen (Z9X HB G0130 2026-11-30, sharpness 13 then 50 after the brightness)
for sig, guard in (("public void set(FeatureId feature, String value, Consumer<Result> cb)", "if (!ProjectorFeatures.offers(implemented(), feature))"),
                   ("public void run(FeatureId action, Consumer<Result> cb)", "if (!implemented().contains(action))"),
                   ("public boolean open(FeatureId screen, Runnable back)", "if (!implemented().contains(screen)) return false;")):
    b = body(mf, sig)
    dispatch = [i for i in (b.find("switch ("), b.find("for (HbRows s : sections)")) if i >= 0]   # the switch or the sections
    ok(sig.split("(")[0].split()[-1] + ": the gate comes first", b and dispatch and 0 <= b.find(guard) < min(dispatch))
gm = body(mf, "public static Set<String> gameItems()")
ok("gameItems() = HbMenuGates read against AidlFeatures", "HbMenuGates.gameItems(" in gm and "AidlFeatures.on(" in gm)

# ---- the stock picture settings page refusal: the shared rule with the raw reads of the last snapshot
bk = body(mf, "public Note blocked(FeatureId feature, String value, MenuState now)")
lk = body(mf, "public Note locked(FeatureId feature, MenuState now)")
ok("blocked: the same rule as the closed look of the row (locked)", "return locked(feature, now);" in bk)
ok("locked: the shared PictureSettingsRule with game state, raw picture mode and content kind",
   "PictureSettingsRule.blocked(PICTURE_PAGES, feature, sn.gameActive55, sn.pictureMode, sn.hdr)" in lk)
ok("blocked: the HB stock trees are one image_mode_setting page",
   "static final PictureSettingsRule.Layout PICTURE_PAGES = PictureSettingsRule.ONE_PAGE;" in mf)
ok("locked: from the last snapshot, nothing read = open", "Snapshot sn = last;" in lk and "sn == null ? null" in lk)
ok("blocked: no own picture lock in the HB adapter", "rules_not_ai" not in mf and "MODE_AI" not in mf)

# ---- Boost: refused without a vendor call where the picture mode holds it; judged by the 152 read-back
sb = body(mf, "private String setBoost(boolean on, GmpfClient g, Gmpf2Client g2)")
i_explain = sb.find("BoostLeave.EXPLAIN_PICTURE_MODE) return boostLocked(pm);")
ok("Boost: explain before 151", 0 <= i_explain < sb.find("g2.setBoost(on)"))
ok("Boost: judged by BoostRules with the read-back", "BoostRules.judge(on, ret, lensAfter, pmAfter)" in sb and "g2.isBoost()" in sb)
ok("Boost: picture mode read after", "pmAfter = g.getPictureModeRaw()" in sb)
ok("Boost: lock after 151 explained", "LOCKED_BY_PICTURE_MODE) return boostLocked(pmAfter);" in sb)
ok("Boost: fails only on FAILED", "Outcome.FAILED) throw" in sb and not re.search(r"if \(!ret\)\s*throw", sb))
bl = body(mf, "private String boostLocked(Integer pictureModeWire)")
ok("Boost lock: the stock HB text with the mode", "app.getString(R.string.hb_boost_locked, mode)" in bl and "return EXPLAINED;" in bl)
lamp = mf[mf.find("case LAMP: {"):mf.find("case BOOST:")]
ok("light: 1..10 only (never the Boost step)", "if (!HbMenuGates.lampValue(v)) throw" in lamp)
ok("light in Boost: leaves Boost first by the same rules", lamp.find("setBoost(false, g, g2)") >= 0
   and lamp.find("setBoost(false, g, g2)") < lamp.find("g.setLampLevel(v)"))
pm = body(mf, "private String setPictureMode(String value, GmpfClient g, Gmpf2Client g2)")
ok("colour accuracy: BoostRules", "BoostRules.blocksColorAccuracy(safeBoost(g2), raw, boostStep())" in pm)
ok("picture mode: refused in game mode, as stock (image_mode_mutex_game_run)",
   'if (gameModeOn(g, raw)) return "blocked_game";' in pm and "GamePictureOption" not in mf)
# the modes this content does not allow: greyed by the profile's stock support lists (SignalRule), from the content
# kind the adapter reads (TV 78), never a rule of the adapter's own
ok("picture mode: no content rule of the adapter's own", "offered(" not in mf and "getHdrType" not in pm)
# state() = the device rows (deviceState) under the shared settings rows (cleanup-1119b)
ok("picture mode: the content kind in every read", "MenuState state(Snapshot sn) { return rows.with(deviceState(sn)); }" in mf
   and "b.hdr(HdrFormat.ofHdrType(sn.hdr));" in body(mf, "private MenuState deviceState(Snapshot sn)"))
ok("picture mode: the content kind alone while the menu is open",
   "Hal.query((g, g2) -> g.getHdrType(), hdr -> cb.accept(HdrFormat.ofHdrType(hdr)));" in body(mf, "public void readFormat(Consumer<HdrFormat> cb)"))
ok("picture page: the signal format in every read (stock picture title)", "b.hdr(HdrFormat.ofHdrType(sn.hdr));" in body(mf, "private MenuState deviceState(Snapshot sn)"))
prof = read(os.path.join(GSI, "devices/g0130/menu.json")) or read(os.path.join(HB, "assets/lumen_menu/menu.json"))
ok("picture mode: the stock dapengse support lists in the profile",
   '"support": {"color_accuracy": ["sdr", "hdr", "hdr10"], "hdr_vivid": ["hdr_vivid"]}' in prof)

# ---- HDMI-only setters re-check the input
for case in ("case HDMI_RANGE: {", "case HDMI_EDID: {", "case PICTURE_ASPECT: {", "case GAME_ALLM: {"):
    seg = mf[mf.find(case):]
    seg = seg[:re.search(r"case [A-Z_]+:", seg[10:]).start() + 10]
    ok(case + " re-checks HDMI", 'if (!hdmiNow(g)) return "panel_game_hdmi_only";' in seg)
for sig in ("private String setGameMode(", "private String setGameSpeed("):
    ok(sig + " re-checks HDMI", 'if (!hdmiNow(g)) return "panel_game_hdmi_only";' in body(mf, sig))

# ---- top-speed game refusals and the keystone coupling
ok("zoom refused in top-speed game", re.search(r"case ZOOM:\s*if \(topSpeed\) \{ Notify\.show\(app, app\.getString\(R\.string\.panel_kst_game_mode\)\); return false; \}\s*OpticalZoomPanel\.open\(app, back\);", mf) is not None)
ok("auto keystone refused in top-speed game", 'if (topSpeedGame(g, g2)) return "panel_kst_game_mode";' in mf)
ok("restore refused in top speed", 'if (o != null && o.isTopSpeed()) return "panel_kst_game_mode";' in body(mf, "private String restore("))
ok("fit switch coupled", "Hal.setCurtainFitCoupled(g, on)" in mf)
ok("obstacle switch coupled", "Hal.setObstacleAvoidCoupled(g, on)" in mf)
ok("no direct fit / obstacle writes", re.search(r"\bg\.set(CurtainFit|ObstacleAvoid)\(", mf) is None)
ok("eye: no NUI reader, nothing sent", 'if (!GmpfClient.nuiReaderReady()) return "eye_unavailable";' in mf)

# ---- refusal notes exist as strings (the menu shows them by name)
res = set()
for d in (os.path.join(HB, "res"), os.path.join(GSI, "apps/LumenProjector/core/res"),
          os.path.join(GSI, "apps/core/lumen-menu/res"),
          os.path.join(GSI, "apps/core/lumen-remote/res")):
    for f in glob.glob(os.path.join(d, "values", "*.xml")):
        res.update(re.findall(r'<string name="([a-z0-9_]+)"', read(f)))
reasons = set(re.findall(r'return "([a-z0-9_]+)";', mf)) | set(re.findall(r'refuse\(cb, "([a-z0-9_]+)"\)', mf)) \
    | set(re.findall(r'\? null : "([a-z0-9_]+)"', mf))
ok("refusal notes found", len(reasons) >= 6)
for r in sorted(reasons):
    ok("refusal note %s is a string" % r, r in res)

# ---- game menu io
ap_ = body(gi, "static int applyOnHal(")
ok("game io: the input is checked first", ap_.find("onPort(g, port);") >= 0 and ap_.find("onPort(g, port);") < ap_.find("switch (key)"))
ok("game io: no super resolution / game sound call", re.search(r"SuperResolution|GameSound", gi) is None)
ok("game io: sr / snd refused", 'throw new IllegalArgumentException("item " + key + " is not on the HB");' in ap_)
for case, key in (("case GmModel.VRR:", "GAME_VRR"), ("case GmModel.PIC:", "GAME_PICTURE"), ("case GmModel.DARK:", "GAME_DARK_BOOST")):
    seg = ap_[ap_.find(case):]
    seg = seg[:seg.find("case GmModel.", 5) if seg.find("case GmModel.", 5) > 0 else len(seg)]
    ok("game io: %s behind %s" % (case, key), "if (!AidlFeatures.on(AidlFeatures.F.%s)) throw" % key in seg)
ws = body(gi, "private int writeSpeed(")
ok("game io: VRR off before leaving top speed", ws.find("g2.setVrr(false, port)") >= 0 and ws.find("g2.setVrr(false, port)") < ws.find("g.setGameModeOption(o)"))
ok("game io: 38 only once 77 reads top speed", "if (o.isTopSpeed()) topSpeedKeystone(" in ws and "if (now == o) {" in ws)
ok("game io: running = 148 state 0", "p[0] == 0" in body(gi, "public void gameRunning("))

# ---- owner, keys, App, the old code gone
ins = body(hm, "public static void installGameMenu(Context c)")
ok("game menu only with the profile and the unit", "p.gameMenu()" in ins and "Family.gameIo(c)" in ins
   and "GameMenu.install(c, io, Family.menuHost(c))" in ins
   and "return org.lumen.projector.panel.AidlMenuFeatures.gameItems().isEmpty() ? null : new org.lumen.projector.panel.HbGameIo(c);" in fam)
ok("gear long through the profile", "get(c).onGearLong(fallback)" in body(hm, "public static void gearLong("))
ok("KeyReceiver: gear long = ProjectorMenu.gearLong (through the family)", "Family.gearLong(ctx," in kr
   and "org.lumen.projector.panel.ProjectorMenu.gearLong(ctx, fallback);" in fam)
ok("KeyReceiver: no game bar", "GameBar." not in kr and "game.GameBar" not in kr)
# console sessions keep the user's game type (stock: the HDMI player never writes 56, only the Game mode row does)
gp = read(src_of("org/lumen/projector/game/GameProfile.java"))
ok("GameProfile: Auto keeps the type (keepsType = prevState == MODE_AUTO)",
   re.search(r"static boolean keepsType\(int prevState\) \{\s*return prevState == MODE_AUTO;\s*\}", gp) is not None)
ok("GameProfile: the console 56(0) is skipped when the type is kept",
   gp.count("setGameModeType(GameModeType.MANUAL)") == 2
   and "boolean ok56 = keepType || g2.setGameModeType(GameModeType.MANUAL);" in gp
   and "boolean keepType = keepsType(sn.prevState);" in gp)
ok("GameProfile: the panel shows On only when the type became manual",
   "if (!keepType) panel.edit().putInt(PANEL_KEY_GAME_MODE, MODE_ON).apply();" in gp
   and gp.count("putInt(PANEL_KEY_GAME_MODE, MODE_ON)") == 1)
# the gmpf families' module list (ONE_PROJECTOR step 5: App asks Family.startModules)
gm = read(src_of("org/lumen/projector/GmpfModules.java"))
ok("App installs the game menu after GameProfile", 0 <= gm.find("GameProfile.install(app)") < gm.find("ProjectorMenu.installGameMenu(app)"))
ok("QuickPanel controller is only a delegate (no HAL)", qp and "Hal." not in qp and "GmpfClient" not in qp and "ProjectorMenu.get(app)" in qp)
for gone in ("game/GameBar.java", "game/FpsOverlay.java"):
    ok(gone + " removed", not os.path.exists(os.path.join(P, gone)))
src_all = "".join(read(f) for f in [f for b in SRC_BASES for f in glob.glob(os.path.join(b, "src", "org", "lumen", "projector", "**", "*.java"), recursive=True)])
ok("no GameBar reference left", "GameBar." not in src_all and "FpsOverlay." not in src_all)
recipe = read(os.path.join(GSI, "vendors/xgimi/lines/hb/app/LumenProjector.layers"))
if recipe:
    ok("recipe: module lumen-menu", re.search(r"^module\s+lumen-menu$", recipe, re.M) is not None)
    ok("recipe: the HB profile", re.search(r"^menu\s+\{device\}/menu\.json assets/lumen_menu/menu\.json$", recipe, re.M) is not None)
    ok("recipe: the model's picture tables",
       re.search(r"^file\s+\{device\}/hal/picture_modes\.tsv assets/lumen_hal/picture_modes\.tsv$", recipe, re.M) is not None)
    ok("recipe: the one controller (no drop)", re.search(r"^drop\s+src/org/lumen/projector/panel/QuickPanelController\.java$", recipe, re.M) is None)
forks = read(os.path.join(GSI, "devices/g0130/forks.tsv"))
if forks:
    ok("forks: no QuickPanelController row", "apps/LumenProjector/src/org/lumen/projector/panel/QuickPanelController.java\t" not in forks)

# the picture tables are model data, read at start by the adapter's model data reader (the file that reads MODEL_TABLE)
readers = [f for f in src_glob("org/lumen/projector/hal/*.java") if "static final String MODEL_TABLE" in read(f)]
ok("picture tables: read at start from the model's asset", len(readers) == 1
   and "app.getAssets().open(PictureTables.ASSET)" in read(readers[0]) and "PictureTables.load(" in read(readers[0]))
tables = [read(f) for f in src_glob("org/lumen/projector/panel/*.java") if "wire = PictureTables.view(feature);" in read(f)]
ok("picture tables: no picture list in code", len(tables) == 1
   and "static final Table PICTURE_MODE = new Table(FeatureId.PICTURE_MODE);" in tables[0])

# the output row lists the rows the HB offers now (2026-11-14: a refused Bluetooth row stayed on screen)
hbf = read(src_of("org/lumen/projector/panel/AidlMenuFeatures.java"))
outs = body(hbf, "private void outputs(MenuState.Builder b)")
ok("output row: options from HbOutputOptions.rows", "for (AudioOutputChoice.Option o : HbOutputOptions.rows(app).options) kinds.add(o.kind.name());" in outs
   and "java.util.List<String> tokens = HbMenuGates.outputTokens(kinds);" in outs
   and "if (!tokens.isEmpty()) b.options(FeatureId.SOUND_OUTPUT, tokens);" in outs)
ok("output row: the stored choice is the value", "b.put(FeatureId.SOUND_OUTPUT, HbMenuGates.outputToken(AudioOutputChoice.kind(app).name()));" in outs)

# the shared settings rows (All settings, General) write the speech language: the adapter
# hands them to SettingsRows before its own rows, over the Z9X SettingsDevice (recipe base)
def shared(rel, base):
    return read(os.path.join(HB, rel)) or read(os.path.join(GSI, base, rel))
hbset = body(hbf, "public void set(FeatureId feature, String value, Consumer<Result> cb)")
ok("settings rows: AidlMenuFeatures builds SettingsRows over SettingsDevice",
   "rows = new SettingsRows(app, new org.lumen.projector.SettingsDevice(app));" in hbf)
ok("settings rows: set() hands them over before its own rows", 0 <= hbset.find("if (rows.set(feature, value, this, cb)) return;")
   < hbset.find("switch (feature)"))
ok("settings rows: the speech language goes through GeneralChoices",
   "return GeneralChoices.voiceTag(token);" in shared("src/org/lumen/projector/voice/VoiceSettings.java", "apps/LumenProjector/core"))

if bad:
    print("check_wiring (menu): %d of %d FAILED" % (bad, n)); sys.exit(1)
print("check_wiring (menu): %d checks passed" % n)
