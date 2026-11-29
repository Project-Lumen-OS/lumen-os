#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the stock non game close (NonGameClose, its GameProfile and X50NonGameClose wiring): each must turn
test/game/run.sh red."""
import os
import subprocess
import sys

CORE = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
NG = os.path.join(CORE, 'src/org/lumen/projector/game/NonGameClose.java')
GP = os.path.join(CORE, 'src/org/lumen/projector/game/GameProfile.java')
X5 = os.path.join(CORE, '../vendor/xgimi/mt9681-aidl/src/org/lumen/x50/projector/X50NonGameClose.java')
HS = os.path.join(CORE, '../host/activity/src/org/lumen/x50/projector/HdmiSource.java')
MUTANTS = [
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
