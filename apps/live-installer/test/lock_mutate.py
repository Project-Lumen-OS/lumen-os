#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the lock of the final install (InstallLock, InstallActivity, WriteActivity, the manifest, RootMain's
heartbeat, the root wrapper's wake lock and end state): each must turn its suite red (test/lock_tests.sh for the app,
test/wrapper_tests.sh for image/lumen_dsu_install.sh). python3 apps/live-installer/test/lock_mutate.py"""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.normpath(os.path.join(HERE, '..'))
ROOT = os.path.normpath(os.path.join(APP, '..', '..'))
S = 'src/org/lumen/dsuinstall/'
L, IA, WA, RM, MF, SH = S + 'InstallLock.java', S + 'InstallActivity.java', S + 'WriteActivity.java', S + 'RootMain.java', \
    'AndroidManifest.xml', 'image/lumen_dsu_install.sh'
LOCK, WRAP = 'lock_tests.sh', 'wrapper_tests.sh'

MUTANTS = [
    # ---- the rule other apps share
    ('writing without the trial', L, 'return "1".equals(imageRunning) && WRITING.equals(state);', 'return WRITING.equals(state);', LOCK),
    ('the end counts as writing', L, 'return "1".equals(imageRunning) && WRITING.equals(state);',
     'return "1".equals(imageRunning) && (WRITING.equals(state) || DONE.equals(state));', LOCK),
    # ---- the key rule
    ('success screen not locked', L, 'return SCREEN_PROGRESS.equals(screen) || SCREEN_DONE.equals(screen);',
     'return SCREEN_PROGRESS.equals(screen);', LOCK),
    ('error screen locked', L, 'return SCREEN_PROGRESS.equals(screen) || SCREEN_DONE.equals(screen);',
     'return SCREEN_PROGRESS.equals(screen) || SCREEN_DONE.equals(screen) || "failed".equals(screen);', LOCK),
    ('volume eaten', L, '        if (volume(keyCode)) return false;\n', '', LOCK),
    ('Back passes on the success screen', L, 'return !(SCREEN_DONE.equals(screen) && navOrOk(keyCode));',
     'return !(SCREEN_DONE.equals(screen) && (navOrOk(keyCode) || keyCode == 4));', LOCK),
    ('Restart unreachable (OK eaten on the success screen)', L, '                || k == KEYCODE_DPAD_CENTER || k == KEYCODE_ENTER',
     '                || k == KEYCODE_ENTER', LOCK),
    ('wrong mute key code', L, 'KEYCODE_VOLUME_MUTE = 164;', 'KEYCODE_VOLUME_MUTE = 165;', LOCK),
    ('every key passes the progress screen', L, '        if (!lockedScreen(screen)) return false;\n', '        if (lockedScreen(screen)) return false;\n', LOCK),
    # ---- the heartbeat watch and the heartbeat
    ('never stale', L, 'return nowMs - since >= STALE_MS;', 'return false;', LOCK),
    ('a new beat does not restart the clock', L, 'if (since < 0 || !b.equals(last)) {', 'if (since < 0) {', LOCK),
    ('stale after a few slow beats', L, 'static final long STALE_MS = 30_000;', 'static final long STALE_MS = 3_000;', LOCK),
    ('heartbeat keeps RootMain alive', L, '        t.setDaemon(true);\n', '', LOCK),
    ('heartbeat dies on a failing setprop', L,
     '                try {\n                    sink.accept(Long.toString(System.nanoTime() / 1_000_000L));\n'
     '                } catch (RuntimeException ignored) {\n                    // the next beat tries again\n                }\n',
     '                sink.accept(Long.toString(System.nanoTime() / 1_000_000L));\n', LOCK),
    ('the same beat value every time', L, 'sink.accept(Long.toString(System.nanoTime() / 1_000_000L));', 'sink.accept("1");', LOCK),
    # ---- the system lock
    ('no lock task mode', MF, 'android:lockTaskMode="always"', 'android:lockTaskMode="normal"', LOCK),
    ('locked screen in the installer\'s task', MF, '            android:taskAffinity="org.lumen.dsuinstall.write"\n', '', LOCK),
    ('the intro locked too', MF, '            android:name=".InstallActivity"\n', '            android:name=".InstallActivity"\n            android:lockTaskMode="always"\n', LOCK),
    # ---- InstallActivity / WriteActivity
    ('install shown on the unlocked screen', IA, 'SystemProperties.set(P + "request", "install");\n        toWriteScreen();',
     'SystemProperties.set(P + "request", "install");\n        showProgress();', LOCK),
    ('a running install reopens unlocked', IA, 'else if (InstallLock.WRITING.equals(st) || InstallLock.DONE.equals(st)) toWriteScreen();',
     'else if (InstallLock.WRITING.equals(st)) showProgress();', LOCK),
    ('no key rule', IA, '        if (InstallLock.eats(screen, e.getKeyCode())) {', '        if (false) {', LOCK),
    ('Back without a key closes it', IA, '        if (InstallLock.lockedScreen(screen)) return;   // also a Back that does not come from a key\n', '', LOCK),
    ('the error screen keeps the lock', IA, '        unlock();\n        reset("failed");', '        reset("failed");', LOCK),
    ('no stopLockTask', IA, '            stopLockTask();\n', '', LOCK),
    ('a silent root side is never noticed', IA, '            if (watch.stale(', '            if (false && watch.stale(', LOCK),
    ('a silent root side keeps the writing state', IA, '                SystemProperties.set(InstallLock.STATE_PROP, "failed");\n', '', LOCK),
    ('the success screen unlocks', IA, '        reset(InstallLock.SCREEN_DONE);', '        unlock();\n        reset(InstallLock.SCREEN_DONE);', LOCK),
    ('the screen may go dark', IA, '        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);\n', '', LOCK),
    ('locked screen without an install', WA, '            unlock();\n            finish();', '            showIntro();', LOCK),
    # ---- RootMain's heartbeat
    ('no heartbeat', RM, 'if ("install".equals(cmd) || "dry".equals(cmd)) InstallLock.beat(v -> d.setProp(InstallLock.BEAT_PROP, v), InstallLock.BEAT_MS);',
     '// no heartbeat', LOCK),
    ('no heartbeat in a dry run', RM, 'if ("install".equals(cmd) || "dry".equals(cmd)) InstallLock.beat(',
     'if ("install".equals(cmd)) InstallLock.beat(', LOCK),
    # ---- the root wrapper
    ('no wake lock', SH, 'case "$MODE" in install|dry) echo lumen_dsu 2>/dev/null > "$R/sys/power/wake_lock" ;; esac\n', '', WRAP),
    ('wake lock never released', SH, '    echo lumen_dsu 2>/dev/null > "$R/sys/power/wake_unlock"\n', '', WRAP),
    ('a crash leaves the writing state', SH, '      setprop sys.lumen.dsu.state failed\n', '', WRAP),
    ('RootMain\'s own end overwritten', SH, '    if [ "$(getprop sys.lumen.dsu.state)" = installing ]; then', '    if true; then', WRAP),
    ('exec again (no end state after a crash)', SH, 'CLASSPATH=$APK "$R/system/bin/app_process"', 'CLASSPATH=$APK exec "$R/system/bin/app_process"', WRAP),
    ('a crashed check waits for ever', SH, '      setprop sys.lumen.dsu.state blocked\n', '', WRAP),
    ('wake lock for a check', SH, 'case "$MODE" in install|dry) echo lumen_dsu', 'case "$MODE" in install|dry|check) echo lumen_dsu', WRAP),
]


def tree(tmp):
    root = os.path.join(tmp, 'r')
    app = os.path.join(root, 'apps', 'live-installer')
    for d in ('src', 'test', 'image'):
        shutil.copytree(os.path.join(APP, d), os.path.join(app, d))
    shutil.copy(os.path.join(APP, 'AndroidManifest.xml'), app)
    stubs = os.path.join(root, 'release', 'ota', 'test')
    os.makedirs(stubs)
    os.symlink(os.path.join(ROOT, 'release', 'ota', 'test', 'stubs'), os.path.join(stubs, 'stubs'))
    return app


def run(app, suite):
    r = subprocess.run(['sh', os.path.join(app, 'test', suite)], capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def main():
    tmp = tempfile.mkdtemp(prefix='dsu_lock_mut_')
    try:
        app = tree(tmp)
        for suite in (LOCK, WRAP):
            rc, out = run(app, suite)
            if rc != 0:
                print('BASELINE RED (%s): %s' % (suite, out[-800:]))
                sys.exit(1)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    killed, survived = 0, []
    for name, rel, old, new, suite in MUTANTS:
        tmp = tempfile.mkdtemp(prefix='dsu_lock_mut_')
        try:
            app = tree(tmp)
            target = os.path.join(app, rel)
            text = open(target, encoding='utf-8').read()
            if text.count(old) != 1:
                print('BROKEN %s: anchor found %d times' % (name, text.count(old)))
                survived.append(name)
                continue
            open(target, 'w', encoding='utf-8').write(text.replace(old, new))
            rc, out = run(app, suite)
            if rc != 0:
                killed += 1
                print('killed   %s' % name)
            else:
                survived.append(name)
                print('SURVIVED %s' % name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print('lock mutants: %d of %d killed' % (killed, len(MUTANTS)))
    sys.exit(0 if not survived else 1)


if __name__ == '__main__':
    main()
