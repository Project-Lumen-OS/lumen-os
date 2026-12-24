#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Targeted mutants of the boot window (BootWindow) and its wiring in HdmiWatcher: each one change must turn
test/run.sh red.
  python3 apps/tvinput/test/mutate.py [-k substring]
Every mutant runs on a scratch copy of the files run.sh reads (the repo itself is never written)."""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.normpath(os.path.join(HERE, '..', '..', '..'))
B = 'apps/tvinput/src/org/lumen/tvinput/BootWindow.java'
W = 'apps/tvinput/src/org/lumen/tvinput/HdmiWatcher.java'
R = 'apps/tvinput/src/org/lumen/tvinput/Route.java'
H = 'apps/tvinput/src/org/lumen/tvinput/CecHelper.java'
S = 'apps/tvinput/src/org/lumen/tvinput/HdmiSession.java'
F = 'apps/tvinput/src/org/lumen/tvinput/HdmiFocus.java'
P = 'apps/tvinput/src/org/lumen/tvinput/PassthroughActivity.java'
PS = 'apps/tvinput/src/org/lumen/tvinput/PlugSwitch.java'
PT = 'apps/tvinput/src/org/lumen/tvinput/PlugTip.java'
PW = 'apps/tvinput/src/org/lumen/tvinput/PlugTipWindow.java'
BK = 'apps/tvinput/src/org/lumen/tvinput/BackKey.java'
PR = 'apps/tvinput/src/org/lumen/tvinput/Prefs.java'
SP = 'apps/tvinput/src/org/lumen/tvinput/HdmiStateProvider.java'
HP = 'apps/core/lumen-hdmiports/src/org/lumen/hdmiports/HdmiPorts.java'
HG = 'apps/core/lumen-menu/src/org/lumen/projector/panel/HdmiPage.java'
PRU = 'apps/tvinput/src/org/lumen/tvinput/PortRule.java'
PSt = 'apps/tvinput/src/org/lumen/tvinput/PortState.java'

BS = 'apps/tvinput/src/org/lumen/tvinput/BootSource.java'
LEGACY = 'apps/LumenProjector/core/src/org/lumen/projector/power/StandbyStateProvider.java'
ROWS = 'apps/LumenProjector/core/src/org/lumen/projector/panel/SettingsRows.java'

MUTANTS = [
    ('boot source: forget the legacy store', BS, 'old = HdmiInputs.projectorLegacyBootSource(c);', 'old = null;'),
    ('boot source: old port always overwrites the HDMI choice', BS, 'v == HOME && (old == 1 || old == 2)', '(old == 1 || old == 2)'),
    ('boot source: import on every read', BS, 'if (!p.getBoolean(PROJECTOR_IMPORTED, false)) old =', 'if (true) old ='),
    ('boot source: the migration overrides a concurrent menu write', BS,
     'if (old != null && !p.getBoolean(PROJECTOR_IMPORTED, false))', 'if (old != null)'),
    ('boot source: a menu choice does not prevent import', BS,
     'Math.max(HOME, value)).putBoolean(PROJECTOR_IMPORTED, true).apply();', 'Math.max(HOME, value)).apply();'),
    ('boot source: legacy method name differs between apps', LEGACY,
     'METHOD_LEGACY_BOOT_SOURCE = "legacy_boot_source"', 'METHOD_LEGACY_BOOT_SOURCE = "boot_source_old"'),
    ('back: the option is ignored (Back always leaves)', BK, 'return seen && !canceled && backLeaves;', 'return seen && !canceled;'),
    ('back: a lone UP leaves again', BK, 'boolean seen = downTime >= 0 && eventDownTime == downTime;', 'boolean seen = true;'),
    ('back: a cancelled UP leaves', BK, 'return seen && !canceled && backLeaves;', 'return seen && backLeaves;'),
    ('back: a repeat starts a new press', BK, '        if (repeatCount == 0) downTime = eventDownTime;', '        if (repeatCount > 0) downTime = eventDownTime;'),
    ('back: the press is kept after its UP', BK, '        if (seen) downTime = -1;\n', ''),
    ('back: off by default', PR, '            case BACK_LEAVES:\n', ''),
    ('back: the viewer leaves at once again', P, '                    back(event);\n                    return true;',
     '                    if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) finish();\n                    return true;'),
    ('back: a Back the source did not take leaves at once', P, '                    if (k.getAction() == KeyEvent.ACTION_UP) back(k);',
     '                    if (k.getAction() == KeyEvent.ACTION_UP && !k.isCanceled()) finish();'),
    ('back: the viewer reads the CEC option instead', P, 'Prefs.get(this, Prefs.BACK_LEAVES)', 'Prefs.get(this, Prefs.CEC_CONTROL)'),
    ('back: the DOWN to the source is not noted', P, '                            mBack.down(event.getDownTime(), event.getRepeatCount());\n', ''),
    ('back: the HDMI app does not serve the option', SP, 'Prefs.RETURN_HOME, Prefs.BACK_LEAVES};', 'Prefs.RETURN_HOME};'),
    ('back: the menu key differs from the HDMI app', HP, 'BACK_LEAVES = "back_leaves_input"', 'BACK_LEAVES = "back_leaves"'),
    ('back: the menu writes another option', HG, 'HdmiPorts.setPref(app, HdmiPorts.BACK_LEAVES, on)', 'HdmiPorts.setPref(app, HdmiPorts.RETURN_HOME, on)'),
    ('back: the menu shows it off when unknown', HG, 'prefs.getBoolean(HdmiPorts.BACK_LEAVES, true)', 'prefs.getBoolean(HdmiPorts.BACK_LEAVES)'),
    ('tip: a 2 s tip', PT, 'SWITCH_MS = 3000;', 'SWITCH_MS = 2000;'),
    ('tip: the cancel card stays 5 s', PT, 'CANCELLED_MS = 3000;', 'CANCELLED_MS = 5000;'),
    ('tip: switch without the time', PT, '        out.tip(name);\n        out.post(SWITCH_MS);', '        out.tip(name);\n        out.switchTo(inputId);\n        out.post(SWITCH_MS);'),
    ('tip: the switch at the end is lost', PT, '            out.switchTo(id);\n', ''),
    ('tip: Back DOWN cancels', PT, '        if (down) {\n            if (repeat == 0) backDown = true;\n            return true;\n        }', '        if (down) {\n            cancel("Back");\n            return true;\n        }'),
    ('tip: a lone Back UP cancels', PT, '        if (!backDown) {\n            out.log("Back up without its down: ignored");\n            return true;\n        }\n', ''),
    ('tip: Back is not consumed', PT, '        backDown = false;\n        cancel("Back");\n        return true;', '        backDown = false;\n        cancel("Back");\n        return false;'),
    ('tip: every key consumed', PT, '        if (keyCode != KEYCODE_BACK) return false;', '        if (keyCode != KEYCODE_BACK) return phase == Phase.TIP;'),
    ('tip: OK cancels too', PT, '        if (keyCode != KEYCODE_BACK) return false;', '        if (keyCode != KEYCODE_BACK && keyCode != 23) return false;'),
    ('tip: any close-dialogs reason cancels', PT, '        if (!REASON_HOME.equals(reason) && !REASON_RECENTS.equals(reason)) return;\n', ''),
    ('tip: recent apps does not cancel', PT, '        if (!REASON_HOME.equals(reason) && !REASON_RECENTS.equals(reason)) return;', '        if (!REASON_HOME.equals(reason)) return;'),
    ('tip: signal out ignored', PT, '        cancel("signal out of " + inputId);', '        out.log(inputId);'),
    ('tip: a cancel card shows twice', PT, '        } else if (phase == Phase.CANCELLED) {\n            close();\n        }\n    }\n\n    private void close()', '        }\n    }\n\n    private void close()'),
    ('tip: cancel keeps the switch timer', PT, '        if (phase == Phase.TIP) {\n            out.unpost();\n            phase = Phase.CANCELLED;', '        if (phase == Phase.TIP) {\n            phase = Phase.CANCELLED;'),
    ('tip: dismiss keeps the tip', PT, '        out.log("dismissed: " + why);\n        close();', '        out.log("dismissed: " + why);'),
    ('tip: a newer plug keeps the old time', PT, '    void show(String inputId, String name) {\n        out.unpost();', '    void show(String inputId, String name) {\n        if (phase == Phase.TIP) { input = inputId; out.tip(name); return; }\n        out.unpost();'),
    ('tip: the watcher opens at once again', W, '            PlugTipWindow.get(mContext).show(inputId, id -> tryOpen(id, REASON_PLUG_TIP));\n            return;', '            HdmiInputs.openViewer(mContext, inputId, reason);\n            return;'),
    ('tip: signal out not wired', W, 'if (prev != null && prev == TvInputManager.INPUT_STATE_CONNECTED) tip().onSignalOut(inputId);', ''),
    ('tip: screen off keeps the tip', W, '        tip().dismiss(why);\n', ''),
    ('tip: the window keeps the keys on the cancel card', PW, 'mLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;', 'mLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;'),
    ('plug: switches over another HDMI input on screen', PS, '        if (showing.equals(inputId)) return "already showing " + inputId;\n        return "an HDMI', '        if (showing.equals(inputId)) return "already showing " + inputId;\n        if (true) return null;\n        return "an HDMI'),
    ('plug: never switches', PS, '        if (showing == null) return null;', '        if (showing == null) return "never";'),
    ('plug: the watcher does not ask PlugSwitch', W, '            String no = PlugSwitch.skipReason(inputId, showing);', '            String no = null;'),
    ('focus: transient gain instead of the stock GAIN', F, 'GAIN = 1, USAGE_MEDIA = 1, CONTENT_MOVIE = 3;', 'GAIN = 2, USAGE_MEDIA = 1, CONTENT_MOVIE = 3;'),
    ('focus: content music instead of movie', F, 'GAIN = 1, USAGE_MEDIA = 1, CONTENT_MOVIE = 3;', 'GAIN = 1, USAGE_MEDIA = 1, CONTENT_MOVIE = 2;'),
    ('focus: resume asks only once', F, '        held = true;\n        return REQUEST;', '        if (held) return NONE;\n        held = true;\n        return REQUEST;'),
    ('focus: stop never abandons', F, '        held = false;\n        return ABANDON;', '        held = false;\n        return NONE;'),
    ('focus: stop abandons without a request', F, '        if (!held) return NONE;\n', ''),
    ('focus: the viewer never asks', P, 'Safe.run(TAG, "onResume", () -> focus(mFocus.onResume()));', 'Safe.run(TAG, "onResume", () -> { });'),
    ('focus: the viewer never gives it back', P, 'Safe.run(TAG, "onStop", () -> focus(mFocus.onStop()));', 'Safe.run(TAG, "onStop", () -> { });'),
    ('focus: abandon becomes a second request', P, ': am.abandonAudioFocusRequest(mFocusRequest);', ': am.requestAudioFocus(mFocusRequest);'),
    ('route: deviceSelect for every child input again (LR-UGGP7P two Set Stream Path)', R,
     'if (deviceId < 0 || on && direct) return PORT;', 'if (deviceId < 0) return PORT;'),
    ('route: portSelect for a box in standby', R, 'if (deviceId < 0 || on && direct) return PORT;', 'if (deviceId < 0 || direct) return PORT;'),
    ('route: portSelect for a box behind a switch', R, 'if (deviceId < 0 || on && direct) return PORT;', 'if (deviceId < 0 || on) return PORT;'),
    ('route: deviceSelect for a port input', R, 'if (deviceId < 0 || on && direct) return PORT;', 'if (on && direct) return PORT;'),
    ('route: power read as standby', H, 'boolean on = d != null && d.getDevicePowerStatus() == HdmiControlManager.POWER_STATUS_ON;',
     'boolean on = d != null && d.getDevicePowerStatus() == HdmiControlManager.POWER_STATUS_STANDBY;'),
    ('session: deviceSelect wired back', S, 'post("route", () -> CecHelper.route(c, dev, port));',
     'post("deviceSelect", () -> CecHelper.deviceSelect(c, dev, port));'),
    # the one HDMI port state and name (PortRule, PortState, the ARC device event)
    ('port: a soundbar no longer counts (X50 / HB eARC port without +5V)', PRU,
     '        if (audio) return standby(audioPower) ? ASLEEP : ON;\n', ''),
    ('port: a soundbar in standby counts as on', PRU, 'if (audio) return standby(audioPower) ? ASLEEP : ON;',
     'if (audio) return ON;'),
    ('port: the soundbar decides before +5V', PRU, '        if (fiveVolt) return noSignal ? NO_SIGNAL : ON;\n        if (source) return NO_SIGNAL;\n        if (audio) return standby(audioPower) ? ASLEEP : ON;',
     '        if (audio) return standby(audioPower) ? ASLEEP : ON;\n        if (fiveVolt) return noSignal ? NO_SIGNAL : ON;\n        if (source) return NO_SIGNAL;'),
    ('port: a picture without +5V is not connected', PRU, '        if (picture) return ON;\n', ''),
    ('port: +5V alone is not connected', PRU, 'if (fiveVolt) return noSignal ? NO_SIGNAL : ON;', 'if (fiveVolt && source) return noSignal ? NO_SIGNAL : ON;'),
    ('port: the soundbar is never named', PRU, 'return blank(audioName) ? null : audioName.trim();', 'return null;'),
    ('port: the AVR names a source without a name', PRU, 'if (source) return blank(sourceName) ? null : sourceName;',
     'if (source && !blank(sourceName)) return sourceName;'),
    ('port: the user label loses to the device', PRU, '        if (!blank(custom)) return custom;\n', ''),
    ('port: unknown counts as connected', PRU, 'return state == ON || state == ASLEEP || state == NO_SIGNAL;',
     'return state != DISCONNECTED;'),
    ('port: PortState drops the audio system', PSt, '            s.audio = CecHelper.audioFor(c, s.port);\n', ''),
    ('port: PortState hands no audio power', PSt, 's.audio != null, s.audioPower(), s.picture,', 's.audio != null, s.power(), s.picture,'),
    ('port: no title from the soundbar in PortState', PSt, 'Brands.realName(s.device), Brands.realName(s.audio));',
     'Brands.realName(s.device), null);'),
    ('port: the ARC device event is not wired', W, '            if (am != null) am.registerAudioDeviceCallback(mArcCallback, mHandler);\n', ''),
    ('port: the ARC device event recomputes nothing', W, '                PortState.changed(mContext, "arc device " + what);\n', ''),
    ('port: any audio device recomputes (not only ARC / eARC)', W,
     'if (type == AudioDeviceInfo.TYPE_HDMI_ARC || type == AudioDeviceInfo.TYPE_HDMI_EARC) {', 'if (type != 0) {'),
    ('port: audioFor takes any device on the port', H,
     'return onPort(list, portId, d -> d.getDeviceType() == HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM);',
     'return onPort(list, portId, d -> true);'),
    # name, file, old (once in the file), new
    ('the settle window holds the power-on source', B, 'return !powerOnSource && now - startedAt < SETTLE_MS;',
     'return now - startedAt < SETTLE_MS;'),
    ('no settle window for plugs', B, 'return !powerOnSource && now - startedAt < SETTLE_MS;', 'return false;'),
    ('a 20 s settle window', B, 'SETTLE_MS = 30_000;', 'SETTLE_MS = 20_000;'),
    ('opens before the port input exists', B, 'if (decided || !portListed) return false;', 'if (decided) return false;'),
    ('opens again at every input', B, '        decided = true;\n', ''),
    ('the first ask without the input uses up the open', B,
     '        if (decided || !portListed) return false;\n        decided = true;\n',
     '        if (decided) return false;\n        decided = true;\n        if (!portListed) return false;\n'),
    ('a late port input still opens', B, 'return now - startedAt <= OPEN_BY_MS;', 'return true;'),
    ('the last moment no longer opens', B, 'return now - startedAt <= OPEN_BY_MS;', 'return now - startedAt < OPEN_BY_MS;'),
    ('the fixed wait of 32 s is back', B, 'if (decided || !portListed) return false;',
     'if (decided || !portListed || now - startedAt < OPEN_BY_MS) return false;'),
    ('a fixed wait of 3 s', B, 'if (decided || !portListed) return false;',
     'if (decided || !portListed || now - startedAt < 3_000) return false;'),
    ('the watcher does not ask at an input added', W, '                bootEvent("input added");\n', ''),
    ('the watcher does not ask at its start', W, '        bootEvent("start");\n', ''),
    ('the power-on source is held by the settle window in tryOpen', W,
     'commonSkipReason(isPlug(reason), REASON_BOOT.equals(reason))',
     'commonSkipReason(isPlug(reason), false)'),
    ('a plug passes as the power-on source', W, 'String skip = commonSkipReason(true, false);',
     'String skip = commonSkipReason(true, true);'),
    ('the watcher keeps a timer again', W, '        bootEvent("start");\n',
     '        bootEvent("start");\n        mHandler.postDelayed(Safe.wrap(TAG, "bootCheck", () -> bootEvent("timer")), BootWindow.OPEN_BY_MS);\n'),
    ('the settle window rule bypassed in the watcher', W, 'if (mBootWindow.blocks(now, powerOnSource)) return',
     'if (false) return'),
]


def main():
    k = sys.argv[sys.argv.index('-k') + 1] if '-k' in sys.argv else None
    with open(os.path.join(HERE, 'wiring.tsv'), encoding='utf-8') as f:      # the files whose lines run.sh asks for
        wired = {line.split('\t')[0] for line in f if line.strip() and not line.startswith('#')}
    files = {m[1] for m in MUTANTS} | {'apps/tvinput/test', 'apps/tvinput/src', ROWS} | wired
    files = sorted(f for f in files if not f.startswith(('apps/tvinput/test/', 'apps/tvinput/src/')))
    alive = []
    n = 0
    for name, f, old, new in [('no mutant', ROWS, '', '')] + MUTANTS:
        if old and k and k not in name:
            continue
        n += bool(old)
        with tempfile.TemporaryDirectory() as t:
            for p in files:
                src, dst = os.path.join(G, p), os.path.join(t, p)
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                (shutil.copytree if os.path.isdir(src) else shutil.copy)(src, dst)
            p = os.path.join(t, f)
            s = open(p, encoding='utf-8').read()
            if old and s.count(old) != 1:
                print('BAD  %s: the text is %d times in %s' % (name, s.count(old), f))
                alive.append(name)
                continue
            open(p, 'w', encoding='utf-8').write(s.replace(old, new))
            r = subprocess.run(['sh', os.path.join(t, 'apps/tvinput/test/run.sh')], capture_output=True, text=True)
            ok = r.returncode != 0
            if not old:
                if ok:
                    sys.exit('the copy is red without a mutant:\n' + (r.stdout + r.stderr)[-2000:])
                continue
            print(('killed ' if ok else 'ALIVE  ') + name)
            if not ok:
                alive.append(name)
    print('%d mutants, %d killed, %d alive' % (n, n - len(alive), len(alive)))
    sys.exit(1 if alive else 0)


if __name__ == '__main__':
    main()
