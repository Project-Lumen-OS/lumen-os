#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The wiring of NonGameClose in GameProfile (gmpf families: the check after the windows, again on ALLM off, only without
a Lumen profile, never for a console-marked input) and in X50NonGameClose (MT9681: the session start and the stock
player's events 16, 19, 20). Exit 1 on a missing line.

Family-aware: in the repository (apps/LumenProjector/core, next to core.features) both families are checked and every
file must be there. In an app tree a recipe assembled (tools/devices/test_build.sh: the HB app) only the family that tree
carries is checked: the MT9681 sources are never part of a gmpf app."""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
GP = os.path.join(HERE, '..', '..', 'src', 'org', 'lumen', 'projector', 'game', 'GameProfile.java')
src = open(GP, encoding='utf-8').read()
NEED = [
    ('the check after the windows at every session start', 'main.postDelayed(nonGameCheck, NonGameClose.AFTER_MS);'),
    ('no check after the session ends', 'main.removeCallbacks(tick);\n        main.removeCallbacks(nonGameCheck);'),
    ('the check again when the input leaves ALLM', 'if (dropped && validPort(port) && !applied[port]) checkNonGame("ALLM off");'),
    ('never with a Lumen profile on the port',
     'if (!validPort(port) || !screenOn || applied[port] || applyInFlight || restoreInFlight[port]) return;'),
    ('never for an input marked as a console', 'if (isConsolePort(app, port)) return;                   // the user\'s own game device'),
    ('the game device is the CEC console', 'final boolean gameDevice = cec != null;'),
    ('only on the per-source state of that port', 'if (readSource(gm) != sourceOf(port)) {'),
    ('the shared check with the gmpf calls', 'Log.i(TAG, head + NonGameClose.check(v, port, gameDevice));'),
    ('the option is 647', 'GameModeOption o = gm.getGameModeOption();                                 // 647'),
    ('the input ALLM is 310 of that port', '@Override public boolean allm(int p) throws Exception { return g2.getAllmStatus(p); }'),
    ('the close is 57(1)', '@Override public boolean close() throws Exception { return g2.setGameModeState(false); }'),
]
# the game mode's HDR pick (GameHdr) on the gmpf families: the app installs the store and feeds the events, the
# picture settings' tone mapping row is the pick in game mode
def core_file(*parts):
    return os.path.join(HERE, '..', '..', 'src', 'org', 'lumen', 'projector', *parts)


def layer_file(layer, *parts):
    """A file of a vendor layer (the shared gmpf one, a family adapter): in the repository its layer, in an app tree
    the tree's own copy."""
    core = os.path.join(HERE, '..', '..')
    if not os.path.isfile(os.path.join(core, '..', 'core.features')):
        return core_file(*parts)
    return os.path.join(core, '..', '..', '..', 'vendors', 'xgimi', 'hal', layer, 'src', 'org', 'lumen', 'projector', *parts)


MISSING_GMPF = []
NEED_GMPF = [
    (layer_file('gmpf', 'GmpfModules.java'), [
        ('the app installs the game keeps (the family adapter)', 'try { Family.installGameKeeps(app); }'),
        ('the app deletes the removed option\'s file', 'try { org.lumen.projector.panel.GamePictureFreePrefs.forget(app); }'),
    ]),
    (layer_file('hidl-gmpf', 'Family.java'), [
        ('Z9X / RS 20: the stores of the picks', 'org.lumen.projector.game.GmpfGameKeep.install(c);'),
        ('Z9X / RS 20: the event sink feeds the picks', 'AiScenePolicy.addTvEventSink(org.lumen.projector.game.GmpfGameKeep::onTvEvent);'),
        ('Z9X / RS 20: the row is the pick', 'org.lumen.projector.game.GmpfGameHdr.picked(g, g2);'),
    ]),
    (layer_file('aidl-gmpf', 'Family.java'), [
        ('HB: the stores of the picks', 'org.lumen.projector.game.GmpfGameKeep.install(c);'),
        ('HB: the event sink feeds the picks', 'AiScenePolicy.addTvEventSink(org.lumen.projector.game.GmpfGameKeep::onTvEvent);'),
        ('HB: the row is the pick', 'org.lumen.projector.game.GmpfGameHdr.picked(g, g2);'),
    ]),
    (core_file('panel', 'ProPicture.java'), [
        ('the tone mapping row is the pick in game', 'Family.gameHdrPicked(g, g2);'),
    ]),
    (layer_file('gmpf', 'game', 'GmpfGameKeep.java'), [
        ('the re-send moments only, and only with a pick', 'if (!AllmGame.reasserts(type, msg) || !(GameHdr.picked() || GamePicture.busy())) return;'),
        ('its own echo is dropped', 'if (SystemClock.uptimeMillis() < sEchoUntil) return;'),
        ('a newer request replaces a pending one', 'if (ask != sAsk) return;'),
        ('200 ms later', '}, AllmGame.AFTER_MS);'),
        ('the picture mode first, then the HDR pick (a mode loads its own tone mapping)',
         'String pic = GmpfGamePicture.keep(g, g2);\n            String hdr = GameHdr.apply(GmpfGameHdr.vendor(g, g2));'),
        ('both stores', 'GamePicturePrefs.install(c);'),
    ]),
    (layer_file('gmpf', 'game', 'GmpfGamePicture.java'), [
        ('nothing read without a hold', 'if (!GamePicture.busy()) return "kept: nothing held";'),
        ('the held levels come back through the shared rule', 'return GamePicture.restore(vendor(g, g2));'),
        ('an AI scene is the AI mode', 'return m == null ? raw : m.wire;'),
        ('a setting the unit lacks is left alone', 'return v >= 0 && v < count ? v : GamePicture.NONE;'),
    ]),
    (layer_file('gmpf', 'game', 'GmpfGameHdr.java'), [
        ('the row reads only in game mode', 'if (!GameHdr.installed() || !GameHdr.running(g2.getGameModeProp())) return;'),
        ('the row is the pick with HDR10 only, its value read back',
         'if (type == GameHdr.HDR10) GameHdr.chose(true, type, g2.getHdrDynamicToneMapping() ? GameHdr.MAPPING : GameHdr.OFF);'),
        ('no HGiG on these menus', '@Override public boolean offers(int mode) { return mode == GameHdr.OFF || mode == GameHdr.MAPPING; }'),
        ('the write is read back', 'return g2.getHdrDynamicToneMapping() == (mode == GameHdr.MAPPING);'),
    ]),
]
for path, lines in NEED_GMPF:
    text = open(path, encoding='utf-8').read() if os.path.isfile(path) else ''
    for what, line in lines:
        if line not in text:
            MISSING_GMPF.append(what + ': ' + line)
# the MT9681 family (no GameProfile): X50NonGameClose, the same shared check on the stock player's moments
CORE = os.path.join(HERE, '..', '..')
IN_REPO = os.path.isfile(os.path.join(CORE, '..', 'core.features'))
X50 = os.path.join(CORE, '..', '..', '..', 'vendors', 'xgimi', 'hal', 'mt9681-aidl', 'src', 'org', 'lumen', 'x50', 'projector')
HOST = os.path.join(CORE, '..', 'host', 'activity', 'src', 'org', 'lumen', 'x50', 'projector')
ROOT = os.path.join(CORE, '..', '..', '..')
NEED_X50 = [
    (os.path.join(X50, 'X50NonGameClose.java'), [
        ('the stock events 16, 19, 20', 'static final int EV_GAME = 16, EV_ALLM = 19, EV_ALLM_SWITCH = 20;'),
        ('event 16 checks', 'if (type == EV_GAME) return "game mode changed " + msg;'),
        ('event 19 checks only when the source left ALLM',
         'if (type == EV_ALLM && msg != null && msg.contains(ALLM_OFF)) return "the source left ALLM";'),
        ('event 20 checks', 'if (type == EV_ALLM_SWITCH) return "ALLM switch " + msg;'),
        ('a newer switch drops the start check', 'if (session == sSession) check(g, "session start");'),
        ('the start check after the windows', '}, NonGameClose.AFTER_MS);'),
        ('only with a port on the video window', 'if (src < GameHal.SOURCE_MIN || src > GameHal.SOURCE_MAX) return;'),
        ('the shared check', 'NonGameClose.check(vendor(g), src, gameDevice(src))'),
        ('TV 131 of that port', '@Override public boolean allm(int port) throws Exception { return g.allmStatus(port); }'),
        ('the close is DM 146(1)', '@Override public boolean close() throws Exception { return g.gameStateSet(false); }'),
        ('the game device is a console behind the port', 'return l == null ? null : ConsoleMatcher.console(l, port);'),
        ('only where the stock menu has game mode', 'Mt9681Features.featuresOf(App.bootModel()).contains(FeatureId.GAME_MODE)'),
    ]),
    (os.path.join(X50, 'X50AiPq.java'), [
        ('the event sink feeds it', 'X50NonGameClose.onTvEvent(type, msg);'),
        ('the app context for the CEC list', 'X50NonGameClose.install(ctx);'),
    ]),
    (os.path.join(X50, 'X50GameAuto.java'), [
        ('the ALLM start on the stock events', 'if (AllmGame.starts(type, msg)) HalThread.post("allm game", g -> start(g, type, msg));'),
        ('the game picture re-send on the events', 'if (AllmGame.reasserts(type, msg)) HalThread.post("game picture", g -> ask(g, "event " + type + " " + msg));'),
        ('the shared start check on the port on screen', 'AllmGame.check(vendor(g), type, msg, src, X50NonGameClose.gameDevice(src))'),
        ('a start sends the game picture again', 'if (r.startsWith("on")) ask(g, "game mode start");'),
        ('200 ms later, the newest request only', '}, AllmGame.AFTER_MS);'),
        ('a newer request replaces a pending one', 'if (ask != sAsk) return;'),
        ('the re-send through the game menu gates', 'String r = X50GameIo.gates().reassert(g2, src);'),
        ('its own echo is dropped', 'if (SystemClock.uptimeMillis() < sEchoUntil) return;'),
        ('the start is DM 76 then DM 146(0), no type write', 'return g.gameOptionSet(option) & g.gameStateSet(true);'),
        ('only where the stock menu has game mode', 'if (!X50NonGameClose.offered()) return;'),
    ]),
    (os.path.join(X50, 'X50AiPq.java'), [
        ('the event sink feeds the start and the re-send', 'X50GameAuto.onTvEvent(type, msg);'),
        ('the app installs the HDR pick store',
         'org.lumen.projector.game.GameHdr.install(new org.lumen.projector.game.GameHdrPrefs(ctx));'),
    ]),
    (os.path.join(X50, 'X50GameAuto.java'), [
        ('the HDR pick goes back after the game picture', 'String hdr = X50GameIo.gates().hdrKeep(g2, src);'),
    ]),
    (os.path.join(X50, 'X50ProPictureRows.java'), [
        ('the tone mapping row is the pick in game', 'if (done) pickedInGame(type, want);'),
        ('with a pick the game mode switch runs alone', 'if (GameHdr.picked() || p == null'),
    ]),
    (os.path.join(CORE, '..', '..', '..', 'vendors', 'xgimi', 'hal', 'mt9681-aidl', 'src', 'org', 'lumen', 'projector', 'panel', 'X50GameIo.java'), [
        ('the game menu HDR item is the pick', 'if (GmModel.HDR.equals(key)) seq.hdrPicked('),
    ]),
    (os.path.join(HOST, 'HdmiSource.java'), [
        ('every TV 3 starts the session check', 'X50NonGameClose.onSwitch(source);'),
    ]),
    (os.path.join(ROOT, 'vendors', 'xgimi', 'platforms', 'mt9681', 'app', 'LumenProjector.core'), [
        ('the X50 recipe takes the shared rule', 'src/org/lumen/projector/game/NonGameClose.java'),
        ('and the shared start rule', 'src/org/lumen/projector/game/AllmGame.java'),
        ('and the console match', 'src/org/lumen/projector/game/ConsoleMatcher.java'),
        ('and the HDR pick of the game mode', 'src/org/lumen/projector/game/GameHdr.java'),
        ('and its store', 'src/org/lumen/projector/game/GameHdrPrefs.java'),
    ]),
]
bad = len(MISSING_GMPF)
for m in MISSING_GMPF:
    print('MISSING (gmpf HDR pick) ' + m)
# the one-time move of an old build's game mode Manual to Auto (GameTypeAuto): the gmpf families through GmpfGameType
# (the app installs it by the family's capability, GameProfile runs it first in the apply's and the non game check's
# task, the Game mode rows note the user's choice), the Play 6 through its GameMode. In an app tree only the files that
# tree carries are checked (each family adapter is in its own apps).
def body(text, head):
    i = text.find(head)
    if i < 0:
        return ''
    j = text.find('{', i)
    depth = 0
    for k in range(j, len(text)):
        depth += {'{': 1, '}': -1}.get(text[k], 0)
        if depth == 0:
            return text[j:k + 1]
    return ''


def fam(family, *parts):
    """A family adapter's file: in the repository its layer, in an app tree the tree's own copy."""
    if not IN_REPO:
        return core_file(*parts)
    return os.path.join(CORE, '..', '..', '..', 'vendors', 'xgimi', 'hal', family, 'src', 'org', 'lumen', 'projector', *parts)


NEED_TYPE = [
    (layer_file('gmpf', 'GmpfModules.java'), [
        ('the store only where the family wrote Manual',
         'if (Family.GAME_TYPE_AUTO_ONCE) {\n                try { Family.installGameTypeOnce(app); }'),
    ]),
    (layer_file('gmpf', 'game', 'GmpfGameType.java'), [
        ('nothing read once the input moved', 'if (!GameTypeAuto.pending(s, port)) return null;'),
        ('the shared rule', 'r = GameTypeAuto.once(vendor(g, g2), s, port);'),
        ('the type is the row\'s 55 read against 647',
         'int m = Gmpf2Client.gameModeOf(g2.getGameModeProp(), o == null ? -1 : o.wire);'),
        ('the row refuses Auto with Dolby Vision and 3D',
         'return g.getHdrType() == GmpfClient.HDR_DOLBY_VISION || g.getCurrent3DFormat() != 1 || g.is3DTo2DEnabled();'),
        ('the write is the row\'s Auto', '@Override public boolean auto() throws Exception { return g2.setGameModeType(GameModeType.AUTO); }'),
        ('the user\'s choice is noted on the input on screen', 'GameTypeAuto.userChose(s, port);'),
    ]),
    (core_file('game', 'GameTypePrefs.java'), [
        ('the flag survives the process (device protected preferences)',
         'createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE)'),
        ('the flag is read per input', '@Override public boolean done(int port) { return prefs.getBoolean(DONE + port, false); }'),
        ('the flag is written per input', 'prefs.edit().putBoolean(DONE + port, done).putInt(TRIES + port, tries).apply();'),
    ]),
    (fam('hidl-gmpf', 'panel', 'Z9xGameRows.java'), [
        ('Z9X / RS 20 Game mode row: the user\'s choice is final', 'GmpfGameType.userChose(g);'),
    ]),
    (fam('aidl-gmpf', 'panel', 'HbGameRows.java'), [
        ('HB Game mode row: the user\'s choice is final', 'GmpfGameType.userChose(g);'),
    ]),
    (fam('hidl-gmpf', 'Family.java'), [
        ('Z9X / RS 20 wrote Manual', 'public static final boolean GAME_TYPE_AUTO_ONCE = true;'),
        ('Z9X / RS 20: the store', 'org.lumen.projector.game.GmpfGameType.install(c);'),
        ('Z9X / RS 20: GameProfile runs the gmpf driver', 'return org.lumen.projector.game.GmpfGameType.once(g, g2, port);'),
    ]),
    (fam('aidl-gmpf', 'Family.java'), [
        ('HB wrote Manual', 'public static final boolean GAME_TYPE_AUTO_ONCE = true;'),
        ('HB: the store', 'org.lumen.projector.game.GmpfGameType.install(c);'),
        ('HB: GameProfile runs the gmpf driver', 'return org.lumen.projector.game.GmpfGameType.once(g, g2, port);'),
    ]),
    (fam('play6-hidl', 'game', 'GameMode.java'), [
        ('Play 6: the shared move', 'GameTypeAuto.once(typeVendor(g2), st, HDMI)'),
        ('Play 6: only while its flag waits', 'if (Family.GAME_TYPE_AUTO_ONCE && GameTypeAuto.pending(st, HDMI)) {'),
        ('Play 6: the t13 flag carried over', 'if (!s.done(HDMI) && Play6App.prefs(app).getBoolean(K_AUTO_DEFAULT, false)) s.save(HDMI, true, 0);'),
        ('Play 6: the panel\'s choice is final', 'GameTypeAuto.userChose(typeStore(app), HDMI);'),
    ]),
]
for path, lines in NEED_TYPE:
    if not os.path.isfile(path):
        if IN_REPO:                                  # an app tree carries only its own family's files
            bad += 1
            print('MISSING (game type) file ' + path)
        continue
    text = open(path, encoding='utf-8').read()
    for what, line in lines:
        if line not in text:
            bad += 1
            print('MISSING (game type) ' + what + ': ' + line)
# the picture mode rows of the gmpf families stay closed in game mode, as stock (the option Allow picture mode in game
# mode is gone: the vendor's game processing lives only in its game picture)
NEED_TYPE_PIC = [
    (fam('aidl-gmpf', 'panel', 'HbPictureRows.java'), [
        ('HB: the picture mode stays as it is in game mode',
         'if (gameModeOn(g, raw)) return "blocked_game";\n        if (m == PictureMode.COLOR_ACCURACY'),
        ('HB: a user picture mode stays as it is in game mode',
         'if (raw != null && raw.equals(user)) return null;\n            if (gameModeOn(g, raw)) return "blocked_game";'),
    ]),
]
for path, lines in NEED_TYPE_PIC:
    if not os.path.isfile(path):
        if IN_REPO:
            bad += 1
            print('MISSING (game picture) file ' + path)
        continue
    text = open(path, encoding='utf-8').read()
    for what, line in lines:
        if line not in text:
            bad += 1
            print('MISSING (game picture) ' + what + ': ' + line)
# Copy into Game on the gmpf AIDL line (its vendor store keeps user values of picture 4): the adapter names the vendor's
# game picture by the shared rule and never takes it for a user mode. The adapter file is found by what it holds: in the
# repository in its layer, in an app tree among the tree's sources (a tree of another family has no such file).
def holding(root, marker):
    for d, _, files in os.walk(root):
        for f in sorted(files):
            p = os.path.join(d, f)
            if f.endswith('.java') and marker in open(p, encoding='utf-8').read():
                return p
    return None


AIDL_ROOT = (os.path.join(CORE, '..', '..', '..', 'vendors', 'xgimi', 'hal', 'aidl-gmpf', 'src') if IN_REPO
             else os.path.join(CORE, 'src'))
AIDL_MENU = holding(AIDL_ROOT, 'static boolean userMode(Integer raw)')
MT_ROOT = os.path.join(CORE, '..', '..', '..', 'vendors', 'xgimi', 'hal', 'mt9681-aidl', 'src')
NEED_AIDL_GAME = [
    ('the adapter names the game picture (Copy into Game keys its values by it)',
     'b.put(FeatureId.PICTURE_MODE, GamePicture.modeToken(sn.pictureMode, own));'),
    ('the game picture is no user mode', 'return raw != null && raw >= 0 && !GamePicture.isGame(raw) && PictureMode.fromWire(raw) == null;'),
]
if AIDL_MENU is None:
    if IN_REPO:
        bad += 1
        print('MISSING (copy into game) the gmpf AIDL menu adapter under ' + AIDL_ROOT)
else:
    text = open(AIDL_MENU, encoding='utf-8').read()
    for what, line in NEED_AIDL_GAME:
        if line not in text:
            bad += 1
            print('MISSING (copy into game) ' + what + ': ' + line)
# the gmpf families' module list (ONE_PROJECTOR step 5: App asks Family.startModules, the gmpf families run GmpfModules)
APP_SRC = open(layer_file('gmpf', 'GmpfModules.java'), encoding='utf-8').read() if os.path.isfile(layer_file('gmpf', 'GmpfModules.java')) else None
if APP_SRC is not None and not 0 <= APP_SRC.find('Family.installGameTypeOnce(app)') < APP_SRC.find('GameProfile.install(app)'):
    bad += 1
    print('MISSING (game type) the store before the console profile starts')
RA = body(src, 'private Snap readForApplyOnHal(')
CN = body(src, 'private void checkNonGame(final String why)')
for what, text, before in (('the apply: the move before the snapshot reads the type', RA, 'sn.prevState = readGameState('),
                           ('the apply: the move after the 3D refusal', RA, None),
                           ('the non game check: the move before the stock close', CN, 'NonGameClose.check(v, port, gameDevice)')):
    i = text.find('typeMoved(port, Family.gameTypeOnce(gm, g2, port));')
    ok = i >= 0 and (before is None and i > text.find('o.refuse("3d"') >= 0 or before is not None and i < text.find(before))
    if not ok:
        bad += 1
        print('MISSING (game type) ' + what)
if 'if (!gameReady(readSignalStatus(gm), readSignal(gm))) {' not in CN or \
        CN.find('typeMoved(port, Family.gameTypeOnce(gm, g2, port));') < CN.find('if (!gameReady(readSignalStatus(gm), readSignal(gm))) {'):
    bad += 1
    print('MISSING (game type) the non game check: the move only with a stable picture')
if 'typeMoved(port, Family.gameTypeOnce(gm, g2, port));' not in src:
    bad += 1
    print('MISSING (game type) GameProfile runs the gmpf driver')
# the MT9681 family never wrote the type outside its Game mode row (HdmiSequences): no move there
if IN_REPO:
    for root, _dirs, files in os.walk(os.path.join(CORE, '..', '..', '..', 'vendors', 'xgimi', 'hal', 'mt9681-aidl', 'src')):
        for f in files:
            if f.endswith('.java') and f not in ('HdmiSequences.java', 'Gmpf.java', 'HdmiHal.java') \
                    and 'gameTypeSet(' in open(os.path.join(root, f), encoding='utf-8').read():
                bad += 1
                print('MISSING (game type) MT9681 writes the type outside the Game mode row: ' + f
                      + ' (an old build\'s Manual needs the move there too: Family.GAME_TYPE_AUTO_ONCE)')
for what, line in NEED:
    if line not in src:
        bad += 1
        print('MISSING ' + what + ': ' + line)
# the game picture while the game mode runs and the latency levels the removed option Allow picture mode in game mode
# held (core GamePicture, X50GamePicture)
NEED_X50 += [
    (os.path.join(X50, 'X50GamePicture.java'), [
        ('nothing read without a hold', 'if (!GamePicture.busy()) return "kept: nothing held";'),
        ('the held levels come back through the shared rule', 'String r = GamePicture.restore(v);'),
        ('MEMC only where the model has the row', 'if (pic != null && features.contains(FeatureId.PICTURE_MEMC)) latency.add(memc(pic));'),
        ('noise reduction only where the model has the row', 'if (pro != null && features.contains(FeatureId.PICTURE_NOISE)) latency.add(noise(pro));'),
    ]),
    (os.path.join(X50, 'X50GameAuto.java'), [
        ('the held levels after the game picture re-send, before the HDR pick',
         'String r = X50GameIo.gates().reassert(g2, src);\n            String pic = pictureKeep(g2);                                                   // core GamePicture\n            String frame = X50GameFrame.look(g2, g2, g2, X50GameFrame.rows(App.bootModel()));   // GameOriginalFrame\n            String hdr = X50GameIo.gates().hdrKeep(g2, src);'),
        ('the user\'s original frame noted before an ALLM start of its own',
         'X50GameFrame.look(g, g, g, X50GameFrame.rows(App.bootModel()));              // the user\'s value first\n                // gmuiapi DisplayManager.setGameModeOption: 76, then setGameModeState(0) (game mode separated version)\n                return g.gameOptionSet(option) & g.gameStateSet(true);'),
        ('the re-send knows the model\'s rows without the menu', 'Mt9681Features.featuresOf(model)));'),
    ]),
    (os.path.join(X50, 'X50HdmiRows.java'), [
        ('the user\'s original frame noted before the game mode row\'s write',
         'if (frameGameRow()) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // the user\'s value first\n                boolean done = HdmiSequences.gameModeSet(hdmi, g) == g;'),
        ('the picture mode row names the vendor\'s game picture while the game mode runs',
         'read(b, x -> x.put(FeatureId.PICTURE_MODE, GamePicture.GAME_TOKEN));'),
        ('the option row looks at once', 'if (done) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // game mode on now: kept or given back'),
    ]),
    (os.path.join(X50, 'X50AiPq.java'), [
        ('the original frame driver logs', 'X50GameFrame.log(s -> Log.i(TAG, s));'),
        ('the removed option\'s file goes', 'org.lumen.projector.panel.GamePictureFreePrefs.forget(ctx);'),
        ('the held levels live in the app\'s preferences', 'org.lumen.projector.game.GamePicturePrefs.install(ctx);'),
        ('the user\'s own values of the game picture: their lead lives in the app\'s preferences',
         'org.lumen.projector.game.GamePicturePrefs.installOwn(ctx);'),
        ('a reset in game mode sends the style through the game menu\'s gates of this boot',
         'final GameSequences gates = GameSequences.boot(new GameSequences.Clock() {'),
        ('... the style itself', '" game picture style after a reset: " + gates.styleAgain(g, port))));'),
    ]),
    (os.path.join(X50, 'GameSequences.java'), [
        ('the game picture is re-sent after a speed change, as stock, not over the user\'s own values',
         'if (gate(PIC) == GATE_OPEN && style) {'),
        ('afterSpeed asks the shared rule', 'resend(h, port, GamePicture.styleMay(port, h::hdrType));'),
        ('the re-send asks the shared rule', 'boolean style = GamePicture.styleMay(port, h::hdrType);'),
        ('a style picked in the game menu leads again', 'GamePicture.styled(src);'),
    ]),
    # the user's own values of the game picture lead over the game picture style once written (core GamePicture); the
    # adapter files are found by what they hold (no model name spelled here)
    (holding(MT_ROOT, 'private void gameValue(FeatureId feature) {') or os.devnull, [
        ('a picture page write in game mode is the user\'s own value', 'gameValue(feature);'),
        ('only while the game mode runs, on the input and signal kind on screen',
         'GamePicture.edited(hdmi.currentInputSource(), pro == null ? -1 : pro.hdrType(), false);'),
    ]),
    (holding(MT_ROOT, 'ProPictureSequences.resetAll(env.pro)') or os.devnull, [
        ('a picture mode reset in game mode gives the lead back and sends the style',
         'if (ok) afterReset(port -> GamePicture.resetInGame(port, env.pro.hdrType()));'),
    ]),
    (holding(MT_ROOT, 'private int[] blackNow() {') or os.devnull, [
        ('a colour page reset in game mode sends the page\'s values again',
         'afterReset(port -> ColorSequences.reapply(env.color, param));'),
        ('a colour page reset keeps the dynamic black', 'blackBack(black);'),
    ]),
    (holding(MT_ROOT, 'boolean afterReset(GameRun inGame) {') or os.devnull, [
        ('the HDR screen metadata goes out again after a reset', 'ColorSequences.screenAgain(c);'),
    ]),
    (os.path.join(ROOT, 'vendors', 'xgimi', 'hal', 'aidl-gmpf', 'src', 'org', 'lumen', 'projector', 'Family.java'), [
        ('the gmpf AIDL line keeps the lead', 'org.lumen.projector.game.GamePicturePrefs.installOwn(c);'),
    ]),
    (holding(AIDL_ROOT, 'private static void gameValue(FeatureId feature, GmpfClient g, Gmpf2Client g2) {') or os.devnull, [
        ('a picture page write in game mode is the user\'s own value', 'if (r == null) gameValue(feature, g, g2);'),
        ('only while the game mode runs', 'if (!GamePicture.running(g2.getGameModeProp())) return;'),
        ('on the input and signal kind on screen', 'GamePicture.edited(g.getCurrentInputSource(), g.getHdrType(), false);'),
    ]),
    (holding(AIDL_ROOT, 'after speed: 147(') or os.devnull, [
        ('afterSpeed sends no style over the user\'s own values', 'if (!GamePicture.styleMay(port, g::getHdrType)) {'),
        ('a style picked in the game menu leads again', 'GamePicture.styled(port);'),
    ]),
    (os.path.join(ROOT, 'vendors', 'xgimi', 'platforms', 'mt9681', 'app', 'LumenProjector.core'), [
        ('the X50 recipe takes the game picture rule', 'src/org/lumen/projector/game/GamePicture.java'),
        ('and its store', 'src/org/lumen/projector/game/GamePicturePrefs.java'),
    ]),
]
if not IN_REPO:
    NEED_X50 = []
    print('NonGameClose wiring: an assembled gmpf app, the MT9681 wiring is checked in the repository')
for path, lines in NEED_X50:
    text = open(path, encoding='utf-8').read()
    for what, line in lines:
        if line not in text:
            bad += 1
            print('MISSING (MT9681) ' + what + ': ' + line)
print('NonGameClose / AllmGame wiring: ' + ('OK' if bad == 0 else 'FAILED (%d)' % bad))
sys.exit(1 if bad else 0)
