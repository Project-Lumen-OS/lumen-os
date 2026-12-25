// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * GameHdr against the stock vendor of the X50 / TITAN / RS30 1.3.38 line (libxgimi DispDispatchV4): every
 * setGameModeState(0) ends with a lambda that toggles the HDR dynamic tone mapping of the HDMI source to
 * xgimipq.db disp_config_static dtmo_for_game_mode ("-1:1:1:1": HDMI 1..3 on) without saving it; _setGameModeState
 * turns HGiG off when the game mode ends ("Disable HGiG mode when quit game mode") and _switchInputSource on every
 * source switch. The stock player's game menu writes the HDR item as OtherViewModel.setHdrMode (174(0, mode == 1),
 * then setHGiGMode(mode == 2)) and reads it as getCurrentHdrMode (192 first, then 175).
 */
public final class GameHdrTest {
    /** The vendor: game state (0 on), the signal's HDR type, the tone mapping switch and HGiG; dtmo of the source. */
    static class Model extends NoGameHal {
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

        @Override public int[] gameProp() { calls += "148 "; return new int[] {state, 1, 0}; }
        @Override public int hdrType() { calls += "78 "; return hdr; }
        int mode() {
            calls += "192 ";
            if (hgig) return GameHdr.HGIG;
            calls += "175 ";
            return dtm ? GameHdr.MAPPING : GameHdr.OFF;
        }
        boolean write(int mode) {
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
        GameHdr.install(s);
        try {
            GameHdr.Due d = GameHdr.due(m, m.hasHgig, m::mode);
            return d.mode == GameHdr.NONE ? d.line : d.line(m.write(d.mode));
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            GameHdr.install(null);
        }
    }

    // never chosen in game: the vendor's own value, no call at all
    @Test
    void neverChosenInGame() {
        Model m = new Model();
        Mem s = new Mem();
        m.gameOn();
        String r = apply(m, s);
        assertWithMessage("no choice yet: nothing read or sent (" + r + ")")
                .that(r.startsWith("kept") && m.calls.isEmpty()).isTrue();
        assertWithMessage("no choice yet: the vendor's forced tone mapping stays").that(m.dtm && !m.hgig).isTrue();
    }

    // the AVS case: TITAN, HDR10 console, the user picks HGiG in the game menu
    @Test
    void theAvsCase() {
        Model m = new Model();
        Mem s = new Mem();
        m.gameOn();
        assertWithMessage("HGiG picked in game, HDR10: kept")
                .that(GameHdr.chose(s, GameState.running(m.gameProp()), m.hdr, GameHdr.HGIG) && s.v == GameHdr.HGIG).isTrue();
        m.hgig = true;
        m.dtm = false;
        m.gameOff();
        assertWithMessage("game mode off: the vendor drops HGiG, the normal key's tone mapping")
                .that(!m.hgig && m.dtm).isTrue();
        m.calls = "";
        String r = apply(m, s);
        assertWithMessage("game mode off: nothing written (" + r + ")")
                .that(r.startsWith("kept") && !m.calls.contains("174")).isTrue();
        m.gameOn();
        assertWithMessage("next game mode start: the vendor forces dtmo, HGiG off").that(m.dtm && !m.hgig).isTrue();
        m.calls = "";
        r = apply(m, s);
        assertWithMessage("next start: HGiG back (" + r + ")").that(m.hgig && !m.dtm && r.startsWith("back")).isTrue();
        assertWithMessage("next start: the stock setHdrMode order, 174 then 191")
                .that(m.calls.contains("174(0) 191(true) ")).isTrue();
        assertWithMessage("next start: game state and HDR type read before any write")
                .that(m.calls.indexOf("148 ") < m.calls.indexOf("78 ") && m.calls.indexOf("78 ") < m.calls.indexOf("174"))
                .isTrue();
        m.calls = "";
        r = apply(m, s);
        assertWithMessage("already as chosen: nothing written (" + r + ")")
                .that(r.startsWith("kept") && !m.calls.contains("174")).isTrue();
    }

    // a tone mapping choice (off) survives the vendor's forced on
    @Test
    void aToneMappingChoiceSurvivesTheVendor() {
        Mem s = new Mem();
        Model m = new Model();
        m.gameOn();
        assertWithMessage("tone mapping off picked in game: kept")
                .that(GameHdr.chose(s, GameState.running(m.gameProp()), m.hdr, GameHdr.OFF)).isTrue();
        m.dtm = false;
        m.gameOff();
        m.gameOn();
        assertWithMessage("game start: dtmo forced it on").that(m.dtm).isTrue();
        String r = apply(m, s);
        assertWithMessage("game start: off again (" + r + ")").that(!m.dtm && !m.hgig).isTrue();
        m.gameOff();
        assertWithMessage("game mode off: the normal mode keeps its own tone mapping").that(m.dtm).isTrue();
    }

    // the AURA 3 Max case (no dtmo row: the code default -1:0:0:0 forces off)
    @Test
    void theAura3MaxCase() {
        Mem s = new Mem();
        Model m = new Model();
        m.dtmo = 0;
        m.gameOn();
        GameHdr.chose(s, GameState.running(m.gameProp()), m.hdr, GameHdr.MAPPING);
        m.gameOff();
        m.gameOn();
        assertWithMessage("dtmo 0: forced off at the start").that(!m.dtm).isTrue();
        apply(m, s);
        assertWithMessage("dtmo 0: tone mapping on again").that(m.dtm).isTrue();
    }

    // no write outside HDR10 or outside game mode
    @Test
    void noWriteOutsideHdr10OrOutsideGame() {
        Mem s = new Mem();
        s.v = GameHdr.OFF;
        Model m = new Model();
        m.gameOn();
        m.hdr = 0;
        m.calls = "";
        String r = apply(m, s);
        assertWithMessage("SDR in game: nothing written (" + r + ")")
                .that(r.startsWith("kept") && !m.calls.contains("174") && !m.calls.contains("192")).isTrue();
        m.hdr = 2;
        r = apply(m, s);
        assertWithMessage("Dolby Vision in game: nothing written")
                .that(r.startsWith("kept") && !m.calls.contains("174")).isTrue();
        m.hdr = 1;
        m.state = 1;
        m.calls = "";
        r = apply(m, s);
        assertWithMessage("game mode off: no HDR read (" + r + ")")
                .that(r.startsWith("kept") && m.calls.equals("148 ")).isTrue();
    }

    // chose keeps only a pick made in game with HDR10, and only the three values
    @Test
    void choseKeepsOnlyAPickMadeIn() {
        Mem s = new Mem();
        assertWithMessage("a pick outside game mode is not kept")
                .that(!GameHdr.chose(s, GameState.running(new int[] {1, 1, 0}), 1, GameHdr.OFF) && s.v == GameHdr.NONE)
                .isTrue();
        assertWithMessage("a pick with SDR is not kept")
                .that(!GameHdr.chose(s, GameState.running(new int[] {0, 1, 0}), 0, GameHdr.OFF) && s.v == GameHdr.NONE)
                .isTrue();
        assertWithMessage("an unread game state is not kept")
                .that(!GameHdr.chose(s, GameState.running(null), 1, GameHdr.OFF) && s.v == GameHdr.NONE).isTrue();
        assertWithMessage("an out of range value is not kept")
                .that(!GameHdr.chose(s, GameState.running(new int[] {0, 1, 0}), 1, 3) && s.v == GameHdr.NONE).isTrue();
        assertWithMessage("a negative value is not kept")
                .that(!GameHdr.chose(s, GameState.running(new int[] {0, 1, 0}), 1, -1) && s.v == GameHdr.NONE).isTrue();
        assertWithMessage("the same value again is not saved twice")
                .that(GameHdr.chose(s, GameState.running(new int[] {0, 1, 0}), 1, GameHdr.MAPPING)
                && GameHdr.chose(s, GameState.running(new int[] {0, 1, 0}), 1, GameHdr.MAPPING) && s.saves == 1).isTrue();
    }

    // a family without HGiG (the gmpf picture page: tone mapping only)
    @Test
    void aFamilyWithoutHGiG() {
        Mem s = new Mem();
        s.v = GameHdr.HGIG;
        Model m = new Model();
        m.hasHgig = false;
        m.gameOn();
        m.calls = "";
        String r = apply(m, s);
        assertWithMessage("HGiG kept on a model without it: nothing written (" + r + ")")
                .that(r.startsWith("kept") && !m.calls.contains("174")).isTrue();
        s.v = GameHdr.OFF;
        r = apply(m, s);
        assertWithMessage("no HGiG: only the tone mapping call").that(!m.dtm && !m.calls.contains("191")).isTrue();
    }

    // a write the vendor does not take is reported, and the choice stays
    @Test
    void aWriteTheVendorDoesNotTake() {
        Mem s = new Mem();
        s.v = GameHdr.OFF;
        Model m = new Model();
        m.gameOn();
        m.stuck = true;
        String r = apply(m, s);
        assertWithMessage("refused write: said so (" + r + ")")
                .that(r.startsWith("could not") && s.v == GameHdr.OFF).isTrue();
    }

    // a stored value from an older build that is out of range: nothing read
    @Test
    void aStoredValueFromAnOlderBuild() {
        Mem s = new Mem();
        s.v = 7;
        Model m = new Model();
        m.gameOn();
        m.calls = "";
        String r = apply(m, s);
        assertWithMessage("a bad stored value: nothing read").that(r.startsWith("kept") && m.calls.isEmpty()).isTrue();
        assertWithMessage("names")
                .that("off".equals(GameHdr.name(GameHdr.OFF)) && "tone mapping".equals(GameHdr.name(GameHdr.MAPPING))
                && "HGiG".equals(GameHdr.name(GameHdr.HGIG))).isTrue();
    }

    // the app's store: nothing before install, then the pick and the check go through it
    @Test
    void theAppStore() {
        Model q = new Model();
        q.gameOn();
        assertWithMessage("no store: no pick")
                .that(!GameHdr.installed() && !GameHdr.picked() && !GameHdr.chose(true, 1, GameHdr.OFF)).isTrue();
        try {
            q.calls = "";
            GameHdr.mappingWritten(q);
            assertWithMessage("no store: nothing read").that(apply(q, null).startsWith("kept") && q.calls.isEmpty()).isTrue();
            Mem app = new Mem();
            GameHdr.install(app);
            assertWithMessage("installed, nothing picked yet").that(GameHdr.installed() && !GameHdr.picked()).isTrue();
            assertWithMessage("installed: a pick in game is kept")
                    .that(GameHdr.chose(true, 1, GameHdr.OFF) && app.v == GameHdr.OFF && GameHdr.picked()).isTrue();
            assertWithMessage("installed: the check uses it").that(apply(q, app).startsWith("back") && !q.dtm).isTrue();
            assertWithMessage("dropped: no pick").that(!GameHdr.installed() && !GameHdr.picked()).isTrue();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    // the row of the tone mapping: in a game with HDR10 its value is the pick of the game mode
    @Test
    void theRowOfTheToneMapping() throws Exception {
        Model m = new Model() {
            @Override public int hdrMapping() { calls += "175 "; return dtm ? 1 : 0; }
        };
        Mem s = new Mem();
        GameHdr.install(s);
        try {
            m.dtm = false;
            GameHdr.mappingWritten(m);
            assertWithMessage("no game: nothing more is read").that(m.calls.equals("148 ") && s.v == GameHdr.NONE).isTrue();
            m.state = 0;
            m.hdr = 0;
            GameHdr.mappingWritten(m);
            assertWithMessage("SDR").that(s.v).isEqualTo(GameHdr.NONE);
            m.hdr = 1;
            GameHdr.mappingWritten(m);
            assertThat(s.v).isEqualTo(GameHdr.OFF);
            m.dtm = true;
            GameHdr.mappingWritten(m);
            assertThat(s.v).isEqualTo(GameHdr.MAPPING);
        } finally {
            GameHdr.install(null);
        }
    }
}
