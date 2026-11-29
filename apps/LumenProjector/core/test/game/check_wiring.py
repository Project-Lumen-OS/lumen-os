#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The wiring of NonGameClose in GameProfile (gmpf families: the check after the windows, again on ALLM off, only without
a Lumen profile, never for a console-marked input) and in X50NonGameClose (MT9681: the session start and the stock
player's events 16, 19, 20). Exit 1 on a missing line."""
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
# the MT9681 family (no GameProfile): X50NonGameClose, the same shared check on the stock player's moments
X50 = os.path.join(HERE, '..', '..', '..', 'vendor', 'xgimi', 'mt9681-aidl', 'src', 'org', 'lumen', 'x50', 'projector')
HOST = os.path.join(HERE, '..', '..', '..', 'host', 'activity', 'src', 'org', 'lumen', 'x50', 'projector')
ROOT = os.path.join(HERE, '..', '..', '..', '..', '..')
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
        ('only where the stock menu has game mode', 'X50Features.featuresOf(App.bootModel()).contains(FeatureId.GAME_MODE)'),
    ]),
    (os.path.join(X50, 'X50AiPq.java'), [
        ('the event sink feeds it', 'X50NonGameClose.onTvEvent(type, msg);'),
        ('the app context for the CEC list', 'X50NonGameClose.install(ctx);'),
    ]),
    (os.path.join(HOST, 'HdmiSource.java'), [
        ('every TV 3 starts the session check', 'X50NonGameClose.onSwitch(source);'),
    ]),
    (os.path.join(ROOT, 'devices', '_family', 'mt9681', 'app', 'X50Projector.core'), [
        ('the X50 recipe takes the shared rule', 'src/org/lumen/projector/game/NonGameClose.java'),
        ('and the console match', 'src/org/lumen/projector/game/ConsoleMatcher.java'),
    ]),
]
bad = 0
for what, line in NEED:
    if line not in src:
        bad += 1
        print('MISSING ' + what + ': ' + line)
for path, lines in NEED_X50:
    text = open(path, encoding='utf-8').read()
    for what, line in lines:
        if line not in text:
            bad += 1
            print('MISSING (MT9681) ' + what + ': ' + line)
print('NonGameClose wiring: ' + ('OK' if bad == 0 else 'FAILED (%d)' % bad))
sys.exit(1 if bad else 0)
