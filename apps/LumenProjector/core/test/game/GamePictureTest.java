// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GamePicture after the removed option Allow picture mode in game mode, against a vendor display library that stores
 * every motion compensation and noise reduction level per picture mode and HDR type (its window-input-mode-videotype
 * key, written by its game mode state and picture mode calls). A unit that
 * had the option on keeps the user's own levels Lumen turned off under a pick in the app's store; they come back once
 * the game mode reads off, only where the setting still reads off, and the store ends empty.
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

    static final int CINEMA = 2, FMM = 25, SDR = 0, HDR10 = 1;

    /** The vendor: game state, mode on screen, per key levels of MEMC and noise reduction. */
    static final class Model implements GamePicture.Vendor {
        int state = 1, hdr = HDR10, mode = CINEMA;
        boolean stuckLevel;
        final Map<String, Integer> stored = new HashMap<>();
        String calls = "";

        Model() {
            for (int h = SDR; h <= HDR10; h++) {
                store(CINEMA, h, "memc", 0);                // turned off under the old pick
                store(CINEMA, h, "nr", 0);
                store(FMM, h, "memc", 0);
                store(FMM, h, "nr", 0);
            }
        }

        void store(int m, int h, String n, int v) { stored.put(m + "/" + h + "/" + n, v); }

        int level(String n) { return stored.get(mode + "/" + hdr + "/" + n); }

        final class Level implements GamePicture.Latency {
            final String name;

            Level(String name) { this.name = name; }

            @Override public String name() { return name; }
            @Override public int read() { calls += name + "? "; return level(name); }
            @Override public int off() { return 0; }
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
        @Override public List<GamePicture.Latency> latency() { return latency; }
    }

    /** The app's preferences in memory. */
    static final class Mem implements GamePicture.Store {
        final Map<String, Integer> v = new HashMap<>();

        @Override public int get(String key) { Integer i = v.get(key); return i == null ? GamePicture.NONE : i; }
        @Override public void put(String key, int value) { if (value == GamePicture.NONE) v.remove(key); else v.put(key, value); }
        @Override public java.util.Set<String> keys() { return new java.util.HashSet<>(v.keySet()); }
    }

    private static String restore(Model m, Mem s) {
        try {
            return GamePicture.restore(m, s);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** A store as a unit with the old option on left it: a pick for HDR10 and Cinema's levels held. */
    private static Mem old() {
        Mem s = new Mem();
        s.put("pick_" + HDR10, CINEMA);
        s.put(GamePicture.heldKey(CINEMA, HDR10, "memc"), 2);
        s.put(GamePicture.heldKey(CINEMA, HDR10, "nr"), 1);
        return s;
    }

    public static void main(String[] a) {
        ok("running: state 0 only", GamePicture.running(new int[] {0, 1, 0}) && !GamePicture.running(new int[] {1, 1, 0})
                && !GamePicture.running(null) && !GamePicture.running(new int[0]));
        ok("the game picture's token", "game".equals(GamePicture.GAME_TOKEN));
        ok("the game picture is mode 4, nothing read is none", GamePicture.isGame(4) && !GamePicture.isGame(null)
                && !GamePicture.isGame(1) && !GamePicture.isGame(10) && !GamePicture.isGame(51) && GamePicture.MODE == 4);
        ok("a read of the game picture is named Game, any other keeps its token",
                "game".equals(GamePicture.modeToken(4, null)) && "game".equals(GamePicture.modeToken(4, "custom_4"))
                && "standard".equals(GamePicture.modeToken(1, "standard")) && GamePicture.modeToken(null, null) == null
                && "custom_51".equals(GamePicture.modeToken(51, "custom_51")));
        ok("hold keys differ per mode, HDR type and setting",
                !GamePicture.heldKey(CINEMA, SDR, "memc").equals(GamePicture.heldKey(CINEMA, HDR10, "memc"))
                && !GamePicture.heldKey(CINEMA, SDR, "memc").equals(GamePicture.heldKey(FMM, SDR, "memc"))
                && !GamePicture.heldKey(CINEMA, SDR, "memc").equals(GamePicture.heldKey(CINEMA, SDR, "nr")));

        // nothing held (every unit that never had the option on): no vendor call at all
        Model m = new Model();
        Mem s = new Mem();
        String r = restore(m, s);
        ok("nothing held: no call (" + r + ")", r.equals("kept: nothing held") && m.calls.isEmpty());

        // only an old pick left: it goes, nothing is read
        m = new Model();
        s = new Mem();
        s.put("pick_" + SDR, FMM);
        r = restore(m, s);
        ok("an old pick alone goes without a call (" + r + ")", s.keys().isEmpty() && m.calls.isEmpty());

        // the game mode still runs: the held levels wait, the old pick goes
        m = new Model();
        m.state = 0;
        s = old();
        r = restore(m, s);
        ok("game mode on: the held levels wait (" + r + ")", r.startsWith("kept: game mode on")
                && s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 2 && s.get("pick_" + HDR10) == GamePicture.NONE
                && !m.calls.contains("("));

        // the game mode ended: Cinema's levels come back for HDR10, the holds go
        m.state = 1;
        m.calls = "";
        r = restore(m, s);
        ok("game mode off: the held levels back (" + r + ")", m.level("memc") == 2 && m.level("nr") == 1
                && r.contains("memc back to 2") && r.contains("nr back to 1"));
        ok("the holds are gone", s.keys().isEmpty());
        m.calls = "";
        ok("then nothing read again", restore(m, s).equals("kept: nothing held") && m.calls.isEmpty());

        // a level the user moved since stays as the user set it; its hold goes too
        m = new Model();
        m.store(CINEMA, HDR10, "memc", 3);
        s = old();
        r = restore(m, s);
        ok("a moved level stays (" + r + ")", m.level("memc") == 3 && r.contains("memc moved since") && m.level("nr") == 1
                && s.keys().isEmpty());

        // another mode on screen: its own holds only, the others' go (the vendor keeps them per mode)
        m = new Model();
        m.mode = FMM;
        s = old();
        r = restore(m, s);
        ok("holds of another mode are not written there (" + r + ")", m.level("memc") == 0 && !m.calls.contains("(")
                && r.equals("nothing held for mode " + FMM) && s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 2);

        // a write the vendor does not take is said so and its hold goes anyway (no loop on every event)
        m = new Model();
        m.stuckLevel = true;
        s = old();
        r = restore(m, s);
        ok("a refused write is told (" + r + ")", r.contains("memc could not be set back") && s.keys().isEmpty());

        // the app's store
        GamePicture.install(null);
        ok("no store: not busy, nothing restored", !GamePicture.busy());
        try {
            ok("no store: no call", GamePicture.restore(new Model()).equals("kept: no store"));
            Mem app = new Mem();
            GamePicture.install(app);
            ok("an empty store is not busy", !GamePicture.busy());
            app.put(GamePicture.heldKey(CINEMA, HDR10, "memc"), 2);
            ok("a hold makes it busy", GamePicture.busy());
            Model g = new Model();
            ok("the app's store restores", GamePicture.restore(g).contains("memc back to 2") && !GamePicture.busy());
        } catch (Exception e) {
            ok("app store: " + e, false);
        } finally {
            GamePicture.install(null);
        }

        ownValues();

        System.out.println("GamePictureTest: " + (checks - fails) + "/" + checks + " ok");
        if (fails > 0) System.exit(1);
    }

    /**
     * The user's own values of the game picture against the game picture style (TITAN Noir Max beta25: green gain 18
     * set in game mode, Home and back, the style's table over it): a value written in game mode leads on that HDMI
     * input and signal kind, a style picked in the game menu or a reset gives the lead back to the style.
     */
    static void ownValues() {
        int[] reads = {0};
        GamePicture.HdrRead sdr = () -> { reads[0]++; return SDR; };
        GamePicture.HdrRead hdr10 = () -> { reads[0]++; return HDR10; };
        GamePicture.HdrRead broken = () -> { throw new IllegalStateException("78 refused"); };

        Mem s = new Mem();
        ok("nothing kept: the style may go out, the HDR type not read",
                GamePicture.styleMay(s, 1, sdr) && reads[0] == 0);
        GamePicture.edited(s, 1, SDR, false);
        ok("a value written in game mode on HDMI 1 in SDR: no style over it there", !GamePicture.styleMay(s, 1, sdr));
        ok("... the style still goes out for HDR10 on HDMI 1", GamePicture.styleMay(s, 1, hdr10));
        int before = reads[0];
        ok("... and on HDMI 2, with no read", GamePicture.styleMay(s, 2, sdr) && reads[0] == before);
        ok("an unreadable HDR type sends nothing over the user's values", !GamePicture.styleMay(s, 1, broken));
        ok("the store holds one key per input and signal kind", s.keys().size() == 1
                && s.get(GamePicture.ownKey(1, SDR)) == 1);
        GamePicture.edited(s, 0, SDR, false);
        ok("no HDMI port: nothing kept", s.keys().size() == 1);
        GamePicture.edited(s, 1, HDR10, false);
        GamePicture.edited(s, 1, SDR, true);
        ok("a reset gives SDR back to the style, HDR10 keeps the user's values",
                GamePicture.styleMay(s, 1, sdr) && !GamePicture.styleMay(s, 1, hdr10));
        GamePicture.edited(s, 2, SDR, false);
        GamePicture.styled(s, 1);
        ok("a style picked on HDMI 1 leads there for every signal kind, HDMI 2 keeps the user's values",
                GamePicture.styleMay(s, 1, sdr) && GamePicture.styleMay(s, 1, hdr10) && !GamePicture.styleMay(s, 2, sdr));

        // the app's store: nothing kept and the style leads before it is there
        GamePicture.installOwn(null);
        GamePicture.sendStyleWith(null);
        ok("no store: not kept, the style leads", !GamePicture.ownKept() && GamePicture.styleMay(1, broken));
        GamePicture.edited(1, SDR, false);
        ok("no store: a write keeps nothing", GamePicture.styleMay(1, sdr));
        ok("no sender: a reset in game mode sends nothing", !GamePicture.resetInGame(1, SDR));
        Mem app = new Mem();
        GamePicture.installOwn(app);
        try {
            GamePicture.edited(1, SDR, false);
            ok("the app's store keeps the user's lead", GamePicture.ownKept() && !GamePicture.styleMay(1, sdr));
            int[] sent = {0, 0};
            GamePicture.sendStyleWith(port -> { sent[0]++; sent[1] = port; });
            ok("a reset in game mode gives the lead back and sends the style on its port",
                    GamePicture.resetInGame(1, SDR) && sent[0] == 1 && sent[1] == 1 && GamePicture.styleMay(1, sdr));
            ok("a reset without an HDMI port sends nothing", !GamePicture.resetInGame(0, SDR) && sent[0] == 1);
            GamePicture.edited(2, HDR10, false);
            GamePicture.styled(2);
            ok("the app's store: a style picked leads again", GamePicture.styleMay(2, hdr10));
        } finally {
            GamePicture.installOwn(null);
            GamePicture.sendStyleWith(null);
        }
    }
}
