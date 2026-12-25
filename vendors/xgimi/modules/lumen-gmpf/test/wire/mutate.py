#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the shared gmpf clients (vendors/xgimi/modules/lumen-gmpf and each device's wire, codes and rules): each must turn
the wire golden (test/wire/run.sh) red. python3 vendors/xgimi/modules/lumen-gmpf/test/wire/mutate.py [-k substring]

Every mutant runs on a tree of symlinks with the one mutated file copied (the repo itself is never written), traced
through run.sh with TREE= and compared with the committed golden."""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.normpath(os.path.join(HERE, '..', '..', '..', '..', '..', '..'))
CORE = 'vendors/xgimi/modules/lumen-gmpf/src/org/lumen/'
BASE = CORE + 'projector/hal/GmpfBase.java'
BASE2 = CORE + 'projector/hal/Gmpf2Base.java'
ZOOM = CORE + 'hal/gmpf/ZoomGuard.java'
BUDGET = CORE + 'hal/gmpf/utils/ReadBudget.java'
HH = 'vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/hal/'
PH = 'vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/hal/'
Z, H, P = 'g0082', 'g0130', 'g0058'
CF = 'vendors/xgimi/hal/gmpf-base/src/org/lumen/projector/picture/ContrastFields.java'
PM = 'vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/picture/ContrastModes.java'

MUTANTS = [
    # name, device, file, old, new
    ('Z9X code row of another method', Z, 'vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/hal/OpCodes.java', '.put(GET_BRIGHTNESS, HalCodes.GMPF_GET_BRIGHTNESS)',
     '.put(GET_BRIGHTNESS, HalCodes.GMPF_SET_BRIGHTNESS)'),
    ('HB code row of another method', H, HH + 'HbCodes.java', '.put(GET_BRIGHTNESS, GmpfCall.GET_BRIGHTNESS)',
     '.put(GET_BRIGHTNESS, GmpfCall.SET_BRIGHTNESS)'),
    ('HB call dropped from its table', H, HH + 'HbCodes.java', '            .put(SET_OPTICAL_ZOOM_STEP, GmpfCall.SET_OPTICAL_ZOOM_STEP)\n', ''),
    ('HIDL int8 sent as int32', Z, 'vendors/xgimi/hal/hidl/src/org/lumen/projector/hal/HidlRequest.java', 'HidlRequest i8(int v) { parcel.writeInt8((byte) v); return word(v); }',
     'HidlRequest i8(int v) { parcel.writeInt32(v); return word(v); }'),
    ('HIDL values of the table not asked', P, 'vendors/xgimi/hal/hidl/src/org/lumen/projector/hal/HidlCaller.java', '        code.check(request);\n', ''),
    ('HIDL false reply accepted', Z, 'vendors/xgimi/hal/hidl/src/org/lumen/projector/hal/HidlWire.java',
     'if (!r.readBool()) throw new IllegalStateException(code.code + " returned false");', 'r.readBool();'),
    ('AIDL motion axes swapped', H, HH + 'AidlWire.java', 'return new int[] {acc[0], acc[1], acc[2], ang[0], ang[1], ang[2], type};',
     'return new int[] {ang[0], ang[1], ang[2], acc[0], acc[1], acc[2], type};'),
    ('focus status value changed', Z, BASE, 'FOCUS_STATUS_AF_UI_OPEN = 4;', 'FOCUS_STATUS_AF_UI_OPEN = 6;'),
    ('Turn off screen with another action', Z, BASE2, 'SHUT_SCREEN_ACTION = 1;', 'SHUT_SCREEN_ACTION = 0;'),
    # Settings > About hours: getMachineUsageTime type 1 (stock getDeviceUsedTime), the light usage string read
    ('About projector hours with another usage type', Z, BASE2, 'MACHINE_USAGE_TYPE = 1;', 'MACHINE_USAGE_TYPE = 0;'),
    ('About projector hours on the HB from another call', H, HH + 'HbCodes.java',
     '.put(GET_MACHINE_USAGE_TIME, GmpfCall.GET_MACHINE_USAGE_TIME)', '.put(GET_MACHINE_USAGE_TIME, GmpfCall.GET_SYSTEM_UI_STATE)'),
    ('About light hours read as an int on the HB', H, HH + 'AidlWire.java',
     '@Override public String retString(GmpfCall k) throws RemoteException { return proxyCall(k, null, In::str); }',
     '@Override public String retString(GmpfCall k) throws RemoteException { return String.valueOf(proxyCall(k, null, RET_I32)); }'),
    ('About light hours on the Z9X from IGmpf', Z, 'vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/hal/OpCodes.java',
     '.put(GET_LIGHT_USAGE_INFO, HalCodes.GMPF2_GET_LIGHT_USAGE_INFO)', '.put(GET_LIGHT_USAGE_INFO, HalCodes.GMPF2_GET_LENS_DISP_MODE)'),
    ('Turn off screen on the HB another code', H, HH + 'HbCodes.java',
     '.put(SET_SCREEN_ON_OFF_WITH_ACTION, GmpfCall.SET_SCREEN_ON_OFF_WITH_ACTION)',
     '.put(SET_SCREEN_ON_OFF_WITH_ACTION, GmpfCall.SET_SCREEN_ON_OFF)'),
    ('feature gate skipped', H, BASE, '        gate(GmpfGate.CURTAIN_FIT, "setProjCurtainAdp");\n', ''),
    ('optical zoom step not next to the read one', Z, ZOOM, 'if (Math.abs(step - sOptCur) != 1) {',
     'if (Math.abs(step - sOptCur) > 2) {'),
    ('sensor read budget gap ignored', Z, BUDGET, 'if (last != 0 && now - last < gapMs)', 'if (false)'),
    ('HB EDID 2.0 refused', H, HH + 'HbRules.java', '{GmpfBase.EDID_14, GmpfBase.EDID_20}', '{GmpfBase.EDID_14}'),
    ('HDMI mode byte misread', Z, 'vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/hal/GmpfClient.java', 'HDMI_MODE_AT = 9', 'HDMI_MODE_AT = 8'),
    ('game menu HDMI 3 allowed', H, BASE2, 'HDMI_1 = 1, HDMI_2 = 2;', 'HDMI_1 = 1, HDMI_2 = 3;'),
    # the Play 6: its codes, its IGmpf2 identity guard and vendor tables, its own calls and value rules
    ('Play 6 code row of another method', P, PH + 'Play6Codes.java', '.put(GET_BRIGHTNESS, HalCodes.GMPF_GET_BRIGHTNESS)',
     '.put(GET_BRIGHTNESS, HalCodes.GMPF_SET_BRIGHTNESS)'),
    ('Play 6 v1.1.67 row with the number of v1.7.116', P, PH + 'Gmpf2Vendor.java', '{HalCodes.GMPF2_SET_SLIDE_FUNC, HalCodes.GMPF2_SET_SLIDE_FUNC_V1167}',
     '{HalCodes.GMPF2_SET_SLIDE_FUNC, HalCodes.GMPF2_SET_SLIDE_FUNC}'),
    ('Play 6 v1.1.67 gains getPowerSupplyVoltage', P, PH + 'Gmpf2Vendor.java', '{HalCodes.GMPF2_GET_GAME_MODE_PROP, HalCodes.GMPF2_GET_GAME_MODE_PROP_V1167},',
     '{HalCodes.GMPF2_GET_POWER_SUPPLY_VOLTAGE, HalCodes.GMPF2_GET_POWER_SUPPLY_VOLTAGE}, {HalCodes.GMPF2_GET_GAME_MODE_PROP, HalCodes.GMPF2_GET_GAME_MODE_PROP_V1167},'),
    ('Play 6 guard opens on any hash', P, PH + 'Play6Gmpf2Wire.java',
     'Gmpf2Vendor v = chain.length > 0 ? Gmpf2Vendor.of(chain[0]) : null;', 'Gmpf2Vendor v = Gmpf2Vendor.V1_7_116;'),
    # (drop() resetting the guard is the same as need() resetting it on a lost binder, and c()'s own need() only
    # opens the guard for a Play 6 float read that comes first after a reconnect, failing closed without it)
    ('Play 6 guard kept over a dropped binder', P, PH + 'Play6Gmpf2Wire.java',
     '        if (!hidl.connected()) identity = Gmpf2Identity.UNKNOWN;\n', ''),
    ('Play 6 hash chain read on the IGmpf2 token', P, PH + 'Play6Gmpf2Wire.java', 'new HidlRequest(IBASE)',
     'new HidlRequest(IGMPF2)'),
    ('Play 6 sound mode sent as int32', P, PH + 'Play6Gmpf.java', 'wire.u8(key(SET_SOUND_EFFECT), e.wire)',
     'wire.i32(key(SET_SOUND_EFFECT), e.wire)'),
    # (a second HDMI source, a gamma index 9 and another keystone mode are refused by the client and again by the values of the
    # table, so a fault in one of them alone changes nothing)
    ('Play 6 EDID 2.0 refused', P, PH + 'Play6Rules.java', '{Play6Gmpf.EDID_V14, Play6Gmpf.EDID_V20}', '{Play6Gmpf.EDID_V14}'),
    ('Play 6 vendor listener without our pid', P, PH + 'Play6Gmpf.java', '.i32(Process.myPid())', '.i32(0)'),
    ('Play 6 focus events not delivered', P, PH + 'Play6Gmpf.java', '        if (sink != null) HidlFocusCallback.attach(sink);\n', ''),
    # the option Same contrast and DBLE everywhere (ContrastTrace, golden/<codename>.contrast.txt): the one table, the
    # family's picture mode rule, the engine, the calls a table row stands on
    ('contrast hold writes under Dolby Vision', Z, CF, 'return hdrType == GmpfBase.HDR_SDR || hdrType == GmpfBase.HDR_HDR10;',
     'return hdrType != GmpfBase.HDR_HLG;'),
    ('contrast hold leaves HDR10 alone', H, CF, 'return hdrType == GmpfBase.HDR_SDR || hdrType == GmpfBase.HDR_HDR10;',
     'return hdrType == GmpfBase.HDR_SDR;'),
    ('contrast table without local contrast', P, CF, '(g, g2) -> g.hasLocalContrast()', '(g, g2) -> false'),
    ('contrast table: local contrast high not a stock value', Z, CF, '(g, g2, v) -> g.setLocalContrast(v), 0, 1, 2, 3)',
     '(g, g2, v) -> g.setLocalContrast(v), 0, 1, 2)'),
    ('contrast table: dynamic black written inverted', H, CF, '(g, g2, v) -> g2.setDynamicBlack(v == 1), 0, 1)',
     '(g, g2, v) -> g2.setDynamicBlack(v != 1), 0, 1)'),
    ('Z9X dynamic black held in Office by the contrast hold', Z, 'vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/picture/'
     'ContrastModes.java', 'return !ContrastFields.BLACK.equals(field)', 'return true'),
    ('Play 6 dynamic contrast held outside Custom', P, PM, 'return Play6MenuGates.custom(pictureMode);', 'return true;'),
    ('Play 6 local contrast held in Game', P, PM, 'return Play6MenuGates.memcMode(pictureMode);',
     'return pictureMode != 7;'),
    ('HB gains an AI contrast row', H, BASE2,
     'public boolean hasAiContrast() { return has(GET_AI_CONTRAST_STATUS) && has(TOGGLE_AI_CONTRAST); }',
     'public boolean hasAiContrast() { return true; }'),
    ('contrast hold writes an equal value again', Z, 'vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/PictureHold.java',
     '            if (now == want) continue;\n', ''),
    # a stock DB_OFF (light, colour temperature, Boost, colour space, wall colour) must hand the screen's dynamic black
    # to the hold, the hold must take it as the user's change (ContrastTrace)
    ('the hold forgets a DB_OFF taken by mutex', H, 'vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/PictureHold.java',
     '        if (on()) capture(f);', '        if (on() && f.parts.length > 1) capture(f);'),
    # Turn off DBLE in 3D on the gmpf families (ContrastTrace runs the engine on the Z9X clients): the 3D read, the key, the gate the hold gets, no restore, the wrong level, the 3D off as the user's
    ('3d: the 3D read never on', Z, CF, '() -> g.getCurrent3DFormat() != Mode3D.OFF.wire', '() -> false'),
    ('3d: the key without the input', Z, CF, 'g::getCurrentInputSource,\n                g::getPictureModeRaw, g::getHdrType);',
     '\n                g::getPictureModeRaw, g::getHdrType);'),
    ('3d: the hold re-enables DBLE in 3D', Z, CF, 'f[i] = t.held(dble3d(f[i], g));', 'f[i] = f[i];'),
    ('3d: no restore', Z, 'vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/ThreeDBlack.java',
     '        int r = owesAny() ? safely(() -> leave(d)) : PictureHold.SKIPPED;', '        int r = PictureHold.SKIPPED;'),
    ('3d: the switch restored as off', Z, 'vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/ThreeDBlack.java',
     '        boolean kept = put(part(s, 0), ON);', '        boolean kept = put(part(s, 0), OFF);'),
    ('3d: the 3D off recorded as the user\'s', Z, 'vendors/xgimi/modules/lumen-aipq/src/org/lumen/aipq/PictureHold.java',
     '        if (!f.gate.open()) return;\n        for (int i = 0; i < f.parts.length; i++) {', '        for (int i = 0; i < f.parts.length; i++) {'),
    # Turn off Original frame rate in 3D on the gmpf families (ContrastTrace runs the engine on the Z9X clients over
    # ContrastFields.frame3d): the row's read, its setter, the projector's two calls
    ('of: the original frame rate read inverted', Z, CF, '() -> g2.getNativeFrameRate() ? FRAME_ON : FRAME_OFF,',
     '() -> g2.getNativeFrameRate() ? FRAME_OFF : FRAME_ON,'),
    ('of: the setter writes on for off', Z, CF, 'v -> g2.setNativeFrameRate(v == FRAME_ON), FRAME_OFF, FRAME_ON, ultra120);',
     'v -> g2.setNativeFrameRate(true), FRAME_OFF, FRAME_ON, ultra120);'),
    ('of: switched to on, not off', Z, CF, 'v -> g2.setNativeFrameRate(v == FRAME_ON), FRAME_OFF, FRAME_ON, ultra120);',
     'v -> g2.setNativeFrameRate(v == FRAME_ON), FRAME_ON, FRAME_ON, ultra120);'),
    ('of: the Ultra 120 Hz refusal ignored', Z, CF, 'v -> g2.setNativeFrameRate(v == FRAME_ON), FRAME_OFF, FRAME_ON, ultra120);',
     'v -> g2.setNativeFrameRate(v == FRAME_ON), FRAME_OFF, FRAME_ON, () -> false);'),
    ('of: the row on a projector without the two calls', H, CF, '        if (g2 == null || !g2.hasNativeFrameRate()) return null;',
     '        if (g2 == null) return null;'),
    ('of: the capability without the setter', H, BASE2, 'public boolean hasNativeFrameRate() { return has(GET_FD_BOOST_STATUS) && has(TOGGLE_FD_BOOST); }',
     'public boolean hasNativeFrameRate() { return true; }'),
    # fit to screen: OK on the hint window = newAutoKst(12), its close = temporarySwitchTrigger(0, false); the manual
    # keystone prepare is sent where the table has it
    ('fit-to-screen OK with another newAutoKst mode', Z, 'vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/hal/AutoKstMode.java',
     'CURTAIN_ALIGN(12)', 'CURTAIN_ALIGN(11)'),
    ('aidl fit-to-screen OK with another newAutoKst mode', H, HH + 'AutoKstMode.java', 'CURTAIN_ALIGN(12)', 'CURTAIN_ALIGN(11)'),
    ('fit-to-screen window closed with another switch', Z, BASE, 'RESET_TEMPORARY_SWITCH_AK = 0;', 'RESET_TEMPORARY_SWITCH_AK = 2;'),
    ('fit-to-screen window close turns the switch on', H, BASE, 'RESET_TEMPORARY_SWITCH_AK, false);',
     'RESET_TEMPORARY_SWITCH_AK, true);'),
    ('keystone prepare taken as absent where the table has it', Z, BASE2,
     'public boolean hasKstPrepare() { return has(SET_KST_PREPARE); }', 'public boolean hasKstPrepare() { return false; }'),
]


def tree(tmp, rel):
    """the source tree as symlinks (apps, vendors, devices and tools as directories of file links), the mutated file a copy."""
    root = os.path.join(tmp, 'gsi')
    os.makedirs(root)
    for e in os.listdir(G):
        src = os.path.join(G, e)
        if e == '.git':
            continue
        if e not in ('apps', 'vendors', 'devices', 'tools') or not os.path.isdir(src):
            os.symlink(src, os.path.join(root, e))
            continue
        for d, dirs, files in os.walk(src):
            dirs[:] = [x for x in dirs if x not in ('build', '.gradle', '__pycache__')]
            out = os.path.join(root, os.path.relpath(d, G))
            os.makedirs(out, exist_ok=True)
            for f in files:
                os.symlink(os.path.join(d, f), os.path.join(out, f))
    p = os.path.join(root, rel)
    os.unlink(p)
    shutil.copy(os.path.join(G, rel), p)
    return root


def run(root, device):
    env = dict(os.environ, TREE=root)
    r = subprocess.run(['sh', os.path.join(HERE, 'run.sh'), device], capture_output=True, text=True, env=env)
    return r.returncode, r.stdout + r.stderr


def main():
    only = sys.argv[sys.argv.index('-k') + 1] if '-k' in sys.argv else None
    rc, out = subprocess.run(['sh', os.path.join(HERE, 'run.sh')], capture_output=True, text=True).returncode, ''
    if rc != 0:
        print('BASELINE RED: run.sh fails on the tree itself')
        sys.exit(1)
    killed = tried = 0
    for name, device, rel, old, new in MUTANTS:
        if only and only not in name:
            continue
        tried += 1
        tmp = tempfile.mkdtemp(prefix='gmpf_mut_', dir=os.environ.get('TMPDIR'))
        try:
            root = tree(tmp, rel)
            target = os.path.join(root, rel)
            s = open(target, encoding='utf-8').read()
            if s.count(old) != 1:
                print('ANCHOR %d: %s' % (s.count(old), name))
                continue
            open(target, 'w', encoding='utf-8').write(s.replace(old, new))
            rc, out = run(root, device)
            if rc != 0:
                killed += 1
                print('killed   ' + name)
            else:
                print('SURVIVED ' + name + '\n' + out[-400:])
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print('mutants: %d/%d killed' % (killed, tried))
    sys.exit(0 if killed == tried else 1)


if __name__ == '__main__':
    main()
