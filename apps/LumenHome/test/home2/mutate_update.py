#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of Home's update chip (UpdateOffer, the header of FocusMap, its wiring in HomeActivity and UpdateChip):
each must turn test/home2 red. Runs in a scratch copy (the app's src and test/home2, lumen-ui's sources),
the unmutated copy first.   python3 -B apps/LumenHome/test/home2/mutate_update.py [NAME...]"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.normpath(os.path.join(HERE, '..', '..'))
UI = os.path.normpath(os.path.join(APP, '..', 'core', 'lumen-ui', 'src', 'org', 'lumen', 'ui'))
H = 'src/org/lumen/home/'
UO = H + 'model/UpdateOffer.java'
FM = H + 'model/FocusMap.java'
HA = H + 'HomeActivity.java'
UC = H + 'ui/UpdateChip.java'

MUTANTS = [
    ('downloaded is no offer', UO, '            case "downloaded":\n', ''),
    ('paused is no offer', UO, '            case "paused":\n', ''),
    ('a running install shows nothing', UO, '            case "installing":\n', ''),
    ('ready says update', UO, 'return new UpdateOffer(RESTART, v);', 'return new UpdateOffer(OFFER, v);'),
    ('the hidden version shows again', UO, ' || v.equals(hidden)', ''),
    ('no version still shows', UO, 'if (state == null || v.isEmpty() || ', 'if (state == null || '),
    ('every state is an offer', UO, '            default:\n                return HIDDEN;', '            default:\n                return new UpdateOffer(OFFER, v);'),
    ('version is not trimmed', UO, 'String v = version == null ? "" : version.trim();', 'String v = version == null ? "" : version;'),
    ('same ignores the version', UO, 'o.kind == kind && o.version.equals(version)', 'o.kind == kind'),
    ('UP from the hero always reaches the header', FM, '            case UP:\n                if (!mHeader) return NONE;\n                zone = HEADER;',
     '            case UP:\n                zone = HEADER;'),
    ('UP from the first row never reaches the chip', FM, '                    if (!mHeader) return NONE;\n                    zone = HEADER;\n                    return MOVED;',
     '                    return NONE;'),
    ('BACK stays on the chip', FM, 'if (key != DOWN && key != BACK) return NONE;', 'if (key != DOWN) return NONE;'),
    ('the chip goes, the focus stays', FM, '        mHeader = shown;\n        if (zone == HEADER && !shown) leaveHeader();', '        mHeader = shown;'),
    ('a new layout keeps a gone chip', FM, '        if (zone == HEADER && !mHeader) leaveHeader();\n', ''),
    ('the chip focused on the Apps page', FM, 'return page == H_HOME && zone == HEADER;', 'return zone == HEADER;'),
    ('DOWN from the chip to the second hero button', FM, '            zone = HERO;\n            heroBtn = 0;\n        } else if (mRows.length > 0) {',
     '            zone = HERO;\n            heroBtn = 1;\n        } else if (mRows.length > 0) {'),
    ('the chip never painted', HA, 'mStatus.update().setFocusedState(mMap.headerFocused(), animate);', ';'),
    ('OK on the chip does nothing', HA, '        if (mMap.zone == FocusMap.HEADER) {\n            ProjectorBridge.openUpdater(this);',
     '        if (mMap.zone == FocusMap.HEADER) {\n            ;'),
    ('held OK on the chip opens no menu', HA, '        if (mMap.zone == FocusMap.HEADER && mOffer.shown()) {\n            updateMenu();',
     '        if (mMap.zone == FocusMap.HEADER && mOffer.shown()) {\n            ;'),
    ('Hide forgets the version', HA, 'mApp.prefs().putStr(Prefs.K_UPDATE_HIDDEN, o.version);', ';'),
    ('state read before the unlock', HA, '    private void refreshUpdate() {\n        if (!mApp.gate().unlocked()) return;\n',
     '    private void refreshUpdate() {\n'),
    ('state read on the main thread', HA, '        mApp.io().post(() -> {\n            String[] st = ProjectorBridge.updateState(c);',
     '        mMain.post(() -> {\n            String[] st = ProjectorBridge.updateState(c);'),
    ('the nudge is not followed', HA, 'registerReceiver(mUpdateRx, new IntentFilter(ProjectorBridge.ACTION_UPDATE_STATE), Context.RECEIVER_EXPORTED);',
     ';'),
    ('the receiver leaks', HA, '            if (mUpdateRx != null) unregisterReceiver(mUpdateRx);\n', ''),
    ('the chip takes the framework focus', UC, 'setFocusable(false)', 'setFocusable(true)'),
    ('the chip rings at rest', UC, 'FocusRing.alpha(mFocused, 1f)', 'FocusRing.alpha(true, 1f)'),
]


def tree(tmp):
    app = os.path.join(tmp, 'apps', 'LumenHome')
    shutil.copytree(os.path.join(APP, 'src'), os.path.join(app, 'src'))
    shutil.copytree(HERE, os.path.join(app, 'test', 'home2'), ignore=shutil.ignore_patterns('__pycache__'))
    shutil.copy(os.path.join(APP, 'AndroidManifest.xml'), app)   # BootGateTest reads the manifest
    # lumen-ui's sources: run.sh compiles Grid and FocusRing, HeroMotionTest reads the theme's tokens and curves
    shutil.copytree(os.path.join(UI, '..', '..', '..'), os.path.join(tmp, 'apps', 'core', 'lumen-ui', 'src'))
    return app


def run(app):
    r = subprocess.run(['sh', os.path.join(app, 'test', 'home2', 'run.sh')], capture_output=True, text=True)
    lines = [l for l in (r.stdout + r.stderr).strip().split('\n') if l.startswith('FAIL')] or ['']
    return r.returncode == 0, lines[0]


def main(names):
    tmp = tempfile.mkdtemp(prefix='home_update_mut.')
    try:
        app = tree(tmp)
        ok, last = run(app)
        if not ok:
            print('FAIL unmutated: ' + last)
            return 1
        alive, broken, killed = [], [], 0
        for name, rel, old, new in MUTANTS:
            if names and name not in names:
                continue
            p = os.path.join(app, rel)
            src = open(p, encoding='utf-8').read()
            if src.count(old) != 1:
                print('BROKEN %s: %s holds the text %d times' % (name, rel, src.count(old)))
                broken.append(name)
                continue
            try:
                open(p, 'w', encoding='utf-8').write(src.replace(old, new))
                ok, last = run(app)
            finally:
                open(p, 'w', encoding='utf-8').write(src)
            if ok:
                alive.append(name)
                print('ALIVE  ' + name)
            else:
                killed += 1
                print('KILLED %s (%s)' % (name, last[:100]))
            sys.stdout.flush()
        print('home update chip mutants killed=%d alive=%d broken=%d' % (killed, len(alive), len(broken)))
        return 1 if alive or broken else 0
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
