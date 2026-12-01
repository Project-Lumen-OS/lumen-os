// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * GameHdr against the stock vendor of the X50 / TITAN / RS30 1.3.38 line (libxgimi DispDispatchV4): every
 * setGameModeState(0) ends with a lambda that toggles the HDR dynamic tone mapping of the HDMI source to
 * xgimipq.db disp_config_static dtmo_for_game_mode ("-1:1:1:1": HDMI 1..3 on) without saving it; _setGameModeState
 * turns HGiG off when the game mode ends ("Disable HGiG mode when quit game mode") and _switchInputSource on every
 * source switch. The stock player's game menu writes the HDR item as OtherViewModel.setHdrMode (174(0, mode == 1),
 * then setHGiGMode(mode == 2)) and reads it as getCurrentHdrMode (192 first, then 175).
 */
public final class GameHdrTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** The vendor: game state (0 on), the signal's HDR type, the tone mapping switch and HGiG; dtmo of the source. */
    static class Model implements GameHdr.Vendor {
        int state = 1, hdr = 1, dtmo = 1;
        boolean dtm = true, hgig, hasHgig = true, stuck;
        int normalDtm = 1;              // the tone mapping the normal picture mode's key holds
        String calls = "";

        void gameOn() {                 // setGameModeState(0): the vendor's lambda, isSave false
            state = 0;
            if (dtmo == 0 || dtmo == 1) dtm = dtmo == 1;
        }

        void gameOff() {                // setGameModeState(1): HGiG off, the normal mode's key loads again
            state = 1;
            hgig = false;
            dtm = normalDtm == 1;
        }

        @Override public int[] prop() { calls += "148 "; return new int[] {state, 1, 0}; }
        @Override public int hdrType() { calls += "78 "; return hdr; }
        @Override public int mode() {
            calls += "192 ";
            if (hgig) return GameHdr.HGIG;
            calls += "175 ";
            return dtm ? GameHdr.MAPPING : GameHdr.OFF;
        }
        @Override public boolean offers(int mode) { return mode != GameHdr.HGIG || hasHgig; }
        @Override public boolean write(int mode) {
            calls += "174(" + (mode == GameHdr.MAPPING ? 1 : 0) + ") ";
            if (!stuck) dtm = mode == GameHdr.MAPPING;
            if (hasHgig) {
                calls += "191(" + (mode == GameHdr.HGIG) + ") ";
                if (!stuck) hgig = mode == GameHdr.HGIG;
            }
            return mode() == mode;
        }
    }

    /** The app's preference in memory. */
    static final class Mem implements GameHdr.Store {
        int v = GameHdr.NONE, saves;

        @Override public int load() { return v; }
        @Override public void save(int mode) { v = mode; saves++; }
    }

    private static String apply(Model m, Mem s) {
        try {
            return GameHdr.apply(m, s);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] a) {
        // never chosen in game: the vendor's own value, no call at all
        Model m = new Model();
        Mem s = new Mem();
        m.gameOn();
        String r = apply(m, s);
        ok("no choice yet: nothing read or sent (" + r + ")", r.startsWith("kept") && m.calls.isEmpty());
        ok("no choice yet: the vendor's forced tone mapping stays", m.dtm && !m.hgig);

        // the AVS case: TITAN, HDR10 console, the user picks HGiG in the game menu
        ok("HGiG picked in game, HDR10: kept", GameHdr.chose(s, GameHdr.running(m.prop()), m.hdr, GameHdr.HGIG) && s.v == GameHdr.HGIG);
        m.hgig = true;
        m.dtm = false;
        m.gameOff();
        ok("game mode off: the vendor drops HGiG, the normal key's tone mapping", !m.hgig && m.dtm);
        m.calls = "";
        r = apply(m, s);
        ok("game mode off: nothing written (" + r + ")", r.startsWith("kept") && !m.calls.contains("174"));
        m.gameOn();
        ok("next game mode start: the vendor forces dtmo, HGiG off", m.dtm && !m.hgig);
        m.calls = "";
        r = apply(m, s);
        ok("next start: HGiG back (" + r + ")", m.hgig && !m.dtm && r.startsWith("back"));
        ok("next start: the stock setHdrMode order, 174 then 191", m.calls.contains("174(0) 191(true) "));
        ok("next start: game state and HDR type read before any write",
                m.calls.indexOf("148 ") < m.calls.indexOf("78 ") && m.calls.indexOf("78 ") < m.calls.indexOf("174"));
        m.calls = "";
        r = apply(m, s);
        ok("already as chosen: nothing written (" + r + ")", r.startsWith("kept") && !m.calls.contains("174"));

        // a tone mapping choice (off) survives the vendor's forced on
        s = new Mem();
        m = new Model();
        m.gameOn();
        ok("tone mapping off picked in game: kept", GameHdr.chose(s, GameHdr.running(m.prop()), m.hdr, GameHdr.OFF));
        m.dtm = false;
        m.gameOff();
        m.gameOn();
        ok("game start: dtmo forced it on", m.dtm);
        r = apply(m, s);
        ok("game start: off again (" + r + ")", !m.dtm && !m.hgig);
        m.gameOff();
        ok("game mode off: the normal mode keeps its own tone mapping", m.dtm);

        // the AURA 3 Max case (no dtmo row: the code default -1:0:0:0 forces off)
        s = new Mem();
        m = new Model();
        m.dtmo = 0;
        m.gameOn();
        GameHdr.chose(s, GameHdr.running(m.prop()), m.hdr, GameHdr.MAPPING);
        m.gameOff();
        m.gameOn();
        ok("dtmo 0: forced off at the start", !m.dtm);
        apply(m, s);
        ok("dtmo 0: tone mapping on again", m.dtm);

        // no write outside HDR10 or outside game mode
        s = new Mem();
        s.v = GameHdr.OFF;
        m = new Model();
        m.gameOn();
        m.hdr = 0;
        m.calls = "";
        r = apply(m, s);
        ok("SDR in game: nothing written (" + r + ")", r.startsWith("kept") && !m.calls.contains("174") && !m.calls.contains("192"));
        m.hdr = 2;
        r = apply(m, s);
        ok("Dolby Vision in game: nothing written", r.startsWith("kept") && !m.calls.contains("174"));
        m.hdr = 1;
        m.state = 1;
        m.calls = "";
        r = apply(m, s);
        ok("game mode off: no HDR read (" + r + ")", r.startsWith("kept") && m.calls.equals("148 "));

        // chose keeps only a pick made in game with HDR10, and only the three values
        s = new Mem();
        ok("a pick outside game mode is not kept", !GameHdr.chose(s, GameHdr.running(new int[] {1, 1, 0}), 1, GameHdr.OFF) && s.v == GameHdr.NONE);
        ok("a pick with SDR is not kept", !GameHdr.chose(s, GameHdr.running(new int[] {0, 1, 0}), 0, GameHdr.OFF) && s.v == GameHdr.NONE);
        ok("an unread game state is not kept", !GameHdr.chose(s, GameHdr.running(null), 1, GameHdr.OFF) && s.v == GameHdr.NONE);
        ok("an out of range value is not kept", !GameHdr.chose(s, GameHdr.running(new int[] {0, 1, 0}), 1, 3) && s.v == GameHdr.NONE);
        ok("a negative value is not kept", !GameHdr.chose(s, GameHdr.running(new int[] {0, 1, 0}), 1, -1) && s.v == GameHdr.NONE);
        ok("the same value again is not saved twice", GameHdr.chose(s, GameHdr.running(new int[] {0, 1, 0}), 1, GameHdr.MAPPING)
                && GameHdr.chose(s, GameHdr.running(new int[] {0, 1, 0}), 1, GameHdr.MAPPING) && s.saves == 1);

        // a family without HGiG (the gmpf picture page: tone mapping only)
        s = new Mem();
        s.v = GameHdr.HGIG;
        m = new Model();
        m.hasHgig = false;
        m.gameOn();
        m.calls = "";
        r = apply(m, s);
        ok("HGiG kept on a model without it: nothing written (" + r + ")", r.startsWith("kept") && !m.calls.contains("174"));
        s.v = GameHdr.OFF;
        r = apply(m, s);
        ok("no HGiG: only the tone mapping call", !m.dtm && !m.calls.contains("191"));

        // a write the vendor does not take is reported, and the choice stays
        s = new Mem();
        s.v = GameHdr.OFF;
        m = new Model();
        m.gameOn();
        m.stuck = true;
        r = apply(m, s);
        ok("refused write: said so (" + r + ")", r.startsWith("could not") && s.v == GameHdr.OFF);
        // a stored value from an older build that is out of range: nothing read
        s = new Mem();
        s.v = 7;
        m = new Model();
        m.gameOn();
        m.calls = "";
        r = apply(m, s);
        ok("a bad stored value: nothing read", r.startsWith("kept") && m.calls.isEmpty());
        ok("names", "off".equals(GameHdr.name(GameHdr.OFF)) && "tone mapping".equals(GameHdr.name(GameHdr.MAPPING))
                && "HGiG".equals(GameHdr.name(GameHdr.HGIG)));

        // the app's store: nothing before install, then the pick and the check go through it
        Model q = new Model();
        q.gameOn();
        ok("no store: no pick", !GameHdr.installed() && !GameHdr.picked() && !GameHdr.chose(true, 1, GameHdr.OFF));
        try {
            q.calls = "";
            ok("no store: nothing read", GameHdr.apply(q).startsWith("kept") && q.calls.isEmpty());
            Mem app = new Mem();
            GameHdr.install(app);
            ok("installed, nothing picked yet", GameHdr.installed() && !GameHdr.picked());
            ok("installed: a pick in game is kept", GameHdr.chose(true, 1, GameHdr.OFF) && app.v == GameHdr.OFF && GameHdr.picked());
            ok("installed: the check uses it", GameHdr.apply(q).startsWith("back") && !q.dtm);
            GameHdr.install(null);
            ok("dropped: no pick", !GameHdr.installed() && !GameHdr.picked());
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        System.out.println("GameHdrTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
