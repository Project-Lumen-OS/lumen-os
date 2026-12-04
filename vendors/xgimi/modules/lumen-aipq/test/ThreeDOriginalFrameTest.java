// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.testkit.Check;

/**
 * ThreeDOriginalFrame (the option Turn off Original frame rate in 3D) on a recording row: the Original frame row of a
 * family as its stock row reads and writes it, the stock refusal of switching it on (Ultra 120 Hz), a map store that
 * outlives the engine (an app restart, a reboot). Both row shapes of the families: a switch (on 1, off 0) and the
 * motion compensation list whose last value is the Original frame (4, off 0). sh vendors/xgimi/modules/lumen-aipq/test/run.sh
 */
public final class ThreeDOriginalFrameTest {
    private static final Check C = new Check("original frame in 3d");
    private static final int SKIPPED = PictureHold.SKIPPED, SAME = PictureHold.SAME, WRITTEN = PictureHold.WRITTEN,
            FAILED = PictureHold.FAILED;

    /** The vendor side of one row: its value, the writes it takes, every call in order. */
    static final class Row {
        final int original, off;
        int value;
        boolean ultra120, refuseOff, refuseOn, broken;
        final List<String> calls = new ArrayList<>();

        Row(int original, int off, int value) {
            this.original = original;
            this.off = off;
            this.value = value;
        }

        ThreeDOriginalFrame.Frame frame() {
            return new ThreeDOriginalFrame.Frame(() -> {
                calls.add("read");
                if (broken) throw new IllegalStateException("vendor gone");
                return value;
            }, v -> {
                calls.add("write " + v);
                if (v == original ? !refuseOn : !refuseOff) value = v;
            }, off, original, () -> {
                calls.add("ultra120");
                return ultra120;
            });
        }

        boolean wrote() {
            for (String c : calls) if (c.startsWith("write")) return true;
            return false;
        }
    }

    static final class Store implements PictureHold.Store {
        final Map<String, Integer> m = new HashMap<>();
        boolean refuse, lies;
        String refuseKey;

        @Override public int get(String key, int none) {
            Integer v = m.get(key);
            return v == null ? none : v;
        }

        @Override public boolean put(String key, int value) {
            if (refuse || key.equals(refuseKey)) return false;
            if (!lies) m.put(key, value);                     // lies: says it took the value, keeps the old one
            return true;
        }
    }

    private static Store store;
    private static ThreeDOriginalFrame t;

    private static void fresh(boolean option) {
        store = new Store();
        t = new ThreeDOriginalFrame(store);
        if (option) C.ok("option on stored", t.option(true));
    }

    public static void main(String[] a) {
        offIsStock();
        switchShape();
        listShape();
        modeChanges();
        restartAndOptionOff();
        usersChoiceWins();
        failures();
        C.done();
    }

    /** Off (nothing stored) = stock: no read, no write, nothing owed, whatever 3D does. */
    static void offIsStock() {
        fresh(false);
        Row r = new Row(1, 0, 1);
        C.ok("option off by default", !t.on() && !t.owes());
        C.eq("off: nothing before 3D", SKIPPED, t.before3d(r.frame()));
        C.eq("off: nothing in 3D", SKIPPED, t.look(true, r.frame()));
        C.eq("off: nothing after 3D", SKIPPED, t.look(false, r.frame()));
        C.ok("off: no vendor call at all " + r.calls, r.calls.isEmpty());
        C.ok("off: Original frame stays on", r.value == 1);
        C.ok("off: nothing stored but the absent option " + store.m, store.m.isEmpty());
        C.ok("option off stored", t.option(false) && !t.on() && Integer.valueOf(0).equals(store.m.get(ThreeDOriginalFrame.OPTION)));
        C.eq("stored off: still nothing before 3D", SKIPPED, t.before3d(r.frame()));
        C.ok("stored off: no vendor call", r.calls.isEmpty());
    }

    /** The switch row (on 1, off 0): off before the 3D is sent, nothing while 3D stays, back on when 3D is off. */
    static void switchShape() {
        fresh(true);
        Row r = new Row(1, 0, 1);
        C.ok("on: owes nothing yet, no call", t.on() && !t.owes() && r.calls.isEmpty());
        C.eq("on, Original frame on: switched off before 3D", WRITTEN, t.before3d(r.frame()));
        C.eq("the row's own off write, read back", List.of("read", "write 0", "read"), r.calls);
        C.ok("Original frame off, owed back", r.value == 0 && t.owes());
        r.calls.clear();
        C.eq("3D on: nothing to do", SKIPPED, t.look(true, r.frame()));
        C.eq("3D unread: nothing to do", SKIPPED, t.look(null, r.frame()));
        C.ok("3D on or unread: no vendor call, still owed", r.calls.isEmpty() && t.owes() && r.value == 0);
        C.eq("3D off: Original frame back on", WRITTEN, t.look(false, r.frame()));
        C.eq("the row's own on write behind the stock refusal, read back",
                List.of("read", "ultra120", "write 1", "read"), r.calls);
        C.ok("back on, nothing owed", r.value == 1 && !t.owes());
        r.calls.clear();
        C.eq("3D off again: nothing owed, nothing done", SKIPPED, t.look(false, r.frame()));
        C.ok("nothing owed: no vendor call", r.calls.isEmpty());

        fresh(true);
        Row o = new Row(1, 0, 0);
        C.eq("on, Original frame off: nothing to switch", SAME, t.before3d(o.frame()));
        C.ok("only read, nothing owed", o.calls.equals(List.of("read")) && !t.owes());
        C.eq("3D off: nothing owed", SKIPPED, t.look(false, o.frame()));
        C.ok("Original frame stays off", o.value == 0 && o.calls.size() == 1);
    }

    /** Motion compensation with the Original frame as its last value (4): off is its Off (0), back is 4. */
    static void listShape() {
        fresh(true);
        Row r = new Row(4, 0, 4);
        C.eq("motion compensation Original: switched to Off before 3D", WRITTEN, t.before3d(r.frame()));
        C.ok("written 0", r.value == 0 && r.calls.contains("write 0") && t.owes());
        C.eq("3D off: the Original frame again", WRITTEN, t.look(false, r.frame()));
        C.ok("written 4", r.value == 4 && r.calls.contains("write 4") && !t.owes());
        fresh(true);
        Row low = new Row(4, 0, 1);
        C.eq("motion compensation Low: nothing to switch", SAME, t.before3d(low.frame()));
        C.ok("Low stays, nothing owed", low.value == 1 && !low.wrote() && !t.owes());
    }

    /** Side by side to top and bottom while owed: the second 3D pick finds it off and keeps what is owed. */
    static void modeChanges() {
        fresh(true);
        Row r = new Row(1, 0, 1);
        t.before3d(r.frame());
        r.calls.clear();
        C.eq("another 3D mode while owed: already off", SAME, t.before3d(r.frame()));
        C.ok("still owed, no write", t.owes() && !r.wrote());
        C.eq("3D off: back on", WRITTEN, t.look(false, r.frame()));
        C.ok("on", r.value == 1);
    }

    /** What is owed survives an app restart, a reboot and the option going off (it is the user's value). */
    static void restartAndOptionOff() {
        fresh(true);
        Row r = new Row(1, 0, 1);
        t.before3d(r.frame());
        ThreeDOriginalFrame again = new ThreeDOriginalFrame(store);
        C.ok("a new engine over the same store owes it", again.on() && again.owes());
        C.eq("after the restart, 3D off: back on", WRITTEN, again.look(false, r.frame()));
        C.ok("on, nothing owed", r.value == 1 && !again.owes());

        fresh(true);
        r = new Row(1, 0, 1);
        t.before3d(r.frame());
        C.ok("option off while owed", t.option(false) && !t.on() && t.owes());
        C.eq("option off: what is owed still comes back", WRITTEN, t.look(false, r.frame()));
        C.ok("on", r.value == 1 && !t.owes());
        C.eq("option off: the next 3D leaves it alone", SKIPPED, t.before3d(r.frame()));
        C.ok("still on", r.value == 1);
    }

    /** The user's own change during 3D stays: nothing is written back over it and nothing is owed any more. */
    static void usersChoiceWins() {
        fresh(true);
        Row r = new Row(4, 0, 4);
        t.before3d(r.frame());
        r.value = 2;                                    // motion compensation Medium picked in 3D
        r.calls.clear();
        C.eq("another value picked meanwhile: it stays", SAME, t.look(false, r.frame()));
        C.ok("Medium stays, nothing owed, no write", r.value == 2 && !r.wrote() && !t.owes());

        fresh(true);
        r = new Row(1, 0, 1);
        t.before3d(r.frame());
        r.value = 1;                                    // switched on again by the user once 3D was off
        r.calls.clear();
        C.eq("on again already: nothing to give back", SAME, t.look(false, r.frame()));
        C.ok("no write, nothing owed", !r.wrote() && !t.owes());

        fresh(true);
        r = new Row(1, 0, 1);
        t.before3d(r.frame());
        r.ultra120 = true;                              // stock refuses the Original frame with Ultra 120 Hz on
        r.calls.clear();
        C.eq("Ultra 120 Hz on: the stock refusal wins, the user's later choice", SKIPPED, t.look(false, r.frame()));
        C.ok("no write, nothing owed", !r.wrote() && !t.owes() && r.value == 0);
    }

    static void failures() {
        fresh(true);
        Row r = new Row(1, 0, 1);
        r.refuseOff = true;
        C.eq("the off write not taken: failed", FAILED, t.before3d(r.frame()));
        C.ok("not taken: nothing owed", r.value == 1 && !t.owes());

        fresh(true);
        r = new Row(1, 0, 1);
        t.before3d(r.frame());
        r.refuseOn = true;
        C.eq("the way back not taken: failed", FAILED, t.look(false, r.frame()));
        C.ok("still owed for the next look", t.owes() && r.value == 0);
        r.refuseOn = false;
        C.eq("the next look gives it back", WRITTEN, t.look(false, r.frame()));
        C.ok("on, nothing owed", r.value == 1 && !t.owes());

        fresh(true);
        r = new Row(1, 0, 1);
        r.broken = true;
        C.eq("a read that throws: failed", FAILED, t.before3d(r.frame()));
        C.ok("no write, nothing owed", !r.wrote() && !t.owes());

        fresh(true);
        r = new Row(1, 0, 1);
        store.refuseKey = ThreeDOriginalFrame.OWED;
        C.eq("a store that does not keep what is owed: nothing switched off", FAILED, t.before3d(r.frame()));
        C.ok("no write, Original frame on", !r.wrote() && r.value == 1);

        Store s = new Store();
        s.refuse = true;
        ThreeDOriginalFrame n = new ThreeDOriginalFrame(s);
        C.ok("a store that does not take the option: false, off", !n.option(true) && !n.on());
        Store liar = new Store();
        liar.lies = true;
        C.ok("a store that says it took the option but keeps off: false (read back), off",
                !new ThreeDOriginalFrame(liar).option(true) && !new ThreeDOriginalFrame(liar).on());
        ThreeDOriginalFrame none = new ThreeDOriginalFrame(null);
        Row x = new Row(1, 0, 1);
        C.ok("no store: off, owes nothing", !none.on() && !none.owes() && !none.option(true));
        C.eq("no store: nothing before 3D", SKIPPED, none.before3d(x.frame()));
        C.ok("no store: no call", x.calls.isEmpty());
        C.eq("no frame (the model has no Original frame row): nothing", SKIPPED, t.before3d(null));
        C.eq("no frame: nothing after 3D", SKIPPED, t.look(false, null));
    }
}
