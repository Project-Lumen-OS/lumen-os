// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * GameTypeAuto against the gmpf vendor (Z9X 6.15, RS 20, Z9X HB 6.17): the game mode type, state and option are kept per
 * input source and setGameModeType writes the source on screen (IGmpf2 56, HB DISPLAY 147; read back in getGameModeProp
 * {state, type, option}). Lumen builds before integ 8b0d93eac wrote 56(0) Manual on every console session, so a unit
 * kept Manual on the inputs a console used. The decision (2026-11-30): every input goes back to Auto, the stock
 * default, once; a choice the user makes later stays.
 */
public final class GameTypeAutoTest {
    /** The vendor: per input type (0 Manual, 1 Auto) and state, the input on screen, the stock row's Auto refusal. */
    static final class Model extends NoGameHal {
        final int[] type = {1, 0, 0};        // index = input (0 media, 1 HDMI 1, 2 HDMI 2): an old build left HDMI Manual
        int src = 1;
        boolean dv, threeD, stuck, unreadable, throwsWrite;
        String calls = "";

        @Override public GameState gameNow() {
            calls += "55 ";
            return unreadable ? null : GameState.of(new int[] {1, type[src], 0});
        }
        @Override public boolean refusesAuto() { calls += "620 192 "; return dv || threeD; }
        @Override public boolean gameTypeSet(boolean auto) {
            assertWithMessage("never to Manual").that(auto).isTrue();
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
        return GameTypeAuto.once(m, s, port);
    }

    // first start of the new build: HDMI 1 on screen reads Manual (an old console session left it): Auto, once
    @Test
    void firstStartOfTheNewBuild() {
        Map<String, Object> disk = new HashMap<>();
        Model m = new Model();
        Mem s = new Mem(disk);
        assertWithMessage("nothing done before the first start")
                .that(GameTypeAuto.pending(s, 1) && GameTypeAuto.pending(s, 2)).isTrue();
        String r = once(m, s, 1);
        assertWithMessage("Manual -> Auto: " + r).that(r.startsWith("auto") && m.type[1] == GameTypeAuto.AUTO).isTrue();
        assertWithMessage("the stock calls: read, refusal check, 56(1), read back: " + m.calls)
                .that(m.calls.equals("55 620 192 56(1) 55 ")).isTrue();
        assertWithMessage("the flag is on disk").that(Boolean.TRUE.equals(disk.get("done_1"))).isTrue();
        assertWithMessage("HDMI 2 still waits (its type is its own)")
                .that(GameTypeAuto.pending(s, 2) && m.type[2] == GameTypeAuto.MANUAL).isTrue();
    }

    // runs once: the same session again, and the next process, write nothing
    @Test
    void runsOnce() {
        Map<String, Object> disk = new HashMap<>();
        Model m = new Model();
        Mem s = new Mem(disk);
        once(m, s, 1);
        m.calls = "";
        String r = once(m, s, 1);
        assertWithMessage("second run in the same process: no HAL call: " + r + " " + m.calls)
                .that(r == null && m.calls.isEmpty()).isTrue();
        Mem next = new Mem(disk);
        m.calls = "";
        r = once(m, next, 1);
        assertWithMessage("next process: no HAL call: " + r + " " + m.calls)
                .that(r == null && m.calls.isEmpty()).isTrue();
    }

    // a later user choice survives: Off (Manual) on HDMI 1 after the move, then a reboot
    @Test
    void aLaterUserChoiceSurvives() {
        Map<String, Object> disk = new HashMap<>();
        Model m = new Model();
        once(m, new Mem(disk), 1);
        m.userPicks(GameTypeAuto.MANUAL);
        GameTypeAuto.userChose(new Mem(disk), 1);
        Mem boot = new Mem(disk);
        m.calls = "";
        String r = once(m, boot, 1);
        assertWithMessage("the user's later Manual stays after a reboot: " + r)
                .that(r == null && m.type[1] == GameTypeAuto.MANUAL
                && m.calls.isEmpty()).isTrue();
    }

    // even without the row's note: the flag alone keeps it (missing flag = written again)
    @Test
    void evenWithoutTheRowNote() {
        Map<String, Object> disk2 = new HashMap<>();
        Model m2 = new Model();
        once(m2, new Mem(disk2), 1);
        m2.type[1] = GameTypeAuto.MANUAL;                                  // the user's Off, the vendor holds it
        m2.calls = "";
        String r = once(m2, new Mem(disk2), 1);
        assertWithMessage("the flag alone keeps a later Manual: " + r)
                .that(r == null && m2.type[1] == GameTypeAuto.MANUAL
                && m2.calls.isEmpty()).isTrue();
    }

    // the user picks a game mode on an input that still waits: that choice is final, no move later
    @Test
    void theUserPicksAGameModeOn() {
        Map<String, Object> disk = new HashMap<>();
        Model m = new Model();
        m.src = 2;
        m.userPicks(GameTypeAuto.MANUAL);
        GameTypeAuto.userChose(new Mem(disk), 2);
        m.calls = "";
        String r = once(m, new Mem(disk), 2);
        assertWithMessage("a choice made before the input's move stays: " + r)
                .that(r == null && m.type[2] == GameTypeAuto.MANUAL
                && m.calls.isEmpty()).isTrue();
    }

    // an input on Auto already (a fresh unit, the stock default): done without a write
    @Test
    void anInputOnAutoAlready() {
        Map<String, Object> d3 = new HashMap<>();
        Model m3 = new Model();
        m3.type[1] = GameTypeAuto.AUTO;
        String r = once(m3, new Mem(d3), 1);
        assertWithMessage("Auto already: done, nothing written: " + r + " " + m3.calls)
                .that(r.startsWith("kept") && m3.calls.equals("55 ")
                && Boolean.TRUE.equals(d3.get("done_1"))).isTrue();
    }

    // the stock row refuses Auto with Dolby Vision or 3D: no write, no try counted, the next session moves it
    @Test
    void theStockRowRefusesAutoWithDolby() {
        Model m4 = new Model();
        Map<String, Object> d4 = new HashMap<>();
        m4.dv = true;
        String r = once(m4, new Mem(d4), 1);
        assertWithMessage("Dolby Vision: waits, nothing written: " + r)
                .that(r.startsWith("waits") && m4.type[1] == GameTypeAuto.MANUAL
                && !m4.calls.contains("56") && new Mem(d4).tries(1) == 0 && GameTypeAuto.pending(new Mem(d4), 1)).isTrue();
        m4.dv = false;
        m4.threeD = true;
        r = once(m4, new Mem(d4), 1);
        assertWithMessage("3D: waits, nothing written: " + r)
                .that(r.startsWith("waits") && !m4.calls.contains("56")).isTrue();
        m4.threeD = false;
        r = once(m4, new Mem(d4), 1);
        assertWithMessage("the next session without them: Auto: " + r)
                .that(r.startsWith("auto") && m4.type[1] == GameTypeAuto.AUTO).isTrue();
    }

    // a refused write: tried again at the next sessions, at most TRIES, then left Manual (never every session)
    @Test
    void aRefusedWrite() {
        Model m5 = new Model();
        m5.stuck = true;
        Map<String, Object> d5 = new HashMap<>();
        int writes = 0;
        String r = null;
        for (int i = 0; i < GameTypeAuto.TRIES + 3; i++) {
            m5.calls = "";
            r = once(m5, new Mem(d5), 1);
            if (m5.calls.contains("56(1)")) writes++;
        }
        assertWithMessage("a refused write is tried " + GameTypeAuto.TRIES + " times at most: " + writes)
                .that(writes == GameTypeAuto.TRIES).isTrue();
        assertWithMessage("then it is left: " + r)
                .that(r == null && !GameTypeAuto.pending(new Mem(d5), 1)).isTrue();
    }

    // a dead binder on the write counts as a try
    @Test
    void aDeadBinderOnTheWriteCounts() {
        Model m6 = new Model();
        m6.throwsWrite = true;
        Map<String, Object> d6 = new HashMap<>();
        String r = once(m6, new Mem(d6), 1);
        assertWithMessage("a write that throws counts as a try: " + r)
                .that(r.startsWith("could not") && new Mem(d6).tries(1) == 1
                && GameTypeAuto.pending(new Mem(d6), 1)).isTrue();
    }

    // a first read that fails sends nothing and counts nothing
    @Test
    void aFirstReadThatFails() {
        Map<String, Object> d = new HashMap<>();
        String r = GameTypeAuto.once(new NoGameHal() { }, new Mem(d), 1);
        assertWithMessage(r).that(r.startsWith("not read") && d.isEmpty() && GameTypeAuto.pending(new Mem(d), 1)).isTrue();
    }

    // an unreadable type (a reply that does not fit): the move is forced, its write's answer decides
    @Test
    void anUnreadableType() {
        Model m7 = new Model();
        m7.unreadable = true;
        Map<String, Object> d7 = new HashMap<>();
        String r = once(m7, new Mem(d7), 1);
        assertWithMessage("unreadable: Auto written, true answer counts: " + r)
                .that(r.startsWith("auto") && m7.type[1] == GameTypeAuto.AUTO
                && !GameTypeAuto.pending(new Mem(d7), 1)).isTrue();
    }

    // a port the profile does not know (0: no HDMI session) is never pending
    @Test
    void aPortTheProfileDoesNotKnow() {
        assertWithMessage("no input: nothing pending")
                .that(!GameTypeAuto.pending(new Mem(new HashMap<>()), 0)).isTrue();
        assertWithMessage("no store: nothing pending").that(!GameTypeAuto.pending(null, 1)).isTrue();
    }

    // a report of a user is read by these lines
    @Test
    void theLinesOfTheLog() {
        Map<String, Object> disk = new HashMap<>();
        Model m = new Model();
        assertWithMessage("moved").that(once(m, new Mem(disk), 1)).isEqualTo("auto: Manual to Auto, once (write true, reads Auto)");
        m = new Model();
        m.stuck = true;
        disk.clear();
        for (int i = 1; i < GameTypeAuto.TRIES; i++) {
            assertWithMessage("try " + i).that(once(m, new Mem(disk), 1)).endsWith("reads Manual): again at the next session, " + i + " of 3");
        }
        assertWithMessage("the last one").that(once(m, new Mem(disk), 1)).endsWith("reads Manual): left as it is after 3 tries");
        assertWithMessage("no answer").that(GameTypeAuto.name(GameTypeAuto.UNKNOWN)).isEqualTo("unread");
    }
}
