#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Targeted mutants of the lamp dim and its way back (core power/LampRules, dream/DreamLamp, power/TimerLamp): each
one change must turn run.sh (next to this file) red.
  python3 -B vendors/xgimi/hal/gmpf/test/lamp/mutate.py [-k substring] [-j N]
Every mutant runs on a scratch copy of the files run.sh reads (the repository itself is never written)."""
import concurrent.futures
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.normpath(os.path.join(HERE, '..', '..', '..', '..', '..', '..'))
TEST = os.path.relpath(HERE, G)
P = 'apps/LumenProjector/core/src/org/lumen/projector/'
R = P + 'power/LampRules.java'
D = P + 'dream/DreamLamp.java'
T = P + 'power/TimerLamp.java'

MUTANTS = [
    # name, file (relative to the source tree), old (once in the file), new
    ('the dim level itself is not ours', R, 'return level >= 1 && level <= dimLevel;',
     'return level >= 1 && level < dimLevel;'),
    ('a level raised during the screensaver is overwritten', R, 'return level >= 1 && level <= dimLevel;',
     'return level >= 1;'),
    ('the last fade step is not ours', R, 'return level >= target && level < saved;',
     'return level > target && level < saved;'),
    ('a level set from outside the fade is overwritten', R, 'return level >= target && level < saved;', 'return true;'),
    # TimerLamp
    ('restore dropped by a HAL that is down is forgotten', T,
     '        sRestoreWanted = true;\n        Hal.run(restoreOrRetry("restore"));',
     '        Hal.run(restoreOrRetry("restore"));'),
    ('no restore on a reconnect', T, '                if (sRestoreWanted) Hal.run(restoreOrRetry("reconnect"));\n', ''),
    ('a reconnect ends a running fade', T, 'if (sRestoreWanted) Hal.run(restoreOrRetry("reconnect"));',
     'Hal.run(restoreOrRetry("reconnect"));'),
    ('a failed fade restore is not retried', T, 'if (gen == sGen.get()) restoreCore(g1, why + " retry");', ''),
    ('the fade level is given up before its 176', T,
     '        int saved = sSaved, tgt = sTarget;\n        if (LampRules.fadeOwns',
     '        int saved = sSaved, tgt = sTarget;\n        sSaved = 0;\n        if (LampRules.fadeOwns'),
    ('a new fade keeps an old restore request', T,
     '        final int gen = sGen.incrementAndGet();\n        sRestoreWanted = false;\n',
     '        final int gen = sGen.incrementAndGet();\n'),
    ('a failed restore in the lamp-off task is not kept for the reconnect', T,
     '        sRestoreWanted = true;                                       // until the level is back (cleared below)\n',
     ''),
    ('the fade restore writes 176 with the lamp off', T, '        if (!g.getScreenOn()) {  ', '        if (false) {  '),
    ('no retry at lamp-on', T, 'restoreOrRetry("after lamp on").run(g, g2);', 'restoreCore(g, "after lamp on");'),
    ('a fade deeper than 5 steps', T, 'static final int MAX_STEPS = 5;', 'static final int MAX_STEPS = 9;'),
    # DreamLamp
    ('the dim state only after an answered 176', D,
     '            sSaved = cur;\n            sDimLevel = lvl;\n            sDimmed = true;\n'
     '            g.setLampLevel(lvl);                                 // 176\n',
     '            g.setLampLevel(lvl);                                 // 176\n'
     '            sSaved = cur;\n            sDimLevel = lvl;\n            sDimmed = true;\n'),
    ('the restore retry writes nothing', D, 'if (LampRules.dreamOwns(c1, sDimLevel)) g1.setLampLevel(saved);', ''),
    ('the restore retry keeps the marker', D,
     '                Log.i(TAG, "restore retry: level now " + g1.getLampLevel());\n                finishRestore();\n',
     '                Log.i(TAG, "restore retry: level now " + g1.getLampLevel());\n'),
    ('a dropped dim keeps its marker', D, '0, () -> {\n                    if (sSaved == 0) postClearMarker();',
     '0, () -> {'),
    ('a dropped dim stays in flight', D,
     '                    if (sSaved == 0) postClearMarker();\n                    endInFlight(gen);\n'
     '                    Ui.main().post(done);\n                });\n                if (!q) {',
     '                    if (sSaved == 0) postClearMarker();\n'
     '                    Ui.main().post(done);\n                });\n                if (!q) {'),
    ('no dream restore on a reconnect', D, 'Hal.run((g, g2) -> restoreCore(g, "reconnect"));', ''),
    ('the dream restore writes 176 with the lamp off', D, '        if (!lampOn) {\n            sRestoreDeferred = true;',
     '        if (false) {\n            sRestoreDeferred = true;'),
    ('no recover from the marker', D, '            if (saved == 0) return;\n            Hal.run((g, g2) -> {',
     '            if (true) return;\n            Hal.run((g, g2) -> {'),
    ('no write-ahead marker', D, '                commitMarker(cur, lvl);\n', ''),
    ('no restore at screen off', D, 'Hal.run((g, g2) -> restoreCore(g, "screen off"));', ''),
    ('no restore at lamp-on', D, 'Hal.runDelayed((g, g2) -> restoreCore(g, "lamp on"), 0, DreamLamp::onRestoreSkipped);',
     ''),
]

COPY = ['vendors/xgimi/hal/gmpf/src/org/lumen/projector/GmpfFeatureList.java', R, D, T, TEST]


def one(m):
    """'kill', 'ALIVE' or 'BAD' with the mutant's name."""
    name, f, old, new = m
    with tempfile.TemporaryDirectory(prefix='lamp_mut.') as t:
        for p in COPY:
            src, dst = os.path.join(G, p), os.path.join(t, p)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            if os.path.isdir(src):
                shutil.copytree(src, dst)
            else:
                shutil.copy(src, dst)
        target = os.path.join(t, f)
        with open(target, encoding='utf-8') as fh:
            text = fh.read()
        if text.count(old) != 1:
            return 'BAD  ', '%s: the text is in %s %d times' % (name, f, text.count(old))
        with open(target, 'w', encoding='utf-8') as fh:
            fh.write(text.replace(old, new))
        env = dict(os.environ, LAMP_FAIL_FAST='1', TMPDIR=t, LUMEN_GSI=t)
        r = subprocess.run(['sh', os.path.join(t, TEST, 'run.sh')], capture_output=True, text=True, env=env)
        if r.returncode == 3:
            return 'BROKEN', name + ' (does not compile)'
        return ('kill ' if r.returncode != 0 else 'ALIVE'), name


def main():
    k = sys.argv[sys.argv.index('-k') + 1] if '-k' in sys.argv else ''
    j = int(sys.argv[sys.argv.index('-j') + 1]) if '-j' in sys.argv else 4
    todo = [m for m in MUTANTS if k in m[0]]
    base = subprocess.run(['sh', os.path.join(HERE, 'run.sh')], capture_output=True, text=True)
    if base.returncode != 0:
        print(base.stdout + base.stderr)
        sys.exit('lamp mutants: the unchanged code is red, nothing to measure')
    killed = alive = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=j) as ex:
        for verdict, what in ex.map(one, todo):
            print(verdict + ' ' + what, flush=True)
            if verdict == 'kill ':
                killed += 1
            else:
                alive += 1
    print('lamp mutants: %d killed, %d alive, broken or bad (of %d)' % (killed, alive, len(todo)))
    sys.exit(1 if alive or not todo else 0)


if __name__ == '__main__':
    main()
