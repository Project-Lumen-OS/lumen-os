// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.HashMap;
import java.util.Map;

/**
 * GameTypeAuto against the gmpf vendor (Z9X 6.15, RS 20, Z9X HB 6.17): the game mode type, state and option are kept per
 * input source and setGameModeType writes the source on screen (IGmpf2 56, HB DISPLAY 147; read back in getGameModeProp
 * {state, type, option}). Lumen builds before integ 8b0d93eac wrote 56(0) Manual on every console session, so a unit
 * kept Manual on the inputs a console used. The decision (2026-11-30): every input goes back to Auto, the stock
 * default, once; a choice the user makes later stays.
 */
public final class GameTypeAutoTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** The vendor: per input type (0 Manual, 1 Auto) and state, the input on screen, the stock row's Auto refusal. */
    static final class Model implements GameTypeAuto.Vendor {
        final int[] type = {1, 0, 0};        // index = input (0 media, 1 HDMI 1, 2 HDMI 2): an old build left HDMI Manual
        int src = 1;
        boolean dv, threeD, stuck, unreadable, throwsWrite;
        String calls = "";

        @Override public int type() {
            calls += "55 ";
            return unreadable ? GameTypeAuto.UNKNOWN : type[src];
        }
        @Override public boolean refused() { calls += "620 192 "; return dv || threeD; }
        @Override public boolean auto() {
            calls += "56(1) ";
            if (throwsWrite) throw new IllegalStateException("binder died");
            if (stuck) return false;
            type[src] = GameTypeAuto.AUTO;
            return true;
        }

        /** The Game mode row: off and on write Manual, as stock. */
        void userPicks(int t) { type[src] = t; }
    }

    /** The app's preferences: the map is the file, a new Mem over it is the next process (a reboot, an update). */
    static final class Mem implements GameTypeAuto.Store {
        final Map<String, Object> disk;
        int saves;

        Mem(Map<String, Object> disk) { this.disk = disk; }

        @Override public boolean done(int port) { return Boolean.TRUE.equals(disk.get("done_" + port)); }
        @Override public int tries(int port) { Object o = disk.get("tries_" + port); return o == null ? 0 : (Integer) o; }
        @Override public void save(int port, boolean done, int tries) {
            saves++;
            disk.put("done_" + port, done);
            disk.put("tries_" + port, tries);
        }
    }

    private static String once(Model m, Mem s, int port) {
        try {
            return GameTypeAuto.once(m, s, port);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] a) {
        // first start of the new build: HDMI 1 on screen reads Manual (an old console session left it): Auto, once
        Map<String, Object> disk = new HashMap<>();
        Model m = new Model();
        Mem s = new Mem(disk);
        ok("nothing done before the first start", GameTypeAuto.pending(s, 1) && GameTypeAuto.pending(s, 2));
        String r = once(m, s, 1);
        ok("Manual -> Auto: " + r, r.startsWith("auto") && m.type[1] == GameTypeAuto.AUTO);
        ok("the stock calls: read, refusal check, 56(1), read back: " + m.calls, m.calls.equals("55 620 192 56(1) 55 "));
        ok("the flag is on disk", Boolean.TRUE.equals(disk.get("done_1")));
        ok("HDMI 2 still waits (its type is its own)", GameTypeAuto.pending(s, 2) && m.type[2] == GameTypeAuto.MANUAL);

        // runs once: the same session again, and the next process, write nothing
        m.calls = "";
        r = once(m, s, 1);
        ok("second run in the same process: no HAL call: " + r + " " + m.calls, r.startsWith("kept") && m.calls.isEmpty());
        Mem next = new Mem(disk);
        m.calls = "";
        r = once(m, next, 1);
        ok("next process: no HAL call: " + r + " " + m.calls, r.startsWith("kept") && m.calls.isEmpty());

        // a later user choice survives: Off (Manual) on HDMI 1 after the move, then a reboot
        m.userPicks(GameTypeAuto.MANUAL);
        GameTypeAuto.userChose(next, 1);
        Mem boot = new Mem(disk);
        m.calls = "";
        r = once(m, boot, 1);
        ok("the user's later Manual stays after a reboot: " + r, r.startsWith("kept") && m.type[1] == GameTypeAuto.MANUAL
                && m.calls.isEmpty());
        // even without the row's note: the flag alone keeps it (missing flag = written again)
        Map<String, Object> disk2 = new HashMap<>();
        Model m2 = new Model();
        once(m2, new Mem(disk2), 1);
        m2.type[1] = GameTypeAuto.MANUAL;            // the user's Off, the vendor holds it
        m2.calls = "";
        r = once(m2, new Mem(disk2), 1);
        ok("the flag alone keeps a later Manual: " + r, r.startsWith("kept") && m2.type[1] == GameTypeAuto.MANUAL
                && m2.calls.isEmpty());

        // the user picks a game mode on an input that still waits: that choice is final, no move later
        m.src = 2;
        m.userPicks(GameTypeAuto.MANUAL);
        GameTypeAuto.userChose(boot, 2);
        m.calls = "";
        r = once(m, new Mem(disk), 2);
        ok("a choice made before the input's move stays: " + r, r.startsWith("kept") && m.type[2] == GameTypeAuto.MANUAL
                && m.calls.isEmpty());

        // an input on Auto already (a fresh unit, the stock default): done without a write
        Map<String, Object> d3 = new HashMap<>();
        Model m3 = new Model();
        m3.type[1] = GameTypeAuto.AUTO;
        r = once(m3, new Mem(d3), 1);
        ok("Auto already: done, nothing written: " + r + " " + m3.calls, r.startsWith("kept") && m3.calls.equals("55 ")
                && Boolean.TRUE.equals(d3.get("done_1")));

        // the stock row refuses Auto with Dolby Vision or 3D: no write, no try counted, the next session moves it
        Model m4 = new Model();
        Map<String, Object> d4 = new HashMap<>();
        m4.dv = true;
        r = once(m4, new Mem(d4), 1);
        ok("Dolby Vision: waits, nothing written: " + r, r.startsWith("waits") && m4.type[1] == GameTypeAuto.MANUAL
                && !m4.calls.contains("56") && new Mem(d4).tries(1) == 0 && GameTypeAuto.pending(new Mem(d4), 1));
        m4.dv = false;
        m4.threeD = true;
        r = once(m4, new Mem(d4), 1);
        ok("3D: waits, nothing written: " + r, r.startsWith("waits") && !m4.calls.contains("56"));
        m4.threeD = false;
        r = once(m4, new Mem(d4), 1);
        ok("the next session without them: Auto: " + r, r.startsWith("auto") && m4.type[1] == GameTypeAuto.AUTO);

        // a refused write: tried again at the next sessions, at most TRIES, then left Manual (never every session)
        Model m5 = new Model();
        m5.stuck = true;
        Map<String, Object> d5 = new HashMap<>();
        int writes = 0;
        for (int i = 0; i < GameTypeAuto.TRIES + 3; i++) {
            m5.calls = "";
            r = once(m5, new Mem(d5), 1);
            if (m5.calls.contains("56(1)")) writes++;
        }
        ok("a refused write is tried " + GameTypeAuto.TRIES + " times at most: " + writes, writes == GameTypeAuto.TRIES);
        ok("then it is left: " + r, r.startsWith("kept") && !GameTypeAuto.pending(new Mem(d5), 1));

        // a dead binder on the write counts as a try; an unreadable first read sends nothing (thrown to the caller)
        Model m6 = new Model();
        m6.throwsWrite = true;
        Map<String, Object> d6 = new HashMap<>();
        r = once(m6, new Mem(d6), 1);
        ok("a write that throws counts as a try: " + r, r.startsWith("could not") && new Mem(d6).tries(1) == 1
                && GameTypeAuto.pending(new Mem(d6), 1));

        // an unreadable type (a reply that does not fit): the move is forced, its write's answer decides
        Model m7 = new Model();
        m7.unreadable = true;
        Map<String, Object> d7 = new HashMap<>();
        r = once(m7, new Mem(d7), 1);
        ok("unreadable: Auto written, true answer counts: " + r, r.startsWith("auto") && m7.type[1] == GameTypeAuto.AUTO
                && !GameTypeAuto.pending(new Mem(d7), 1));

        // a port the profile does not know (0: no HDMI session) is never pending
        ok("no input: nothing pending", !GameTypeAuto.pending(new Mem(new HashMap<>()), 0));
        ok("no store: nothing pending", !GameTypeAuto.pending(null, 1));

        System.out.println("GameTypeAutoTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
