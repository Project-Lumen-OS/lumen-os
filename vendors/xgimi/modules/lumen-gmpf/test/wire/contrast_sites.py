#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""contrast_sites.py [TREE]: every gmpf write the vendor answers with DB_OFF hands the screen's dynamic black to the
option Same contrast and DBLE everywhere (picture/ContrastHold.mutex), so a later check never turns dynamic black back
on over the user's light level (LumensLevelMax:setDBon) or wall colour (AC_OFF:setDBon). Stock DB_OFF causes
(SystemUI DynamicBlackToastHelper): setlumenslevel (light), setlumensmode (colour temperature), setlensmode (Boost),
switchCS (colour space), setAC (wall colour). And the sites of the option Turn off DBLE in 3D (org.lumen.aipq.ThreeDBlack
through ContrastHold): the Z9X 3D write's read-back and the 3D watch hand the 3D they read to it, a trigger's check looks
first, the hold's table and the user's row go through the 3D engine (ContrastTrace runs the engine itself). And the
sites of Turn off Original frame rate in 3D (org.lumen.aipq.ThreeDOriginalFrame through ContrastHold): display.ThreeD
lets the original frame rate refusal give way only with the option on, switches it off after every other refusal and
right before the 3D call, gives it back at once when the call is not taken; the 3D looks and a trigger's check give it
back; the Z9X family names its row and the Ultra 120 Hz refusal. Run by run.sh on the traced tree."""
import os, sys

TREE = sys.argv[1] if len(sys.argv) > 1 else os.path.normpath(os.path.join(os.path.dirname(__file__), *['..'] * 6))
X = 'vendors/xgimi/hal/'
MUTEX = 'ContrastHold.mutex(g, g2);'
# file, the setter line, the line within the next 3 that must follow it
SITES = [
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java', 'g.setLampLevel(n);', MUTEX),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java', 'if (!g2.setBoost(on))', MUTEX),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java', 'g.setColorTemp(c);', MUTEX),
    (X + 'hidl-gmpf/src/org/lumen/projector/Family.java', 'g.setColorSpace(cs);', MUTEX),
    (X + 'aidl-gmpf/src/org/lumen/projector/Family.java', 'g.setColorSpace(cs);', MUTEX),
    (X + 'aidl-gmpf/src/org/lumen/projector/panel/HbPictureRows.java', 'g.setLampLevel(v);', 'dynamicBlackOff(g, g2,'),
    (X + 'aidl-gmpf/src/org/lumen/projector/panel/HbPictureRows.java', 'g.setColorTemp(w == 0', 'dynamicBlackOff(g, g2,'),
    (X + 'aidl-gmpf/src/org/lumen/projector/panel/HbPictureRows.java', 'boolean ret = g2.setBoost(on);', None),
    (X + 'aidl-gmpf/src/org/lumen/projector/panel/HbPictureRows.java',
     'private void dynamicBlackOff(GmpfClient g, Gmpf2Client g2, Boolean before, int causeRes) {', MUTEX),
    ('apps/LumenProjector/core/src/org/lumen/projector/GmpfWallColor.java', 'g.useAutoColorOriginal();', None),
]


def main():
    bad = []
    for rel, setter, then in SITES:
        lines = open(os.path.join(TREE, rel), encoding='utf-8').read().split('\n')
        at = [i for i, l in enumerate(lines) if setter in l]
        if len(at) != 1:
            bad.append('%s: %r found %d times' % (rel, setter, len(at)))
            continue
        i = at[0]
        if then is None:
            continue
        if not any(then in l for l in lines[i + 1:i + 4]):
            bad.append('%s:%d: %r not followed by %r' % (rel, i + 1, setter, then))
    # HB Boost: its dynamicBlackOff call after the 151 write; wall colour: every step but AE off
    hb = open(os.path.join(TREE, X + 'aidl-gmpf/src/org/lumen/projector/panel/HbPictureRows.java'), encoding='utf-8').read()
    b = hb.find('boolean ret = g2.setBoost(on);')
    if b < 0 or hb.find('dynamicBlackOff(g, g2, db, R.string.panel_boost);', b) < 0:
        bad.append('HbPictureRows: Boost without dynamicBlackOff(g, g2, ...) after 151')
    wc = open(os.path.join(TREE, 'apps/LumenProjector/core/src/org/lumen/projector/GmpfWallColor.java'),
              encoding='utf-8').read()
    if 'if (c != WallColorStep.AE_OFF) ContrastHold.mutex(g, g2);' not in wc:
        bad.append('GmpfWallColor: the wall colour steps without ContrastHold.mutex')
    for rel in [r for r, _, _ in SITES]:
        if 'ContrastHold.after(' in open(os.path.join(TREE, rel), encoding='utf-8').read():
            bad.append(rel + ': ContrastHold.after (a write back over a stock DB_OFF)')
    bad += dble3d()
    for b in bad:
        print('wire: contrast sites: ' + b)
    if bad:
        sys.exit(1)
    print('wire: contrast sites OK (light, colour temperature, Boost, colour space on the Z9X and the HB, wall colour;'
          ' the Turn off DBLE in 3D and Turn off Original frame rate in 3D sites)')


# Turn off DBLE in 3D: file, the text that must be there once (in this order where a file has several)
DBLE3D = [
    (X + 'gmpf/src/org/lumen/projector/picture/ContrastHold.java', [
        'return ContrastFields.table(g, g2, ContrastModes::writable, s3d);',
        'PictureHold.Field f = ContrastFields.field(field, g, g2, ContrastModes::writable, s3d);',
        'int r = s3d.look(m.glasses(), d);',
        'if (s3d.active()) look(read3d(g), g, g2);\n        else if (sFrame.owes()) lookFrame(read3d(g), g, g2);\n'
        '        int r = sHold.checkAll(table(g, g2));',
        's3d = new ThreeDBlack(h, s);\n        sHold = h;']),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java', [
        'ThreeD.watchIfOn(now);\n                    ContrastHold.seen(now);',
        'if (!ContrastHold.option3d(on, g, g2)) throw']),
    ('apps/LumenProjector/core/src/org/lumen/projector/display/ThreeD.java', [
        'if (!now.on()) {                                            // the vendor ended it (signal, input, HDR)\n'
        '                ContrastHold.look(now, g, g2);',
        'else Hal.runDelayed((x, y) -> ContrastHold.look(ContrastHold.read3d(x), x, y), READBACK_DELAY_MS);']),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/HidlFeatures.java', [
        'in.dbleOff3d = g2 != null && g2.hasDynamicBlack() ? ContrastHold.on3d() : null;']),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/HidlMenuRules.java', [
        'b.on(FeatureId.PICTURE_DBLE_OFF_3D, in.dbleOff3d)']),
]


# Turn off Original frame rate in 3D: file, the text that must be there once (in this order where a file has several)
FRAME3D = [
    ('apps/LumenProjector/core/src/org/lumen/projector/display/ThreeD.java', [
        'boolean givesWay = ContrastHold.frameGivesWay(g, g2);\n        if (sStockRules) {\n'
        '            int r = stockRefusal(g, g2, givesWay);',
        'if (!givesWay) try { nativeFps = g2.getNativeFrameRate(); }',
        'if (m == null && tb == null) return R.string.panel_3d_not_now;     // not a Z9X stock mode: nothing sent\n'
        '        if (givesWay && ContrastHold.frameOff(g, g2) == PictureHold.FAILED) return R.string.three_d_native_fps;\n'
        '        boolean ok = m != null ? g.set3DMode(m) : g.set3DTo2D(tb);',
        'if (!ok && givesWay) ContrastHold.look(ContrastHold.read3d(g), g, g2);',
        'if (!givesWay) try { in.nativeFps283 = g2.getNativeFrameRate(); }']),
    (X + 'gmpf/src/org/lumen/projector/picture/ContrastHold.java', [
        'return sFrame.on() && sFrames.of(g, g2) != null;',
        'int r = sFrame.before3d(sFrames.of(g, g2));',
        '        lookFrame(m, g, g2);\n    }',
        'int r = sFrame.look(m == null ? null : m.on(), sFrames.of(g, g2));',
        'sFrame = new ThreeDOriginalFrame(s);']),
    (X + 'hidl-gmpf/src/org/lumen/projector/Family.java', [
        'ContrastHold.useFrames((g, g2) -> org.lumen.projector.picture.ContrastFields.frame3d(g2,\n'
        '                () -> org.lumen.projector.picture.ContrastModes.frameRefused(g)));']),
    (X + 'hidl-gmpf/src/org/lumen/projector/picture/ContrastModes.java', [
        'return PanelRules.nativeFpsOn(in) != RefusalReason.NONE;']),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/Z9xPictureRows.java', [
        'if (!ContrastHold.optionFrame3d(on)) throw']),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/HidlFeatures.java', [
        'in.fpsOff3d = g2 != null && g2.hasNativeFrameRate() ? ContrastHold.onFrame3d() : null;']),
    (X + 'hidl-gmpf/src/org/lumen/projector/panel/HidlMenuRules.java', [
        'b.on(FeatureId.PICTURE_NATIVE_FPS_OFF_3D, in.fpsOff3d)']),
]


def dble3d():
    bad = []
    for rel, wants in DBLE3D + FRAME3D:
        p = os.path.join(TREE, rel)
        if not os.path.exists(p):
            bad.append(rel + ': missing')
            continue
        src = open(p, encoding='utf-8').read()
        for w in wants:
            if src.count(w) != 1:
                bad.append('%s: 3D option site %r found %d times' % (rel, w.split('\n')[0], src.count(w)))
    return bad


if __name__ == '__main__':
    main()
