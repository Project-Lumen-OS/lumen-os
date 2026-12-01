// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PictureHold (the option Same contrast and DBLE everywhere) on a recording vendor: off = nothing read or written; on = the
 * values on screen held (where the gate is open, stock values only), every moved part written back in order and read
 * back, nothing for a closed gate or a value the stock row does not write, the user's last change held, the triggers.
 */
public final class PictureHoldTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failed++;
    }

    /** A vendor value with its log; {@code takes} false = a write the vendor refuses. */
    static final class Value {
        int v;
        boolean takes = true;
        final List<String> log;
        final String name;

        Value(String name, int v, List<String> log) {
            this.name = name;
            this.v = v;
            this.log = log;
        }

        int get() { log.add("get " + name); return v; }

        void set(int x) { log.add("set " + name + " " + x); if (takes) v = x; }
    }

    static final class MapStore implements PictureHold.Store {
        final Map<String, Integer> m = new HashMap<>();
        boolean takes = true, lies;

        @Override public int get(String key, int none) { return m.getOrDefault(key, none); }

        @Override public boolean put(String key, int value) {
            if (takes && !lies) m.put(key, value);
            return takes;
        }
    }

    public static void main(String[] a) throws Exception {
        List<String> log = new ArrayList<>();
        Value sw = new Value("switch", 1, log), level = new Value("level", 3, log), ai = new Value("ai", 0, log);
        boolean[] open = {true};
        PictureHold.Field black = new PictureHold.Field("black", () -> open[0],
                new PictureHold.Part(sw::get, sw::set, 0, 1), new PictureHold.Part(level::get, level::set, 1, 3));
        PictureHold.Field aiF = new PictureHold.Field("ai", () -> true, new PictureHold.Part(ai::get, ai::set, 0, 1));
        MapStore store = new MapStore();
        PictureHold h = new PictureHold(store);

        check(!h.on() && h.check(black) == PictureHold.SKIPPED && log.isEmpty(), "off (nothing stored): a check reads nothing");
        check(h.checkAll(black, aiF) == PictureHold.SKIPPED && log.isEmpty(), "off: checkAll reads nothing");
        h.chose(black);
        check(log.isEmpty() && store.m.isEmpty(), "off: a row change holds nothing");

        check(h.option(true, black, aiF) && h.on(), "option on: stored");
        check(store.m.get("black#0") == 1 && store.m.get("black#1") == 3 && store.m.get("ai#0") == 0,
                "option on: every part held as on screen");
        log.clear();
        check(h.check(black) == PictureHold.SAME && !log.toString().contains("set"), "as held: SAME, nothing written");

        sw.v = 0;
        level.v = 1;
        log.clear();
        check(h.check(black) == PictureHold.WRITTEN && sw.v == 1 && level.v == 3, "both parts moved: both written back");
        check(log.toString().equals("[get switch, set switch 1, get switch, get level, set level 3, get level]"),
                "the order: read, write, read back, switch before level " + log);

        level.v = 1;
        log.clear();
        check(h.check(black) == PictureHold.WRITTEN && !log.contains("set switch 1"), "only the moved part is written");

        sw.v = 2;
        level.v = 1;
        log.clear();
        check(h.check(black) == PictureHold.SKIPPED && sw.v == 2 && level.v == 1, "a value the stock row does not write: left alone");
        sw.v = 1;

        open[0] = false;
        level.v = 1;
        log.clear();
        check(h.check(black) == PictureHold.SKIPPED && log.isEmpty() && level.v == 1, "gate closed: nothing read or written");
        open[0] = true;

        level.takes = false;
        check(h.check(black) == PictureHold.FAILED, "a write the vendor does not take: FAILED");
        level.takes = true;

        sw.v = 0;
        level.v = 1;
        h.chose(black);
        check(store.m.get("black#0") == 0 && store.m.get("black#1") == 1, "the user's row change: the new values held");
        sw.v = 1;
        check(h.check(black) == PictureHold.WRITTEN && sw.v == 0, "  and put back after a reload");

        ai.v = 1;
        PictureHold.Field boom = new PictureHold.Field("boom", () -> { throw new IllegalStateException("vendor down"); },
                new PictureHold.Part(() -> 0, v -> { }, 0, 1));
        store.m.put("boom#0", 0);
        check(h.checkAll(boom, aiF) == PictureHold.FAILED && ai.v == 0, "checkAll: a failing setting leaves the others checked");
        check(h.checkAll(aiF) == PictureHold.SAME, "checkAll: SAME when nothing moved");

        check(h.option(false, black, aiF) && !h.on() && store.m.get("black#0") == PictureHold.NONE
                && store.m.get("ai#0") == PictureHold.NONE, "option off: stored, held values forgotten");
        sw.v = 1;
        log.clear();
        check(h.check(black) == PictureHold.SKIPPED && log.isEmpty(), "option off: no check");

        store.m.put(PictureHold.OPTION, 1);                  // the one-time move: on, nothing held
        sw.v = 1;
        level.v = 3;
        log.clear();
        check(h.check(black) == PictureHold.SAME && !log.toString().contains("set") && store.m.get("black#0") == 1
                && store.m.get("black#1") == 3, "on with nothing held: the first check holds the screen, writes nothing");
        store.m.clear();

        open[0] = false;
        store.m.put(PictureHold.OPTION, 0);
        check(h.option(true, black) && !store.m.containsKey("black#0"), "option on while the gate is closed: nothing held yet");
        open[0] = true;

        store.takes = false;
        check(!new PictureHold(store).option(true, black), "a store that does not take the option: false");
        store.takes = true;
        store.m.clear();
        store.lies = true;
        check(!new PictureHold(store).option(true, black), "a store that answers true but keeps nothing: false (read back)");
        store.lies = false;
        store.m.clear();
        sw.v = 2;
        check(h.option(true, black) && store.m.get("black#0") == PictureHold.NONE && store.m.get("black#1") == 3,
                "option on with a value the stock row does not write: that part not held");
        store.m.clear();
        sw.v = 1;
        PictureHold none = new PictureHold(null);
        check(!none.on() && !none.option(true, black) && none.check(black) == PictureHold.SKIPPED, "no store: off, takes nothing");

        // triggers
        store.m.clear();
        List<Long> later = new ArrayList<>();
        h.onTvEvent(5, "picturemode:9", later::add);
        h.screenOn(later::add);
        check(later.isEmpty(), "option off: no trigger schedules a check");
        store.m.put(PictureHold.OPTION, 1);
        h.onTvEvent(5, "picturemode:9", later::add);
        check(later.equals(List.of(300L, 1500L)), "event 5 picturemode: checks at 300 and 1500 ms");
        later.clear();
        h.onTvEvent(0, " status:3 ", later::add);
        h.screenOn(later::add);
        check(later.size() == 4, "event 0 status:3 and the screen on: the checks too");
        later.clear();
        h.onTvEvent(0, "status:1", later::add);
        h.onTvEvent(5, "status:3", later::add);
        h.onTvEvent(0, "picturemode:9", later::add);
        h.onTvEvent(5, null, later::add);
        check(later.isEmpty(), "other events: no checks");

        System.out.println(failed == 0 ? "PictureHoldTest: all green" : "PictureHoldTest: " + failed + " failed");
        if (failed != 0) System.exit(1);
    }
}
