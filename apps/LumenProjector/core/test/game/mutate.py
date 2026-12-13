#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the stock non game close (NonGameClose, its GameProfile and X50NonGameClose wiring) and of the stock ALLM
start with the game picture re-send (AllmGame, X50GameAuto): each must turn test/game/run.sh red."""
import os
import subprocess
import sys

CORE = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
NG = os.path.join(CORE, 'src/org/lumen/projector/game/NonGameClose.java')
GP = os.path.join(CORE, 'src/org/lumen/projector/game/GameProfile.java')
X5 = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50NonGameClose.java')
HS = os.path.join(CORE, '../host/activity/src/org/lumen/x50/projector/HdmiSource.java')
AG = os.path.join(CORE, 'src/org/lumen/projector/game/AllmGame.java')
X6 = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50GameAuto.java')
X5A = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50AiPq.java')
GH = os.path.join(CORE, 'src/org/lumen/projector/game/GameHdr.java')
GG = os.path.join(CORE, '../../../vendors/xgimi/hal/gmpf/src/org/lumen/projector/game/GmpfGameHdr.java')
GK = os.path.join(CORE, '../../../vendors/xgimi/hal/gmpf/src/org/lumen/projector/game/GmpfGameKeep.java')
GGP = os.path.join(CORE, '../../../vendors/xgimi/hal/gmpf/src/org/lumen/projector/game/GmpfGamePicture.java')
GPR = os.path.join(CORE, 'src/org/lumen/projector/game/GamePicture.java')
X5GP = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50GamePicture.java')
X5R = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50PictureRows.java')
X5S = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/GameSequences.java')
X5F = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50Features.java')
X5H = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50HdmiRows.java')
HBP = os.path.join(CORE, '../../../vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/panel/HbPictureRows.java')
Z9P = os.path.join(CORE, '../../../vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java')
# the gmpf families' module list (ONE_PROJECTOR step 5: App asks Family.startModules, the gmpf families run GmpfModules)
APP = os.path.join(CORE, '../../../vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfModules.java')
PRO = os.path.join(CORE, 'src/org/lumen/projector/panel/ProPicture.java')
X5G = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/panel/X50GameIo.java')
X5P = os.path.join(CORE, '../../../vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50ProPictureRows.java')
X5C = os.path.join(CORE, '../../../vendors/xgimi/platforms/mt9681/app/LumenProjector.core')
GT = os.path.join(CORE, 'src/org/lumen/projector/game/GameTypeAuto.java')
GGT = os.path.join(CORE, '../../../vendors/xgimi/hal/gmpf/src/org/lumen/projector/game/GmpfGameType.java')
GTP = os.path.join(CORE, 'src/org/lumen/projector/game/GameTypePrefs.java')
Z9R = os.path.join(CORE, '../../../vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/panel/Z9xGameRows.java')
HBR = os.path.join(CORE, '../../../vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/panel/HbGameRows.java')
HFA = os.path.join(CORE, '../../../vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/Family.java')
AFA = os.path.join(CORE, '../../../vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/Family.java')
P6 = os.path.join(CORE, '../../../vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/game/GameMode.java')
MUTANTS = [
    # ---- ux-1213: what the menu shows of a running game mode (GamePicture.shown)
    ('shown: a stopped game mode names the game picture', GPR, '        if (!running) return Shown.AS_READ;\n', ''),
    ('shown: a pick still names the game picture', GPR, '        if (!leads) return Shown.GAME_PICTURE;', '        if (leads || !leads) return Shown.GAME_PICTURE;'),
    ('shown: low latency always left after a pick', GPR, 'return gameOnlyLowLatency ? Shown.LOW_LATENCY_LEFT : Shown.AS_READ;', 'return Shown.LOW_LATENCY_LEFT;'),
    ('shown: low latency never left', GPR, 'return gameOnlyLowLatency ? Shown.LOW_LATENCY_LEFT : Shown.AS_READ;', 'return Shown.AS_READ;'),
    ('the MT9681 game mode on keeps the pick', X5H, 'if (done && g != GAME_OFF_INDEX) dropPick();', 'if (done && g == GAME_OFF_INDEX) dropPick();'),
    ('any type closes', NG, 'if (prop[1] != 1 || prop[0] != 0) return false;', 'if (prop[0] != 0) return false;'),
    ('the state is not tested', NG, 'if (prop[1] != 1 || prop[0] != 0) return false;', 'if (prop[1] != 1) return false;'),
    ('the switch is ignored (ALLM only)', NG, 'return allmSwitch ? !allm : !gameDevice;', 'return !allm;'),
    ('the switch is ignored (name only)', NG, 'return allmSwitch ? !allm : !gameDevice;', 'return !gameDevice;'),
    ('the switch reads inverted', NG, 'return allmSwitch ? !allm : !gameDevice;', 'return allmSwitch ? !gameDevice : !allm;'),
    ('a 55 that does not fit is used', NG, 'if (prop == null || prop.length < 3 || prop[2] != option) return false;',
     'if (prop == null || prop.length < 3) return false;'),
    ('the check runs before the CEC re-polls end', NG, 'AFTER_MS = 7_000;', 'AFTER_MS = 1_000;'),
    ('no check at the session start', GP, 'main.postDelayed(nonGameCheck, NonGameClose.AFTER_MS);', ''),
    ('no check on ALLM off', GP, 'if (dropped && validPort(port) && !applied[port]) checkNonGame("ALLM off");', ''),
    ('closes over a Lumen profile', GP,
     'if (!validPort(port) || !screenOn || applied[port] || applyInFlight || restoreInFlight[port]) return;',
     'if (!validPort(port) || !screenOn) return;'),
    ('closes a console-marked input', GP, "if (isConsolePort(app, port)) return;                   // the user's own game device", ''),
    ('a CEC console is not a game device', GP, 'final boolean gameDevice = cec != null;', 'final boolean gameDevice = false;'),
    ('310 read without the switch', NG, 'boolean allm = sw && v.allm(port);', 'boolean allm = v.allm(port);'),
    ('an unreadable CEC list closes', NG, 'if (!sw && gameDevice == null) return', 'if (false) return'),
    ('the close turns game mode on', GP, 'return g2.setGameModeState(false); }', 'return g2.setGameModeState(true); }'),
    ('MT9681: the close turns game mode on', X5, 'return g.gameStateSet(false); }', 'return g.gameStateSet(true); }'),
    ('MT9681: every ALLM event checks', X5, 'if (type == EV_ALLM && msg != null && msg.contains(ALLM_OFF))',
     'if (type == EV_ALLM)'),
    ('MT9681: no check on the game mode event', X5, 'if (type == EV_GAME) return "game mode changed " + msg;', ''),
    ('MT9681: a stale start check runs', X5, 'if (session == sSession) check(g, "session start");', 'check(g, "session start");'),
    ('MT9681: no session check', HS, 'X50NonGameClose.onSwitch(source);', ''),
    ('ALLM: starts with the switch off', AG, 'case ALLM_ON: start = v.allmSwitch(); break;', 'case ALLM_ON: start = true; break;'),
    ('ALLM: never starts', AG, 'case ALLM_ON: start = v.allmSwitch(); break;', 'case ALLM_ON: start = false; break;'),
    ('ALLM: status:0 ignores the switch', AG, 'start = !v.allmSwitch() && Boolean.TRUE.equals(gameDevice);',
     'start = Boolean.TRUE.equals(gameDevice);'),
    ('ALLM: sw:1 ignores the input', AG, 'case SWITCH_ON: start = v.allm(port); break;', 'case SWITCH_ON: start = true; break;'),
    ('ALLM: sw:0 ignores the device', AG, 'default: start = Boolean.TRUE.equals(gameDevice); break;', 'default: start = true; break;'),
    ('ALLM: an unreadable CEC list starts', AG, 'default: start = Boolean.TRUE.equals(gameDevice); break;',
     'default: start = !Boolean.FALSE.equals(gameDevice); break;'),
    ('ALLM: a manual type starts', AG, 'if (prop[1] != 1) return "kept: the game mode type is not Auto";', ''),
    ('ALLM: a running game mode is started again', AG, 'if (prop[0] == 0) return "kept: game mode runs already";', ''),
    ('ALLM: a 148 that does not fit is used', AG, 'if (prop == null || prop.length < 3 || prop[2] != option)',
     'if (prop == null || prop.length < 3)'),
    ('ALLM: the switch message is read as status', AG, 'msg.contains("sw:1") ? Kind.SWITCH_ON', 'msg.contains("status:1") ? Kind.SWITCH_ON'),
    ('ALLM: status:1 and status:0 swapped', AG, 'msg.contains("status:1") ? Kind.ALLM_ON : msg.contains("status:0") ? Kind.ALLM_OFF',
     'msg.contains("status:0") ? Kind.ALLM_ON : msg.contains("status:1") ? Kind.ALLM_OFF'),
    ('re-send also on a lost signal', AG, '(type == EV_SIGNAL && SIGNAL_IN.equals(msg))', '(type == EV_SIGNAL)'),
    ('no re-send on an HDR change', AG, 'return type == EV_GAME || type == EV_HDR ||', 'return type == EV_GAME ||'),
    ('re-send later than stock', AG, 'AFTER_MS = 200;', 'AFTER_MS = 2000;'),
    ('MT9681: the start writes the type', X6, 'return g.gameOptionSet(option) & g.gameStateSet(true);',
     'return g.gameTypeSet(0) & g.gameOptionSet(option) & g.gameStateSet(true);'),
    ('MT9681: the start sends no 146(0)', X6, 'return g.gameOptionSet(option) & g.gameStateSet(true);',
     'return g.gameOptionSet(option);'),
    ('MT9681: no re-send after a start', X6, 'if (r.startsWith("on")) ask(g, "game mode start");', ''),
    ('MT9681: a stale re-send runs', X6, 'if (ask != sAsk) return;', ''),
    ('MT9681: the echo loops', X6, 'if (SystemClock.uptimeMillis() < sEchoUntil) return;', ''),
    ('MT9681: the sink does not feed the start', X5A, 'X50GameAuto.onTvEvent(type, msg);', ''),
    # game-dtm-1130: the game mode's HDR pick (GameHdr)
    ('HDR pick: kept outside game mode', GH, 'if (!valid(mode) || !running || hdrType != HDR10) return false;',
     'if (!valid(mode) || hdrType != HDR10) return false;'),
    ('HDR pick: kept with SDR', GH, 'if (!valid(mode) || !running || hdrType != HDR10) return false;',
     'if (!valid(mode) || !running) return false;'),
    ('HDR pick: any value kept', GH, 'if (!valid(mode) || !running || hdrType != HDR10) return false;',
     'if (!running || hdrType != HDR10) return false;'),
    ('HDR pick: saved every time', GH, '        if (s.load() != mode) s.save(mode);', '        s.save(mode);'),
    ('HDR pick: no pick reads the vendor', GH, '        if (!valid(want)) return "kept: no HDR pick in game yet";\n', ''),
    ('HDR pick: written outside game mode', GH, '        if (!running(v.prop())) return "kept: game mode off";\n', ''),
    ('HDR pick: written with SDR', GH, '        if (type != HDR10) return "kept: HDR type " + type + ", not HDR10";\n', ''),
    ('HDR pick: HGiG sent where there is none', GH, '        if (!v.offers(want)) return "kept: " + name(want) + " is not on this model";\n', ''),
    ('HDR pick: written although equal', GH, '        if (now == want) return "kept: " + name(want);\n', ''),
    ('HDR pick: a refused write claimed', GH, '        if (!v.write(want)) return "could not set "', '        if (!v.write(want) && false) return "could not set "'),
    ('HDR pick: the game state read wrong', GH, 'return prop != null && prop.length > 0 && prop[0] == GAME_ON;', 'return prop != null && prop.length > 0;'),
    ('HDR pick: the range ends at tone mapping', GH, 'return mode >= OFF && mode <= HGIG;', 'return mode >= OFF && mode <= MAPPING;'),
    ('HDR pick: installed store ignored', GH, '        return s != null && chose(s, running, hdrType, mode);', '        return false;'),
    ('HDR pick: picked() ignores the store', GH, '        return s != null && valid(s.load());', '        return s != null;'),
    ('gmpf HDR pick: the app never installs it', APP, 'try { Family.installGameKeeps(app); }', 'try { }'),
    ('gmpf HDR pick: no store (Z9X / RS 20)', HFA, 'org.lumen.projector.game.GmpfGameKeep.install(c);', ''),
    ('gmpf HDR pick: no store (HB)', AFA, 'org.lumen.projector.game.GmpfGameKeep.install(c);', ''),
    ('gmpf HDR pick: the events do not reach it (Z9X / RS 20)', HFA,
     'AiScenePolicy.addTvEventSink(org.lumen.projector.game.GmpfGameKeep::onTvEvent);', ''),
    ('gmpf HDR pick: the events do not reach it (HB)', AFA,
     'AiScenePolicy.addTvEventSink(org.lumen.projector.game.GmpfGameKeep::onTvEvent);', ''),
    ('gmpf HDR pick: the row is not the pick', PRO, 'Family.gameHdrPicked(g, g2);', ''),
    ('gmpf HDR pick: the family drops the pick (Z9X / RS 20)', HFA, 'org.lumen.projector.game.GmpfGameHdr.picked(g, g2);', ''),
    ('gmpf HDR pick: the family drops the pick (HB)', AFA, 'org.lumen.projector.game.GmpfGameHdr.picked(g, g2);', ''),
    ('gmpf keeps: every event checks', GK, 'if (!AllmGame.reasserts(type, msg) || !(GameHdr.picked() || GamePicture.busy())) return;',
     'if (!(GameHdr.picked() || GamePicture.busy())) return;'),
    ('gmpf keeps: reads without a pick', GK, 'if (!AllmGame.reasserts(type, msg) || !(GameHdr.picked() || GamePicture.busy())) return;',
     'if (!AllmGame.reasserts(type, msg)) return;'),
    ('gmpf keeps: the picture mode pick ignored', GK, 'if (!AllmGame.reasserts(type, msg) || !(GameHdr.picked() || GamePicture.busy())) return;',
     'if (!AllmGame.reasserts(type, msg) || !GameHdr.picked()) return;'),
    ('gmpf keeps: the echo loops', GK, 'if (SystemClock.uptimeMillis() < sEchoUntil) return;', ''),
    ('gmpf keeps: a stale check runs', GK, 'if (ask != sAsk) return;', ''),
    ('gmpf keeps: the HDR pick before the picture mode', GK,
     '            String pic = GmpfGamePicture.keep(g, g2);\n            String hdr = GameHdr.apply(GmpfGameHdr.vendor(g, g2));',
     '            String hdr = GameHdr.apply(GmpfGameHdr.vendor(g, g2));\n            String pic = GmpfGamePicture.keep(g, g2);'),
    ('gmpf keeps: no picture mode store', GK, '        GamePicturePrefs.install(c);\n', ''),
    ('gmpf HDR pick: the row is the pick outside game mode', GG,
     'if (!GameHdr.installed() || !GameHdr.running(g2.getGameModeProp())) return;', 'if (!GameHdr.installed()) return;'),
    ('gmpf HDR pick: the row is the pick with SDR', GG, 'if (type == GameHdr.HDR10) GameHdr.chose(', 'if (true) GameHdr.chose('),
    ('gmpf HDR pick: HGiG offered', GG, 'return mode == GameHdr.OFF || mode == GameHdr.MAPPING; }', 'return true; }'),
    ('gmpf HDR pick: the write not read back', GG, 'return g2.getHdrDynamicToneMapping() == (mode == GameHdr.MAPPING);', 'return true;'),
    ('MT9681 HDR pick: no store', X5A, 'org.lumen.projector.game.GameHdr.install(new org.lumen.projector.game.GameHdrPrefs(ctx));', ''),
    ('MT9681 HDR pick: not sent after the game picture', X6, 'String hdr = X50GameIo.gates().hdrKeep(g2, src);', 'String hdr = "";'),
    ('MT9681 HDR pick: the game menu item is not the pick', X5G, 'if (GmModel.HDR.equals(key)) seq.hdrPicked(', 'if (false) seq.hdrPicked('),
    ('MT9681 HDR pick: the row is not the pick', X5P, 'if (done) pickedInGame(type, want);', ''),
    ('MT9681 HDR pick: the keep over a pick', X5P, 'if (GameHdr.picked() || p == null', 'if (p == null'),
    ('MT9681 HDR pick: the recipe lacks it', X5C, 'src/org/lumen/projector/game/GameHdr.java\n', ''),
    # game-free-1201: the picture mode in game mode with the option Allow picture mode in game mode (GamePicture)
    ('picture in game: kept with the option off', GPR, '        if (!option) return "kept: option off";\n        if (!running(v.prop())) return "kept: game mode off";',
     '        if (!running(v.prop())) return "kept: game mode off";'),
    ('picture in game: kept outside game mode', GPR, '        if (!running(v.prop())) return "kept: game mode off";\n        int hdr = v.hdrType();',
     '        int hdr = v.hdrType();'),
    ('picture in game: the game picture is a pick', GPR, '        if (v.gamePicture(mode)) {', '        if (false) {'),
    ('picture in game: one pick for every HDR type', GPR, '        return PICK + hdrType;', '        return PICK;'),
    ('picture in game: reads without a pick', GPR, '        if (!any(s, PICK) && !any(s, HELD)) return "kept: nothing picked";\n', ''),
    ('picture in game: the option off keeps the picks', GPR,
     '        if (!option && any(s, PICK)) for (String k : s.keys()) if (k.startsWith(PICK)) s.put(k, NONE);\n', ''),
    ('picture in game: no restore when game mode ends', GPR, '        if (!running(v.prop())) return "game mode off: " + restore(v, s);',
     '        if (!running(v.prop())) return "game mode off";'),
    ('picture in game: the pick re-applied with the option off', GPR,
     '        if (!option) return "kept: option off, the held levels come back when game mode ends";\n', ''),
    ('picture in game: the pick written although on screen', GPR, '        if (now != want) {', '        if (true) {'),
    ('picture in game: a refused pick claimed', GPR, '            if (!v.write(want)) return "could not set mode "',
     '            if (!v.write(want) && false) return "could not set mode "'),
    ('picture in game: no latency off after the pick', GPR, '        return head + "; " + quiet(v, s, want, hdr);', '        return head;'),
    ('picture in game: an off level held (ours)', GPR, '            if (now == NONE || now == l.off() || l.kept(now)) continue;', '            if (now == NONE || l.kept(now)) continue;'),
    ('picture in game: the user level not held', GPR, '            s.put(heldKey(mode, hdr, l.name()), now);\n', ''),
    ('picture in game: the latency not turned off', GPR,
     '            b.append(l.write(l.off()) ? l.name() + " off (was " + now + ") "', '            b.append(false ? l.name() + " off (was " + now + ") "'),
    ('picture in game: a moved level written back', GPR, '            if (l.read() != l.off()) {', '            if (false) {'),
    ('picture in game: the hold kept after the restore', GPR, '            s.put(key, NONE);\n            if (l.read()', '            if (l.read()'),
    ('picture in game: leads without the option', GPR, '        return option && s.get(pickKey(hdrType)) != NONE;', '        return s.get(pickKey(hdrType)) != NONE;'),
    ('picture in game: busy ignores the store', GPR, '        return s != null && !s.keys().isEmpty();', '        return s != null;'),
    ('MT9681 picture in game: the row does not hand the pick', X5R, 'if (done && GamePictureOption.on()) {', 'if (false) {'),
    ('MT9681 picture in game: no latency off at the pick', X5GP, 'if (r.startsWith("picked")) r += "; " + GamePicture.apply(v, true);', ''),
    ('MT9681 picture in game: MEMC never off', X5GP, 'if (pic != null && features.contains(FeatureId.PICTURE_MEMC)) latency.add(memc(pic, hdmi, pro));', ''),
    # ofgame-1202: Allow original frame rate in game mode next to the picture in game
    ('core picture in game: a kept level goes off', GPR, 'if (now == NONE || now == l.off() || l.kept(now)) continue;', 'if (now == NONE || now == l.off()) continue;'),
    ('core picture in game: every level kept', GPR, '        default boolean kept(int level) { return false; }', '        default boolean kept(int level) { return true; }'),
    ('MT9681 picture in game: the kept original frame goes off', X5GP, 'return level == PictureSequences.MEMC_ORIGINAL && X50GameFrame.keeps(hdmi, pro);', 'return false;'),
    ('MT9681 picture in game: any level kept with the option', X5GP, 'return level == PictureSequences.MEMC_ORIGINAL && X50GameFrame.keeps(hdmi, pro);', 'return X50GameFrame.keeps(hdmi, pro);'),
    ('MT9681 original frame in game: no look at the re-send', X6, 'String frame = X50GameFrame.look(g2, g2, g2, X50GameFrame.rows(App.bootModel()));', 'String frame = "";'),
    ('MT9681 original frame in game: no look before its own start', X6, 'X50GameFrame.look(g, g, g, X50GameFrame.rows(App.bootModel()));              // the user\'s value first\n', ''),
    ('MT9681 original frame in game: no look before the game mode row', X5H, 'if (frameGameRow()) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // the user\'s value first\n', ''),
    ('MT9681 original frame in game: the option row does not look', X5H, 'if (done) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // game mode on now: kept or given back\n', ''),
    ('MT9681 original frame in game: no log', X5A, 'X50GameFrame.log(s -> Log.i(TAG, s));', ''),
    ('MT9681 picture in game: noise reduction never off', X5GP,
     'if (pro != null && features.contains(FeatureId.PICTURE_NOISE)) latency.add(noise(pro));', ''),
    ('MT9681 picture in game: the re-send without the model rows', X6, 'X50Features.featuresOf(model)));', 'java.util.Collections.emptySet()));'),
    ('MT9681 picture in game: the old menu pick not kept', os.path.join(CORE, '../host/activity/src/org/lumen/x50/projector/MenuActivity.java'),
     'if (now == id && GamePictureOption.on()) {', 'if (false) {'),
    ('MT9681 picture in game: not kept at the re-send', X6, 'String pic = pictureKeep(g2);', 'String pic = "";'),
    ('MT9681 picture in game: the game picture sent over the pick', X5S, 'if (gate(PIC) == GATE_OPEN && !pickLeads) {',
     'if (gate(PIC) == GATE_OPEN) {'),
    ('MT9681 picture in game: the game menu picture keeps the pick', X5S,
     'if (back != NONE && plain(PIC, back) == value && GamePicture.busy()) GamePicture.drop(h.hdrType());', ''),
    ('MT9681 picture in game: no store', X5A, 'org.lumen.projector.game.GamePicturePrefs.install(ctx);', ''),
    ('B4 lag: never told', GPR, '        if (n != null) n.lag();\n', ''),
    ('B4 lag: told on every family', GPR, '        if (!v.gameOnlyLowLatency()) return "picked mode " + mode + " for HDR type " + hdr;\n', ''),
    ('B4 lag: told before the game picture check', GPR, '        if (v.gamePicture(mode)) {\n            drop(s, hdr);', '        if (sNotice != null) sNotice.lag();\n        if (v.gamePicture(mode)) {\n            drop(s, hdr);'),
    ('B4 lag: MT9681 not game picture only', X5GP, '            @Override public boolean gameOnlyLowLatency() { return true; }\n', ''),
    ('MT9681 picture in game: the option never reaches the rule', X5A, 'org.lumen.projector.panel.GamePictureFreePrefs.install(ctx);', ''),
    ('MT9681 picture in game: the recipe lacks it', X5C, 'src/org/lumen/projector/game/GamePicture.java\n', ''),
    ('gmpf picture in game: the app never hands the option', APP,
     'try { org.lumen.projector.panel.GamePictureFreePrefs.install(app); } catch (Throwable t) { Log.e(TAG, "game picture option", t); }', ''),
    ('gmpf picture in game: reads with the option off', GGP, 'if (!GamePictureOption.on() || !GamePicture.installed()) return;',
     'if (!GamePicture.installed()) return;'),
    ('gmpf picture in game: no latency off at the pick', GGP, 'if (r.startsWith("picked")) r += "; " + GamePicture.apply(v, true);', ''),
    ('gmpf picture in game: the AI scenes are picks of their own', GGP, 'return m == null ? raw : m.wire;', 'return raw;'),
    ('gmpf picture in game: HB keeps the lock with the option', HBP,
     'return !org.lumen.menu.GamePictureOption.on() && gameModeOn(g, pictureMode);', 'return gameModeOn(g, pictureMode);'),
    ('gmpf picture in game: HB row does not hand the pick', HBP, '        org.lumen.projector.game.GmpfGamePicture.picked(g, g2, m.wire);   // the option', '        //'),
    ('gmpf picture in game: Z9X row does not hand the pick', Z9P, 'org.lumen.projector.game.GmpfGamePicture.picked(g, g2, m.wire);', ''),
    # game-auto-migrate-1130: an old build's game mode Manual to Auto once per input (GameTypeAuto)
    ('type move: runs twice (no flag check)', GT, '        if (!pending(s, port)) return "kept: moved before";\n', ''),
    ('type move: missing flag (the move not saved)', GT, '            s.save(port, true, 0);\n            return "auto: "',
     '            return "auto: "'),
    ('type move: overrides a later user choice', GT, '        if (pending(s, port)) s.save(port, true, s.tries(port));', ''),
    ('type move: Auto already not saved', GT, 'if (was == AUTO) {\n            s.save(port, true, 0);', 'if (was == AUTO) {'),
    ('type move: written although the row refuses Auto', GT,
     '        if (v.refused()) return "waits: the Game mode row refuses Auto now (Dolby Vision or 3D)";\n', ''),
    ('type move: a refused write tried forever', GT, 'boolean last = n >= TRIES;', 'boolean last = false;'),
    ('type move: a refused write given up at once', GT, 'boolean last = n >= TRIES;', 'boolean last = true;'),
    ('type move: a refused write claimed', GT, 'if (now == AUTO || (now == UNKNOWN && r)) {', 'if (true) {'),
    ('type move: an unread type after a true write fails', GT, 'if (now == AUTO || (now == UNKNOWN && r)) {',
     'if (now == AUTO) {'),
    ('type move: a throwing write escapes', GT, '            r = v.auto();\n        } catch (Exception e) {\n            r = false;',
     '            r = v.auto();\n        } catch (Exception e) {\n            throw e;'),
    ('type move: pending without an input', GT, 'return s != null && port > 0 && !s.done(port);', 'return s != null && !s.done(port);'),
    ('type move: the app never installs it', APP, 'try { Family.installGameTypeOnce(app); }', 'try { }'),
    ('type move: no store (Z9X / RS 20)', HFA, 'org.lumen.projector.game.GmpfGameType.install(c);', ''),
    ('type move: no store (HB)', AFA, 'org.lumen.projector.game.GmpfGameType.install(c);', ''),
    ('type move: the capability ignored', APP, 'if (Family.GAME_TYPE_AUTO_ONCE) {', 'if (true) {'),
    ('type move: installed after the profile starts', APP,
     '            if (Family.GAME_TYPE_AUTO_ONCE) {\n                try { Family.installGameTypeOnce(app); } catch (Throwable t) { Log.e(TAG, "game type once", t); }\n            }\n            try { org.lumen.projector.game.GameProfile.install(app); } catch (Throwable t) { Log.e(TAG, "GameProfile.install", t); }',
     '            try { org.lumen.projector.game.GameProfile.install(app); } catch (Throwable t) { Log.e(TAG, "GameProfile.install", t); }\n            if (Family.GAME_TYPE_AUTO_ONCE) {\n                try { Family.installGameTypeOnce(app); } catch (Throwable t) { Log.e(TAG, "game type once", t); }\n            }'),
    ('type move: not in the apply', GP, "        // an old build's Manual to Auto once, before the snapshot reads it\n        typeMoved(port, Family.gameTypeOnce(gm, g2, port));\n", ''),
    ('type move: the apply moves it after its snapshot', GP,
     "        // an old build's Manual to Auto once, before the snapshot reads it\n        typeMoved(port, Family.gameTypeOnce(gm, g2, port));\n        Snap sn = new Snap();\n        sn.prevOpt = gm.getGameModeOption();                        // 647\n        if (sn.prevOpt == null) {\n            o.refuse(\"647\", \"647 unreadable\");\n            return null;\n        }\n        sn.prevState = readGameState(g2, sn.prevOpt.wire);\n",
     "        Snap sn = new Snap();\n        sn.prevOpt = gm.getGameModeOption();                        // 647\n        if (sn.prevOpt == null) {\n            o.refuse(\"647\", \"647 unreadable\");\n            return null;\n        }\n        sn.prevState = readGameState(g2, sn.prevOpt.wire);\n        // an old build's Manual to Auto once, before the snapshot reads it\n        typeMoved(port, Family.gameTypeOnce(gm, g2, port));\n"),
    ('type move: not in the non game check', GP, "            // an old build's Manual to Auto once: the close below sees Auto\n            typeMoved(port, Family.gameTypeOnce(gm, g2, port));\n", ''),
    ('type move: GameProfile does not run the driver', GP, 'typeMoved(port, Family.gameTypeOnce(gm, g2, port));\n        Snap sn',
     'typeMoved(port, null);\n        Snap sn'),
    ('type move: the family does not run the driver (Z9X / RS 20)', HFA,
     'return org.lumen.projector.game.GmpfGameType.once(g, g2, port);', 'return null;'),
    ('type move: the family does not run the driver (HB)', AFA,
     'return org.lumen.projector.game.GmpfGameType.once(g, g2, port);', 'return null;'),
    ('type move: gmpf reads after the move', GGT, '        if (!GameTypeAuto.pending(s, port)) return null;\n', ''),
    ('type move: gmpf ignores the row refusal', GGT,
     'return g.getHdrType() == GmpfClient.HDR_DOLBY_VISION || g.getCurrent3DFormat() != 1 || g.is3DTo2DEnabled();', 'return false;'),
    ('type move: gmpf user choice not noted', GGT, '        GameTypeAuto.userChose(s, port);\n', ''),
    ('type move: the flag not written to the preferences', GTP, '.putBoolean(DONE + port, done)', ''),
    ('type move: Z9X / RS 20 row overrides the user later', Z9R, '            GmpfGameType.userChose(g);', ''),
    ('type move: HB row overrides the user later', HBR, '        GmpfGameType.userChose(g);', ''),
    ('type move: Z9X / RS 20 never moved', HFA, 'public static final boolean GAME_TYPE_AUTO_ONCE = true;',
     'public static final boolean GAME_TYPE_AUTO_ONCE = false;'),
    ('type move: HB never moved', AFA, 'public static final boolean GAME_TYPE_AUTO_ONCE = true;',
     'public static final boolean GAME_TYPE_AUTO_ONCE = false;'),
    ('type move: Play 6 moves again (t13 flag dropped)', P6, 'if (!s.done(HDMI) && Play6App.prefs(app).getBoolean(K_AUTO_DEFAULT, false)) s.save(HDMI, true, 0);', ''),
    ('type move: Play 6 panel choice overridden later', P6, '        GameTypeAuto.userChose(typeStore(app), HDMI);', ''),
    ('type move: Play 6 runs it every session', P6, 'if (Family.GAME_TYPE_AUTO_ONCE && GameTypeAuto.pending(st, HDMI)) {',
     'if (Family.GAME_TYPE_AUTO_ONCE) {'),
]


def main():
    killed = 0
    for name, path, old, new in MUTANTS:
        src = open(path, encoding='utf-8').read()
        if src.count(old) != 1:
            print('BAD MUTANT (anchor not unique): ' + name)
            sys.exit(2)
        open(path, 'w', encoding='utf-8').write(src.replace(old, new))
        try:
            r = subprocess.run(['sh', os.path.join(CORE, 'test/game/run.sh')], capture_output=True, text=True)
        finally:
            open(path, 'w', encoding='utf-8').write(src)
        if r.returncode != 0:
            killed += 1
            print('killed ' + name)
        else:
            print('ALIVE  ' + name)
    print('%d mutants, %d killed, %d alive' % (len(MUTANTS), killed, len(MUTANTS) - killed))
    sys.exit(0 if killed == len(MUTANTS) else 1)


if __name__ == '__main__':
    main()
