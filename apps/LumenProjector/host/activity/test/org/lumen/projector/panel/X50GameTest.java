// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.hal.ArgSpec;
import org.lumen.projector.game.GameHdr;
import org.lumen.projector.game.GamePicture;
import org.lumen.testkit.Check;
import org.lumen.x50.projector.GameHal;
import org.lumen.x50.projector.GameSequences;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * core-menu-x50game host checks: the X50 side of the shared game menu (X50GameIo over GameSequences / GameHal) with a
 * fake HAL that holds every call to the argument range of its Gmpf Call (the allow list's args column, org.lumen.hal
 * ArgSpec), the real module GmModel, and static checks of the sources, the allow list and both X50 profiles.
 *   java org.lumen.projector.panel.X50GameTest APP_DIR GSI_DIR
 */
public final class X50GameTest {
    private static final Check CHECK = new Check("X50GameTest");

    static void ok(String what, boolean c) { CHECK.ok(what, c); }

    static void eq(String what, Object got, Object want) {
        ok(what + " (got " + got + ", want " + want + ")", java.util.Objects.equals(got, want));
    }

    /** method -> ArgSpec of its Gmpf Call (null = no range), read from Gmpf.java. */
    static final Map<String, String> SPECS = new HashMap<>();
    static final List<String> BAD = new ArrayList<>();

    static final class Fake implements GameHal {
        final List<String> log = new ArrayList<>();
        int source = 1, option = 0, vrr = 0, pic = 0, aisr = 0, sound = 190, fps = 120, hdrType = 1, mapping = 0;
        int pictureMode = 3, gamut = 4, aspect = 2;
        boolean hgigOn, freeSyncOn;
        boolean[] dark = new boolean[5];
        int[] prop = {0, 0, 0};
        int[] video = {1, 3840, 2160, 5994, 1, 0};
        int[] area = {0, 257, 3840, 1646};  // 151 of a 21:9 frame on the 2160-line panel
        int panel = 2160;               // 57 disp_height
        boolean sticky;                 // setters change nothing: the read-back disagrees
        boolean stickyOption;
        String failOn;                  // this method throws

        private void call(String method, int... words) {
            log.add(method + Arrays.toString(words));
            if (!SPECS.containsKey(method)) BAD.add("no Gmpf Call for " + method);
            String spec = SPECS.get(method);
            if (spec != null && !ArgSpec.matches(spec, words)) BAD.add(method + Arrays.toString(words) + " outside " + spec);
            if (method.equals(failOn)) throw new IllegalStateException("fake failure of " + method);
        }

        @Override public int currentInputSource() { call("getCurrentInputSource"); return source; }
        @Override public int gameOption() { call("getGameModeOption"); return option; }
        @Override public boolean gameOptionSet(int o) {
            call("setGameModeOption", o);
            if (o < 0 || o > 3) BAD.add("76(" + o + ")");
            if (!stickyOption) option = o;
            return true;
        }
        @Override public int[] gameProp() { call("getGameModeProp"); return prop.clone(); }
        @Override public int vrr(int s) { call("getVRREnableState", s); return vrr; }
        @Override public int vrrSet(boolean on, int s) { call("setVRRModeEnable", on ? 1 : 0, s); if (!sticky) vrr = on ? 1 : 0; return 0; }
        @Override public int gamePicture(int s) { call("getGamePictureMode", s); return pic; }
        /** The style's own dynamic contrast goes on in the hardware (hwContrast) and the switch (contrast) keeps what the user has chosen. */
        @Override public int gamePictureSet(int m, int s) { call("setGamePictureMode", m, s); if (!sticky) pic = m; hwContrast = true; return 0; }
        boolean contrast, hwContrast;
        @Override public boolean dynamicContrast() { call("getTvDynamicContrastEnable"); return contrast; }
        @Override public boolean dynamicContrastSet(boolean on) {
            call("setTvDynamicContrastEnable", on ? 1 : 0);
            contrast = hwContrast = on;
            return true;
        }
        @Override public boolean darkBoost(int p, int s) { call("getDarkBoostState", p, s); return dark[p]; }
        @Override public int darkBoostSet(boolean on, int p, int s) {
            call("setDarkBoostOnoff", on ? 1 : 0, p, s);
            if (!sticky) dark[p] = on;
            return 0;
        }
        @Override public int aisr() { call("getAisrType"); return aisr; }
        @Override public boolean aisrSet(boolean on) { call("setAisrType", on ? 1 : 0); if (!sticky) aisr = on ? 1 : 0; return true; }
        @Override public int gameSound() { call("getGamingSoundEffectMode"); return sound; }
        @Override public boolean gameSoundSet(int m) { call("setGamingSoundEffectMode", m); if (!sticky) sound = m; return true; }
        @Override public int[] videoInfo() { call("getVideoInfo"); return video == null ? null : video.clone(); }
        @Override public int outputFps() { call("getDispOutputFps"); return fps; }
        @Override public int hdrType() { call("getHdrType"); return hdrType; }
        @Override public int hdrMapping() { call("GetHDRDyToneMappingStatus", 0); return mapping; }
        /** The vendor link hdr_dy_tone -> ai_contrast_sw (xgimipq.db settings_t_chain rows 29 / 30). */
        boolean aiLink;
        @Override public boolean hdrMappingSet(boolean on) {
            call("ToggleHDRDyToneMapping", 0, on ? 1 : 0);
            if (!sticky) mapping = on ? 1 : 0;
            if (aiLink) ai = on ? 1 : 0;
            return true;
        }
        int ai;
        @Override public int aiContrast() { call("getAIContrastStatus", 0); return ai; }
        @Override public boolean aiContrastSet(boolean on) { call("toggleAIContrast", 0, on ? 1 : 0); ai = on ? 1 : 0; return true; }
        @Override public boolean hgig() { call("getHGiGMode"); return hgigOn; }
        @Override public boolean hgigSet(boolean on) { call("setHGiGMode", on ? 1 : 0); if (!sticky) hgigOn = on; return true; }
        @Override public int pictureMode() { call("getPictureMode", 1); return pictureMode; }
        @Override public int aspect() { call("getAspectRatio"); return aspect; }
        @Override public boolean aspectGameSet(int v) { call("setAspectRatio", v); if (!sticky) aspect = v; return true; }
        @Override public int gamut(int src, int mode) { call("getDispColorSpace", src, mode); return gamut; }
        @Override public int gamutSet(int v) { call("switchDispColorSpace", v); if (!sticky) gamut = v; return 0; }
        @Override public boolean freeSync() { call("getAmdFreeSyncState"); return freeSyncOn; }
        @Override public boolean freeSyncSet(boolean on) {
            call("setAmdFreeSyncState", on ? 1 : 0);
            if (!sticky) freeSyncOn = on;
            return true;
        }

        @Override public int[] displayArea() { call("getDisplayArea"); return area == null ? null : area.clone(); }
        @Override public boolean displayAreaSet(int l, int t, int w, int hh) {
            call("setDisplayArea", l, t, w, hh);
            if (!sticky) area = new int[] {l, t, w, hh};
            return true;
        }
        @Override public boolean restoreWin(int r) {
            call("restoreWinByAspRatio", r);
            if (!sticky) area = new int[] {0, 257, 3840, 1646};
            return true;
        }
        @Override public int panelHeight() { call("getOutputTimingInfo"); return panel; }

        boolean sent(String prefix) {
            for (String l : log) if (l.startsWith(prefix)) return true;
            return false;
        }

        int index(String prefix) {
            for (int i = 0; i < log.size(); i++) if (log.get(i).startsWith(prefix)) return i;
            return -1;
        }

        boolean anySetter() {
            for (String l : log) if (l.startsWith("set") || l.startsWith("Toggle")) return true;
            return false;
        }
    }

    static final class Clock implements GameSequences.Clock {
        long t;
        @Override public long now() { return t; }
        @Override public void sleep(long ms) { t += ms; }
    }

    /** The calling thread as the HAL thread; later() jobs wait until run by the test. */
    static final class Sync implements X50GameIo.Runner {
        final Fake hal;
        final List<X50GameIo.Job<?>> later = new ArrayList<>();
        final List<Long> laterMs = new ArrayList<>();
        int port = 1;

        Sync(Fake hal) { this.hal = hal; }

        @Override public <T> void query(String what, X50GameIo.Job<T> j, java.util.function.Consumer<T> cb) {
            T v = null;
            try { v = j.run(hal, () -> { hal.log.add("RESET"); return true; }); } catch (Throwable t) { hal.log.add("THROW " + t); }
            cb.accept(v);
        }

        @Override public void later(String what, X50GameIo.Job<?> j, long ms) { later.add(j); laterMs.add(ms); }

        @Override public int activePort() { return port; }

        /** The unit's stock VRR rule this runner reports (GameBridge.vrrTopSpeed on the device), null = none. */
        Boolean vrr;

        @Override public Boolean vrrTopSpeed() { return vrr; }

        void runLater() throws Exception {
            List<X50GameIo.Job<?>> l = new ArrayList<>(later);
            later.clear();
            for (X50GameIo.Job<?> j : l) j.run(hal, () -> { hal.log.add("RESET"); return true; });
        }
    }

    static int[] lastBack = new int[1];
    static GameMenu.Snap lastSnap;

    static void apply(X50GameIo io, String key, int value, int port) {
        lastBack[0] = 12345;
        io.apply(key, value, port, null, (b, s) -> { lastBack[0] = b; lastSnap = s; });
    }

    static GameMenu.Snap read(X50GameIo io, int port) {
        GameMenu.Snap[] out = new GameMenu.Snap[1];
        io.read(port, s -> out[0] = s);
        return out[0];
    }

    public static void main(String[] a) throws Exception {
        File app = new File(a[0]), gsi = new File(a[1]);
        String gmpf = gmpfView(new File(app, "src/org/lumen/x50/projector"));
        Matcher m = Pattern.compile("\\b[A-Z0-9_]+\\(Iface\\.\\w+, (\\d+), \"(\\w+)\"(?:, \"([^\"]*)\")?\\)").matcher(gmpf);
        while (m.find()) SPECS.put(m.group(2), m.group(3));
        behaviour();
        reassert();
        hdrPick();
        statics(app, gsi);
        ok("every fake call is a Gmpf Call inside its range: " + BAD, BAD.isEmpty());
        CHECK.done();
    }

    // ================================================================== game picture re-send (core AllmGame, X50GameAuto)
    /**
     * GameSequences.reassert, the X50 side of Lumen's game picture re-send after a game mode start, a stable signal or an
     * HDR type change: the stock afterGameModeApi calls (VRR and the game picture sent again with the values their
     * getters read, each read back) only while 148 reads game mode on and TV 4 reads the port, also before the game menu
     * opened this boot; the read-back line names 148, the picture mode and the game picture after the writes.
     */
    static void reassert() throws Exception {
        Fake h = new Fake();
        h.prop = new int[] {0, 1, 0};   // game mode on, type Auto, option 0
        h.hdrType = 1;                  // an HDR10 signal
        h.vrr = 1;
        h.pic = 2;                      // RPG
        h.pictureMode = 4;              // the vendor's game picture mode
        GameSequences seq = new GameSequences(new Clock());
        String r = seq.reassert(h, 1);
        ok("re-send, game mode on, menu never opened: getters first, then 145 and 147 with the values read (" + r + ")",
                h.index("getGameModeProp[]") == 0 && h.index("getCurrentInputSource[]") > 0
                        && h.index("getVRREnableState[1]") > 0 && h.index("getGamePictureMode[1]") > h.index("getVRREnableState[1]")
                        && h.index("setVRRModeEnable[1, 1]") > h.index("getGamePictureMode[1]")
                        && h.index("setGamePictureMode[2, 1]") > h.index("setVRRModeEnable[1, 1]"));
        ok("re-send: each write read back, the line names 148, the picture mode and the game picture",
                r.startsWith("sent vrr pic") && r.contains("148=[0, 1, 0]") && r.contains("picture mode=4")
                        && r.contains("game picture=2") && h.vrr == 1 && h.pic == 2);
        ok("re-send: no option, type, state or picture mode write", !h.sent("setGameModeOption") && !h.sent("setGameModeType")
                && !h.sent("setGameModeState") && !h.sent("setPictureMode"));
        ok("re-send: both gates open for the menu", seq.gate(GameSequences.VRR) == GameSequences.GATE_OPEN
                && seq.gate(GameSequences.PIC) == GameSequences.GATE_OPEN);

        h = new Fake();
        h.prop = new int[] {1, 1, 0};   // game mode off
        r = seq.reassert(h, 1);
        ok("re-send, game mode off: only 148 read, nothing sent (" + r + ")", !h.anySetter() && h.log.size() == 1
                && r.startsWith("game mode off"));

        h = new Fake();
        h.prop = new int[] {0, 1, 0};
        h.source = 2;
        r = seq.reassert(h, 1);
        ok("re-send, another port on screen: nothing sent (" + r + ")", !h.anySetter() && r.startsWith("nothing sent"));

        h = new Fake();
        h.prop = new int[] {0, 1, 0};
        h.pic = 9;                      // out of the stock range 0..4
        GameSequences fresh = new GameSequences(new Clock());
        r = fresh.reassert(h, 1);
        ok("re-send, a game picture getter out of range: 147 not sent, VRR still (" + r + ")",
                !h.sent("setGamePictureMode") && h.sent("setVRRModeEnable") && r.startsWith("sent vrr |"));

        ownValues();
    }

    /** The app's store of the user's own values of the game picture on the host (core GamePicture.Store). */
    static final class Own implements GamePicture.Store {
        final Map<String, Integer> v = new HashMap<>();

        @Override public int get(String key) { Integer i = v.get(key); return i == null ? GamePicture.NONE : i; }
        @Override public void put(String key, int value) { if (value == GamePicture.NONE) v.remove(key); else v.put(key, value); }
        @Override public java.util.Set<String> keys() { return new java.util.HashSet<>(v.keySet()); }
    }

    /**
     * TITAN Noir Max beta25: green gain 18 set in the game picture, Home and back, then Lumen's re-send sent the game
     * picture style (147) and its table went over the value. With the user's own values kept for the port and signal
     * kind: the re-send and afterSpeed send VRR only, no 147; a style picked in the game menu gives the lead back; a
     * reset of the picture mode sends the style now (styleAgain).
     */
    static void ownValues() throws Exception {
        Own own = new Own();
        GamePicture.installOwn(own);
        try {
            Fake h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.hdrType = 1;
            h.vrr = 1;
            h.pic = 2;
            h.pictureMode = 4;
            GameSequences seq = new GameSequences(new Clock());
            String r = seq.reassert(h, 1);
            ok("own values: none kept, the re-send sends 147 and reads no HDR type for it (" + r + ")",
                    h.sent("setGamePictureMode") && r.startsWith("sent vrr pic") && h.index("getHdrType[]") < 0);

            GamePicture.edited(1, 1, false);                    // green gain written in the game picture, HDR10, HDMI 1
            h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.hdrType = 1;
            h.vrr = 1;
            h.pic = 2;
            r = seq.reassert(h, 1);
            ok("own values kept: the re-send sends VRR, no 147 over them (" + r + ")",
                    !h.sent("setGamePictureMode") && h.sent("setVRRModeEnable")
                            && r.startsWith("sent vrr (the user's own values of the game picture lead, no pic)"));
            for (boolean on : new boolean[] {false, true}) {    // the vendor's own game mode start has put the contrast on
                h = new Fake();
                h.prop = new int[] {0, 1, 0};
                h.hdrType = 1;
                h.contrast = on;
                h.hwContrast = true;
                r = seq.reassert(h, 1);
                ok("own values kept: no 147, the contrast is " + on + " in the hardware as its switch (" + r + ")",
                        !h.sent("setGamePictureMode") && h.hwContrast == on && h.contrast == on);
            }
            h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.hdrType = 1;
            seq.afterSpeed(h, 1);
            ok("own values kept: afterSpeed sends VRR, no 147", !h.sent("setGamePictureMode") && h.sent("setVRRModeEnable"));
            h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.hdrType = 0;                                      // SDR: the user wrote nothing there
            h.pic = 2;
            r = seq.reassert(h, 1);
            ok("own values of HDR10 only: an SDR signal gets the style (" + r + ")", h.sent("setGamePictureMode[2, 1]"));

            h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.hdrType = 1;
            h.pic = 2;
            seq.read(h, 1);
            int back = seq.write(h, GameSequences.PIC, 3, 1);
            ok("a style picked in the game menu is sent and gives the lead back (" + back + ")",
                    back == 3 && GamePicture.styleMay(1, () -> 1) && own.v.isEmpty());
            h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.hdrType = 1;
            h.pic = 3;
            r = seq.reassert(h, 1);
            ok("after the pick the re-send sends the style again (" + r + ")", h.sent("setGamePictureMode[3, 1]"));

            h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.pic = 3;
            r = seq.styleAgain(h, 1);
            ok("styleAgain (a reset in game mode): 148 first, then 147 with the style 148 reads (" + r + ")",
                    h.index("getGameModeProp[]") == 0 && h.sent("setGamePictureMode[3, 1]") && r.startsWith("sent pic"));
            h = new Fake();
            h.prop = new int[] {1, 1, 0};
            r = seq.styleAgain(h, 1);
            ok("styleAgain with the game mode off: nothing sent (" + r + ")", !h.anySetter() && r.startsWith("game mode off"));
            h = new Fake();
            h.prop = new int[] {0, 1, 0};
            h.source = 2;
            r = seq.styleAgain(h, 1);
            ok("styleAgain with another input on screen: nothing sent (" + r + ")", !h.anySetter() && r.startsWith("nothing sent"));
        } finally {
            GamePicture.installOwn(null);
        }
        GameSequences boot = GameSequences.boot(new Clock());
        ok("the gates of this boot: one, whoever asks first (the game menu, the re-send, the style after a reset)",
                boot != null && boot == GameSequences.boot(new Clock()));
    }


    // ================================================================== the game mode's HDR pick (core GameHdr)
    /** The app's preference on the host. */
    static final class Pick implements GameHdr.Store {
        int v = GameHdr.NONE;

        @Override public int load() { return v; }
        @Override public void save(int mode) { v = mode; }
    }

    /**
     * The X50 side of core GameHdr: the game menu's HDR item kept as the user's pick (the read after the write, only in
     * game mode with HDR10), and GameSequences.hdrKeep at a re-send moment: the stock setHdrMode calls (174 then 191)
     * through the HDR item's gate, only while 148 reads game mode on, TV 4 reads the port and 78 reads HDR10, nothing
     * read without a pick. The vendor's own 1.3.38 start (dtmo_for_game_mode -1:1:1:1) is the fake's tone mapping on.
     */
    static void hdrPick() throws Exception {
        Pick store = new Pick();
        GameHdr.install(store);
        try {
            Fake h = new Fake();
            h.prop = new int[] {0, 1, 0};   // game mode on (Auto)
            h.mapping = 1;                  // the vendor's start: tone mapping on, HGiG off
            GameSequences seq = new GameSequences(new Clock());
            X50GameIo io = new X50GameIo(new Sync(h), seq);
            String r = seq.hdrKeep(h, 1);
            ok("no pick yet: nothing read (" + r + ")", r.startsWith("kept") && h.log.isEmpty());
            read(io, 1);
            apply(io, GmModel.HDR, 2, 1);
            ok("HGiG picked in game with HDR10: kept", store.v == GameHdr.HGIG && h.hgigOn && h.mapping == 0);
            // the next game mode start: the vendor's dtmo tone mapping on, HGiG off (quit game mode, source switch)
            h.mapping = 1;
            h.hgigOn = false;
            h.log.clear();
            GameSequences fresh = new GameSequences(new Clock());   // a new boot: the HDR gate opens on its own read
            r = fresh.hdrKeep(h, 1);
            ok("next start: HGiG back (" + r + ")", r.startsWith("back to HGiG") && h.hgigOn && h.mapping == 0);
            ok("next start: 148, then 78, then 192 before the stock 174(0, 0) then 191(1)",
                    h.index("getGameModeProp[]") == 0 && h.index("getHdrType[]") > 0
                            && h.index("getHGiGMode[]") > h.index("getHdrType[]")
                            && h.index("ToggleHDRDyToneMapping[0, 0]") > h.index("getHGiGMode[]")
                            && h.index("setHGiGMode[1]") > h.index("ToggleHDRDyToneMapping[0, 0]"));
            ok("next start: one 174 and one 191", count(h.log, "ToggleHDRDyToneMapping") == 1 && count(h.log, "setHGiGMode") == 1);
            h.log.clear();
            r = fresh.hdrKeep(h, 1);
            ok("as picked: nothing written (" + r + ")", r.startsWith("kept") && !h.anySetter());
            // only in game mode, with HDR10, on the port on screen
            h.hgigOn = false;
            h.mapping = 1;
            h.prop = new int[] {1, 1, 0};
            h.log.clear();
            r = fresh.hdrKeep(h, 1);
            ok("game mode off: only 148 read (" + r + ")", r.startsWith("kept") && h.log.size() == 1 && !h.anySetter());
            h.prop = new int[] {0, 1, 0};
            h.hdrType = 0;
            h.log.clear();
            r = fresh.hdrKeep(h, 1);
            ok("SDR in game: nothing written (" + r + ")", r.startsWith("kept") && !h.anySetter());
            h.hdrType = 1;
            h.source = 2;
            h.log.clear();
            r = fresh.hdrKeep(h, 1);
            ok("another port on screen: nothing written (" + r + ")", !h.anySetter());
            h.source = 1;
            // a pick outside game mode or with SDR is not kept; tone mapping off is
            h.prop = new int[] {1, 1, 0};
            read(io, 1);
            apply(io, GmModel.HDR, 1, 1);
            ok("a game menu write with game mode off: the pick stays HGiG", store.v == GameHdr.HGIG);
            h.prop = new int[] {0, 1, 0};
            apply(io, GmModel.HDR, 0, 1);
            ok("tone mapping off picked in game: kept", store.v == GameHdr.OFF);
            h.hdrType = 0;
            apply(io, GmModel.HDR, 1, 1);
            ok("refused with SDR: the pick stays off", store.v == GameHdr.OFF);
            h.hdrType = 1;
            // the vendor's next start moved it: another item's write is no pick, nor is an HDR write it refuses
            h.mapping = 1;
            h.hgigOn = false;
            apply(io, GmModel.VRR, 1, 1);
            ok("another item written in game: the pick stays off", store.v == GameHdr.OFF && h.vrr == 1);
            h.sticky = true;
            apply(io, GmModel.HDR, 2, 1);
            ok("an HDR write the vendor refuses: the pick stays off", store.v == GameHdr.OFF && !h.hgigOn);
            h.sticky = false;
            // a write the vendor does not take: said so, the gate closes as for the menu, the pick stays
            Fake s2 = new Fake();
            s2.prop = new int[] {0, 1, 0};
            s2.mapping = 1;
            s2.sticky = true;
            GameSequences g2 = new GameSequences(new Clock());
            r = g2.hdrKeep(s2, 1);
            ok("refused by the vendor: not claimed (" + r + ")", !r.startsWith("back") && store.v == GameHdr.OFF
                    && g2.gate(GameSequences.HDR) == GameSequences.GATE_CLOSED);
        } finally {
            GameHdr.install(null);
        }
    }

    // ================================================================== colour space and FreeSync items
    /**
     * The stock X50 game menu's colour space (COLOR_SPACE_V2: native 4, BT.2020 1, DCI-P3 2, Rec.709 3; OtherViewModel
     * setColorSpace = 102 switchDispColorSpace(v), getDisplayColorSpace = 103(HDMI port, getPictureMode())) and FreeSync
     * (AMD_FREE_SYNC_PREMIUM: 172 setAmdFreeSyncState, 173 getAmdFreeSyncState) items, replayed with the replies the
     * stock code reads.
     */
    static void csFs() throws Exception {
        Fake h = new Fake();
        GameSequences seq = new GameSequences(new Clock());
        X50GameIo io = new X50GameIo(new Sync(h), seq);
        h.source = 2;
        GameMenu.Snap s = read(io, 2);
        ok("cs read: 34 then 103(port 2, picture mode 3), native 4 = menu 0", h.index("getPictureMode[1]") >= 0
                && h.index("getDispColorSpace[2, 3]") > h.index("getPictureMode[1]") && Integer.valueOf(0).equals(s.cs)
                && seq.gate(GameSequences.CS) == GameSequences.GATE_OPEN && !h.anySetter());
        ok("fs read: 173, off = 0", h.sent("getAmdFreeSyncState[]") && Integer.valueOf(0).equals(s.fs)
                && seq.gate(GameSequences.FS) == GameSequences.GATE_OPEN);
        int[][] cs = {{1, 1}, {3, 2}, {4, 3}, {0, 4}};             // menu value, stock wire
        for (int[] c : cs) {
            h.log.clear();
            apply(io, GmModel.CS, c[0], 2);
            ok("cs " + c[0] + ": TV 4 then 102(" + c[1] + ") once, read back by 103, menu " + c[0],
                    h.index("getCurrentInputSource[]") >= 0 && h.index("switchDispColorSpace[" + c[1] + "]") > h.index("getCurrentInputSource[]")
                    && count(h.log, "switchDispColorSpace") == 1 && h.index("getDispColorSpace[2, 3]") > h.index("switchDispColorSpace")
                    && lastBack[0] == c[0] && Integer.valueOf(c[0]).equals(lastSnap.cs));
        }
        ok("cs wire table = stock V2 values (Adobe RGB 7 only on the V1 list)", java.util.Arrays.equals(X50GameIo.CS_WIRE, new int[] {4, 1, 7, 2, 3}));
        ok("cs: an unknown 103 reply is out of range", X50GameIo.csMenu(5) == GmModel.BAD && X50GameIo.csMenu(7) == 2);
        h.pictureMode = 77;
        h.log.clear();
        ok("cs: 34 without a stock picture mode id: no 103, no value", read(io, 2).cs == null && !h.sent("getDispColorSpace"));
        h.pictureMode = 3;
        read(io, 2);
        // FreeSync on and off: 172 then 173, the fresh read re-reads VRR and the speed option (HFR)
        for (int v : new int[] {1, 0}) {
            h.log.clear();
            apply(io, GmModel.FS, v, 2);
            int set = h.index("setAmdFreeSyncState[" + v + "]");
            ok("fs " + v + ": TV 4, 172(" + v + ") once, read back by 173, VRR and 77 read after it", set > h.index("getCurrentInputSource[]")
                    && count(h.log, "setAmdFreeSyncState") == 1 && h.log.subList(set, h.log.size()).contains("getAmdFreeSyncState[]")
                    && h.log.subList(set, h.log.size()).contains("getVRREnableState[2]") && h.log.subList(set, h.log.size()).contains("getGameModeOption[]")
                    && lastBack[0] == v && Integer.valueOf(v).equals(lastSnap.fs));
        }
        // other port on screen: refused, nothing sent
        h.source = 1;
        h.log.clear();
        apply(io, GmModel.FS, 1, 2);
        apply(io, GmModel.CS, 1, 2);
        ok("fs / cs: TV 4 on another port, nothing sent", !h.anySetter() && !h.sent("switchDispColorSpace") && lastBack[0] == GmModel.BAD);
        h.source = 2;
        // sticky vendor: the read-back disagrees, both items close for the boot
        h.sticky = true;
        h.log.clear();
        apply(io, GmModel.FS, 1, 2);
        ok("fs sticky: sent once, read back off, gate closed", h.sent("setAmdFreeSyncState[1]") && lastBack[0] == 0
                && seq.gate(GameSequences.FS) == GameSequences.GATE_CLOSED);
        apply(io, GmModel.CS, 1, 2);
        ok("cs sticky: sent once, read back native, gate closed", h.sent("switchDispColorSpace[1]") && lastBack[0] == 0
                && seq.gate(GameSequences.CS) == GameSequences.GATE_CLOSED);
        h.sticky = false;
        h.log.clear();
        apply(io, GmModel.FS, 1, 2);
        apply(io, GmModel.CS, 1, 2);
        ok("fs / cs after a closed gate: nothing sent", !h.anySetter() && !h.sent("switchDispColorSpace"));
        // a vendor without 173 (older firmware): no answer, the item stays hidden, nothing sent
        Fake f = new Fake();
        f.failOn = "getAmdFreeSyncState";
        GameSequences s2 = new GameSequences(new Clock());
        X50GameIo io2 = new X50GameIo(new Sync(f), s2);
        GameMenu.Snap r2 = read(io2, 1);
        f.log.clear();
        apply(io2, GmModel.FS, 1, 1);
        ok("fs without 173: hidden, nothing sent", r2.fs == null && s2.gate(GameSequences.FS) == GameSequences.GATE_UNKNOWN
                && !f.sent("setAmdFreeSyncState"));
        // a colour space value off the stock lists is never sent, also with the gate open
        Fake h5 = new Fake();
        GameSequences s5 = new GameSequences(new Clock());
        read(new X50GameIo(new Sync(h5), s5), 1);
        for (int v : new int[] {0, 5, 6, 8, -1}) {
            try {
                s5.write(h5, GameSequences.CS, v, 1);
                ok("cs " + v + " refused", false);
            } catch (GameSequences.Refused e) {
                ok("cs " + v + " refused before anything is sent (gate open)", s5.gate(GameSequences.CS) == GameSequences.GATE_OPEN
                        && !h5.sent("switchDispColorSpace"));
            }
        }
    }

    // ================================================================== aspect ratio item
    /** Stock PICTURE_ASPECT_RATIO on GMPF2 (setVideoRatioCommon): TV 35 auto 2, 16:9 1, 21:9 5, 32:9 6, read back by 36. */
    /**
     * Stock ScreenOffsetDialog replayed with the vendor replies it reads: 36 must read 21:9 5 or 32:9 6 (else nothing
     * else is sent), the area of 151 and the panel lines of 57; a move sends 41 with left, width and height of a fresh
     * 151 read; a reset sends 171 with the 36 value; a top outside the panel, another input on screen or an unproven
     * aspect send nothing.
     */
    static void shiftItem() throws Exception {
        Fake h = new Fake();
        GameSequences seq = new GameSequences(new Clock());
        Sync sync = new Sync(h);
        X50GameIo io = new X50GameIo(sync, seq);
        // the VRR speed rule of this unit (stock feature.xml, one image for every stock version: the RS30 Ultra Max
        // Flagship file says true on v1.1.42 and false from v1.1.66): the io hands the game menu what its runner reads
        for (Boolean v : new Boolean[] {Boolean.TRUE, Boolean.FALSE, null}) {
            sync.vrr = v;
            ok("vrr rule: the unit's " + v + " reaches the game menu (null: the profile's)", io.vrrTopSpeed() == v);
        }
        h.aspect = 2;
        int[][] got = new int[1][];
        io.shift(GameSequences.SHIFT_READ, 1, 0, a -> got[0] = a);
        ok("shift with auto: refused, no 151 / 41 / 171", got[0] == null && !h.sent("getDisplayArea")
                && !h.sent("setDisplayArea") && !h.sent("restoreWinByAspRatio"));
        h.aspect = 5;
        h.log.clear();
        io.shift(GameSequences.SHIFT_READ, 1, 0, a -> got[0] = a);
        eq("shift read: TV 4, 36, 151, 57 in this order", h.log, java.util.Arrays.asList("getCurrentInputSource[]",
                "getAspectRatio[]", "getDisplayArea[]", "getOutputTimingInfo[]"));
        ok("shift read: {left, top, width, height, panel}", java.util.Arrays.equals(got[0], new int[] {0, 257, 3840, 1646, 2160}));
        h.log.clear();
        h.area = new int[] {8, 257, 3832, 1646};          // left / width as the vendor reports them now
        io.shift(GameSequences.SHIFT_MOVE, 1, 262, a -> got[0] = a);
        int set = h.index("setDisplayArea[8, 262, 3832, 1646]");
        ok("shift move: 41(left, 262, width, height) after a fresh 151 and 57, then 151 again",
                set > h.index("getDisplayArea[]") && h.index("getDisplayArea[]") > h.index("getAspectRatio[]")
                        && h.log.subList(set + 1, h.log.size()).contains("getDisplayArea[]") && got[0][1] == 262);
        for (int top : new int[] {-1, 515, 2160}) {
            h.log.clear();
            got[0] = new int[0];
            io.shift(GameSequences.SHIFT_MOVE, 1, top, a -> got[0] = a);
            ok("shift move to " + top + ": outside 0..514 of the 2160 panel, nothing sent", got[0] == null && !h.sent("setDisplayArea"));
        }
        h.log.clear();
        io.shift(GameSequences.SHIFT_RESET, 1, 0, a -> got[0] = a);
        ok("shift reset: 171 with the 36 value 5, then the area", h.sent("restoreWinByAspRatio[5]")
                && h.index("restoreWinByAspRatio[5]") < h.index("getDisplayArea[]") && got[0][1] == 257);
        h.aspect = 6;
        h.log.clear();
        io.shift(GameSequences.SHIFT_RESET, 1, 0, a -> got[0] = a);
        ok("shift reset with 32:9: 171(6)", h.sent("restoreWinByAspRatio[6]"));
        h.source = 2;
        h.log.clear();
        io.shift(GameSequences.SHIFT_RESET, 1, 0, a -> got[0] = a);
        ok("shift with another input on screen: nothing sent", got[0] == null && !h.sent("restoreWinByAspRatio")
                && !h.sent("getAspectRatio"));
        h.source = 1;
        h.area = null;
        io.shift(GameSequences.SHIFT_MOVE, 1, 100, a -> got[0] = a);
        ok("shift: 151 answering false sends no 41", got[0] == null && !h.sent("setDisplayArea"));
        h.area = new int[] {0, 257, 3840, 1646};
        h.panel = 0;
        io.shift(GameSequences.SHIFT_READ, 1, 0, a -> got[0] = a);
        ok("shift: a panel height of 0 is no answer", got[0] == null);
        h.panel = 4320;
        io.shift(GameSequences.SHIFT_READ, 1, 0, a -> got[0] = a);
        ok("shift: more panel lines than the 4K panel is no answer", got[0] == null);
        h.panel = 2160;
        GameSequences closed = new GameSequences(new Clock());
        h.aspect = 2;
        closed.read(h, 1);
        h.sticky = true;
        try { closed.write(h, GameSequences.AR, 5, 1); } catch (Exception ignored) { }
        h.sticky = false;
        h.aspect = 5;
        h.log.clear();
        try {
            closed.shift(h, GameSequences.SHIFT_RESET, 1, 0);
            ok("shift after the aspect item closed refused", false);
        } catch (GameSequences.Refused e) {
            ok("shift after a disagreeing aspect read-back closed the item: refused, no 171",
                    closed.gate(GameSequences.AR) == GameSequences.GATE_CLOSED && !h.sent("restoreWinByAspRatio"));
        }
        GameSequences fresh = new GameSequences(new Clock());
        h.aspect = 3;                                    // out of range: the aspect gate stays closed
        h.log.clear();
        try {
            fresh.shift(h, GameSequences.SHIFT_RESET, 1, 0);
            ok("shift with an unproven aspect refused", false);
        } catch (GameSequences.Refused e) {
            ok("shift with an unproven aspect: refused before 151 / 171", !h.sent("getDisplayArea") && !h.sent("restoreWinByAspRatio"));
        }
        h.aspect = 2;
    }

    static void aspectItem() throws Exception {
        GmModel.setWideWire(java.util.Arrays.asList(5, 6));      // the X50 family profile's ar_wide
        Fake h = new Fake();
        GameSequences seq = new GameSequences(new Clock());
        X50GameIo io = new X50GameIo(new Sync(h), seq);
        GameMenu.Snap s = read(io, 1);
        ok("ar read: 36 auto 2 passed raw, gate open", h.sent("getAspectRatio[]") && s.ar == 2
                && seq.gate(GameSequences.AR) == GameSequences.GATE_OPEN);
        int[][] want = {{2, 5}, {3, 6}, {1, 1}, {0, 2}};      // menu value, TV 35 value
        for (int[] w : want) {
            h.log.clear();
            apply(io, GmModel.AR, w[0], 1);
            int set = h.index("setAspectRatio[" + w[1] + "]");
            ok("ar " + w[0] + ": TV 4, 35(" + w[1] + ") once, read back by 36", set > h.index("getCurrentInputSource[]")
                    && count(h.log, "setAspectRatio") == 1 && h.log.subList(set, h.log.size()).contains("getAspectRatio[]")
                    && lastBack[0] == w[1] && lastSnap.ar == w[1]);
        }
        h.aspect = 3;
        ok("ar: 36 reply 3 out of range", read(io, 1).ar == GmModel.BAD);
        h.aspect = 2;
        read(io, 1);
        for (int v : new int[] {0, 3, 4, 7}) {
            try {
                seq.write(h, GameSequences.AR, v, 1);
                ok("ar wire " + v + " refused", false);
            } catch (GameSequences.Refused e) {
                ok("ar wire " + v + " refused before anything is sent (only 1, 2, 5, 6 from the game menu)", !h.sent("setAspectRatio[" + v + "]"));
            }
        }
        h.sticky = true;
        h.log.clear();
        apply(io, GmModel.AR, 2, 1);
        ok("ar sticky: sent once, gate closed", h.sent("setAspectRatio[5]") && seq.gate(GameSequences.AR) == GameSequences.GATE_CLOSED);
        h.sticky = false;
        GmModel.setWideWire(null);
    }

    // ================================================================== HDR item
    /**
     * The stock X50 game menu's HDR item (xhplayer HDR_SETTINGS of getDianaConfigListV2, OtherViewModel.setHdrMode /
     * getCurrentHdrMode, MutexManager hdr_settings_mutex), replayed with the vendor replies the stock code reads:
     * 192 getHGiGMode bool, 175 GetHDRDyToneMappingStatus(0) int (1 = on), 78 getHdrType (HDR10 = 1).
     */
    static void hdr() throws Exception {
        Fake h = new Fake();
        GameSequences seq = new GameSequences(new Clock());
        X50GameIo io = new X50GameIo(new Sync(h), seq);
        GameMenu.Snap s = read(io, 1);
        ok("hdr read: 192 then 175(0), mode off, type HDR10", h.index("getHGiGMode[]") >= 0
                && h.index("GetHDRDyToneMappingStatus[0]") > h.index("getHGiGMode[]") && Integer.valueOf(0).equals(s.hdrMode)
                && s.hdr == 1 && seq.gate(GameSequences.HDR) == GameSequences.GATE_OPEN && !h.anySetter());
        String[][] want = {{"2", "ToggleHDRDyToneMapping[0, 0]", "setHGiGMode[1]"}, {"1", "ToggleHDRDyToneMapping[0, 1]", "setHGiGMode[0]"},
                {"0", "ToggleHDRDyToneMapping[0, 0]", "setHGiGMode[0]"}, {"2", "ToggleHDRDyToneMapping[0, 0]", "setHGiGMode[1]"}};
        for (String[] w : want) {
            int v = Integer.parseInt(w[0]);
            h.log.clear();
            apply(io, GmModel.HDR, v, 1);
            ok("hdr " + v + ": TV 4, 78, then " + w[1] + " before " + w[2] + " (stock setHdrMode order), read back " + v,
                    h.index("getCurrentInputSource[]") >= 0 && h.index("getHdrType[]") > h.index("getCurrentInputSource[]")
                    && h.index(w[1]) > h.index("getHdrType[]") && h.index(w[2]) > h.index(w[1])
                    && h.index("getHGiGMode[]") > h.index(w[2]) && lastBack[0] == v && Integer.valueOf(v).equals(lastSnap.hdrMode));
            ok("hdr " + v + ": exactly one 174 and one 191", count(h.log, "ToggleHDRDyToneMapping") == 1 && count(h.log, "setHGiGMode") == 1);
        }
        // the user's option Same contrast and DBLE everywhere (PictureHolds): off = stock, the vendor link moves the AI contrast
        // and no 157 / 156 is sent; on with the AI contrast held = after the item 157 read and, when it moved, 156 back
        java.util.Map<String, Integer> keeps = new java.util.HashMap<>();
        java.util.Set<org.lumen.menu.FeatureId> rows = java.util.EnumSet.of(org.lumen.menu.FeatureId.PICTURE_AI_CONTRAST,
                org.lumen.menu.FeatureId.PICTURE_KEEP_CONTRAST);
        org.lumen.x50.projector.PictureHoldsAccess.use(keeps, rows);
        h.aiLink = true;
        h.ai = 0;
        h.log.clear();
        apply(io, GmModel.HDR, 1, 1);
        ok("hdr, keep option off: the vendor link turns the AI contrast on, no 157 / 156", h.ai == 1
                && count(h.log, "getAIContrastStatus") == 0 && count(h.log, "toggleAIContrast") == 0);
        apply(io, GmModel.HDR, 0, 1);
        keeps.put("keep_contrast", 1);
        keeps.put("ai_contrast#0", 0);                                 // the user's AI contrast: off
        h.ai = 0;
        h.log.clear();
        apply(io, GmModel.HDR, 1, 1);
        ok("hdr, keep option on: 157 read after 191, 156(0, 0) written back, AI contrast still off", h.ai == 0
                && h.index("getAIContrastStatus[0]") > h.index("setHGiGMode[0]")
                && h.index("toggleAIContrast[0, 0]") > h.index("getAIContrastStatus[0]") && lastBack[0] == 1);
        apply(io, GmModel.HDR, 0, 1);
        org.lumen.x50.projector.PictureHoldsAccess.use(keeps, java.util.EnumSet.of(org.lumen.menu.FeatureId.PICTURE_KEEP_CONTRAST));
        h.ai = 0;
        h.log.clear();
        apply(io, GmModel.HDR, 1, 1);
        ok("hdr, keep option on, the model has no AI contrast row: no 157 / 156", count(h.log, "getAIContrastStatus") == 0
                && count(h.log, "toggleAIContrast") == 0);
        apply(io, GmModel.HDR, 0, 1);
        org.lumen.x50.projector.PictureHoldsAccess.use(null, java.util.Collections.emptySet());
        h.aiLink = false;
        h.mapping = 0;
        ok("HGiG read wins over a tone mapping status 1 (stock getCurrentHdrMode)", (h.mapping = 1) == 1 && (h.hgigOn = true)
                && read(io, 1).hdrMode == 2);
        h.mapping = 0; h.hgigOn = false;
        // refused unless the signal is HDR10: nothing sent, the gate stays open
        for (int t : new int[] {0, 2, 4, 5, 6, -1}) {
            h.hdrType = t;
            h.log.clear();
            apply(io, GmModel.HDR, 1, 1);
            ok("hdr with type " + t + ": refused, nothing sent", !h.anySetter() && lastBack[0] == GmModel.BAD
                    && seq.gate(GameSequences.HDR) == GameSequences.GATE_OPEN);
            ok("hdr with type " + t + ": the snapshot carries the type for the module rule", lastSnap.hdr == (t < 0 ? -1 : t));
        }
        h.hdrType = 1;
        // another HDMI port on screen: refused like every item
        h.source = 2;
        h.log.clear();
        apply(io, GmModel.HDR, 2, 1);
        ok("hdr: TV 4 on another port, nothing sent", !h.anySetter() && lastBack[0] == GmModel.BAD);
        h.source = 1;
        // a read-back that disagrees closes the item for the boot
        h.sticky = true;
        h.log.clear();
        apply(io, GmModel.HDR, 2, 1);
        ok("hdr sticky: sent once, read back off, gate closed", h.sent("setHGiGMode[1]") && lastBack[0] == 0
                && seq.gate(GameSequences.HDR) == GameSequences.GATE_CLOSED);
        h.sticky = false;
        h.log.clear();
        apply(io, GmModel.HDR, 1, 1);
        ok("hdr after a closed gate: nothing sent", !h.anySetter() && lastBack[0] == GmModel.BAD);
        // vendors without the calls (an older RS30 firmware): no answer, the item stays hidden, nothing sent
        Fake f = new Fake();
        f.failOn = "getHGiGMode";
        GameSequences q = new GameSequences(new Clock());
        X50GameIo io2 = new X50GameIo(new Sync(f), q);
        GameMenu.Snap s2 = read(io2, 1);
        ok("192 throws: hdr mode null, gate not open", s2.hdrMode == null && q.gate(GameSequences.HDR) != GameSequences.GATE_OPEN);
        f.log.clear();
        apply(io2, GmModel.HDR, 2, 1);
        ok("192 throws: no write", !f.anySetter());
        Fake g = new Fake();
        g.mapping = 7;
        GameSequences q2 = new GameSequences(new Clock());
        GameMenu.Snap s3 = read(new X50GameIo(new Sync(g), q2), 1);
        ok("175 out of range: hdr mode null, gate not open", s3.hdrMode == null && q2.gate(GameSequences.HDR) == GameSequences.GATE_UNKNOWN);
        // the item on the wire only through GameSequences
        try {
            seq.write(h, GameSequences.HDR, 3, 1);
            ok("hdr 3 on the wire throws", false);
        } catch (Exception e) {
            ok("hdr 3 refused as a value Lumen never sends", String.valueOf(e.getMessage()).contains("hdr 3 is not a value Lumen sends"));
        }
    }

    static int count(List<String> log, String prefix) {
        int n = 0;
        for (String l : log) if (l.startsWith(prefix)) n++;
        return n;
    }

    // ================================================================== behaviour
    static void behaviour() throws Exception {
        // the X50 profiles' game_menu.sound (stock GAME_SOUND_EFFECT: five values), as GameMenu.install sets it
        GmModel.setSounds(5);
        // ---- read first: nothing is written before its getter answered in range
        Fake h = new Fake();
        Clock c = new Clock();
        GameSequences seq = new GameSequences(c);
        Sync run = new Sync(h);
        X50GameIo io = new X50GameIo(run, seq);
        for (String g : GameSequences.GATED) ok(g + " gate unknown before a read", seq.gate(g) == GameSequences.GATE_UNKNOWN);
        for (String k : new String[] {GmModel.VRR, GmModel.PIC, GmModel.DARK, GmModel.SR, GmModel.SND, GmModel.HDR}) {
            Fake f0 = new Fake();
            X50GameIo io0 = new X50GameIo(new Sync(f0), new GameSequences(new Clock()));
            apply(io0, k, 1, 1);
            ok(k + " before any read: nothing sent, no read-back", !f0.anySetter() && lastBack[0] == GmModel.BAD);
            ok(k + ": the fresh read after the refusal comes back", lastSnap != null && f0.sent("getGameModeOption"));
        }

        // ---- one read opens every in-range item
        h.log.clear();
        h.vrr = -1; h.pic = 2; h.dark[2] = true; h.aisr = 0; h.sound = 0; h.option = 1;
        GameMenu.Snap s = read(io, 1);
        ok("read: speed option", s.opt == 1);
        ok("read: running from 148 state 0", s.running);
        ok("read: signal from 122", s.width == 3840 && s.height == 2160 && s.frameCenti == 5994);
        ok("read: raw replies for the module (vrr -1, pic 2, dark 1, snd 0, sr 0)", Integer.valueOf(-1).equals(s.vrr)
                && Integer.valueOf(2).equals(s.pic) && Integer.valueOf(1).equals(s.dark) && Integer.valueOf(0).equals(s.snd) && s.sr == 0);
        ok("read: the module maps them (vrr off, sound off)", GmModel.plain(GmModel.VRR, s.vrr) == 0
                && GmModel.plain(GmModel.SND, s.snd) == 0 && GmModel.plain(GmModel.PIC, s.pic) == 2);
        ok("read: dark scenes asked for the game picture TV 148 read", h.log.contains("getDarkBoostState[2, 1]"));
        for (String g : GameSequences.GATED) ok(g + " gate open after an in-range read", seq.gate(g) == GameSequences.GATE_OPEN);
        ok("read: no setter", !h.anySetter());

        // ---- writes with read-back
        h.log.clear();
        apply(io, GmModel.VRR, 1, 1);
        ok("vrr on: TV 4, 145(1, 1), read back 146", h.log.indexOf("getCurrentInputSource[]") >= 0
                && h.index("setVRRModeEnable[1, 1]") > h.index("getCurrentInputSource") && h.index("getVRREnableState[1]") > h.index("setVRRModeEnable"));
        ok("vrr on: raw read-back 1", lastBack[0] == 1 && Integer.valueOf(1).equals(lastSnap.vrr));
        h.log.clear();
        apply(io, GmModel.PIC, 4, 1);
        ok("pic sport: 147(4, 1), read back 4", h.sent("setGamePictureMode[4, 1]") && lastBack[0] == 4);
        ok("pic sport: the dynamic contrast that the user has off is off in the hardware too", !h.contrast && !h.hwContrast
                && h.sent("setTvDynamicContrastEnable[0]"));
        for (boolean on : new boolean[] {true, false}) {
            Fake cf = new Fake();
            cf.contrast = on;
            GameSequences cs = new GameSequences(new Clock());
            String line = cs.reassert(cf, 1);
            ok("the style sent again: the contrast is " + on + " as its switch (" + line + ")", line.startsWith("sent") && line.contains(" pic")
                    && cf.sent("setGamePictureMode[" + cf.pic + ", 1]") && cf.hwContrast == on && cf.contrast == on);
            cf.failOn = "setTvDynamicContrastEnable";
            line = cs.reassert(cf, 1);
            ok("a contrast that does not answer keeps nothing of the style back (" + line + ")", line.startsWith("sent") && line.contains(" pic"));
        }
        h.log.clear();
        apply(io, GmModel.DARK, 1, 1);
        ok("dark on: the game picture read right before (148), then 149(1, 4, 1)", h.index("getGamePictureMode[1]") >= 0
                && h.index("setDarkBoostOnoff[1, 4, 1]") > h.index("getGamePictureMode[1]") && lastBack[0] == 1);
        h.log.clear();
        h.pic = -1;
        apply(io, GmModel.DARK, 0, 1);
        ok("dark: game picture -1 is 0 (stock getPictureMode)", h.sent("setDarkBoostOnoff[0, 0, 1]") && lastBack[0] == 0);
        h.log.clear();
        apply(io, GmModel.SR, 1, 1);
        ok("sr on: 120(1), read back 121", h.sent("setAisrType[1]") && h.sent("getAisrType") && lastBack[0] == 1);
        h.log.clear();
        apply(io, GmModel.SND, 2, 1);
        ok("snd story: the module's 2 is 192 on the wire", h.sent("setGamingSoundEffectMode[192]") && lastBack[0] == 192
                && GmModel.plain(GmModel.SND, lastBack[0]) == 2);
        h.log.clear();
        apply(io, GmModel.SND, 0, 1);
        ok("snd off = 190", h.sent("setGamingSoundEffectMode[190]") && lastBack[0] == 190);

        hdr();
        csFs();
        aspectItem();
        shiftItem();

        // ---- refusals: nothing sent
        h.log.clear();
        apply(io, "zz", 0, 1);
        ok("an item that is not on the X50: nothing sent", !h.anySetter() && lastBack[0] == GmModel.BAD);
        h.log.clear();
        apply(io, GmModel.SND, 3, 1);
        ok("snd clarity: the module's 3 is 193 on the wire (stock OtherFactory GAME_SOUND_EFFECT_CLARITY)",
                h.sent("setGamingSoundEffectMode[193]") && lastBack[0] == 193 && GmModel.plain(GmModel.SND, 193) == 3);
        h.log.clear();
        apply(io, GmModel.SND, 4, 1);
        ok("snd balanced: the module's 4 is 194 on the wire", h.sent("setGamingSoundEffectMode[194]") && lastBack[0] == 194
                && GmModel.plain(GmModel.SND, 194) == 4);
        h.log.clear();
        apply(io, GmModel.SND, 5, 1);
        ok("snd 5 (no stock value): nothing sent", !h.anySetter() && lastBack[0] == GmModel.BAD);
        for (int wire : new int[] {195, 189, 0}) {
            h.log.clear();
            try {
                seq.write(h, GameSequences.SND, wire, 1);
                ok("game sound " + wire + " on the wire throws", false);
            } catch (Exception e) {
                ok("game sound " + wire + " on the wire refused with the gate open, nothing sent",
                        seq.gate(GameSequences.SND) == GameSequences.GATE_OPEN && !h.anySetter());
            }
        }
        h.log.clear();
        apply(io, GmModel.PIC, 5, 1);
        ok("pic 5 refused", !h.anySetter() && lastBack[0] == GmModel.BAD);
        h.log.clear();
        apply(io, GmModel.VRR, 2, 1);
        ok("vrr 2 refused", !h.anySetter());
        for (int port : new int[] {0, -1, 4}) {
            h.log.clear();
            apply(io, GmModel.VRR, 0, port);
            ok("no HDMI port " + port + ": nothing sent", !h.anySetter() && lastBack[0] == GmModel.BAD);
        }
        h.log.clear();
        h.source = 2;
        apply(io, GmModel.VRR, 0, 1);
        ok("TV 4 reads HDMI 2 for a port 1 session: nothing sent", !h.anySetter() && lastBack[0] == GmModel.BAD);
        h.source = 1;
        h.log.clear();
        try {
            seq.write(h, "lamp", 1, 1);
            ok("an item off the X50 list throws", false);
        } catch (Exception e) {
            ok("an item off the X50 list is refused before anything is sent", !h.anySetter());
        }

        // ---- a disagreeing read-back closes the item for the boot
        h.log.clear();
        h.sticky = true;
        c.t = 0;
        apply(io, GmModel.VRR, 0, 1);
        ok("vrr read back still 1: raw 1 reported", lastBack[0] == 1);
        ok("vrr read back polled about 1.5 s", c.t >= 1_500 && c.t < 1_800);
        ok("vrr closed after the disagreeing read-back", seq.gate(GameSequences.VRR) == GameSequences.GATE_CLOSED);
        h.sticky = false;
        read(io, 1);
        ok("a later in-range read does not reopen a closed item", seq.gate(GameSequences.VRR) == GameSequences.GATE_CLOSED);
        h.log.clear();
        apply(io, GmModel.VRR, 0, 1);
        ok("a closed item never writes again", !h.sent("setVRRModeEnable") && lastBack[0] == GmModel.BAD);
        // silent getter after a write closes too
        h.log.clear();
        h.failOn = "getAisrType";
        apply(io, GmModel.SR, 0, 1);
        ok("sr: no read-back answer = none, closed", lastBack[0] == GmModel.BAD && seq.gate(GameSequences.SR) == GameSequences.GATE_CLOSED);
        h.failOn = null;
        // setter failure: nothing confirmed, the module gets no read-back
        GameSequences seq2 = new GameSequences(new Clock());
        Fake h2 = new Fake();
        X50GameIo io2 = new X50GameIo(new Sync(h2), seq2);
        read(io2, 1);
        h2.failOn = "setGamePictureMode";
        apply(io2, GmModel.PIC, 3, 1);
        ok("a setter that throws: no read-back for the module", lastBack[0] == GmModel.BAD);

        // ---- out-of-range getter: the item stays unknown (hidden by the module, refused here)
        Fake h3 = new Fake();
        GameSequences seq3 = new GameSequences(new Clock());
        X50GameIo io3 = new X50GameIo(new Sync(h3), seq3);
        h3.vrr = 7; h3.pic = 9; h3.aisr = 2; h3.sound = 195; h3.mapping = 7; h3.gamut = 5; h3.aspect = 3;
        h3.failOn = "getAmdFreeSyncState";             // a boolean getter has no out-of-range reply: no answer instead
        GameMenu.Snap s3 = read(io3, 1);
        ok("out-of-range replies are not passed on", s3.vrr == null && s3.pic == null && s3.sr == GmModel.BAD && s3.snd == null
                && s3.hdrMode == null && s3.cs == null && s3.fs == null);
        ok("dark not read without a game picture in range", s3.dark == null && !h3.sent("getDarkBoostState"));
        for (String g : GameSequences.GATED) ok(g + " stays shut after an out-of-range read", seq3.gate(g) != GameSequences.GATE_OPEN);
        h3.log.clear();
        apply(io3, GmModel.SR, 1, 1);
        ok("sr refused while 121 reads 2 (the module does not gate sr)", !h3.anySetter());
        h3.sound = 193;
        read(io3, 1);
        ok("snd 193 (clarity, set in stock) is a stock read: the gate opens, the module shows it as clarity",
                seq3.gate(GameSequences.SND) == GameSequences.GATE_OPEN && GmModel.plain(GmModel.SND, 193) == 3);
        // reads without a port: only the speed / running / signal getters
        Fake h4 = new Fake();
        X50GameIo io4 = new X50GameIo(new Sync(h4), new GameSequences(new Clock()));
        read(io4, -1);
        ok("no port: no item getter", !h4.sent("getVRR") && !h4.sent("getGamePicture") && !h4.sent("getAisr") && !h4.sent("getGaming"));

        // ---- speed (DisplayManager 76 / 77) as stock GameModeApi
        Fake hs = new Fake();
        GameSequences ss = new GameSequences(new Clock());
        Sync rs = new Sync(hs);
        X50GameIo ios = new X50GameIo(rs, ss);
        read(ios, 1);
        hs.log.clear();
        hs.option = 0;
        apply(ios, GmModel.SPEED, GmModel.option(1, 0), 1);
        ok("top speed: the keystone reset BEFORE 76(3) (stock seTopSpeedGameMode: AK.unAKMode first)",
                hs.index("RESET") >= 0 && hs.index("setGameModeOption[3]") > hs.index("RESET"));
        ok("top speed: read back 3", lastBack[0] == 3);
        ok("top speed: afterGameModeApi 200 ms later", rs.later.size() == 1 && rs.laterMs.get(0) == 200L);
        hs.log.clear();
        rs.runLater();
        ok("after speed: VRR and game picture sent again with the values read (146 -> 145, 148 -> 147)",
                hs.index("setVRRModeEnable[0, 1]") > hs.index("getVRREnableState[1]")
                && hs.index("setGamePictureMode[0, 1]") > hs.index("getGamePictureMode[1]"));
        hs.log.clear();
        apply(ios, GmModel.SPEED, GmModel.option(1, 1), 1);
        ok("HFR on at top speed: 76(2) alone (setHighFrameRate), no reset, no afterGameModeApi",
                hs.sent("setGameModeOption[2]") && !hs.sent("RESET") && rs.later.isEmpty() && lastBack[0] == 2);
        hs.log.clear();
        apply(ios, GmModel.SPEED, GmModel.option(0, 1), 1);
        ok("standard: 76(1), no reset, afterGameModeApi", hs.sent("setGameModeOption[1]") && !hs.sent("RESET")
                && rs.later.size() == 1);
        rs.later.clear();
        hs.log.clear();
        apply(ios, GmModel.SPEED, 1, 1);
        ok("same option: nothing sent", !hs.sent("setGameModeOption") && lastBack[0] == 1);
        hs.option = 9;
        hs.log.clear();
        apply(ios, GmModel.SPEED, 0, 1);
        ok("77 out of range: nothing sent", !hs.anySetter() && !hs.sent("RESET") && lastBack[0] == GmModel.BAD);
        hs.option = 0;
        hs.source = 3;
        hs.log.clear();
        apply(ios, GmModel.SPEED, 3, 1);
        ok("speed on another input: nothing sent", !hs.anySetter() && !hs.sent("RESET"));
        hs.source = 1;
        hs.stickyOption = true;
        Clock cs = new Clock();
        GameSequences ss2 = new GameSequences(cs);
        X50GameIo ios2 = new X50GameIo(new Sync(hs), ss2);
        apply(ios2, GmModel.SPEED, 1, 1);
        ok("speed not taken: 77 polled up to 6 s, raw 0 back", lastBack[0] == 0 && cs.t >= 6_000 && cs.t < 6_300);
        hs.stickyOption = false;
        // after speed respects closed gates
        Fake ha = new Fake();
        GameSequences sa = new GameSequences(new Clock());
        Sync ra = new Sync(ha);
        X50GameIo ioa = new X50GameIo(ra, sa);
        ha.vrr = 9;                                     // VRR never in range: its gate stays shut
        read(ioa, 1);
        apply(ioa, GmModel.SPEED, 3, 1);
        ha.log.clear();
        ra.runLater();
        ok("after speed: no 145 for an item whose getter never answered in range", !ha.sent("setVRRModeEnable")
                && ha.sent("setGamePictureMode"));

        // ---- frame counter (stock FpsCell) and running
        Fake hf = new Fake();
        Sync rf = new Sync(hf);
        X50GameIo iof = new X50GameIo(rf, new GameSequences(new Clock()));
        Integer[] fps = new Integer[1];
        hf.vrr = 1; hf.fps = 117;
        iof.fps(f -> fps[0] = f);
        ok("fps with VRR on: DisplayManager 179", fps[0] == 117 && hf.sent("getDispOutputFps") && !hf.sent("getVideoInfo"));
        hf.vrr = 0; hf.log.clear();
        iof.fps(f -> fps[0] = f);
        ok("fps with VRR off: TV 122 frameRate / 100 rounded", fps[0] == 60 && hf.sent("getVideoInfo") && !hf.sent("getDispOutputFps"));
        hf.video = new int[] {0, 0, 0, 0, 0, 0};
        iof.fps(f -> fps[0] = f);
        ok("fps without a signal: -1", fps[0] == -1);
        rf.port = -1; hf.log.clear(); hf.video = new int[] {1, 1920, 1080, 12000, 1, 0};
        iof.fps(f -> fps[0] = f);
        ok("fps without a port: no VRR read", fps[0] == 120 && !hf.sent("getVRREnableState"));
        Boolean[] running = new Boolean[1];
        hf.prop = new int[] {0, 1, 2};
        iof.gameRunning(r -> running[0] = r);
        ok("running = 148 state 0", Boolean.TRUE.equals(running[0]));
        hf.prop = new int[] {1, 1, 2};
        iof.gameRunning(r -> running[0] = r);
        ok("not running = 148 state 1", Boolean.FALSE.equals(running[0]));
        Boolean[] full = {Boolean.TRUE};
        iof.fullFrame(f -> full[0] = f);
        ok("full frame unknown on the X50 (the menu asks before top speed)", full[0] == null);
        ok("no console mark on the X50", !iof.isConsolePort(1) && !iof.isConsolePort(2));
        ok("active port from the runner (GameBridge = InputWindow on the device)", iof.activePort() == -1);
        ok("snap of nothing", X50GameIo.snap(null).opt == GmModel.BAD);
        ok("colour space from 103 (native 4 = menu 0), FreeSync from 173; HDR from 192 / 175", Integer.valueOf(0).equals(s.cs)
                && Integer.valueOf(0).equals(s.fs) && Integer.valueOf(0).equals(s.hdrMode));
    }

    // ================================================================== statics
    static String code(String s) {
        return s.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    static void statics(File app, File gsi) throws Exception {
        File x = new File(app, "src/org/lumen/x50/projector");
        String gmpf = gmpfView(x);
        String seq = Check.read(new File(x, "GameSequences.java"));
        String hal = Check.read(new File(x, "GameHal.java"));
        String bridge = Check.read(new File(x, "GameBridge.java"));
        String io = Check.read(new File(app, "src/org/lumen/projector/panel/X50GameIo.java"));
        // the VRR speed rule: the device runner asks GameBridge, the io its runner; GameBridge reads the key of the boot
        // model's own feature.xml as stock does (absent = false), null when the file cannot be read (the profile's then)
        ok("vrr rule: the device runner asks GameBridge, the io its runner",
                code(io).contains("@Override public Boolean vrrTopSpeed() { return GameBridge.vrrTopSpeed(); }")
                        && code(io).contains("@Override public Boolean vrrTopSpeed() { return run.vrrTopSpeed(); }"));
        ok("vrr rule: GameBridge reads the boot model's feature.xml key, absent = false, unreadable = null",
                code(bridge).contains("static final String VRR_TOP_SPEED = \"support_vrr_only_at_top_speed\";")
                        && code(bridge).contains("String xml = RealCinema.featureXml(App.bootModel());")
                        && code(bridge).contains("return xml == null ? null : SwitchBlank.featureOn(xml, VRR_TOP_SPEED, false);"));

        // the 12 game Calls, each with its exact range, each used once
        Map<String, String> calls = new LinkedHashMap<>();
        calls.put("SET_VRR_MODE_ENABLE(Iface.TV, 145, \"setVRRModeEnable\", \"0..1,1..3\")", "Call.SET_VRR_MODE_ENABLE,");
        calls.put("GET_VRR_ENABLE_STATE(Iface.TV, 146, \"getVRREnableState\", \"1..3\")", "Call.GET_VRR_ENABLE_STATE,");
        calls.put("SET_GAME_PICTURE_MODE(Iface.TV, 147, \"setGamePictureMode\", \"0..4,1..3\")", "Call.SET_GAME_PICTURE_MODE,");
        calls.put("GET_GAME_PICTURE_MODE(Iface.TV, 148, \"getGamePictureMode\", \"1..3\")", "Call.GET_GAME_PICTURE_MODE,");
        calls.put("SET_DARK_BOOST_ONOFF(Iface.TV, 149, \"setDarkBoostOnoff\", \"0..1,0..4,1..3\")", "Call.SET_DARK_BOOST_ONOFF,");
        calls.put("GET_DARK_BOOST_STATE(Iface.TV, 150, \"getDarkBoostState\", \"0..4,1..3\")", "Call.GET_DARK_BOOST_STATE,");
        calls.put("SET_AISR_TYPE(Iface.TV, 120, \"setAisrType\", \"0..1\")", "Call.SET_AISR_TYPE,");
        calls.put("GET_AISR_TYPE(Iface.TV, 121, \"getAisrType\", \"-\")", "Call.GET_AISR_TYPE,");
        calls.put("GET_VIDEO_INFO(Iface.TV, 122, \"getVideoInfo\", \"-\")", "Call.GET_VIDEO_INFO,");
        calls.put("SET_GAMING_SOUND_EFFECT_MODE(Iface.AUDIO, 75, \"setGamingSoundEffectMode\", \"190..194\")", "Call.SET_GAMING_SOUND_EFFECT_MODE,");
        calls.put("GET_GAMING_SOUND_EFFECT_MODE(Iface.AUDIO, 76, \"getGamingSoundEffectMode\", \"-\")", "Call.GET_GAMING_SOUND_EFFECT_MODE,");
        calls.put("GET_DISP_OUTPUT_FPS(Iface.DISPLAY, 179, \"getDispOutputFps\", \"-\")", "Call.GET_DISP_OUTPUT_FPS,");
        calls.put("SET_HGIG_MODE(Iface.TV, 191, \"setHGiGMode\")", "Call.SET_HGIG_MODE,");
        calls.put("SET_AMD_FREE_SYNC_STATE(Iface.TV, 172, \"setAmdFreeSyncState\")", "Call.SET_AMD_FREE_SYNC_STATE,");
        for (Map.Entry<String, String> e : calls.entrySet()) {
            ok("Gmpf game Call " + e.getKey(), gmpf.contains(e.getKey()));
            ok("one call site of " + e.getValue(), Check.countCode(gmpf, e.getValue()) == 1);
        }
        ok("Gmpf implements GameHal", gmpf.contains("implements Hal, HdmiHal, GameHal, LightHal, SleepHal, PictureHal, ProPictureHal,\n        ColorHal, PanTiltHal, ThreeDHal, SoundHal, CecHal, GeometryHal, LensMemoryHal,\n        CustomPictureHal, UniformityHal, CaptureHal, DimHal {"));
        // value guards before the transact (the transport's ArgSpec checks again)
        ok("sound guard before 75", gmpf.indexOf("is not a value Lumen sends (190..194)") > 0
                && gmpf.indexOf("is not a value Lumen sends (190..194)") < gmpf.indexOf("call(Call.SET_GAMING_SOUND_EFFECT_MODE"));
        for (String set : new String[] {"Call.SET_VRR_MODE_ENABLE", "Call.SET_GAME_PICTURE_MODE", "Call.SET_DARK_BOOST_ONOFF",
                "Call.GET_VRR_ENABLE_STATE", "Call.GET_GAME_PICTURE_MODE", "Call.GET_DARK_BOOST_STATE"}) {
            int at = gmpf.indexOf("call(" + set);
            int guard = gmpf.lastIndexOf("source(\"", at);
            ok(set + " checks its HDMI source first, in the same method", at > 0 && guard > 0
                    && !gmpf.substring(guard, at).contains("@Override"));
        }

        // the game setters only through GameSequences (read first, read back); nothing else in the app sends them
        String[] setters = {"vrrSet(", "gamePictureSet(", "darkBoostSet(", "aisrSet(", "gameSoundSet(", "hgigSet(", "freeSyncSet(", "aspectGameSet("};
        List<File> all = new ArrayList<>();
        collect(new File(app, "src"), all);
        for (File f : all) {
            String n = f.getName();
            if (n.matches("Gmpf.java|GmpfCall.java|GmpfIface.java|HalCodes.java") || n.equals("GameHal.java") || n.equals("GameSequences.java")) continue;
            String cd = code(Check.read(f));
            for (String st : setters) {
                // rs30-menu: the RS30 picture page's super resolution row (stock PictureRepository.enableSuperResolution)
                if (n.equals("PictureSequences.java") && st.equals("aisrSet(")) {
                    ok("PictureSequences sends aisrSet once (the RS30 picture row)", Check.count(cd, ".aisrSet(") == 1);
                    continue;
                }
                ok(n + " never calls " + st + " (only GameSequences)", !cd.contains("." + st));
            }
        }
        String seqCode = code(seq);
        ok("GameSequences sends each game setter once in write() and VRR / picture again only in afterSpeed",
                Check.count(seqCode, "h.vrrSet(") == 2 && Check.count(seqCode, "h.gamePictureSet(") == 2
                && Check.count(seqCode, "h.darkBoostSet(") == 1 && Check.count(seqCode, "h.aisrSet(") == 1
                && Check.count(seqCode, "h.gameSoundSet(") == 1);
        ok("GameSequences sends the HDR item's 174 then 191 once each, after the HDR10 check",
                Check.count(seqCode, "h.hdrMappingSet(") == 1 && Check.count(seqCode, "h.hgigSet(") == 1
                && seqCode.indexOf("if (t != HDR_TYPE_HDR10) throw new Refused(") < seqCode.indexOf("h.hdrMappingSet(")
                && seqCode.indexOf("h.hdrMappingSet(") < seqCode.indexOf("h.hgigSet("));
        ok("write: gate checked before the port and the setter", seqCode.indexOf("if (g != GATE_OPEN) throw new Refused(")
                < seqCode.indexOf("final int src = needSource(h, port);")
                && seqCode.indexOf("final int src = needSource(h, port);") < seqCode.indexOf("h.vrrSet(value == 1, src);"));
        ok("every write returns its read-back (the game picture after the pick drop)", Check.count(seqCode, "return readBack(") == 8
                && seqCode.contains("int back = readBack(PIC, value, () -> h.gamePicture(src));") && seqCode.contains("return back;"));
        ok("GameSequences sends 102 and 172 once each, in write()", Check.count(seqCode, "h.gamutSet(") == 1
                && Check.count(seqCode, "h.freeSyncSet(") == 1);
        ok("afterSpeed only for open gates, the game picture style not over the user's own values",
                seqCode.contains("if (gate(VRR) == GATE_OPEN) {") && seqCode.contains("if (gate(PIC) == GATE_OPEN && style) {")
                && seqCode.contains("resend(h, port, GamePicture.styleMay(port, h::hdrType));"));
        ok("top speed resets the keystone before 76", seqCode.indexOf("if (topNew && !topNow) reset.reset();")
                < seqCode.indexOf("h.gameOptionSet(want);") && seqCode.indexOf("if (topNew && !topNow) reset.reset();") > 0);

        // the adapter reaches the HAL only through the bridge and GameSequences
        String ioCode = code(io);
        for (String b : new String[] {"Gmpf", "AidlTransport", "Parcel", "HalThread", "OverlayHost", "GameMenu.install",
                "IBinder", "ServiceManager", "MenuController"}) {
            ok("X50GameIo never names " + b, !ioCode.contains(b));
        }
        ok("X50GameIo writes only through GameSequences", Check.count(ioCode, "seq.write(h, GameSequences.") == 9
                && ioCode.contains("raw = seq.speed(h, value, port, k,"));
        ok("X50GameIo sends the sound as the module's wire value", ioCode.contains("seq.write(h, GameSequences.SND, GmModel.sndWire(value), port)"));
        ok("aspect ratio through the module's wire (profile ar_wide)", ioCode.contains("raw = seq.write(h, GameSequences.AR, GmModel.arWire(value), port);"));
        ok("GameBridge sends nothing of its own (only the job and the stock corner reset)",
                !Pattern.compile("\\bg\\.\\w+\\(").matcher(code(bridge)).find()
                && Check.count(code(bridge), "Sequences.cornerReset(g)") == 2);

        // never the ambient light or a laser / lumens call in the game path
        String[] never = {"setALOnOff", "getALOnOff", "getAmbientLight", "getCurHwCurrent", "DlpLumensComponent",
                "setDispLumensLevel", "getDispLumensLevel", "setLensDispMode", "setDlpLumensLevel", "setDlpLumensMode",
                "LumensModeAndLevel", "setHGiGMode", "ToggleHDRDyToneMapping"};
        for (String n : never) {
            for (String[] f : new String[][] {{"GameHal", hal}, {"GameSequences", seq}, {"GameBridge", bridge}, {"X50GameIo", io}}) {
                ok(f[0] + " never names " + n, !code(f[1]).contains(n));
            }
        }

        // the allow list: the 12 game rows, each with the Call's range; no ambient / laser row anywhere
        List<String[]> rows = new ArrayList<>();
        for (String line : Check.read(new File(gsi, "devices/g0111/research/allowed_lumenprojector.tsv")).split("\n")) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            rows.add(line.split("\t", -1));
        }
        String[][] game = {{"GmTvManager", "145", "0..1,1..3"}, {"GmTvManager", "146", "1..3"}, {"GmTvManager", "147", "0..4,1..3"},
                {"GmTvManager", "148", "1..3"}, {"GmTvManager", "149", "0..1,0..4,1..3"}, {"GmTvManager", "150", "0..4,1..3"},
                {"GmTvManager", "120", "0..1"}, {"GmTvManager", "121", "-"}, {"GmTvManager", "122", "-"},
                {"GmAudioManager", "75", "190..194"}, {"GmAudioManager", "76", "-"}, {"DisplayManager", "179", "-"}};
        for (String[] g : game) {
            boolean found = false;
            for (String[] r : rows) {
                if (r[0].equals(g[0]) && r[1].equals(g[1])) found = r.length > 5 && r[4].equals("args:" + g[2]) && r[5].contains("stock");
            }
            ok("allow list row " + g[0] + " " + g[1] + " args:" + g[2] + " with its stock caller", found);
        }
        // x50-picture-stock: the Boost switch 151 is the light slider's (allowed for the menu), never the game path's:
        // the game files never name setLensDispMode (the list above)
        String[][] forbidden = {{"DisplayManager", "59"}, {"DisplayManager", "60"}, {"ProjectorFocusManager", "50"},
                {"GmFactoryManager", "128"}, {"DisplayManager", "8"}, {"DisplayManager", "9"}, {"DisplayManager", "177"},
                {"DisplayManager", "178"}};
        for (String[] f : forbidden) {
            boolean hit = false;
            for (String[] r : rows) if (r[0].equals(f[0]) && r[1].equals(f[1])) hit = true;
            ok("no allow list row " + f[0] + " " + f[1] + " (ambient light, laser current, lumens)", !hit);
        }
        // signal-dev (d3499404): the FreeSync state 173 is allowed as the signal panel's read only row, never a game call
        boolean freeSyncRead = false;
        for (String[] r : rows) {
            if (r[0].equals("GmTvManager") && r[1].equals("173")) {
                freeSyncRead = r.length > 5 && r[2].equals("getAmdFreeSyncState") && r[4].equals("args:-")
                        && r[5].startsWith("read: the signal panel's FreeSync row and the game menu's FreeSync item");
            }
        }
        ok("allow list row GmTvManager 173: the signal panel's and the game menu's FreeSync read", freeSyncRead);
        boolean freeSyncSet = false;
        for (String[] r : rows) {
            if (r[0].equals("GmTvManager") && r[1].equals("172")) freeSyncSet = r.length == 5 && r[2].equals("setAmdFreeSyncState")
                    && r[4].startsWith("x50 game menu FreeSync item: stock xhplayer OtherViewModel.setAmdFreeSync");
        }
        ok("allow list row GmTvManager 172: the game menu's FreeSync item only", freeSyncSet);

        // both X50 profiles: the game menu on, the proven items only (no aspect ratio), the same on Ultra and Ultra Max
        String want = "\"game_menu\": {\"enabled\": true, \"gated\": [\"sr\", \"ar\"], \"items\": [\"lat\", \"vrr\", \"hfr\", \"fs\", \"pic\", \"cs\", \"dark\", \"sr\", \"ar\", \"so\", \"hdr\", \"snd\", \"aim\", \"fps\", \"theme\"]";
        for (String dev : new String[] {"g0111", "g0100"}) {
            String p = Check.read(new File(gsi, "devices/" + dev + "/menu.json"));
            ok(dev + " profile: game menu with the X50 items", p.contains(want));
            ok(dev + " profile: gear long = game menu", p.contains("\"gear_long\": \"game_menu\""));
            ok(dev + " profile: 21:9 / 32:9 on TV 35 5 / 6", p.contains("\"ar_wide\": [5, 6]"));
        }

        // the host stub of GameMenu has the real module's shapes (Snap fields, Io methods)
        String real = Check.read(new File(gsi, "apps/core/lumen-gamemenu/src/org/lumen/projector/panel/GameMenu.java"));
        String stub = Check.read(new File(app, "test/game/stubs/org/lumen/projector/panel/GameMenu.java"));
        for (String sig : new String[] {"int opt = GmModel.BAD;", "boolean running;", "int width, height, frameCenti;", "int hdr = -1;",
                "Boolean allm;", "int sr = GmModel.BAD;", "int ar = GmModel.BAD;", "Integer vrr, pic, dark, snd;", "Integer cs, hdrMode;", "Integer fs;",
                "void read(int port, Consumer<Snap> cb);", "void apply(String key, int value, int port, Snap now, ApplyResult cb);",
                "void fullFrame(Consumer<Boolean> cb);", "int activePort();", "boolean isConsolePort(int port);",
                "void gameRunning(Consumer<Boolean> cb);", "void fps(Consumer<Integer> cb);", "default int hdmiPorts() { return 2; }",
                "default void shift(int op, int port, int top, Consumer<int[]> cb) { cb.accept(null); }",
                "default Boolean vrrTopSpeed() { return null; }",
                "void done(int rawBack, Snap after);"}) {
            ok("GameMenu stub = module: " + sig, real.contains(sig) && stub.contains(sig));
        }
        String gv = Check.read(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Gmpf.java"));
        // 171 takes a 36 value (the screen shift sends only 5 / 6, GameSequences.shift refuses the rest; the player
        // start's display area check, lumen-hdmi AreaReset, sends what 36 reads)
        ok("Gmpf: 171 only with a 36 value (0..2, 4..6), 41 inside the 4K panel, both behind the aspect row",
                gv.contains("if (ratio < 0 || ratio > 6 || ratio == 3) throw new IllegalArgumentException(\"restoreWinByAspRatio \" + ratio);")
                        && gv.contains("if (left < 0 || left > 3840 || top < 0 || top > 2160 || width < 1 || width > 3840 || height < 1 || height > 2160) {")
                        && gv.contains("extraGuard(FeatureId.PICTURE_ASPECT, \"restoreWin\");")
                        && gv.contains("extraGuard(FeatureId.PICTURE_ASPECT, \"displayAreaSet\");"));
        ok("module Io has 10 methods (the stub mirrors all)", Check.count(code(real.substring(real.indexOf("interface Io {"),
                real.indexOf("static Io sIo;"))), ";") == 10);
    }

    static void collect(File d, List<File> out) {
        File[] l = d.listFiles();
        if (l == null) return;
        for (File f : l) {
            if (f.isDirectory()) collect(f, out);
            else if (f.getName().endsWith(".java")) out.add(f);
        }
    }

    /** Gmpf.java with its allow list (the top-level GmpfCall / GmpfIface) read back in the old nested form, every
     *  HalCodes constant as its number, so the source checks of this test read the calls as before
     *  (vendors/xgimi/tools/hal/check_codes.py holds the names to the stock table). */
    static String gmpfView(File dir) throws Exception {
        String s = Check.read(new File(dir, "Gmpf.java"))
                + Check.read(new File(dir, "GmpfCall.java")).replaceAll("(?m)^(?=.)", "    ")
                + Check.read(new File(dir, "GmpfIface.java")).replaceAll("(?m)^(?=.)", "    ");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("static final int (\\w+) = (0x[0-9A-Fa-f]+|\\d+);")
                .matcher(Check.read(new File(dir, "HalCodes.java")));
        while (m.find()) s = s.replace("HalCodes." + m.group(1) + ",", m.group(2) + ",");
        return s.replace("AidlTransport<GmpfCall>", "\u0000").replace("GmpfCall", "Call").replace("GmpfIface", "Iface")
                .replace("\u0000", "AidlTransport<GmpfCall>");
    }
}
