#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of lumen-aipq (the stock AI picture quality): each breaks one path of AiPq (XRMService AIPQ) or the lock,
the Android reads or a stock name of AiPqDriver; test/run.sh must turn red for every one. Works on a scratch copy of
the module, never in place.

  python3 apps/core/lumen-aipq/test/mutate.py
"""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.dirname(HERE)
AQ = "src/org/lumen/aipq/AiPq.java"
AD = "src/org/lumen/aipq/AiPqDriver.java"
PH = "src/org/lumen/aipq/PictureHold.java"
TD = "src/org/lumen/aipq/ThreeDBlack.java"
MUTANTS = [
    ("hold: works with the option off", PH, "        if (!on() || !f.gate.open()) return SKIPPED;", "        if (!f.gate.open()) return SKIPPED;"),
    ("hold: gate ignored", PH, "        if (!on() || !f.gate.open()) return SKIPPED;", "        if (!on()) return SKIPPED;"),
    ("hold: writes when equal", PH, "            if (now == want) continue;\n", ""),
    ("hold: writes any value", PH, "            if (!p.stock(now)) return r == SAME ? SKIPPED : r;\n", ""),
    ("hold: no read back", PH, "            if (p.read.get() != want) return FAILED;\n", ""),
    ("hold: first part only", PH, "        for (int i = 0; i < f.parts.length; i++) {\n            Part p = f.parts[i];", "        for (int i = 0; i < 1; i++) {\n            Part p = f.parts[i];"),
    ("hold: nothing held, writes", PH, "            capture(f);\n            return SAME;", "            return SKIPPED;"),
    ("hold: row change not held", PH, "        if (on()) capture(f);", "        if (false) capture(f);"),
    ("hold: row change held with the option off", PH, "        if (on()) capture(f);", "        capture(f);"),
    ("hold: capture past a closed gate", PH, "        if (!f.gate.open()) return;\n", ""),
    ("hold: odd value held", PH, "put(held(f.name, i), f.parts[i].stock(v) ? v : NONE);", "put(held(f.name, i), v);"),
    ("hold: off keeps the held values", PH, "                else forget(f);", "                else { }"),
    ("hold: store not read back", PH, "return store != null && store.put(key, v) && store.get(key, NONE) == v;", "return store != null && store.put(key, v);"),
    ("hold: no signal trigger", PH, " || type == EVENT_SIGNAL && m.equals(SIGNAL_STABLE);", ";"),
    ("hold: any event", PH, "return type == EVENT_PICTURE_MODE && m.startsWith(PICTURE_MODE) || type == EVENT_SIGNAL && m.equals(SIGNAL_STABLE);", "return true;"),
    ("hold: one check", PH, "CHECKS_MS = {300L, 1500L};", "CHECKS_MS = {300L};"),
    ("hold: triggers with the option off", PH, "        if (due() && trigger(type, msg)) schedule(later);", "        if (trigger(type, msg)) schedule(later);"),
    ("hold: no wake check", PH, "    public void screenOn(Later later) {\n        if (due()) schedule(later);", "    public void screenOn(Later later) {\n        if (false) schedule(later);"),
    ("hold: no trigger for the 3D option", PH, "return on() || b != null && b.active();", "return on();"),
    ("hold: a field's extra gate ignored", PH, "return new Field(name, () -> g.open() && also.open(), parts);", "return new Field(name, g, parts);"),
    # Turn off DBLE in 3D (ThreeDBlack): the four the brief names first, then the rest of the paths
    ("3d: no restore at the end of 3D", TD, "            p.write.set(want);\n", ""),
    ("3d: the wrong level restored", TD, "            int want = get(part(s, i));", "            int want = get(part(s, 0));"),
    ("3d: the hold re-enables DBLE in 3D", TD, "return d.field.and(() -> !d.in3d.open() && !owes(d.where));", "return d.field.and(() -> !owes(d.where));"),
    ("3d: the 3D off recorded as the user's value", TD, "        if (sw.read.get() == OFF) return PictureHold.WRITTEN;", "        if (sw.read.get() == OFF) { if (hold != null) hold.chose(f); return PictureHold.WRITTEN; }"),
    ("3d: works with the option off", TD, "if (Boolean.TRUE.equals(was) || !on()) return PictureHold.SKIPPED;", "if (Boolean.TRUE.equals(was)) return PictureHold.SKIPPED;"),
    ("3d: switches off again in the same 3D (fights the user)", TD, "if (Boolean.TRUE.equals(was) || !on()) return PictureHold.SKIPPED;", "if (!on()) return PictureHold.SKIPPED;"),
    ("3d: the hold ignores what is owed", TD, "return d.field.and(() -> !d.in3d.open() && !owes(d.where));", "return d.field.and(() -> !d.in3d.open());"),
    ("3d: given back on another key", TD, "            for (int i = 0; i < w.length && same; i++) same = get(where(s, i)) == w[i];\n", ""),
    ("3d: the user's DBLE on in 3D not kept", TD, "        if (f.parts[0].read.get() != OFF) {", "        if (false) {"),
    ("3d: the off not read back", TD, "        if (sw.read.get() == OFF) return PictureHold.WRITTEN;\n        put(slot(s), PictureHold.NONE);\n        return PictureHold.FAILED;", "        return PictureHold.WRITTEN;"),
    ("3d: the way back not read back", TD, "            if (p.read.get() != want) return PictureHold.FAILED;", ""),
    ("3d: off past a closed gate", TD, "        if (!f.gate.open()) return PictureHold.SKIPPED;\n        PictureHold.Part sw", "        PictureHold.Part sw"),
    ("3d: back past a closed gate", TD, "        PictureHold.Field f = d.field;\n        if (!f.gate.open()) return PictureHold.SKIPPED;\n        if (f.parts[0]", "        PictureHold.Field f = d.field;\n        if (f.parts[0]"),
    ("3d: taken twice after a restart", TD, "        if (owedOn(w) >= 0) return PictureHold.SKIPPED;", ""),
    ("3d: one key owed at a time", TD, "static final int SLOTS = 4;", "static final int SLOTS = 1;"),
    ("3d: off with no slot left", TD, "        if (s == SLOTS) return PictureHold.FAILED;", "        if (s == SLOTS) s = 0;"),
    ("3d: the option on in 3D waits for the next 3D", TD, "        if (on) glasses = null;\n", ""),
    ("3d: no trigger while owed", TD, "public boolean active() { return on() || owesAny(); }", "public boolean active() { return on(); }"),
    ("3d: an odd level given back", TD, "kept &= put(part(s, i), f.parts[i].stock(v) ? v : PictureHold.NONE);", "kept &= put(part(s, i), v);"),
    ("3d: written although not stored", TD, "        if (!kept || !put(slot(s), ON)) return PictureHold.FAILED;", "        put(slot(s), ON);"),
    ("3d: no hold check at the end of 3D", TD, "        if (Boolean.TRUE.equals(was) && hold != null) safely(() -> hold.check(held(d)));\n", ""),
    ("3d: the hold checked before the way back", TD, "        int r = owesAny() ? safely(() -> leave(d)) : PictureHold.SKIPPED;\n        if (Boolean.TRUE.equals(was) && hold != null) safely(() -> hold.check(held(d)));", "        if (Boolean.TRUE.equals(was) && hold != null) safely(() -> hold.check(d.field));\n        int r = owesAny() ? safely(() -> leave(d)) : PictureHold.SKIPPED;"),
    ("hold: checkAll stops at a failure", PH, "            } catch (Exception e) {\n                x = FAILED;\n            }\n            r = Math.max(r, x);", "            } catch (Exception e) {\n                return FAILED;\n            }\n            r = Math.max(r, x);"),
    ("reset only on AI 10", AQ, "        if (aiScene(pm)) {\n            log.accept(\"reset: ", "        if (pm == PIC_TV) {\n            log.accept(\"reset: "),
    ("scene 17 is not an AI scene", AQ, "return pm >= AI_FIRST && pm <= AI_LAST;", "return pm >= AI_FIRST && pm < AI_LAST;"),
    ("scene 18 is an AI scene", AQ, "return pm >= AI_FIRST && pm <= AI_LAST;", "return pm >= AI_FIRST && pm <= AI_LAST + 1;"),
    ("HDR Vivid not excluded", AQ, "if ((vividAuto && vividPlaying) || hdr == HDR_DOLBY) return;", "if (hdr == HDR_DOLBY) return;"),
    ("Dolby Vision not excluded", AQ, "if ((vividAuto && vividPlaying) || hdr == HDR_DOLBY) return;", "if (vividAuto && vividPlaying) return;"),
    ("a second event 10 rewrites", AQ, "            if (aiScene(prePic)) {", "            if (false) {"),
    ("no needReset", AQ, "if (PIC_TV != curPic || needReset) {", "if (PIC_TV != curPic) {"),
    ("needReset never set", AQ, "needReset = !aiScene(n);", "needReset = false;"),
    ("the event of another type", AQ, "if (type != EVENT_PICTURE_MODE || msg == null) return;", "if (msg == null) return;"),
    ("cropped PQ default ignored", AQ, "multiPqType == MULTIPQ_CROPPED ? PIC_SPORTS : picDefault", "picDefault"),
    ("persist ignored", AQ, "this.picDefault = named != null ? named : persistPic;", "this.picDefault = named != null ? named : PIC_TV;"),
    ("ro ignored", AQ, "Integer named = mode(roDefault);", "Integer named = null;"),
    ("film is scene 15", AQ, "TYPE_MODES = {10, 11, 12, 13, 14, 15, 16, 17, 19, 20};", "TYPE_MODES = {10, 11, 12, 13, 14, 16, 15, 17, 19, 20};"),
    ("multi window not excluded", AQ, "IGNORE.equals(type) || v.multiWindow()) return;", "IGNORE.equals(type)) return;"),
    ("IMAX not excluded", AQ, "if (hdr == HDR_DOLBY || imax || ", "if (hdr == HDR_DOLBY || "),
    ("unknown type in 3D rewrites", AQ, "            if (fmt3d != NO_3D) return;\n", ""),
    ("a known type stopped keeps its scene", AQ, "                if (curPic != picDefault) {\n                    set(v, picDefault);", "                if (false) {\n                    set(v, picDefault);"),
    ("the app in front not checked", AQ, "if (!empty(aiPkg) && !aiPkg.equals(v.topPackage())) {", "if (false) {"),
    ("monitor in the vibrant light mode", AQ, "return !(pm == PIC_USER || lumens == LUMENS_VIBRANT || hdr == HDR_DOLBY);", "return !(pm == PIC_USER || hdr == HDR_DOLBY);"),
    ("monitor in the user mode", AQ, "return !(pm == PIC_USER || lumens == LUMENS_VIBRANT || hdr == HDR_DOLBY);", "return !(lumens == LUMENS_VIBRANT || hdr == HDR_DOLBY);"),
    ("monitor in Dolby Vision", AQ, "return !(pm == PIC_USER || lumens == LUMENS_VIBRANT || hdr == HDR_DOLBY);", "return !(pm == PIC_USER || lumens == LUMENS_VIBRANT);"),
    ("monitor stop keeps the scene", AQ, "if (v.pictureMode() >= PIC_TV) updatePQ(v,", "if (false) updatePQ(v,"),
    ("start writes nothing", AQ, "        curPic = modelDefault();\n        reset(v);", "        curPic = modelDefault();"),
    ("start twice", AQ, "        if (started) return;\n", ""),
    ("driver: no lock", AD, "        synchronized (aipq) {\n            try {\n                t.run(new AndroidSide(v));", "        {\n            try {\n                t.run(new AndroidSide(v));"),
    ("driver: no Android reads", AD, "t.run(new AndroidSide(v));", "t.run(v);"),
    ("driver: own write outside the lock", AD, "locked(\"own write \" + mode, v, x -> aipq.onTvEvent(x,", "post(\"own write \" + mode, x -> aipq.onTvEvent(x,"),
    ("driver: the wrong persist property", AD, "PROP_PERSIST = \"persist.xgimi.default.aipq\"", "PROP_PERSIST = \"persist.xgimi.aipq\""),
    ("driver: the wrong multi window property", AD, "PROP_MULTIWINDOW = \"sys.mw.enable\"", "PROP_MULTIWINDOW = \"sys.multiwindow\""),
    ("driver: no Youku broadcast", AD, "        f.addAction(ACTION_YOUKU_BLURAY);\n", ""),
]


def main():
    base = subprocess.run(["sh", os.path.join(HERE, "run.sh")], capture_output=True, text=True)
    if base.returncode != 0:
        print("the unmutated module is red already: fix test/run.sh first")
        print(base.stdout[-2000:])
        sys.exit(2)
    killed, survived = 0, []
    for name, rel, old, new in MUTANTS:
        tmp = tempfile.mkdtemp(prefix="lumen_aipq_mut.")
        try:
            dst = os.path.join(tmp, "gsi", "apps", "core", "lumen-aipq")
            shutil.copytree(MOD, dst)
            p = os.path.join(dst, rel)
            src = open(p, encoding="utf-8").read()
            if src.count(old) != 1:
                print("BROKEN mutant (pattern %d times): %s" % (src.count(old), name))
                survived.append(name)
                continue
            open(p, "w", encoding="utf-8").write(src.replace(old, new))
            r = subprocess.run(["sh", os.path.join(dst, "test", "run.sh")], capture_output=True, text=True)
            if r.returncode != 0:
                killed += 1
                why = next((l for l in r.stdout.splitlines() if l.startswith("FAIL")), "red")
                print("killed   %-45s %s" % (name, why[:100]))
            else:
                survived.append(name)
                print("SURVIVED %s" % name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print("lumen-aipq mutants: %d killed, %d survived of %d" % (killed, len(survived), len(MUTANTS)))
    sys.exit(1 if survived else 0)


main()
