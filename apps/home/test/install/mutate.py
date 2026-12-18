#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of Lumen Home's side of the Lumen OS installer's lock (InstallGuard, its two calls in HomeActivity): each
must turn test/install red. python3 test/install/mutate.py"""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.normpath(os.path.join(HERE, '..', '..'))
ROOT = os.path.normpath(os.path.join(APP, '..', '..'))
H = 'src/org/lumen/home/'
IG = H + 'InstallGuard.java'
HA = H + 'HomeActivity.java'
INST = '../../apps/live-installer/'

MUTANTS = [
    ('Home blocked outside a trial', IG, 'return "1".equals(running) && WRITING.equals(state);', 'return WRITING.equals(state);'),
    ('Home blocked after the end', IG, 'return "1".equals(running) && WRITING.equals(state);',
     'return "1".equals(running) && (WRITING.equals(state) || "done".equals(state));'),
    ('wrong state property', IG, 'PROP_STATE = "sys.lumen.dsu.state";', 'PROP_STATE = "sys.lumen.dsu.pct";'),
    ('wrong trial property', IG, 'PROP_RUNNING = "ro.gsid.image_running";', 'PROP_RUNNING = "ro.boot.gsid";'),
    ('never active on the projector', IG, 'return writing(k -> SystemProperties.get(k, ""));', 'return false;'),
    ('no gap (a start per key event)', IG, 'return last < 0 || now - last >= BACK_GAP_MS;', 'return true;'),
    ('never hands back', IG, 'return last < 0 || now - last >= BACK_GAP_MS;', 'return last >= 0 && now - last >= BACK_GAP_MS;'),
    ('the gap is never noted', IG, '        sLastBack = now;\n', ''),
    ('wrong installer action', IG, 'ACTION_INSTALL = "org.lumen.dsuinstall.action.INSTALL";', 'ACTION_INSTALL = "org.lumen.dsuinstall.action.OFFER";'),
    ('any app may answer the intent', IG, 'return new Intent(ACTION_INSTALL).setPackage(INSTALLER).addFlags(', 'return new Intent(ACTION_INSTALL).addFlags('),
    ('no key gate', HA, '        if (InstallGuard.active()) {\n            InstallGuard.handBack(this);\n            return true;\n        }\n', ''),
    ('Home still takes the key', HA, '            InstallGuard.handBack(this);\n            return true;\n',
     '            InstallGuard.handBack(this);\n'),
    ('the gate after the plain screen (safe mode, stand-in HOME)', HA, '        if (InstallGuard.active()) {\n            InstallGuard.handBack(this);\n            return true;\n        }\n'
     '        if (plain()) return super.dispatchKeyEvent(e);\n',
     '        if (plain()) return super.dispatchKeyEvent(e);\n'
     '        if (InstallGuard.active()) {\n            InstallGuard.handBack(this);\n            return true;\n        }\n'),
    ('no hand-back when Home comes to the front', HA, '        if (InstallGuard.active()) InstallGuard.handBack(this);\n', ''),
    ('the installer changed its action', INST + 'AndroidManifest.xml', '<action android:name="org.lumen.dsuinstall.action.INSTALL" />',
     '<action android:name="org.lumen.dsuinstall.action.START" />'),
    ('the installer renamed its state property', INST + 'src/org/lumen/dsuinstall/InstallLock.java',
     'static final String STATE_PROP = "sys.lumen.dsu.state";', 'static final String STATE_PROP = "sys.lumen.dsu.phase";'),
]


def tree(tmp):
    root = os.path.join(tmp, 'r')
    app = os.path.join(root, 'apps', 'home')
    os.makedirs(os.path.join(app, H))
    for f in ('InstallGuard.java', 'HomeActivity.java'):
        shutil.copy(os.path.join(APP, H, f), os.path.join(app, H))
    shutil.copytree(os.path.join(APP, 'test', 'install'), os.path.join(app, 'test', 'install'))
    os.makedirs(os.path.join(root, 'apps', 'sdk'))
    os.symlink(os.path.join(ROOT, 'apps', 'sdk', 'framework-full-headers.jar'), os.path.join(root, 'apps', 'sdk', 'framework-full-headers.jar'))
    inst = os.path.join(ROOT, 'apps', 'live-installer')
    if os.path.isdir(inst):
        d = os.path.join(root, 'apps', 'live-installer')
        os.makedirs(os.path.join(d, 'src', 'org', 'lumen', 'dsuinstall'))
        shutil.copy(os.path.join(inst, 'AndroidManifest.xml'), d)
        shutil.copy(os.path.join(inst, 'src', 'org', 'lumen', 'dsuinstall', 'InstallLock.java'), os.path.join(d, 'src', 'org', 'lumen', 'dsuinstall'))
    return app


def run(app):
    r = subprocess.run(['sh', os.path.join(app, 'test/install/run.sh')], capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def main():
    tmp = tempfile.mkdtemp(prefix='home_inst_mut_')
    try:
        rc, out = run(tree(tmp))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    if rc != 0:
        print('BASELINE RED: ' + out[-800:])
        sys.exit(1)
    killed, survived = 0, []
    for name, rel, old, new in MUTANTS:
        tmp = tempfile.mkdtemp(prefix='home_inst_mut_')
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
            open(target, 'w', encoding='utf-8').write(text.replace(old, new))
            rc, out = run(app)
            if rc != 0:
                killed += 1
                print('killed   %s' % name)
            else:
                survived.append(name)
                print('SURVIVED %s' % name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print('home install guard mutants: %d of %d killed' % (killed, len(MUTANTS)))
    sys.exit(0 if not survived else 1)


if __name__ == '__main__':
    main()
