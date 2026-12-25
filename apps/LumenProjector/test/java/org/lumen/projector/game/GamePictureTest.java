// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * GamePicture after the removed option Allow picture mode in game mode, against a vendor display library that stores
 * every motion compensation and noise reduction level per picture mode and HDR type (its window-input-mode-videotype
 * key, written by its game mode state and picture mode calls). A unit that
 * had the option on keeps the user's own levels Lumen turned off under a pick in the app's store; they come back once
 * the game mode reads off, only where the setting still reads off, and the store ends empty.
 */
public final class GamePictureTest {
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

    @Test
    void theGamePictureHasAName() {
        assertWithMessage("the game picture's token").that("game".equals(GamePicture.GAME_TOKEN)).isTrue();
        assertWithMessage("the game picture is mode 4, nothing read is none")
                .that(GamePicture.isGame(4) && !GamePicture.isGame(null)
                && !GamePicture.isGame(1) && !GamePicture.isGame(10) && !GamePicture.isGame(51) && GamePicture.MODE == 4).isTrue();
        assertWithMessage("a read of the game picture is named Game, any other keeps its token")
                .that("game".equals(GamePicture.modeToken(4, null)) && "game".equals(GamePicture.modeToken(4, "custom_4"))
                && "standard".equals(GamePicture.modeToken(1, "standard")) && GamePicture.modeToken(null, null) == null
                && "custom_51".equals(GamePicture.modeToken(51, "custom_51"))).isTrue();
        assertWithMessage("hold keys differ per mode, HDR type and setting")
                .that(!GamePicture.heldKey(CINEMA, SDR, "memc").equals(GamePicture.heldKey(CINEMA, HDR10, "memc"))
                && !GamePicture.heldKey(CINEMA, SDR, "memc").equals(GamePicture.heldKey(FMM, SDR, "memc"))
                && !GamePicture.heldKey(CINEMA, SDR, "memc").equals(GamePicture.heldKey(CINEMA, SDR, "nr"))).isTrue();
    }

    /** Every unit that never had the option on: no vendor call at all. */
    @Test
    void nothingHeld() {
        Model m = new Model();
        Mem s = new Mem();
        String r = restore(m, s);
        assertWithMessage("nothing held: no call (" + r + ")")
                .that(r.equals("kept: nothing held") && m.calls.isEmpty()).isTrue();
    }

    @Test
    void anOldPickAloneGoesWithoutACall() {
        Model m = new Model();
        Mem s = new Mem();
        s.put("pick_" + SDR, FMM);
        String r = restore(m, s);
        assertWithMessage("an old pick alone goes without a call (" + r + ")")
                .that(s.keys().isEmpty() && m.calls.isEmpty()).isTrue();
    }

    @Test
    void theHeldLevelsComeBackWhenTheGameModeEnds() {
        Model m = new Model();
        m.state = 0;
        Mem s = old();
        String r = restore(m, s);
        assertWithMessage("game mode on: the held levels wait (" + r + ")").that(r.startsWith("kept: game mode on")
                && s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 2 && s.get("pick_" + HDR10) == GamePicture.NONE
                && !m.calls.contains("(")).isTrue();

        // the game mode ended: Cinema's levels come back for HDR10, the holds go
        m.state = 1;
        m.calls = "";
        r = restore(m, s);
        assertWithMessage("game mode off: the held levels back (" + r + ")")
                .that(m.level("memc") == 2 && m.level("nr") == 1
                && r.contains("memc back to 2") && r.contains("nr back to 1")).isTrue();
        assertWithMessage("the holds are gone").that(s.keys().isEmpty()).isTrue();
        m.calls = "";
        assertWithMessage("then nothing read again")
                .that(restore(m, s).equals("kept: nothing held") && m.calls.isEmpty()).isTrue();
    }

    @Test
    void aLevelTheUserMovedSinceStays() {
        Model m = new Model();
        m.store(CINEMA, HDR10, "memc", 3);
        Mem s = old();
        String r = restore(m, s);
        assertWithMessage("a moved level stays (" + r + ")")
                .that(m.level("memc") == 3 && r.contains("memc moved since") && m.level("nr") == 1
                && s.keys().isEmpty()).isTrue();
    }

    @Test
    void theHoldsOfAnotherModeWait() {
        Model m = new Model();
        m.mode = FMM;
        Mem s = old();
        String r = restore(m, s);
        assertWithMessage("holds of another mode are not written there (" + r + ")")
                .that(m.level("memc") == 0 && !m.calls.contains("(")
                && r.equals("nothing held for mode " + FMM) && s.get(GamePicture.heldKey(CINEMA, HDR10, "memc")) == 2).isTrue();
    }

    /** It is told and its hold goes anyway: no loop on every event. */
    @Test
    void aWriteTheVendorRefuses() {
        Model m = new Model();
        m.stuckLevel = true;
        Mem s = old();
        String r = restore(m, s);
        assertWithMessage("a refused write is told (" + r + ")")
                .that(r.contains("memc could not be set back") && s.keys().isEmpty()).isTrue();
    }

    @Test
    void theAppsStore() throws Exception {
        GamePicture.install(null);
        assertWithMessage("no store: not busy, nothing restored").that(!GamePicture.busy()).isTrue();
        try {
            assertWithMessage("no store: no call")
                    .that(GamePicture.restore(new Model()).equals("kept: no store")).isTrue();
            Mem app = new Mem();
            GamePicture.install(app);
            assertWithMessage("an empty store is not busy").that(!GamePicture.busy()).isTrue();
            app.put(GamePicture.heldKey(CINEMA, HDR10, "memc"), 2);
            assertWithMessage("a hold makes it busy").that(GamePicture.busy()).isTrue();
            Model g = new Model();
            assertWithMessage("the app's store restores")
                    .that(GamePicture.restore(g).contains("memc back to 2") && !GamePicture.busy()).isTrue();
        } finally {
            GamePicture.install(null);
        }
    }

    /**
     * The user's own values of the game picture against the game picture style (TITAN Noir Max beta25: green gain 18
     * set in game mode, Home and back, the style's table over it): a value written in game mode leads on that HDMI
     * input and signal kind, a style picked in the game menu or a reset gives the lead back to the style.
     */
    @Test
    void theUsersOwnValuesLead() {
        int[] reads = {0};
        GamePicture.HdrRead sdr = () -> { reads[0]++; return SDR; };
        GamePicture.HdrRead hdr10 = () -> { reads[0]++; return HDR10; };
        GamePicture.HdrRead broken = () -> { throw new IllegalStateException("78 refused"); };

        Mem s = new Mem();
        assertWithMessage("nothing kept: the style may go out, the HDR type not read")
                .that(GamePicture.styleMay(s, 1, sdr) && reads[0] == 0).isTrue();
        GamePicture.edited(s, 1, SDR, false);
        assertWithMessage("a value written in game mode on HDMI 1 in SDR: no style over it there")
                .that(!GamePicture.styleMay(s, 1, sdr)).isTrue();
        assertWithMessage("... the style still goes out for HDR10 on HDMI 1")
                .that(GamePicture.styleMay(s, 1, hdr10)).isTrue();
        int before = reads[0];
        assertWithMessage("... and on HDMI 2, with no read")
                .that(GamePicture.styleMay(s, 2, sdr) && reads[0] == before).isTrue();
        assertWithMessage("an unreadable HDR type sends nothing over the user's values")
                .that(!GamePicture.styleMay(s, 1, broken)).isTrue();
        assertWithMessage("the store holds one key per input and signal kind").that(s.keys().size() == 1
                && s.get(GamePicture.ownKey(1, SDR)) == 1).isTrue();
        GamePicture.edited(s, 0, SDR, false);
        assertWithMessage("no HDMI port: nothing kept").that(s.keys().size() == 1).isTrue();
        GamePicture.edited(s, 1, HDR10, false);
        GamePicture.edited(s, 1, SDR, true);
        assertWithMessage("a reset gives SDR back to the style, HDR10 keeps the user's values")
                .that(GamePicture.styleMay(s, 1, sdr) && !GamePicture.styleMay(s, 1, hdr10)).isTrue();
        GamePicture.edited(s, 2, SDR, false);
        GamePicture.styled(s, 1);
        assertWithMessage("a style picked on HDMI 1 leads there for every signal kind, HDMI 2 keeps the user's values")
                .that(GamePicture.styleMay(s, 1, sdr) && GamePicture.styleMay(s, 1, hdr10) && !GamePicture.styleMay(s, 2, sdr))
                .isTrue();
    }

    @Test
    void theAppsStoreOfTheOwnValues() {
        GamePicture.HdrRead sdr = () -> SDR;
        GamePicture.HdrRead hdr10 = () -> HDR10;
        GamePicture.HdrRead broken = () -> { throw new IllegalStateException("78 refused"); };
        // nothing kept and the style leads before it is there
        GamePicture.installOwn(null);
        GamePicture.sendStyleWith(null);
        assertWithMessage("no store: not kept, the style leads")
                .that(!GamePicture.ownKept() && GamePicture.styleMay(1, broken)).isTrue();
        GamePicture.edited(1, SDR, false);
        assertWithMessage("no store: a write keeps nothing").that(GamePicture.styleMay(1, sdr)).isTrue();
        assertWithMessage("no sender: a reset in game mode sends nothing")
                .that(!GamePicture.resetInGame(1, SDR)).isTrue();
        Mem app = new Mem();
        GamePicture.installOwn(app);
        try {
            GamePicture.edited(1, SDR, false);
            assertWithMessage("the app's store keeps the user's lead")
                    .that(GamePicture.ownKept() && !GamePicture.styleMay(1, sdr)).isTrue();
            int[] sent = {0, 0};
            GamePicture.sendStyleWith(port -> { sent[0]++; sent[1] = port; });
            assertWithMessage("a reset in game mode gives the lead back and sends the style on its port")
                    .that(GamePicture.resetInGame(1, SDR) && sent[0] == 1 && sent[1] == 1 && GamePicture.styleMay(1, sdr))
                    .isTrue();
            assertWithMessage("a reset without an HDMI port sends nothing")
                    .that(!GamePicture.resetInGame(0, SDR) && sent[0] == 1).isTrue();
            GamePicture.edited(2, HDR10, false);
            GamePicture.styled(2);
            assertWithMessage("the app's store: a style picked leads again")
                    .that(GamePicture.styleMay(2, hdr10)).isTrue();
        } finally {
            GamePicture.installOwn(null);
            GamePicture.sendStyleWith(null);
        }
    }
}
