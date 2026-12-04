// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ThreeDBlack (the option Turn off DBLE in 3D) on a recording vendor that keeps DBLE per key (input, picture mode,
 * video type) as the stock one does: off = nothing read or written; on = DBLE off at the start of glasses 3D through
 * the row's own setter, given back exactly (switch and level) on the same key when 3D ends, the user's own change
 * kept, and the option Same contrast and DBLE everywhere (PictureHold) never touching DBLE in 3D nor taking the 3D off
 * as the user's value.
 */
public final class ThreeDBlackTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failed++;
    }

    /** The vendor: DBLE switch and level stored per key input-mode-hdr, every call logged. */
    static final class Vendor {
        final List<String> log = new ArrayList<>();
        final Map<String, Integer> sw = new HashMap<>(), level = new HashMap<>();
        int input, mode = 9, hdr, format3d = 1;
        boolean swTakes = true, levelTakes = true, open = true;
        /** what the vendor does to the level when the switch goes off (the stock database keeps it: no change) */
        Integer levelOnOff;

        String key() { return input + "-" + mode + "-" + hdr; }

        int sw() { return sw.getOrDefault(key(), 1); }

        int level() { return level.getOrDefault(key(), 3); }

        int getSw() { log.add("get switch " + key()); return sw(); }

        void setSw(int v) {
            log.add("set switch " + v + " " + key());
            if (!swTakes) return;
            sw.put(key(), v);
            if (v == 0 && levelOnOff != null) level.put(key(), levelOnOff);
        }

        int getLevel() { log.add("get level " + key()); return level(); }

        void setLevel(int v) {
            log.add("set level " + v + " " + key());
            if (levelTakes) level.put(key(), v);
        }

        int input() { log.add("get input"); return input; }

        int mode() { log.add("get mode"); return mode; }

        int hdr() { log.add("get hdr"); return hdr; }

        boolean in3d() { log.add("get 3d"); return format3d != 1; }

        boolean writes() {
            for (String l : log) if (l.startsWith("set ")) return true;
            return false;
        }
    }

    static final class MapStore implements PictureHold.Store {
        final Map<String, Integer> m = new HashMap<>();
        boolean takes = true;

        @Override public int get(String key, int none) { return m.getOrDefault(key, none); }

        @Override public boolean put(String key, int value) {
            if (takes) m.put(key, value);
            return takes;
        }
    }

    private static Vendor v;
    private static MapStore store;
    private static PictureHold hold;
    private static ThreeDBlack t;
    private static ThreeDBlack.Dble d;

    private static void fresh() {
        v = new Vendor();
        store = new MapStore();
        hold = new PictureHold(store);
        t = new ThreeDBlack(hold, store);
        PictureHold.Field dble = new PictureHold.Field("dynamic_black", () -> v.open,
                new PictureHold.Part(v::getSw, v::setSw, 0, 1), new PictureHold.Part(v::getLevel, v::setLevel, 1, 3));
        d = new ThreeDBlack.Dble(dble, v::in3d, v::input, v::mode, v::hdr);
    }

    /** 3D for glasses starts (the family read it back on): the vendor's format, then the engine's look. */
    private static int start() {
        v.format3d = 2;
        return t.look(true, d);
    }

    /** 3D ends (Lumen sent Off, the video ended, the vendor closed it): the vendor's format, then the look. */
    private static int stop() {
        v.format3d = 1;
        return t.look(false, d);
    }

    private static int check(PictureHold.Field f) {
        try {
            return hold.check(f);
        } catch (Exception e) {
            return PictureHold.FAILED;
        }
    }

    public static void main(String[] a) throws Exception {
        // ---- off (the default): stock, nothing read or written
        fresh();
        check(!t.on() && !t.active(), "off by default: not on, nothing owed");
        check(start() == PictureHold.SKIPPED && v.log.isEmpty() && v.sw() == 1, "off: 3D starts, nothing read or written");
        check(stop() == PictureHold.SKIPPED && v.log.isEmpty(), "off: 3D ends, nothing read or written");

        // ---- on: off at the start of 3D through the row's setter, back exactly at its end
        fresh();
        check(t.option(true) && t.on() && t.active() && Integer.valueOf(1).equals(store.m.get(ThreeDBlack.OPTION)),
                "option on: stored and read back");
        v.level.put(v.key(), 3);
        check(start() == PictureHold.WRITTEN && v.sw() == 0 && v.level() == 3, "on: 3D starts with DBLE on: DBLE off, level untouched");
        check(v.log.contains("set switch 0 0-9-0") && !v.log.toString().contains("set level"),
                "  through the row's own setter (switch 0), nothing else written " + v.log);
        check(v.log.indexOf("get input") < v.log.indexOf("set switch 0 0-9-0")
                && v.log.indexOf("get mode") < v.log.indexOf("set switch 0 0-9-0")
                && v.log.indexOf("get hdr") < v.log.indexOf("set switch 0 0-9-0"), "  the key read before the write");
        check(v.log.get(v.log.size() - 1).equals("get switch 0-9-0"), "  the write read back");
        check(t.active() && store.m.containsValue(3), "  the state and the level remembered (owed back)");
        v.log.clear();
        check(start() == PictureHold.SKIPPED && v.log.isEmpty(), "the same 3D session (another read back): nothing read or written");
        check(stop() == PictureHold.WRITTEN && v.sw() == 1 && v.level() == 3, "3D ends: DBLE back on with its level");
        check(v.log.contains("set switch 1 0-9-0") && !v.log.toString().contains("set level"), "  only the switch written (level as stored) " + v.log);
        check(t.on() && !t.owesAny(), "  nothing owed any more");
        v.log.clear();
        check(stop() == PictureHold.SKIPPED && v.log.isEmpty(), "2D again: nothing read or written");

        // ---- the exact level: the vendor moved it while DBLE was off
        fresh();
        t.option(true);
        v.level.put(v.key(), 3);
        v.levelOnOff = 1;
        start();
        check(v.level() == 1, "a vendor that drops the level with the switch: low in 3D");
        v.log.clear();
        check(stop() == PictureHold.WRITTEN && v.sw() == 1 && v.level() == 3 && v.log.contains("set level 3 0-9-0"),
                "3D ends: switch, then the stored level (high) written and read back " + v.log);
        check(v.log.indexOf("set switch 1 0-9-0") < v.log.indexOf("set level 3 0-9-0"), "  switch before level");
        fresh();
        t.option(true);
        v.level.put(v.key(), 1);
        v.levelOnOff = 3;
        start();
        stop();
        check(v.sw() == 1 && v.level() == 1, "the low level comes back as low");

        // ---- DBLE already off, the gate closed, an odd value: nothing to give back
        fresh();
        t.option(true);
        v.sw.put(v.key(), 0);
        check(start() == PictureHold.SAME && !v.writes() && !t.owesAny(), "DBLE already off at the start: nothing written, nothing owed");
        v.log.clear();
        check(stop() == PictureHold.SKIPPED && v.log.isEmpty() && v.sw() == 0, "  and nothing at the end");
        fresh();
        t.option(true);
        v.open = false;
        check(start() == PictureHold.SKIPPED && !v.writes() && v.sw() == 1, "a picture mode the stock row refuses DBLE in: left alone");
        fresh();
        t.option(true);
        start();
        v.open = false;
        v.log.clear();
        check(stop() == PictureHold.SKIPPED && !v.writes() && v.sw() == 0 && t.owesAny(), "the stock row refuses DBLE at the end: not written, still owed");
        v.open = true;
        check(t.look(false, d) == PictureHold.WRITTEN && v.sw() == 1, "  allowed again: given back");
        fresh();
        t.option(true);
        v.sw.put(v.key(), 2);
        check(start() == PictureHold.SAME && !v.writes() && v.sw() == 2, "a switch value the stock row never writes: left alone");
        fresh();
        t.option(true);
        v.level.put(v.key(), 2);
        start();
        v.level.put(v.key(), 1);
        stop();
        check(v.sw() == 1 && v.level() == 1 && !v.log.toString().contains("set level"), "a level the stock row never writes: not given back");

        // ---- the user's own change in 3D wins
        fresh();
        t.option(true);
        start();
        v.sw.put(v.key(), 1);                                       // the user switched DBLE on in 3D
        v.log.clear();
        check(start() == PictureHold.SKIPPED && v.sw() == 1 && !v.writes(), "the user switches DBLE on in 3D: not switched off again");
        check(stop() == PictureHold.SAME && v.sw() == 1 && !v.writes() && !t.owesAny(), "  3D ends: his DBLE stays, nothing owed");

        // ---- per key: given back only where it was taken
        fresh();
        t.option(true);
        v.input = 0;
        start();
        v.format3d = 1;
        v.input = 1;                                                 // the vendor closed 3D on an input change
        v.log.clear();
        check(t.look(false, d) == PictureHold.SKIPPED && v.sw() == 1 && !v.writes() && t.owesAny(),
                "3D ends on another input: nothing written there, still owed");
        check(v.sw.get("0-9-0") == 0, "  the first input keeps the 3D off meanwhile");
        v.hdr = 1;
        v.input = 0;
        check(t.look(false, d) == PictureHold.SKIPPED && !v.writes() && t.owesAny(), "  HDR10 on the first input: another key, nothing written");
        v.hdr = 0;
        v.mode = 1;
        check(t.look(false, d) == PictureHold.SKIPPED && !v.writes(), "  another picture mode: nothing written");
        v.mode = 9;
        check(t.look(false, d) == PictureHold.WRITTEN && v.sw.get("0-9-0") == 1 && !t.owesAny(), "  back on the same key: given back");
        // two keys owed at once
        fresh();
        t.option(true);
        start();
        v.format3d = 1;
        v.input = 1;
        t.look(false, d);
        v.sw.put(v.key(), 1);
        check(start() == PictureHold.WRITTEN && v.sw.get("1-9-0") == 0 && v.sw.get("0-9-0") == 0, "3D on a second input: its DBLE off too");
        check(stop() == PictureHold.WRITTEN && v.sw.get("1-9-0") == 1 && v.sw.get("0-9-0") == 0 && t.owesAny(),
                "  3D ends there: that one back, the first still owed");
        v.input = 0;
        check(stop() == PictureHold.WRITTEN && v.sw.get("0-9-0") == 1 && !t.owesAny(), "  the first input again: back too");

        // ---- the option off in 3D: what was taken still comes back; on in 3D: off at once
        fresh();
        t.option(true);
        start();
        check(t.option(false) && !t.on() && t.active(), "option off in 3D: off, still owed");
        check(stop() == PictureHold.WRITTEN && v.sw() == 1 && !t.active(), "  3D ends: given back, nothing left");
        fresh();
        check(start() == PictureHold.SKIPPED && v.sw() == 1, "option off: 3D starts, DBLE stays");
        t.option(true);
        check(start() == PictureHold.WRITTEN && v.sw() == 0, "  the option switched on in 3D: DBLE off at the next look");
        stop();
        check(v.sw() == 1, "  and back at the end");

        // ---- the app restarted in 3D (a new engine on the same store)
        fresh();
        t.option(true);
        start();
        t = new ThreeDBlack(hold, store);
        v.log.clear();
        check(t.look(true, d) == PictureHold.SKIPPED && !v.writes(), "restart in 3D with DBLE owed: nothing written twice");
        check(stop() == PictureHold.WRITTEN && v.sw() == 1, "  3D ends: given back");
        fresh();
        store.m.put(ThreeDBlack.OPTION, 1);
        v.format3d = 2;
        check(t.look(true, d) == PictureHold.WRITTEN && v.sw() == 0, "the first look of a new engine in 3D with DBLE on: off");

        // ---- failures
        fresh();
        t.option(true);
        v.swTakes = false;
        check(start() == PictureHold.FAILED && v.sw() == 1 && !t.owesAny(), "a vendor that refuses the off: FAILED, nothing owed");
        fresh();
        t.option(true);
        start();
        v.swTakes = false;
        check(stop() == PictureHold.FAILED && t.owesAny(), "a vendor that refuses the way back: FAILED, still owed");
        v.swTakes = true;
        check(t.look(false, d) == PictureHold.WRITTEN && v.sw() == 1 && !t.owesAny(), "  the next look gives it back");
        fresh();
        t.option(true);
        store.takes = false;
        check(start() == PictureHold.FAILED && v.sw() == 1 && !v.writes(), "a store that takes nothing: DBLE not touched");
        fresh();
        store.takes = false;
        check(!new ThreeDBlack(hold, store).option(false), "a store that does not take the option: false");
        PictureHold none = new PictureHold(null);
        ThreeDBlack noStore = new ThreeDBlack(none, null);
        check(!noStore.on() && !noStore.option(true) && noStore.look(true, d) == PictureHold.SKIPPED, "no store: off, takes nothing");
        fresh();
        t.option(true);
        for (int i = 0; i < ThreeDBlack.SLOTS; i++) {
            v.input = i;
            start();
            v.format3d = 1;
            v.input = 100 + i;                                      // 3D closed on an input change: owed on input i
            t.look(false, d);
        }
        check(v.sw.get("0-9-0") == 0 && v.sw.get((ThreeDBlack.SLOTS - 1) + "-9-0") == 0, "four inputs owed at once");
        v.input = 50;
        v.log.clear();
        check(start() == PictureHold.FAILED && v.sw() == 1 && !v.writes(), "every slot owed: no new 3D off (it could not come back)");
        PictureHold.Field boom = new PictureHold.Field("dynamic_black", () -> { throw new IllegalStateException("down"); },
                new PictureHold.Part(() -> 1, x -> { }, 0, 1));
        fresh();
        t.option(true);
        check(t.look(true, new ThreeDBlack.Dble(boom, v::in3d, v::input)) == PictureHold.FAILED, "a vendor that throws: FAILED");

        // ---- Same contrast and DBLE everywhere: never in 3D, the 3D off never taken as the user's value
        fresh();
        PictureHold.Field held = t.held(d);
        hold.option(true, held);
        check(Integer.valueOf(1).equals(store.m.get("dynamic_black#0")), "hold on in 2D: DBLE held on");
        t.option(true);
        start();
        v.log.clear();
        check(check(held) == PictureHold.SKIPPED && v.sw() == 0 && !v.writes(), "hold check in 3D: DBLE not written back on");
        v.sw.put(v.key(), 0);
        hold.chose(held);
        check(Integer.valueOf(1).equals(store.m.get("dynamic_black#0")), "  a DBLE change in 3D is not the value everywhere");
        stop();
        check(v.sw() == 1 && Integer.valueOf(1).equals(store.m.get("dynamic_black#0")), "3D ends: DBLE back on, still held on");
        v.sw.put(v.key(), 0);
        check(check(held) == PictureHold.WRITTEN && v.sw() == 1, "  the hold works again in 2D");
        // the hold switched on in 3D: DBLE held only after 3D, as given back
        fresh();
        held = t.held(d);
        t.option(true);
        start();
        hold.option(true, held);
        check(!store.m.containsKey("dynamic_black#0"), "hold switched on in 3D: DBLE not held yet");
        check(check(held) == PictureHold.SKIPPED && !store.m.containsKey("dynamic_black#0"), "  a check in 3D holds nothing");
        stop();
        check(v.sw() == 1 && Integer.valueOf(1).equals(store.m.get("dynamic_black#0")),
                "3D ends: given back first, then held as on (never the 3D off)");
        // owed on the key on screen: the hold leaves it
        fresh();
        held = t.held(d);
        hold.option(true, held);
        t.option(true);
        start();
        v.swTakes = false;
        stop();
        v.swTakes = true;
        v.log.clear();
        check(t.owesAny() && check(held) == PictureHold.SKIPPED && !v.writes(), "owed on the key on screen: the hold does not write");
        // the end of 3D brings the held value back at once (a DBLE change made in 3D stays in 3D)
        fresh();
        held = t.held(d);
        hold.option(true, held);
        start();                                                    // option off: no 3D off
        v.sw.put(v.key(), 0);                                       // the user switched DBLE off for the glasses
        v.log.clear();
        check(check(held) == PictureHold.SKIPPED && v.sw() == 0 && !v.writes(),
                "option off, hold on: a check in 3D leaves the user's DBLE off (nothing owed, 3D alone closes it)");
        check(stop() == PictureHold.SKIPPED && v.sw() == 1, "option off, hold on: 3D ends, the held DBLE back at once");
        fresh();
        held = t.held(d);
        start();
        v.sw.put(v.key(), 0);
        stop();
        check(v.sw() == 0, "both off: the user's DBLE change stays (stock)");

        // ---- the triggers of the families: also while only this option is on or something is owed
        fresh();
        List<Long> later = new ArrayList<>();
        hold.onTvEvent(5, "picturemode:9", later::add);
        hold.screenOn(later::add);
        check(later.isEmpty(), "both options off, nothing owed: no trigger schedules a check");
        t.option(true);
        hold.onTvEvent(5, "picturemode:9", later::add);
        hold.screenOn(later::add);
        check(later.equals(List.of(300L, 1500L, 300L, 1500L)), "this option on: event 5 and the screen on schedule the checks");
        later.clear();
        hold.onTvEvent(0, "status:1", later::add);
        check(later.isEmpty(), "  other events: none");
        start();
        t.option(false);
        hold.screenOn(later::add);
        check(later.size() == 2, "option off but owed: the checks still run");

        System.out.println(failed == 0 ? "ThreeDBlackTest: all green" : "ThreeDBlackTest: " + failed + " failed");
        if (failed != 0) System.exit(1);
    }
}
