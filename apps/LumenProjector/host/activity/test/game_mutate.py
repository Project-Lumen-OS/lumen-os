#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""game_mutate.py: mutants of the X50 side of the shared game menu (core-menu-x50game). Each mutant changes one place of
the game path (Gmpf game Calls, the allow list, GameSequences, X50GameIo, the X50 profiles); the X50 suite
(test/run.sh: ProjectorTest, HdmiAudioTest, Mt9681FeaturesTest, X50GameTest, check_aidl_hal on the sources) must turn red
on every one. Groups: an unlisted vendor code called, an ambient light / laser / lumens call, the gate (read first,
read back, closed for the boot), the stock order of the speed switch, the argument ranges, the profiles.
  [MUT_SHARD=I/N] python3 apps/LumenProjector/host/activity/test/game_mutate.py [NAME_PREFIX]
(the whole X50 suite per mutant, its javac reused where the mutant does not touch the compile: about 15 s a mutant on
MUT_SHARDS splits it, each far under the 30 min limit of a mutator)
Works on a scratch copy of the tree (scratch_tree.py), never in place.
"""
import os
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", ".."))
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import scratch_tree  # noqa: E402
GM = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Gmpf.java"
GMC = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/GmpfCall.java"   # the allow list (top-level enum)
SEQ = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/GameSequences.java"
IO = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/panel/X50GameIo.java"
HAL = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/GameHal.java"
ALLOW = "devices/g0111/research/allowed_lumenprojector.tsv"
VER = "devices/g0111/image/hal_apps.json"
P0111 = "devices/g0111/menu.json"
P0100 = "devices/g0100/menu.json"
LAST_ROW_HEAD = "DisplayManager\t179\tgetDispOutputFps\tint()\targs:-\t"


def last_call():
    """The one GmpfCall line that ends the constants ('");'): the mutants append after it, so a Call added at the end
    of the enum needs no edit here."""
    with open(os.path.join(G, GMC), encoding="utf-8") as fh:
        ends = [ln for ln in fh if ln.endswith('");\n')]
    if len(ends) != 1:
        sys.exit("game_mutate: %s has %d lines ending the constants, want 1" % (GMC, len(ends)))
    return ends[0]


LAST_CALL = last_call()


def add_call(line, row):
    """A Call after the last Call and its allow-list row (both sides agree: only the other rules can kill it)."""
    return ((GMC, ALLOW),
            (LAST_CALL, LAST_ROW_HEAD),
            (LAST_CALL.replace(");\n", "),\n") + line + ";\n", row + "\n" + LAST_ROW_HEAD))


MUTANTS = [
    # ---- the X50 layers over the game follow the eye-guard cover
    ("layers: an unknown front task counts as no cover", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java", "return top == null ? null : EYE_GUARD.equals(top);", "return top == null ? false : EYE_GUARD.equals(top);"),
    ("layers: the X50 host without the cover rule", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java", "        if (!h.hasStaticLayers()) h.setLayers(new CoverLayers(app, () -> eyeCoverUp(KeyReceiver.topPackage(app))));\n", "        if (!h.hasStaticLayers()) h.setLayers(new CoverLayers(app, () -> false));\n"),
    ("layers: another package taken for the cover", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java", "static final String EYE_GUARD = \"org.lumen.x50.eyeguard\";", "static final String EYE_GUARD = \"org.lumen.x50.eyeguard.cover\";"),
    # ---- the stock screen shift (SCREEN_OFFSET, ScreenOffsetDialog)
    ("contrast: back only with a game style of Lumen", SEQ, "        contrastAsSet(h);                                                // without the style too",
     "        if (style) contrastAsSet(h);                                     // without the style too"),
    ("contrast: left as the picked game style puts it", SEQ, "                contrastAsSet(h);\n                int back", "                int back"),
    ("shift without the 21:9 / 32:9 check", SEQ, "if (ar != AR_21_9 && ar != AR_32_9) throw new Refused", "if (ar < 0) throw new Refused"),
    ("shift without the aspect gate", SEQ, 'if (gate(AR) != GATE_OPEN) throw new Refused("aspect ratio not proven this boot");', ""),
    ("shift move without the panel range", SEQ, "if (top < 0 || top > panel - a[3]) throw", "if (top < 0) throw"),
    ("shift move with a fixed left / width", SEQ, "h.displayAreaSet(a[0], top, a[2], a[3]);", "h.displayAreaSet(0, top, 3840, a[3]);"),
    ("shift reset with a fixed 21:9", SEQ, "h.restoreWin(ar);", "h.restoreWin(AR_21_9);"),
    ("shift without the input check", SEQ, "    public int[] shift(GameHal h, int op, int port, int top) throws Exception {\n        needSource(h, port);\n",
     "    public int[] shift(GameHal h, int op, int port, int top) throws Exception {\n"),
    ("shift with a panel over 2160 lines", SEQ, "if (panel > 2160 || a[3] < 1 ||", "if (a[3] < 1 ||"),
    ("shift move without 151 false check", SEQ, '            if (a == null) throw new Refused("151 answered false");\n            int panel = h.panelHeight();\n            if (top < 0',
     '            if (a == null) a = new int[] {0, 0, 3840, 1646};\n            int panel = h.panelHeight();\n            if (top < 0'),
    ("shift: 41 without its allow-list row", ALLOW, "GmTvManager\t41\tsetDisplayArea\t", "GmTvManager\t1041\tsetDisplayArea\t"),
    ("shift: 171 with any ratio in Gmpf", GM, 'if (ratio < 0 || ratio > 6 || ratio == 3) throw new IllegalArgumentException("restoreWinByAspRatio " + ratio);', ""),
    ("shift: 41 range widened in GmpfCall", GMC, '"setDisplayArea", "0..3840,0..2160,1..3840,1..2160"', '"setDisplayArea", "0..3840,0..4320,1..3840,1..2160"'),
    ("shift: Io answers the area of a refused op", IO, "            } catch (GameSequences.Refused r) {\n                Log.i(TAG, \"shift \" + op + \" refused: \" + r.getMessage());\n                return null;",
     "            } catch (GameSequences.Refused r) {\n                Log.i(TAG, \"shift \" + op + \" refused: \" + r.getMessage());\n                return new int[] {0, 0, 3840, 1646, 2160};"),
    # ---- an unlisted vendor code
    ("unlisted code: a Call without its allow-list row (GmTvManager 152 getDeviceListTotal)", GMC, LAST_CALL,
     LAST_CALL.replace(");\n", "),\n") + '    GET_DEVICE_LIST_TOTAL(GmpfIface.TV, 152, "getDeviceListTotal", "-");\n'),
    ("unlisted code: an allow-list row without its Call (HDR Vivid TV 137)", ALLOW, LAST_ROW_HEAD,
     "GmTvManager\t137\tswitchDisplayVivid\tboolean(boolean)\targs:0..1\tmutant\n" + LAST_ROW_HEAD),
    ("unlisted code: the frame counter on another code (DisplayManager 180 for 179)", GMC,
     'GET_DISP_OUTPUT_FPS(GmpfIface.DISPLAY, HalCodes.DM_GET_DISP_OUTPUT_FPS, "getDispOutputFps", "-")', 'GET_DISP_OUTPUT_FPS(GmpfIface.DISPLAY, 180, "getDispOutputFps", "-")'),
    ("FreeSync state read listed for another caller than the signal panel and the game menu (TV 173)", ALLOW,
     "args:-\tread: the signal panel's FreeSync row and the game menu's FreeSync item", "args:-\tread only: the game menu's FreeSync row"),
    # ---- ambient light, laser current, lumens
    ("ambient light getter DisplayManager 60 getALOnOff (Call + row)",)
    + add_call('    GET_AL_ON_OFF(GmpfIface.DISPLAY, 60, "getALOnOff", "-")', "DisplayManager\t60\tgetALOnOff\tboolean()\targs:-\tmutant"),
    ("ambient light getter ProjectorFocusManager 50 getAmbientLight (Call + row)",)
    + add_call('    GET_AMBIENT_LIGHT(GmpfIface.FOCUS, 50, "getAmbientLight", "-")',
               "ProjectorFocusManager\t50\tgetAmbientLight\tint()\targs:-\tmutant"),
    ("laser current GmFactoryManager 128 getCurHwCurrent (Call + row)",)
    + add_call('    GET_CUR_HW_CURRENT(GmpfIface.FACTORY, 128, "getCurHwCurrent", "-")',
               "GmFactoryManager\t128\tgetCurHwCurrent\tboolean(XGIMI_RGB_LED)\targs:-\tmutant"),
    ("laser lumens DisplayManager 178 getDispLumensLevel in place of the frame counter (Call + row)", (GMC, ALLOW, VER),
     ('GET_DISP_OUTPUT_FPS(GmpfIface.DISPLAY, HalCodes.DM_GET_DISP_OUTPUT_FPS, "getDispOutputFps", "-")', LAST_ROW_HEAD,
      '["DisplayManager", 179, "getDispOutputFps", "-"]'),
     ('GET_DISP_OUTPUT_FPS(GmpfIface.DISPLAY, HalCodes.DM_GET_DISP_LUMENS_LEVEL, "getDispLumensLevel", "-")', "DisplayManager\t178\tgetDispLumensLevel\tint()\targs:-\t",
      '["DisplayManager", 178, "getDispLumensLevel", "-"]')),
    ("laser RGB lumens named by the game adapter", IO, '    private static final String TAG = "LumenGameIo";',
     '    private static final String TAG = "LumenGameIo";\n    static final String M = "setDlpLumensComponent_RGB_Level";'),
    ("ambient light switch named by the game sequences", SEQ, "    public static final int NONE = Integer.MIN_VALUE;",
     "    public static final int NONE = Integer.MIN_VALUE;\n    static final String AL = \"getALOnOff\";"),
    # ---- the gate: read first, read back, closed for the boot
    ("write without the read-first gate", SEQ,
     '        if (g != GATE_OPEN) throw new Refused(item + ": its getter has not answered in range this boot");\n', ""),
    ("an unknown gate counts as open", SEQ, "        if (g != GATE_OPEN) throw new Refused(", "        if (g == GATE_UNKNOWN + 7) throw new Refused("),
    ("a closed item writes again", SEQ,
     '        if (g == GATE_CLOSED) throw new Refused(item + ": a read-back disagreed earlier this boot");\n        if (g != GATE_OPEN)',
     "        if (g == GATE_CLOSED) g = GATE_OPEN;\n        if (g != GATE_OPEN)"),
    ("any reply opens the gate", SEQ, "        gate.put(item, readInRange(item, raw) ? GATE_OPEN : GATE_UNKNOWN);",
     "        gate.put(item, GATE_OPEN);"),
    ("an in-range read reopens a closed item", SEQ, "    private synchronized void noteRead(String item, int raw) {\n        if (gate(item) == GATE_CLOSED) return;\n",
     "    private synchronized void noteRead(String item, int raw) {\n"),
    ("a disagreeing read-back does not close the item", SEQ,
     "        if (!(readInRange(item, raw) && plain(item, raw) == want)) close(item);\n        return raw;", "        return raw;"),
    ("the read-back reports the wanted value", SEQ,
     "        if (!(readInRange(item, raw) && plain(item, raw) == want)) close(item);\n        return raw;",
     "        if (!(readInRange(item, raw) && plain(item, raw) == want)) close(item);\n        return want;"),
    ("no polling of the read-back", SEQ, "            while (!(readInRange(item, raw) && plain(item, raw) == want) && clock.now() < end) {",
     "            while (clock.now() < 0) {"),
    ("item getters read without an HDMI port", SEQ, "        if (!isSource(port)) return r;\n", ""),
    ("write without the TV 4 check", SEQ, '        if (s != port) throw new Refused("TV 4 reads " + s + ", not HDMI " + port);\n', ""),
    ("write without the port check", SEQ, "        final int src = needSource(h, port);", "        final int src = port;"),
    ("dark scenes with a fixed game picture instead of the TV 148 read", SEQ, "                final int pic = plain(PIC, v);",
     "                final int pic = 0;"),
    ("afterSpeed ignores the VRR gate", SEQ, "        if (gate(VRR) == GATE_OPEN) {", "        if (true) {"),
    # ---- Lumen's game picture re-send (core AllmGame, X50GameAuto -> GameSequences.reassert)
    ("re-send while game mode is off", SEQ, '            if (p == null || p.length < 1 || p[0] != 0) return "game mode off, nothing sent";\n', ""),
    ("re-send without the port check", SEQ, '            needSource(h, port);\n        } catch (Throwable t) {\n            return "nothing sent: "',
     '        } catch (Throwable t) {\n            return "nothing sent: "'),
    ("re-send without the getter reads (menu gates only)", SEQ,
     "        try { noteRead(VRR, h.vrr(port)); } catch (Throwable t) { noteNoAnswer(VRR); }\n"
     "        try { noteRead(PIC, h.gamePicture(port)); } catch (Throwable t) { noteNoAnswer(PIC); }\n", ""),
    ("re-send skips the stock calls", SEQ, "        resend(h, port, style);\n        StringBuilder s", "        StringBuilder s"),
    # ---- the user's own values of the game picture (core GamePicture): no style over them, a pick or reset leads again
    ("re-send sends the style over the user's own values", SEQ, "        boolean style = GamePicture.styleMay(port, h::hdrType);",
     "        boolean style = true;"),
    ("afterSpeed sends the style over the user's own values", SEQ, "resend(h, port, GamePicture.styleMay(port, h::hdrType));",
     "resend(h, port, true);"),
    ("a style picked keeps the user's lead", SEQ, ") GamePicture.styled(src);", ") { }"),
    ("styleAgain sends nothing", SEQ, "        resend(h, port, true);\n        try {\n            return \"sent pic",
     "        try {\n            return \"sent pic"),
    ("styleAgain with the game mode off", SEQ,
     '            if (p == null || p.length < 1 || p[0] != 0) return "game mode off, no style sent";\n            needSource(h, port);\n            noteRead(PIC',
     '            needSource(h, port);\n            noteRead(PIC'),
    ("styleAgain without the port check", SEQ, "            needSource(h, port);\n            noteRead(PIC", "            noteRead(PIC"),
    ("the gates of this boot made anew for each caller", SEQ,
     "        if (sBoot == null) sBoot = new GameSequences(clock);\n        return sBoot;", "        return new GameSequences(clock);"),
    # ---- speed: stock GameModeApi order
    ("top speed: the keystone reset after 76", SEQ,
     "        if (topNew && !topNow) reset.reset();\n        h.gameOptionSet(want);",
     "        h.gameOptionSet(want);\n        if (topNew && !topNow) reset.reset();"),
    ("top speed without the keystone reset", SEQ, "        if (topNew && !topNow) reset.reset();\n", ""),
    ("afterGameModeApi also after the HFR switch", SEQ, "if (back == want && topNew != topNow && levelChanged != null)",
     "if (back == want && levelChanged != null)"),
    ("speed sent although 77 reads out of range", SEQ,
     '        if (cur < HdmiHal.GAME_OPTION_BASIC || cur > HdmiHal.GAME_OPTION_MAX) throw new Refused("77 reads " + cur);\n', ""),
    # ---- values and ranges
    ("game sound past balanced 194 sent", SEQ, "            case SND: return v >= GameHal.SOUND_OFF && v <= GameHal.SOUND_SEND_MAX;",
     "            case SND: return v >= GameHal.SOUND_OFF && v <= GameHal.SOUND_SEND_MAX + 1;"),
    ("game sound send range of the HAL widened", HAL, "    int SOUND_SEND_MAX = 194;", "    int SOUND_SEND_MAX = 195;"),
    ("game sound sent as the menu index", IO, "seq.write(h, GameSequences.SND, GmModel.sndWire(value), port)",
     "seq.write(h, GameSequences.SND, value, port)"),
    ("VRR sent by the adapter past the gate", IO, "                raw = seq.write(h, GameSequences.VRR, value, port);",
     "                raw = h.vrrSet(value == 1, port);"),
    ("source range widened in the Call and the row", (GMC, ALLOW, VER),
     ('SET_VRR_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_SET_VRR_MODE_ENABLE, "setVRRModeEnable", "0..1,1..3")', "setVRRModeEnable\tint(int, int)\targs:0..1,1..3",
      '["GmTvManager", 145, "setVRRModeEnable", "0..1,1..3"]'),
     ('SET_VRR_MODE_ENABLE(GmpfIface.TV, HalCodes.TV_SET_VRR_MODE_ENABLE, "setVRRModeEnable", "0..1,0..4")', "setVRRModeEnable\tint(int, int)\targs:0..1,0..4",
      '["GmTvManager", 145, "setVRRModeEnable", "0..1,0..4"]')),
    ("Call range differs from its row", GMC, 'SET_AISR_TYPE(GmpfIface.TV, HalCodes.TV_SET_AISR_TYPE, "setAisrType", "0..1")', 'SET_AISR_TYPE(GmpfIface.TV, HalCodes.TV_SET_AISR_TYPE, "setAisrType", "0..2")'),
    ("Gmpf sends a game source without its guard", GM,
     '        source("setVRRModeEnable", source);\n        return call(GmpfCall.SET_VRR_MODE_ENABLE',
     "        return call(GmpfCall.SET_VRR_MODE_ENABLE"),
    ("Gmpf sends game sound without its guard", GM,
     '        if (mode < GameHal.SOUND_OFF || mode > GameHal.SOUND_SEND_MAX) {\n            throw new IllegalArgumentException("setGamingSoundEffectMode " + mode + " is not a value Lumen sends (190..194)");\n        }\n',
     ""),
    # ---- frame counter and the menu seams
    ("frame counter reads TV 122 while VRR is on", SEQ, "                    int f = h.outputFps();\n                    return f > 0 && f <= 500 ? f : -1;",
     "                    int[] w = h.videoInfo();\n                    return plausible(w) ? Math.round(w[3] / 100f) : -1;"),
    ("full frame claimed (the top speed question skipped)", IO, "    @Override public void fullFrame(Consumer<Boolean> cb) { cb.accept(null); }",
     "    @Override public void fullFrame(Consumer<Boolean> cb) { cb.accept(Boolean.TRUE); }"),
    ("every port marked as a console", IO, "    @Override public boolean isConsolePort(int port) { return false; }",
     "    @Override public boolean isConsolePort(int port) { return true; }"),
    ("aspect ratio sent on the X50", IO, "            case GmModel.SND:\n",
     "            case GmModel.AR:\n                raw = seq.write(h, GameSequences.PIC, value, port);\n                break;\n            case GmModel.SND:\n"),
    # ---- profiles
    # (the game items live in the family layer since an earlier change: a model mutant adds its own game_menu keys)
    ("aspect ratio in the Ultra's game items", P0111, '  "model": "G0111",\n',
     '  "model": "G0111",\n  "game_menu": {"items": ["lat", "vrr", "hfr", "pic", "dark", "sr", "ar", "snd", "aim", "fps"]},\n'),
    ("the Ultra Max game items differ from the Ultra's", P0100, '  "model": "G0100",\n',
     '  "model": "G0100",\n  "game_menu": {"items": ["lat", "vrr", "hfr", "pic", "dark", "snd", "aim", "fps"]},\n'),
    ("game menu off on the Ultra", P0111, '  "model": "G0111",\n', '  "model": "G0111",\n  "game_menu": {"enabled": false},\n'),
    # ---- the stock HDR item (off / tone mapping / HGiG) and the game speed row only in On
    ("HDR item written without the HDR10 check", SEQ,
     '                if (t != HDR_TYPE_HDR10) throw new Refused("hdr: TV 78 reads " + t + ", not HDR10");\n', ""),
    ("HDR item taken with any HDR type", SEQ, "if (t != HDR_TYPE_HDR10) throw", "if (t < 0) throw"),
    ("HDR item: 191 sent before 174", SEQ,
     "                h.hdrMappingSet(value == HDR_MAPPING);\n                h.hgigSet(value == HDR_HGIG);\n",
     "                h.hgigSet(value == HDR_HGIG);\n                h.hdrMappingSet(value == HDR_MAPPING);\n"),
    ("HDR item: HGiG left on for tone mapping", SEQ, "h.hgigSet(value == HDR_HGIG);", "h.hgigSet(value != HDR_OFF);"),
    ("HDR item: tone mapping left on for HGiG", SEQ, "h.hdrMappingSet(value == HDR_MAPPING);", "h.hdrMappingSet(value != HDR_OFF);"),
    ("HDR item: no HGiG write", SEQ, "                h.hgigSet(value == HDR_HGIG);\n", ""),
    ("HDR mode read: 175 before 192 (stock reads HGiG first)", SEQ,
     "        if (h.hgig()) return HDR_HGIG;\n        int m = h.hdrMapping();\n",
     "        int m = h.hdrMapping();\n        if (h.hgig()) return HDR_HGIG;\n"),
    ("HDR mode read: a 175 reply of 2 taken as tone mapping", SEQ, "return m == 1 ? HDR_MAPPING : m == 0 ? HDR_OFF : -1;",
     "return m >= 1 ? HDR_MAPPING : m == 0 ? HDR_OFF : -1;"),
    ("HDR item not read back", SEQ, "return readBack(HDR, value, () -> hdrMode(h));", "return readBack(HDR, value, () -> value);"),
    ("HDR item outside the gate", SEQ, "public static final String[] GATED = {VRR, PIC, DARK, SR, SND, HDR, CS, FS, AR};",
     "public static final String[] GATED = {VRR, PIC, DARK, SR, SND, CS, FS, AR};"),
    ("HDR item takes mode 3", SEQ, "case HDR: return v >= HDR_OFF && v <= HDR_HGIG;", "case HDR: return v >= HDR_OFF && v <= 3;"),
    ("HDR mode reply HGiG counts as out of range", SEQ, "case HDR: return raw >= HDR_OFF && raw <= HDR_HGIG;",
     "case HDR: return raw >= HDR_OFF && raw <= HDR_MAPPING;"),
    ("HGiG write without its allow-list row (TV 191)", ALLOW, "GmTvManager\t191\tsetHGiGMode\t", "GmTvManager\t1191\tsetHGiGMode\t"),
    # ---- the stock colour space (COLOR_SPACE_V2) and FreeSync (AMD_FREE_SYNC_PREMIUM) items
    ("FreeSync write without its allow-list row (TV 172)", ALLOW, "GmTvManager\t172\tsetAmdFreeSyncState\t", "GmTvManager\t1172\tsetAmdFreeSyncState\t"),
    ("FreeSync not read back", SEQ, "return readBack(FS, value, () -> h.freeSync() ? 1 : 0);", "return readBack(FS, value, () -> value);"),
    ("FreeSync sent inverted", SEQ, "h.freeSyncSet(value == 1);", "h.freeSyncSet(value == 0);"),
    ("FreeSync outside the gate", SEQ, "public static final String[] GATED = {VRR, PIC, DARK, SR, SND, HDR, CS, FS, AR};",
     "public static final String[] GATED = {VRR, PIC, DARK, SR, SND, HDR, CS, AR};"),
    ("colour space outside the gate", SEQ, "public static final String[] GATED = {VRR, PIC, DARK, SR, SND, HDR, CS, FS, AR};",
     "public static final String[] GATED = {VRR, PIC, DARK, SR, SND, HDR, FS, AR};"),
    ("colour space not read back", SEQ, "return readBack(CS, value, () -> csRead(h, src));", "return readBack(CS, value, () -> value);"),
    ("colour space read with source 0", SEQ, "return h.gamut(port, mode);", "return h.gamut(0, mode);"),
    ("colour space read without the picture mode check", SEQ,
     "        if (mode < PictureHal.PICTURE_MODE_MIN || mode > PictureHal.PICTURE_MODE_MAX) return -1;\n        return h.gamut(port, mode);",
     "        return h.gamut(port, Math.max(0, mode));"),
    ("colour space takes any value", SEQ, "            case CS: return isGamut(v);", "            case CS: return v >= 0;"),
    ("colour space wire: DCI-P3 sent as Adobe RGB", IO, "static final int[] CS_WIRE = {4, 1, 7, 2, 3};", "static final int[] CS_WIRE = {4, 1, 2, 7, 3};"),
    ("colour space: the menu value sent as the wire value", IO, "raw = csMenu(seq.write(h, GameSequences.CS, CS_WIRE[value], port));",
     "raw = csMenu(seq.write(h, GameSequences.CS, value, port));"),
    ("colour space: the read reply passed on as the wire value", IO, "s.cs = r.cs == null ? null : csMenu(r.cs);", "s.cs = r.cs;"),
    ("FreeSync not passed to the menu", IO, "        s.fs = r.fs;\n", ""),
    ("game speed row in every game mode", "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/AudioRules.java",
     "        return level == GAME_ON;", "        return level != GAME_OFF;"),
    ("game speed written outside game mode On", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50HdmiRows.java",
     "                if (!AudioRules.speedShown(HdmiSequences.gameModeRead(hdmi))) return Result.refused(R_UNAVAILABLE, readNow());\n", ""),
    ("game speed read in Auto too", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50HdmiRows.java",
     "                    if (AudioRules.speedShown(g)) {", "                    if (g != AudioRules.GAME_OFF) {"),
]

SUITE = 'cd "$G" && sh apps/LumenProjector/host/activity/test/run.sh > "${TMPDIR:-/tmp}/x50_game_mutate.log" 2>&1'


def parts(*xs):
    return [x if isinstance(x, tuple) else (x,) for x in xs]


CACHE = None    # javac reused where a mutant does not touch the compile (run.sh jc, apps/core/lumen-testkit/javac_cache.sh)


def suite():
    return subprocess.run(["sh", "-c", SUITE], env=dict(os.environ, G=G, LUMEN_JAVAC_CACHE=CACHE)).returncode


def main():
    global G, CACHE
    real = G
    G = scratch_tree.make(real)
    CACHE = tempfile.mkdtemp(prefix="x50game_javac.")
    try:
        return measure()
    finally:
        shutil.rmtree(CACHE, ignore_errors=True)
        scratch_tree.drop(G)
        G = real


def measure():
    if suite() != 0:
        print("game_mutate: the unmutated suite is red, nothing to measure")
        return 1
    broken = []
    for name, files, old, new in MUTANTS:
        for f, o in zip(*parts(files, old)):
            t = open(os.path.join(G, f), encoding="utf-8").read()
            if t.count(o) != 1:
                broken.append("%s: %s anchor found %d times" % (name, f, t.count(o)))
    if broken:
        print("game_mutate: BROKEN mutants\n  " + "\n  ".join(broken))
        return 1
    killed, survived = 0, []
    only = sys.argv[1] if len(sys.argv) > 1 else ""     # a name prefix: the targeted mutants of one change
    run = [m for m in MUTANTS if m[0].startswith(only)]
    shard = os.environ.get("MUT_SHARD", "")        # I/N: every N-th mutant from the I-th (0-based), N parallel runs
    if shard:
        i, n = (int(x) for x in shard.split("/"))
        run = run[i::n]
    for name, files, old, new in run:
        saved = {}
        try:
            for f, o, n in zip(*parts(files, old, new)):
                p = os.path.join(G, f)
                if p not in saved:
                    with open(p, encoding="utf-8") as fh:
                        saved[p] = fh.read()
                with open(p, encoding="utf-8") as fh:
                    cur = fh.read()
                scratch_tree.write(p, cur.replace(o, n, 1))
            rc = suite()
        finally:
            for p, t in saved.items():
                scratch_tree.write(p, t)
        if rc != 0:
            killed += 1
            print("killed   (rc %d) %s" % (rc, name))
        else:
            survived.append(name)
            print("SURVIVED %s" % name)
    print("game_mutate: %d mutants, %d killed, %d survived" % (len(run), killed, len(survived)))
    return 0 if not survived else 1


if __name__ == "__main__":
    sys.exit(main())
