#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of lumen-aipq (the stock AI picture quality): each breaks one path of AiPq (XRMService AIPQ) or the lock,
the Android reads or a stock name of AiPqDriver; test/run.sh must turn red for every one. Works on a scratch copy of
the module, never in place.

  python3 vendors/xgimi/modules/lumen-aipq/test/mutate.py [-k SUBSTRING]   (-k: only the mutants whose name contains it)
"""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.dirname(HERE)
AQ = "src/org/lumen/aipq/AiPq.java"
AD = "src/org/lumen/aipq/AiPqDriver.java"
PH = "src/org/lumen/aipq/PictureHold.java"
TD = "src/org/lumen/aipq/ThreeDBlack.java"
OF = "src/org/lumen/aipq/ThreeDOriginalFrame.java"
GO = "src/org/lumen/aipq/GameOriginalFrame.java"
BF = "../../../../apps/core/lumen-light-rules/src/org/lumen/aipq/BlackFrame.java"
BR = "../../../../apps/core/lumen-light-rules/src/org/lumen/aipq/BlackFrameRun.java"
VW = "src/org/lumen/aipq/VssWire.java"
DL = "../../../../apps/core/lumen-light-rules/src/org/lumen/aipq/DynamicLight.java"
DR = "../../../../apps/core/lumen-light-rules/src/org/lumen/aipq/DynamicLightRun.java"
FS = "../../../../apps/core/lumen-light-rules/src/org/lumen/aipq/FrameStats.java"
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
    # Turn off rainbow reduction in 3D: the same engine (ThreeDBlack.antiRbe), its own option key and owed slots
    ("rbe: the DBLE option's key", TD, "return new ThreeDBlack(null, store, RBE_OPTION, RBE_SLOT);", "return new ThreeDBlack(null, store, OPTION, RBE_SLOT);"),
    ("rbe: owed on the DBLE slots", TD, "return new ThreeDBlack(null, store, RBE_OPTION, RBE_SLOT);", "return new ThreeDBlack(null, store, RBE_OPTION, DBLE_SLOT);"),
    ("rbe: one prefix for both engines", TD, "    private String slot(int s) { return prefix + s; }", "    private String slot(int s) { return DBLE_SLOT + s; }"),
    ("rbe: the option key ignored", TD, "    public boolean on() { return get(option) == ON; }", "    public boolean on() { return get(OPTION) == ON; }"),
    ("3d: no hold check at the end of 3D", TD, "        if (Boolean.TRUE.equals(was) && hold != null) safely(() -> hold.check(held(d)));\n", ""),
    ("3d: the hold checked before the way back", TD, "        int r = owesAny() ? safely(() -> leave(d)) : PictureHold.SKIPPED;\n        if (Boolean.TRUE.equals(was) && hold != null) safely(() -> hold.check(held(d)));", "        if (Boolean.TRUE.equals(was) && hold != null) safely(() -> hold.check(d.field));\n        int r = owesAny() ? safely(() -> leave(d)) : PictureHold.SKIPPED;"),
    # Turn off Original frame rate in 3D (ThreeDOriginalFrame)
    ("of: works with the option off", OF, "        if (f == null || !on()) return PictureHold.SKIPPED;", "        if (f == null) return PictureHold.SKIPPED;"),
    ("of: switches off a row that is not the original frame", OF, "            if (f.read.get() != f.original) return PictureHold.SAME;\n", ""),
    ("of: written before it is stored", OF, "            if (!put(OWED, ON) || !put(LEFT, NONE)) return PictureHold.FAILED;   // stored before the write\n            f.write.set(f.off);", "            f.write.set(f.off);\n            if (!put(OWED, ON) || !put(LEFT, NONE)) return PictureHold.FAILED;"),
    ("of: the store ignored", OF, "            if (!put(OWED, ON) || !put(LEFT, NONE)) return PictureHold.FAILED;   // stored before the write\n", "            put(OWED, ON);\n"),
    ("of: switched to the original instead of off", OF, "            f.write.set(f.off);", "            f.write.set(f.original);"),
    ("of: the off not read back", OF, "            if (now == f.original) {\n                forget();\n                return PictureHold.FAILED;\n            }\n", ""),
    ("of: owed after a refused off", OF, "            if (now == f.original) {\n                forget();", "            if (now == f.original) {"),
    ("of: what Lumen left not kept", OF, "            put(LEFT, now);\n", ""),
    ("of: given back in 3D", OF, "        if (f == null || !owes() || in3d == null || in3d) return PictureHold.SKIPPED;", "        if (f == null || !owes() || in3d == null) return PictureHold.SKIPPED;"),
    ("of: given back on an unread 3D", OF, "        if (f == null || !owes() || in3d == null || in3d) return PictureHold.SKIPPED;", "        if (f == null || !owes() || Boolean.TRUE.equals(in3d)) return PictureHold.SKIPPED;"),
    ("of: given back when nothing is owed", OF, "        if (f == null || !owes() || in3d == null || in3d) return PictureHold.SKIPPED;", "        if (f == null || in3d == null || in3d) return PictureHold.SKIPPED;"),
    ("of: the user's change overwritten", OF, "            if (now == f.original || left != NONE && now != left) {", "            if (now == f.original) {"),
    ("of: written over a stock refusal", OF, "            if (f.refused.open()) {\n                forget();\n                return PictureHold.SKIPPED;\n            }\n", ""),
    ("of: a refusal keeps it owed", OF, "            if (f.refused.open()) {\n                forget();", "            if (f.refused.open()) {"),
    ("of: the way back not read back", OF, "            if (f.read.get() != f.original) return PictureHold.FAILED;\n", ""),
    ("of: forgotten after a failed way back", OF, "            if (f.read.get() != f.original) return PictureHold.FAILED;", "            if (f.read.get() != f.original) { forget(); return PictureHold.FAILED; }"),
    ("of: still owed after the way back", OF, "            if (f.read.get() != f.original) return PictureHold.FAILED;\n            forget();", "            if (f.read.get() != f.original) return PictureHold.FAILED;"),
    ("of: the option off forgets what is owed", OF, "    public boolean option(boolean on) { return put(OPTION, on ? ON : 0); }", "    public boolean option(boolean on) { if (!on) forget(); return put(OPTION, on ? ON : 0); }"),
    ("of: the option not read back", OF, "return store != null && store.put(key, v) && store.get(key, NONE) == v;", "return store != null && store.put(key, v);"),
    ("of: a vendor that throws breaks the caller", OF, "        } catch (Exception e) {\n            return PictureHold.FAILED;\n        }", "        } catch (Exception e) {\n            throw new IllegalStateException(e);\n        }"),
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
    # the option Allow original frame rate in game mode (GameOriginalFrame)
    ("gof: on by default", GO, "    public boolean on() { return get(OPTION) == ON; }", "    public boolean on() { return get(OPTION) != 0; }"),
    ("gof: the option not read back", GO, "return store != null && store.put(key, v) && store.get(key, NONE) == v;", "return store != null && store.put(key, v);"),
    ("gof: the option off forgets what is owed", GO, "    public boolean option(boolean on) { return put(OPTION, on ? ON : 0); }", "    public boolean option(boolean on) { if (!on) put(DEBTS, 0); return put(OPTION, on ? ON : 0); }"),
    ("gof: keeps with the option off", GO, "    public boolean keeps(String where) { return on() && get(USER + where) == ON; }", "    public boolean keeps(String where) { return get(USER + where) == ON; }"),
    ("gof: keeps any user value", GO, "    public boolean keeps(String where) { return on() && get(USER + where) == ON; }", "    public boolean keeps(String where) { return on() && get(USER + where) != NONE; }"),
    ("gof: busy without a debt", GO, "    public boolean busy() { return on() || get(DEBTS) > 0; }", "    public boolean busy() { return true; }"),
    ("gof: never busy for a debt", GO, "    public boolean busy() { return on() || get(DEBTS) > 0; }", "    public boolean busy() { return on(); }"),
    ("gof: a debt forgotten keeps its count", GO, "        put(DEBTS, Math.max(0, get(DEBTS) - 1));\n", ""),
    ("gof: an unread game state looks", GO, "        if (f == null || where == null || gameOn == null) return PictureHold.SKIPPED;\n        return safely(() -> gameOn ? game(where, f) : outside(where, f));", "        if (f == null || where == null) return PictureHold.SKIPPED;\n        return safely(() -> Boolean.TRUE.equals(gameOn) ? game(where, f) : outside(where, f));"),
    ("gof: no picture key looks", GO, "        if (f == null || where == null || gameOn == null) return PictureHold.SKIPPED;", "        if (f == null || gameOn == null) return PictureHold.SKIPPED;"),
    ("gof: game and outside swapped", GO, "safely(() -> gameOn ? game(where, f) : outside(where, f));", "safely(() -> gameOn ? outside(where, f) : game(where, f));"),
    ("gof: outside reads with the option off", GO, "        if (!on()) return PictureHold.SKIPPED;\n        int user", "        int user"),
    ("gof: outside any level is the original", GO, "        int user = f.read.get() == f.original ? ON : 0;", "        int user = f.read.get() != f.off ? ON : 0;"),
    ("gof: outside writes the same value again", GO, "        if (get(USER + where) == user) return PictureHold.SAME;\n", ""),
    ("gof: outside ignores a store that refuses", GO, "        return put(USER + where, user) ? PictureHold.SAME : PictureHold.FAILED;", "        put(USER + where, user);\n        return PictureHold.SAME;"),
    ("gof: game reads with nothing to do", GO, "        if (!keep && !owes(where)) return PictureHold.SKIPPED;\n", ""),
    ("gof: game writes over the original", GO, "            if (now == f.original) return PictureHold.SAME;\n", ""),
    ("gof: game over a stock refusal", GO, "            if (f.refused.open()) return PictureHold.SKIPPED;\n", ""),
    ("gof: written before it is stored", GO, "            if (!put(LEFT + where, now) || !put(OWED + where, ON)) return PictureHold.FAILED;   // stored before the write\n", "            put(LEFT + where, now);\n            put(OWED + where, ON);\n"),
    ("gof: what the game picture had not kept", GO, "            if (!put(LEFT + where, now) || !put(OWED + where, ON)) return PictureHold.FAILED;", "            if (!put(OWED + where, ON)) return PictureHold.FAILED;"),
    ("gof: a debt not counted", GO, "            if (!had) put(DEBTS, Math.max(0, get(DEBTS)) + 1);\n", ""),
    ("gof: a debt counted twice", GO, "            if (!had) put(DEBTS, Math.max(0, get(DEBTS)) + 1);", "            put(DEBTS, Math.max(0, get(DEBTS)) + 1);"),
    ("gof: the off written instead of the original", GO, "            f.write.set(f.original);\n            int after", "            f.write.set(f.off);\n            int after"),
    ("gof: the original not read back", GO, "            if (after == f.original) return PictureHold.WRITTEN;", "            if (true) return PictureHold.WRITTEN;"),
    ("gof: a wrong landing left there", GO, "            if (after != now) f.write.set(now);                        // the vendor moved it elsewhere: its value back\n", ""),
    ("gof: owed after a refused write", GO, "            if (after != now) f.write.set(now);                        // the vendor moved it elsewhere: its value back\n            forget(where);", "            if (after != now) f.write.set(now);"),
    ("gof: a moved game picture given back anyway", GO, "        if (now != f.original) {\n            forget(where);\n            return PictureHold.SAME;\n        }\n", ""),
    ("gof: a moved game picture still owed", GO, "        if (now != f.original) {\n            forget(where);", "        if (now != f.original) {"),
    ("gof: the off given back instead of its own value", GO, "        f.write.set(left == NONE ? f.off : left);", "        f.write.set(f.off);"),
    ("gof: the give back not read back", GO, "        if (f.read.get() == f.original) return PictureHold.FAILED;\n        forget(where);", "        forget(where);"),
    ("gof: forgotten after a refused give back", GO, "        if (f.read.get() == f.original) return PictureHold.FAILED;", "        if (f.read.get() == f.original) { forget(where); return PictureHold.FAILED; }"),
    ("gof: still owed after the give back", GO, "        if (f.read.get() == f.original) return PictureHold.FAILED;\n        forget(where);", "        if (f.read.get() == f.original) return PictureHold.FAILED;"),
    ("gof: a vendor that throws breaks the caller", GO, "        } catch (Exception e) {\n            return PictureHold.FAILED;\n        }", "        } catch (Exception e) {\n            throw new IllegalStateException(e);\n        }"),
    ("gof: one key for every picture", GO, "    public static String where(int input, int hdrType) { return input + \".\" + hdrType; }", "    public static String where(int input, int hdrType) { return \"all\"; }"),
    ("gof: the HDR type not in the key", GO, "    public static String where(int input, int hdrType) { return input + \".\" + hdrType; }", "    public static String where(int input, int hdrType) { return input + \".\"; }"),
    # Full frame to black (beta): the rule, the session, the stock capture wire
    ("dynamic light: no floor in the curve", DL, "return (int) Math.round(p.floor + (FULL - p.floor) * Math.pow(x, p.gamma / 100.0));", "return (int) Math.round(FULL * Math.pow(x, p.gamma / 100.0));"),
    ("dynamic light: highlight guard ignored", DL, "double x = Math.max(0, Math.min(1, Math.max(byMean, byHigh)));", "double x = Math.max(0, Math.min(1, byMean));"),
    ("dynamic light: no scene lock", DL, "else if (dissolve || outside(med, locked)) locked = med;", "else locked = want;"),
    ("dynamic light: cut not taken", DL, "if (locked < 0 || cut) locked = want;", "if (locked < 0) locked = want;"),
    ("dynamic light: dissolve not followed", DL, "else if (dissolve || outside(med, locked)) locked = med;", "else if (outside(med, locked)) locked = med;"),
    ("dynamic light: up and down swapped", DL, "(locked > level ? t.upMs : t.downMs)", "(locked > level ? t.downMs : t.upMs)"),
    ("dynamic light: jump at the first frame", DL, "long dt = lastAt < 0 ? 0 : Math.max(0, now - lastAt);", "long dt = lastAt < 0 ? 100000 : Math.max(0, now - lastAt);"),
    ("dynamic light: reset keeps the level", DL, "        level = FULL;\n        lastAt = -1;\n    }\n\n    private boolean outside", "        lastAt = -1;\n    }\n\n    private boolean outside"),
    ("dynamic light: default deep floor 100", DL, "new Preset(\"deep\", 0, 300, 120, 650)", "new Preset(\"deep\", 100, 300, 120, 650)"),
    ("dynamic light run: floor not applied", DR, "int want = Math.max(t.floor, (int) ((long) u * rel / DynamicLight.FULL));", "int want = (int) ((long) u * rel / DynamicLight.FULL);"),
    ("dynamic light run: above the user's light", DR, "        if (want > u) want = u;\n", ""),
    ("dynamic light run: journal after the write", DR, "                if (want < u) journal.owe(true);\n                light.set(want);", "                light.set(want);\n                if (want < u) journal.owe(true);"),
    ("dynamic light run: no write limit", DR, "        if (writtenAt >= 0 && now - writtenAt < t.writeMs) return;\n", ""),
    ("dynamic light run: pause keeps the dim light", DR, "                if (journal.owed()) relight(\"pause\");\n", ""),
    ("dynamic light run: failures keep the dim light", DR, "            end(true);\n            return t.retryMs;", "            end(false);\n            return t.retryMs;"),
    ("dynamic light run: no watchdog", DR, "        if (!journal.owed() || at < 0 || now - at < t.staleMs) return false;", "        if (true) return false;"),
    ("dynamic light run: crash without the light", DR, "                if (journal.owed()) light.restore();\n                journal.owe(false);\n            } catch (Throwable ignored) {", "            } catch (Throwable ignored) {"),
    ("dynamic light run: stop keeps the dim light", DR, "        thread = null;\n        if (relight) restore();", "        thread = null;"),
    ("dynamic light run: user light never read again", DR, "if (user >= 0 && userAt >= 0 && now - userAt < USER_MS) return user;", "if (user >= 0) return user;"),
    ("frame stats: bars not capped", FS, "                top = Math.min(top, maxBar);                       // a dark picture under its bars is picture, not bar\n", ""),
    ("frame stats: no subtitle band", FS, "sceneBottom = bottom - (int) ((long) rows * Math.max(0, Math.min(500, subtitlePermille)) / 1000);", "sceneBottom = bottom;"),
    ("frame stats: bars in the scene", FS, "boolean content = stats && !allBars && y >= top && y <= bottom;", "boolean content = stats && !allBars && y <= bottom;"),
    # the one pass of Lumen Core's capture thread (FrameStats.scan): the dynamic black's peak and white count,
    # the lit pixels as VssWire counted them; DynamicLightRun.active (what the module holds for the rule follows the pause)
    ("frame stats: peak by luma", FS, "                int m = Math.max(r, Math.max(g, bl));", "                int m = (54 * r + 183 * g + 19 * bl) >> 8;"),
    ("frame stats: white counts warm lights", FS, "if (m >= WHITE_MIN && 10 * (r - bl) <= WHITE_WARM_TENTHS * r) white++;", "if (m >= WHITE_MIN) white++;"),
    ("frame stats: white from 240", FS, "public static final int WHITE_MIN = 250;", "public static final int WHITE_MIN = 240;"),
    ("frame stats: peak without the subtitle band", FS, "                brightest[m]++;", "                if (scene) brightest[m]++;"),
    ("frame stats: peak area 0.5 %", FS, "public static final int PEAK_AREA = 5;", "public static final int PEAK_AREA = 50;"),
    ("frame stats: peak at the bin", FS, "            if (acc * 10000L >= (long) PEAK_AREA * area) return c;", "            if (acc * 10000L >= (long) PEAK_AREA * area) return c | 7;"),
    ("frame stats: area without the band", FS, "            if (content) area += w;", "            if (scene) area += w;"),
    ("frame stats: scene luma swapped", FS, "                    int l = (54 * r + 183 * g + 19 * bl) >> 8;", "                    int l = (54 * bl + 183 * g + 19 * r) >> 8;"),
    ("frame stats: lit past the allowance", FS, "                    } else if (++lit > allow) {", "                    } else if (++lit > allow + 1) {"),
    ("frame stats: noise not a picture", FS, "                    if (m > noiseMax) {", "                    if (false) {"),
    ("frame stats: lit only in the picture", FS, "            if (decided && !content) continue;", "            if (!content) continue;"),
    ("frame stats: lit over the black level", FS, "                if (!decided && m > black) {", "                if (!decided && m >= black) {"),
    ("dynamic light active: ignores the pause", DR, "public synchronized boolean active() { return thread != null && !paused; }", "public synchronized boolean active() { return thread != null; }"),
    ("dynamic light active: without a session", DR, "public synchronized boolean active() { return thread != null && !paused; }", "public synchronized boolean active() { return !paused; }"),
    ("frame stats: luma without green weight", FS, "return (54 * (px & 0xff) + 183 * ((px >>> 8) & 0xff) + 19 * ((px >>> 16) & 0xff)) >> 8;", "return (54 * (px & 0xff) + 19 * ((px >>> 8) & 0xff) + 183 * ((px >>> 16) & 0xff)) >> 8;"),
    ("frame stats: distance always near", FS, "return (int) Math.min(1000, d / 2000);", "return (int) Math.min(1000, d / 20000);"),
    ("black frame: off one frame early", BF, "if (black < t.frames || off) return Act.NONE;", "if (black < t.frames - 1 || off) return Act.NONE;"),
    ("black frame: off one frame late", BF, "if (black < t.frames) black++;", "if (black <= t.frames) black++;\n        if (black == t.frames) return Act.NONE;"),
    ("black frame: allowance exclusive", BF, "return lit >= 0 && lit <= allowance; }", "return lit >= 0 && lit < allowance; }"),
    ("black frame: allowance not scaled to the capture", BF, "return (int) ((long) noisePx * w * h / REF_PIXELS);", "return noisePx;"),
    ("black frame: default preset strict", BF, "DEFAULT = new Tuning(Level.VIDEO_BLACK,", "DEFAULT = new Tuning(Level.STRICT,"),
    ("black frame: preset row ignored", BF, "                    preset = kv[1];\n", ""),
    ("black frame: level rows ignored", BF, "                    if (l != null) {", "                    if (false) {"),
    ("black frame: level range unchecked", BF, "if (black < 0 || black > 64 || noiseMax < black || noiseMax > 254 || noisePx < 0 || noisePx > 20000) {", "if (false) {"),
    ("black frame: unknown preset not named", BF, "if (found == null) bad.add(\"black_frame.tsv: no level named \" + preset);\n                else chosen = found;", "if (found != null) chosen = found;"),
    ("black frame: no arm latch", BF, "        if (!armed) return Act.NONE;\n", ""),
    ("black frame: a picture does not reset the count", BF, "            black = 0;\n            armed = true;", "            armed = true;"),
    ("black frame: picture never relights", BF, "            off = false;\n            return Act.ON;\n        }\n        if (!armed)", "            return Act.NONE;\n        }\n        if (!armed)"),
    ("black frame: failed capture counts as black", BF, "        if (lit < 0) return stop();", "        if (lit < 0) lit = 0;"),
    ("black frame: stop keeps it off", BF, "        if (!off) return Act.NONE;\n        off = false;\n        return Act.ON;\n    }\n\n    /** Whether", "        return Act.NONE;\n    }\n\n    /** Whether"),
    ("black frame: option not read back", BF, "return store != null && store.put(OPTION, v) && store.get(OPTION, -1) == v;", "return store != null && store.put(OPTION, v);"),
    ("black frame: tuning range ignored", BF, "if (n < range[i][0] || n > range[i][1])", "if (false)"),
    ("black frame run: no mark before the light goes off", BR, "        owed.owe(true);\n        try {\n            light.off();", "        try {\n            light.off();"),
    ("black frame run: user's light off ignored", BR, "            } else if (light.userOff()) {\n                rule.stop();", "            } else if (false) {\n                rule.stop();"),
    ("black frame run: relight under the user's off", BR, "            if (light.userOff()) {\n                owed.owe(false);\n                return;\n            }\n", ""),
    ("black frame run: first failure ends the session", BR, "if (++fails < t.errors) return t.frameMs;", "if (++fails < 1) return t.frameMs;"),
    ("black frame run: failures never end the session", BR, "if (++fails < t.errors) return t.frameMs;", "if (++fails > 0) return t.frameMs;"),
    ("black frame run: session end leaves it off", BR, "        if (relight) release(\"session end\");", "        if (false) release(\"session end\");"),
    ("black frame run: restore does nothing", BR, "        if (owed.owed()) relight(\"restore\");", "        if (false) relight(\"restore\");"),
    ("black frame run: no boot restore", BR, "        else if (boot) relight(\"boot\");", ""),
    ("black frame run: light off failure not given back", BR, "            rule.stop();\n            relight(\"light off failed\");", "            rule.stop();"),
    ("black frame run: watchdog never fires", BR, "        if (since <= t.staleMs) return t.staleMs - since + 1;", "        if (true) return t.staleMs - since + 1;"),
    ("black frame run: watchdog at twice stale_ms", BR, "        if (since <= t.staleMs) return", "        if (since <= 2L * t.staleMs) return"),
    ("black frame run: watchdog clock not moved by frames", BR, "        lastFrameAt = clock.now();\n        captured++;", "        captured++;"),
    ("black frame run: watchdog ignores a mark", BR, "        if (rule.off() || owed.owed()) {", "        if (rule.off()) {"),
    ("black frame run: option off waits for the loop", BR, "        if (relight) release(\"option off\");", ""),
    ("black frame run: a stopped session still switches", BR, "            if (session != mine) {\n                rule.stop();", "            if (false) {\n                rule.stop();"),
    ("black frame run: release forgets a mark", BR, "            if (wasOff || owed.owed()) relight(why);", "            if (wasOff) relight(why);"),
    ("frame stats: the bright area's level is the bin's low end", FS, "            if (n >= need) return b * 8 + 4;",
     "            if (n >= need) return b * 8;"),
    ("frame stats: an empty scene counts as bright", FS, "        long need = Math.max(1L, (long) pixels * Math.max(0, perTenThousand) / 10000L);",
     "        long need = (long) pixels * Math.max(0, perTenThousand) / 10000L;"),
    ("black frame: option on by default", BF, "return store != null && store.get(OPTION, 0) == 1;",
     "return store != null && store.get(OPTION, 1) == 1;"),
    ("black frame run: release keeps the rule armed", BR, "            boolean wasOff = rule.stop() == BlackFrame.Act.ON;", "            boolean wasOff = rule.off();"),
    ("black frame run: crash does not relight", BR, "                release(\"app crash\");", ""),
    ("black frame run: crash swallowed", BR, "            if (next != null) next.uncaughtException(th, e);", ""),
    ("vss wire: 16 is lit", VW, "if (m <= black) continue;", "if (m < black) continue;"),
    ("vss wire: a subtitle pixel is noise", VW, "                if (m > noiseMax) return BlackFrame.PICTURE;\n", ""),
    ("vss wire: the count never stops", VW, "if (++lit > allow) return lit;", "++lit;"),
    ("vss wire: crop of the stock client", VW, "static final int CROP_W = 3840, CROP_H = 2160;", "static final int CROP_W = 1920, CROP_H = 1080;"),
    ("vss wire: no parcelable size", VW, "        o.seek(at);\n        o.i32(end - at);", "        o.seek(at);\n        o.i32(0);"),
    ("vss wire: asks for the word RGBA8888 (bytes A B G R)", VW, "REQUEST = ABGR8888;", "REQUEST = RGBA8888;"),
    ("vss wire: ABGR8888 alpha counts", VW, "case ABGR8888: return new Layout(format, 4, 0, 8, 16);", "case ABGR8888: return new Layout(format, 4, 0, 8, 24);"),
    ("vss wire: ARGB8888 alpha counts", VW, "case ARGB8888: return new Layout(format, 4, 16, 8, 0);", "case ARGB8888: return new Layout(format, 4, 24, 8, 0);"),
    ("vss wire: RGBA8888 read as R G B A", VW, "case RGBA8888: return new Layout(format, 4, 24, 16, 8);", "case RGBA8888: return new Layout(format, 4, 0, 8, 16);"),
    ("vss wire: BGRA8888 alpha counts", VW, "case BGRA8888: return new Layout(format, 4, 8, 16, 24);", "case BGRA8888: return new Layout(format, 4, 0, 16, 24);"),
    ("vss wire: YUV422 read as RGB", VW, "public boolean rgb() { return bpp == 4; }", "public boolean rgb() { return true; }"),
    ("vss wire: yuv black always 0", VW, "int base = rgb ? 0 : luma.base;", "int base = 0;"),
    ("vss wire: yuv black unbounded", VW, "this.base = Math.min(16, floor);", "this.base = floor;"),
    ("vss wire: yuv chroma read as luma", VW, "int at = even >= odd ? 0 : 1;", "int at = even >= odd ? 1 : 0;"),
    ("vss wire: yuv second pixel of a pair not read", VW, "m = (b.get(row + (x >> 1) * 4 + luma.at + ((x & 1) << 1)) & 0xff) - base;", "m = (b.get(row + (x >> 1) * 4 + luma.at) & 0xff) - base;"),
    ("vss wire: the reply's format ignored", VW, "        Layout r = Layout.of(reply[3]);\n        return r == null ? a : r;", "        return a;"),
    ("vss wire: an unfilled reply trusted", VW, "reply[1] <= 0 || reply[2] <= 0 || ", ""),
    ("vss wire: the reply's format not read", VW, "return new int[]{ret, f[2], f[3], f[4]};", "return new int[]{ret, f[2], f[3], -1};"),
    ("vss wire: probe of the first pixel", VW, "int c = (h / 2) * pitch + (l.rgb() ? (w / 2) * 4 : (w / 4) * 4);", "int c = 0;"),
    ("black frame run: an interrupt gives up the light lock", BR, "                    interrupted = true;                     // the flag is cleared now: wait again for the rest\n", "                    interrupted = true;\n                    break;\n"),
    ("black frame run: a stop's interrupt lost", BR, "            if (interrupted) Thread.currentThread().interrupt();\n", ""),
    ("vss wire: rows past the first not read", VW, "            int row = y * pitch;", "            int row = 0;"),
    ("vss wire: no padding of the flat buffer", VW, "in.seek(start + ((len + 3) & ~3));", "in.seek(start + len);"),
    ("vss wire: capture ret read before its output info", VW, "int ret = in.pos() - start < size ? in.i32() : -1;", "int ret = 0;"),
    # the fade (2026-12-15): dims before the off, the rise after the on, every way back gives a held dim back
    ("black frame fade: no fade", BR, "            if (!fadeOut()) lightOff();", "            lightOff();"),
    ("black frame fade: steps do not halve", BR, "fadeStep((level >= 0 ? level : fadeUser) / 2)", "fadeStep((level >= 0 ? level : fadeUser) / 3)"),
    ("black frame fade: never off at its end", BR, "            lightOff();\n            return;\n        }\n        int n", "            return;\n        }\n        int n"),
    ("black frame fade: steps not paced", BR, "        if (clock.now() < fadeAt) return;\n", ""),
    ("black frame fade: a refused step taken", BR, "        if (!taken) return false;\n", ""),
    ("black frame fade: on during a fade short of the off", BR, "                if (!neverOff) light.on();", "                light.on();"),
    ("black frame fade: no rise", BR, "            if (\"picture\".equals(why) && level > 0 && t.steps(t.fadeInMs) > 0) {", "            if (false) {"),
    ("black frame fade: the rise starts at the user's light", BR, "                fadeLow = level;", "                fadeLow = fadeUser;"),
    ("black frame fade: the rise never ends", BR, "        giveBackDim();\n    }\n\n    /** Step {@code k}", "    }\n\n    /** Step {@code k}"),
    ("black frame fade: a relight keeps the dim", BR, "            if (!fadingIn) giveBackDim();\n", ""),
    ("black frame fade: a release keeps a rise's dim", BR, "            else giveBackDim();", ""),
    ("black frame fade: the watchdog ignores a rise", BR, "        } else if (level >= 0) {\n            release(\"watchdog\");", "        } else if (false) {\n            release(\"watchdog\");"),
    ("black frame fade: the user's off keeps the dim", BR, "                owed.owe(false);\n                giveBackDim();\n", "                owed.owe(false);\n"),
    ("black frame fade: a step faster than Core's pace", BF, "{0, 1000}, {0, 1000}, {80, 500}};", "{0, 1000}, {0, 1000}, {1, 500}};"),
]


def main():
    base = subprocess.run(["sh", os.path.join(HERE, "run.sh")], capture_output=True, text=True)
    if base.returncode != 0:
        print("the unmutated module is red already: fix test/run.sh first")
        print(base.stdout[-2000:])
        sys.exit(2)
    only = sys.argv[sys.argv.index("-k") + 1] if "-k" in sys.argv else None
    mutants = [m for m in MUTANTS if only is None or only in m[0]]
    killed, survived = 0, []
    for name, rel, old, new in mutants:
        tmp = tempfile.mkdtemp(prefix="lumen_aipq_mut.")
        try:
            dst = os.path.join(tmp, "gsi", "vendors", "xgimi", "modules", "lumen-aipq")
            shutil.copytree(MOD, dst)
            # ThreeDOriginalFrameTest checks with the shared lumen-testkit
            shutil.copytree(os.path.join(MOD, "..", "..", "..", "..", "apps", "core", "lumen-testkit"),
                            os.path.join(tmp, "gsi", "apps", "core", "lumen-testkit"))
            # the vendor-neutral light rules (Turn off light on black frames, Dynamic laser) and OptionStore
            shutil.copytree(os.path.join(MOD, "..", "..", "..", "..", "apps", "core", "lumen-light-rules"),
                            os.path.join(tmp, "gsi", "apps", "core", "lumen-light-rules"))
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
    print("lumen-aipq mutants: %d killed, %d survived of %d" % (killed, len(survived), len(mutants)))
    sys.exit(1 if survived else 0)


main()
