#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the projector side of the Lumen OS installer's lock (sys/InstallGuard, its gate in KeyReceiver, the HB
recipe): each must turn test/install red. python3 test/install/mutate.py"""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.normpath(os.path.join(HERE, '..', '..'))
ROOT = os.path.normpath(os.path.join(APP, '..', '..', '..'))
PJ = 'src/org/lumen/projector/'
IG = PJ + 'sys/InstallGuard.java'
KR = PJ + 'KeyReceiver.java'
HB = '../../../vendors/xgimi/lines/hb/app/LumenProjector.layers'
LOCK = '../../../apps/live-installer/src/org/lumen/dsuinstall/InstallLock.java'
FAM = '../../../vendors/xgimi/hal/%s/src/org/lumen/projector/Family.java'

GATE = ('        if (Family.installing()) {\n'
        '            if (!Family.eyeKey(ev) && firstDown) Log.i(TAG, "installing Lumen OS: key " + code + " ignored");\n'
        '            return;\n'
        '        }\n')
POWER = '        if (Family.powerKey(ctx, intent, ev)) return;\n'
MOTOR = '        if (firstDown && code != Z9xKeys.FOCUS_STEP_LEFT && code != Z9xKeys.FOCUS_STEP_RIGHT) {\n'

MUTANTS = [
    ('keys ignored outside a trial', IG, 'return "1".equals(running) && WRITING.equals(state);', 'return WRITING.equals(state);'),
    ('keys ignored after the end', IG, 'return "1".equals(running) && WRITING.equals(state);',
     'return "1".equals(running) && (WRITING.equals(state) || "done".equals(state));'),
    ('keys ignored in any state', IG, 'return "1".equals(running) && WRITING.equals(state);', 'return "1".equals(running) && state != null;'),
    ('wrong state property', IG, 'PROP_STATE = "sys.lumen.dsu.state";', 'PROP_STATE = "sys.lumen.dsu.step";'),
    ('wrong trial property', IG, 'PROP_RUNNING = "ro.gsid.image_running";', 'PROP_RUNNING = "ro.gsid.image_installed";'),
    ('never active on the projector', IG, 'return writing(k -> SystemProperties.get(k, ""));', 'return false;'),
    ('no gate in KeyReceiver', KR, GATE, ''),
    ('the gate falls through', KR, GATE, GATE.replace('            return;\n', '')),
    ('the eye-protection mask cannot take the picture back', KR, 'if (!Family.eyeKey(ev) && firstDown) Log.i(',
     'if (firstDown) Log.i('),
    ('the gate after the power key (sleep, power menu while it writes)', KR, GATE, lambda t: t.replace(GATE, '').replace(POWER, POWER + GATE)),
    ('the gate before the motor stop (a moving lens would not stop)', KR, GATE,
     lambda t: t.replace(GATE, '').replace(MOTOR, GATE + MOTOR)),
    ('the HB family\'s eye key is not the mask\'s', FAM % 'hidl-gmpf', 'return org.lumen.projector.eye.EyeGuard.onGlobalKey(ev);',
     'return false;'),
    ('the X50 family\'s eye key is not the mask\'s', FAM % 'aidl-gmpf', 'return org.lumen.projector.eye.EyeGuard.onGlobalKey(ev);',
     'return false;'),
    ('the Focus key opens nothing on the HB family', FAM % 'hidl-gmpf', '        ManualFocusWindow.open(ctx);\n', ''),
    ('the installer renamed its writing state', LOCK, 'static final String WRITING = "installing";', 'static final String WRITING = "writing";'),
    ('HB gets the install host test', HB, 'patch     vendors/xgimi/lines/hb/app/LumenProjector.manifest.diff\n', 'feature   install-test\npatch     vendors/xgimi/lines/hb/app/LumenProjector.manifest.diff\n'),
]


def tree(tmp):
    root = os.path.join(tmp, 'r')
    app = os.path.join(root, 'apps', 'LumenProjector', 'core')
    shutil.copytree(os.path.join(APP, 'src'), os.path.join(app, 'src'))
    shutil.copytree(os.path.join(APP, 'test', 'install'), os.path.join(app, 'test', 'install'))
    shutil.copy(os.path.join(ROOT, 'apps', 'LumenProjector', 'core.features'), os.path.join(root, 'apps', 'LumenProjector'))
    for fam in ('hidl-gmpf', 'aidl-gmpf'):                 # their installing() is the gate KeyReceiver asks
        d = os.path.join(root, 'vendors', 'xgimi', 'hal', fam, 'src', 'org', 'lumen', 'projector')
        os.makedirs(d)
        shutil.copy(os.path.join(ROOT, 'vendors', 'xgimi', 'hal', fam, 'src', 'org', 'lumen', 'projector', 'Family.java'), d)
    os.makedirs(os.path.join(root, 'apps', 'sdk'))
    os.symlink(os.path.join(ROOT, 'apps', 'sdk', 'framework-full-headers.jar'), os.path.join(root, 'apps', 'sdk', 'framework-full-headers.jar'))
    hb = os.path.join(root, 'vendors/xgimi/lines/hb/app')   # the line recipe of the HB image
    os.makedirs(hb)
    shutil.copy(os.path.join(ROOT, 'vendors/xgimi/lines/hb/app/LumenProjector.layers'), hb)
    lock = os.path.join(ROOT, 'apps', 'live-installer', 'src', 'org', 'lumen', 'dsuinstall', 'InstallLock.java')
    if os.path.isfile(lock):
        d = os.path.join(root, 'apps', 'live-installer', 'src', 'org', 'lumen', 'dsuinstall')
        os.makedirs(d)
        shutil.copy(lock, d)
    return app


def run(app):
    r = subprocess.run(['sh', os.path.join(app, 'test/install/run.sh')], capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def main():
    tmp = tempfile.mkdtemp(prefix='inst_mut_')
    try:
        rc, out = run(tree(tmp))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    if rc != 0:
        print('BASELINE RED: ' + out[-800:])
        sys.exit(1)
    killed, survived = 0, []
    for name, rel, old, new in MUTANTS:
        tmp = tempfile.mkdtemp(prefix='inst_mut_')
        try:
            app = tree(tmp)
            target = os.path.normpath(os.path.join(app, rel))
            if not os.path.isfile(target):
                print('skip     %s (no %s in this tree)' % (name, rel))
                continue
            text = open(target, encoding='utf-8').read()
            if text.count(old) != 1:
                print('BROKEN %s: anchor found %d times' % (name, text.count(old)))
                survived.append(name)
                continue
            open(target, 'w', encoding='utf-8').write(new(text) if callable(new) else text.replace(old, new))
            rc, out = run(app)
            if rc != 0:
                killed += 1
                print('killed   %s' % name)
            else:
                survived.append(name)
                print('SURVIVED %s' % name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print('install guard mutants: %d of %d killed' % (killed, len(MUTANTS)))
    sys.exit(0 if not survived else 1)


if __name__ == '__main__':
    main()
