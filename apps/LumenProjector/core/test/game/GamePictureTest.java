// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GamePicture against a vendor that behaves as the X50 / TITAN 1.3.38 DispDispatchV4 (its TV library's
 * _setGameModeState and _setPictureMode): setGameModeState(0) puts the game picture (4) on screen and keeps the input's
 * own mode for later, a picture mode written in game mode loads that mode's own stored values (its motion compensation
 * and noise reduction) and is saved as the input's mode, setGameModeState(1) brings the input's mode back. Every value
 * is stored per picture mode and HDR type, as the vendor's window-input-mode-videotype key.
 */
public final class GamePictureTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    static final int GAME = 4, CINEMA = 2, FMM = 25, SDR = 0, HDR10 = 1;

    /** The vendor: game state, input mode, mode on screen, per key levels of MEMC and noise reduction. */
    static final class Model implements GamePicture.Vendor {
        int state = 1, hdr = HDR10, input = CINEMA, mode = CINEMA;
        boolean stuckMode, stuckLevel, gameOnly;
        /** The MEMC level another option of the user keeps in game mode (the Original frame rate), -1 none. */
        int keptMemc = -1;
        final Map<String, Integer> stored = new HashMap<>();
        String calls = "";

        Model() {
            for (int h = SDR; h <= HDR10; h++) {
                store(CINEMA, h, "memc", 2);
                store(CINEMA, h, "nr", 1);
                store(FMM, h, "memc", 0);
                store(FMM, h, "nr", 0);
                store(GAME, h, "memc", 0);              // tbl_GamePicMode_Setting: memc 0, nr 0
                store(GAME, h, "nr", 0);
            }
        }

        void store(int m, int h, String n, int v) { stored.put(m + "/" + h + "/" + n, v); }

        int level(String n) { return stored.get(mode + "/" + hdr + "/" + n); }

        void gameOn() { state = 0; mode = GAME; }

        void gameOff() { state = 1; mode = input; }

        final class Level implements GamePicture.Latency {
            final String name;

            Level(String name) { this.name = name; }

            @Override public String name() { return name; }
            @Override public int read() { calls += name + "? "; return level(name); }
            @Override public int off() { return 0; }
            @Override public boolean kept(int v) { return name.equals("memc") && v == keptMemc; }
            @Override public boolean write(int v) {
                calls += name + "(" + v + ") ";
                if (!stuckLevel) store(mode, hdr, name, v);
                return read() == v;
            }
        }

        final List<GamePicture.Latency> latency = new ArrayList<>();

        { latency.add(new Level("memc")); latency.add(new Level("nr")); }

        @Override public int[] prop() { calls += "148 "; return new int[] {state, 1, 0}; }
        @Override public int hdrType() { calls += "78 "; return hdr; }
        @Override public int mode() { calls += "34 "; return mode; }
        @Override public boolean write(int m) {
            calls += "33(" + m + ") ";
            if (!stuckMode) { mode = m; input = m; }
            return mode() == m;
        }
        @Override public boolean gamePicture(int m) { return m == GAME; }
        @Override public boolean gameOnlyLowLatency() { return gameOnly; }
        @Override public List<GamePicture.Latency> latency() { return latency; }
    }

    /** The app's preferences in memory. */
    static final class Mem implements GamePicture.Store {
        final Map<String, Integer> v = new HashMap<>();

        @Override public int get(String key) { Integer i = v.get(key); return i == null ? GamePicture.NONE : i; }
        @Override public void put(String key, int value) { if (value == GamePicture.NONE) v.remove(key); else v.put(key, value); }
        @Override public java.util.Set<String> keys() { return new java.util.HashSet<>(v.keySet()); }
    }

    private static String apply(Model m, Mem s, boolean option) {
        try {
            return GamePicture.apply(m, s, option);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String chose(Model m, Mem s, boolean option, int mode) {
        try {
            return GamePicture.chose(m, s, option, mode);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] a) {
        // what the menu shows of a running game mode (FS Home Theater, TITAN Noir Max): the vendor's game picture
        // without a pick, the game mode off in effect after a pick where the low latency lives only in that picture
        ok("game mode off: as read", GamePicture.shown(false, true, true) == GamePicture.Shown.AS_READ
                && GamePicture.shown(false, false, true) == GamePicture.Shown.AS_READ);
        ok("game mode on, no pick: the vendor's game picture", GamePicture.shown(true, false, true) == GamePicture.Shown.GAME_PICTURE
                && GamePicture.shown(true, false, false) == GamePicture.Shown.GAME_PICTURE);
        ok("game mode on, a pick, low latency only in the game picture: game mode off in effect",
                GamePicture.shown(true, true, true) == GamePicture.Shown.LOW_LATENCY_LEFT);
        ok("game mode on, a pick, low latency kept under any mode: as read", GamePicture.shown(true, true, false) == GamePicture.Shown.AS_READ);
        ok("the game picture token", "game".equals(GamePicture.GAME_TOKEN));
        // option off (stock): nothing read, nothing kept, nothing written
        Model m = new Model();
        Mem s = new Mem();
        m.gameOn();
        ok("option off: the pick is not kept", chose(m, s, false, CINEMA).startsWith("kept") && s.v.isEmpty());
        ok("option off: no call at all", m.calls.isEmpty());
        ok("nothing picked: no call at a re-send moment", apply(m, s, true).startsWith("kept") && m.calls.isEmpty());
        ok("nothing picked: the game picture leads", !GamePicture.leads(s, true));

        // option on, game mode runs with HDR10: the user picks Cinema (the vendor loads its MEMC 2 and noise reduction 1)
        m.write(CINEMA);
        m.calls = "";
        String r = chose(m, s, true, CINEMA);
        ok("a pick in game is kept: " + r, r.startsWith("picked") && s.get(GamePicture.pickKey(HDR10)) == CINEMA);
        ok("the pick reads the game state, then the HDR type: " + m.calls, m.calls.equals("148 78 "));
        ok("a pick leads the game picture", GamePicture.leads(s, true) && !GamePicture.leads(s, false));
        m.calls = "";
        r = apply(m, s, true);
        ok("right after the pick the latency settings go off: " + r, r.startsWith("kept: mode " + CINEMA)
                && m.level("memc") == 0 && m.level("nr") == 0);
        ok("the user's own levels are held: " + s.v, s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 2
                && s.get(GamePicture.heldKey(CINEMA, HDR10, "nr")) == 1);
        ok("the calls: game state, HDR type, mode, then each level read and written: " + m.calls,
                m.calls.equals("148 78 34 memc? memc(0) memc? nr? nr(0) nr? "));

        // a later re-send while nothing moved: reads only, no write, the holds stay
        m.calls = "";
        r = apply(m, s, true);
        ok("nothing moved: no write: " + r + " " + m.calls, !m.calls.contains("(") && r.startsWith("kept: mode"));
        ok("our own off is never held", s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 2);

        // game mode ends: the vendor brings back the input's mode (the pick), Lumen gives the user's levels back
        m.gameOff();
        m.calls = "";
        r = apply(m, s, true);
        ok("game off: the held levels come back: " + r, m.level("memc") == 2 && m.level("nr") == 1);
        ok("game off: the holds are gone, the pick stays", s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == GamePicture.NONE
                && s.get(GamePicture.pickKey(HDR10)) == CINEMA);
        ok("game off: no picture mode write: " + m.calls, !m.calls.contains("33("));

        // the next game mode start: the vendor's game picture, Lumen puts the pick back and the latency off again
        m.gameOn();
        m.calls = "";
        r = apply(m, s, true);
        ok("next start: the pick comes back: " + r, r.startsWith("back to mode " + CINEMA) && m.mode == CINEMA);
        ok("next start: MEMC and noise reduction off again", m.level("memc") == 0 && m.level("nr") == 0);

        // an SDR game has no pick: the vendor's game picture stays (stock), the HDR10 pick is untouched
        m.gameOff();
        apply(m, s, true);
        m.hdr = SDR;
        m.gameOn();
        m.calls = "";
        r = apply(m, s, true);
        ok("SDR without a pick: stock: " + r, r.startsWith("kept: no pick") && m.mode == GAME && !m.calls.contains("("));
        ok("SDR: the game picture leads", !GamePicture.leads(s, true, SDR) && GamePicture.leads(s, true, HDR10));
        ok("option off: no pick leads", !GamePicture.leads(s, false, HDR10));

        // the game picture picked in game is no pick (back to the vendor's game pictures)
        r = chose(m, s, true, GAME);
        ok("the game picture is no pick: " + r, s.get(GamePicture.pickKey(SDR)) == GamePicture.NONE);
        // a game picture chosen in the game menu drops the pick of that HDR type
        chose(m, s, true, FMM);
        ok("FMM picked for SDR", s.get(GamePicture.pickKey(SDR)) == FMM);
        GamePicture.drop(s, SDR);
        ok("the game menu's game picture drops the pick", s.get(GamePicture.pickKey(SDR)) == GamePicture.NONE
                && s.get(GamePicture.pickKey(HDR10)) == CINEMA);

        // FMM: MEMC and noise reduction are already off, nothing is held or written
        m.write(FMM);
        chose(m, s, true, FMM);
        m.calls = "";
        r = apply(m, s, true);
        ok("already off: nothing written: " + r + " " + m.calls, !m.calls.contains("(")
                && s.get(GamePicture.heldKey(FMM, SDR, "memc")) == GamePicture.NONE);

        // a picture mode the vendor does not take: no latency write, the log says so
        m.gameOff();
        apply(m, s, true);
        m.hdr = HDR10;
        m.gameOn();
        m.stuckMode = true;
        m.calls = "";
        r = apply(m, s, true);
        ok("the vendor refuses the pick: " + r, r.startsWith("could not set") && !m.calls.contains("memc"));
        m.stuckMode = false;

        // a level the vendor does not take: said in the log, the hold stays for the restore
        apply(m, s, true);
        m.store(CINEMA, HDR10, "memc", 3);              // the vendor reloaded the key (a new signal)
        m.stuckLevel = true;
        r = apply(m, s, true);
        ok("a level that stays on is reported: " + r, r.contains("memc could not be turned off"));
        ok("a level read on is the user's own: the hold follows it", s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 3);
        m.stuckLevel = false;
        apply(m, s, true);

        // the user changed a held level himself before the restore: his value stays, the hold goes
        m.gameOff();
        m.store(CINEMA, HDR10, "memc", 1);
        m.calls = "";
        apply(m, s, true);
        ok("a level moved since: no write back: " + m.calls, !m.calls.contains("memc(") && m.level("memc") == 1);
        ok("its hold is gone", s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == GamePicture.NONE);

        // the option goes off while game mode runs: the picks go, the holds stay until game mode ends
        m.gameOn();
        apply(m, s, true);                              // pick back, latency off, holds
        ok("holds before the option goes off", s.get(GamePicture.heldKey(CINEMA, HDR10, "nr")) == 1);
        m.calls = "";
        r = apply(m, s, false);
        ok("option off in game: kept, picks dropped: " + r, r.startsWith("kept: option off")
                && s.get(GamePicture.pickKey(HDR10)) == GamePicture.NONE && !m.calls.contains("("));
        m.gameOff();
        r = apply(m, s, false);
        ok("option off, game off: the holds still come back: " + r, m.level("nr") == 1 && s.v.isEmpty());

        // a level another option keeps (Allow original frame rate in game mode: the Original frame, MEMC 5 here) stays
        m = new Model();
        s = new Mem();
        m.store(CINEMA, HDR10, "memc", 5);
        m.keptMemc = 5;
        m.gameOn();
        m.write(CINEMA);
        chose(m, s, true, CINEMA);
        m.calls = "";
        r = apply(m, s, true);
        ok("a kept level stays on, noise reduction off: " + r, m.level("memc") == 5 && m.level("nr") == 0
                && !m.calls.contains("memc(") && m.calls.contains("nr(0)"));
        ok("a kept level is not held", s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == GamePicture.NONE
                && s.get(GamePicture.heldKey(CINEMA, HDR10, "nr")) == 1);
        m.keptMemc = -1;
        m.calls = "";
        r = apply(m, s, true);
        ok("not kept any more: off like any level, held: " + r, m.level("memc") == 0
                && s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 5);
        ok("no Latency keeps a level by default", !new GamePicture.Latency() {
            @Override public String name() { return "x"; }
            @Override public int read() { return 1; }
            @Override public int off() { return 0; }
            @Override public boolean write(int level) { return true; }
        }.kept(1));

        // the stock texts of the reads
        ok("running: state 0 only", GamePicture.running(new int[] {0, 1, 0}) && !GamePicture.running(new int[] {1, 1, 0})
                && !GamePicture.running(null) && !GamePicture.running(new int[0]));
        ok("pick keys differ per HDR type", !GamePicture.pickKey(SDR).equals(GamePicture.pickKey(HDR10)));
        ok("hold keys differ per mode, HDR type and setting", !GamePicture.heldKey(CINEMA, SDR, "nr").equals(GamePicture.heldKey(CINEMA, HDR10, "nr"))
                && !GamePicture.heldKey(CINEMA, SDR, "nr").equals(GamePicture.heldKey(FMM, SDR, "nr"))
                && !GamePicture.heldKey(CINEMA, SDR, "nr").equals(GamePicture.heldKey(CINEMA, SDR, "memc")));

        // the app's store
        GamePicture.install(null);
        ok("no store: nothing leads, nothing applies", !GamePicture.leads(true) && !GamePicture.busy());
        Mem app = new Mem();
        GamePicture.install(app);
        ok("store installed", GamePicture.installed() && !GamePicture.busy());
        app.put(GamePicture.pickKey(HDR10), CINEMA);
        ok("a pick makes it busy", GamePicture.busy() && GamePicture.leads(true) && !GamePicture.leads(false));
        GamePicture.install(null);

        // B4 (TITAN Noir beta22, FS): a pick under the game mode costs the vendor's low latency processing where it
        // lives only in the game picture; the user is told once per pick, never for a game picture or without the option
        int[] told = {0};
        GamePicture.notice(() -> told[0]++);
        Model lag = new Model();
        lag.gameOnly = true;
        Mem ls = new Mem();
        lag.gameOn();
        lag.write(CINEMA);
        r = chose(lag, ls, true, CINEMA);
        ok("a pick where low latency is game picture only: told once: " + r, told[0] == 1 && r.startsWith("picked")
                && r.contains("low latency"));
        chose(lag, ls, true, GAME);
        chose(lag, ls, false, CINEMA);
        lag.gameOff();
        chose(lag, ls, true, CINEMA);
        ok("a game picture, the option off or the game mode off: not told", told[0] == 1);
        Model plain = new Model();
        plain.gameOn();
        r = chose(plain, new Mem(), true, CINEMA);
        ok("a family without that proof: picked, not told: " + r, told[0] == 1 && !r.contains("low latency"));
        ok("no Vendor proves game picture only low latency by default", !new GamePicture.Vendor() {
            @Override public int[] prop() { return null; }
            @Override public int hdrType() { return 0; }
            @Override public int mode() { return 0; }
            @Override public boolean write(int mode) { return false; }
            @Override public boolean gamePicture(int mode) { return false; }
            @Override public List<GamePicture.Latency> latency() { return null; }
        }.gameOnlyLowLatency());
        GamePicture.notice(null);
        lag.gameOn();
        ok("no notice installed: the pick still kept", chose(lag, ls, true, CINEMA).startsWith("picked"));

        System.out.println("GamePictureTest: " + (checks - fails) + "/" + checks + " ok");
        if (fails > 0) System.exit(1);
    }
}
