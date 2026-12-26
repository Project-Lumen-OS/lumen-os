// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lumen game menu: the menu logic as plain Java (no Android, no HAL). What an item does is that of the stock game menu
 * (xhplayer, list Product_dapeng).
 *
 * Items and vendor calls (Z9X HIDL, values from the stock code):
 *   lat  response speed   IGmpf 647/648 (speed bit of the option: 0/1 standard, 3/2 turbo)       proven (Lumen 1.0.4)
 *   hfr  high frame rate  IGmpf 647/648 (HFR bit: 1/2 on)                                          proven (Lumen 1.0.4)
 *   sr   super resolution IGmpf2 321/322                                                          proven (Lumen 1.0.4)
 *   ar   aspect ratio     IGmpf 664/665, Auto (wire 2) and 16:9 (wire 1)                           proven (Lumen 1.0.4)
 *   vrr  VRR              IGmpf2 300/301 (state 0/1, source 1/2)                                   NEW, gated
 *   pic  game picture     IGmpf2 298/299 (mode 0..4, source 1/2)                                   NEW, gated
 *   dark dark scenes      IGmpf2 296/297 (on, picture mode 0..4, source 1/2)                       NEW, gated
 *   snd  game sound       IGmpf2 1/2 (190 off, 191 surround, 192 story; 0 reads as off)            NEW, gated
 *                         (where the stock has them also 193 clarity, 194 balanced: profile game_menu.sound, setSounds)
 *   aim  crosshair        no vendor call, our own window
 *   fps  frame counter    no write, our own window, the frame rate of 662 (proven)
 *   fs   AMD FreeSync Premium (stock xhplayer AMD_FREE_SYNC_PREMIUM: TV 172 / 173)                  NEW, gated
 * A gated item is shown only after its getter answered a value inside the stock range on this unit ({@link Caps}), and
 * every write is read back.
 * 21:9 and 32:9 (stock common values 6 / 7) are offered where the profile names their wire values (game_menu.ar_wide:
 * TV 35 setAspectRatio 5 / 6, stock GmDisplayManager.getVideoRatioFromCommonVal on GMPF2); a profile that names none does not
 * have them (the 665 values for them were never read live). Stock rules: VRR and FreeSync not with a wide
 * format, the item refused while VRR is on; a wide option only shows the stock tip (source at 3840 x 2160).
 */
final class GmModel {
    private GmModel() {}

    // ================================================================== items
    static final String LAT = "lat", VRR = "vrr", HFR = "hfr", PIC = "pic", DARK = "dark", SR = "sr", AR = "ar",
            SND = "snd", AIM = "aim", FPS = "fps";
    /**
     * AMD FreeSync Premium (stock xhplayer AMD_FREE_SYNC_PREMIUM, off / on): refused on picking below top speed where
     * the model allows VRR only there (freesync_requires_top_speed) and with 21:9 / 32:9 (vrr_mutex); while it is on,
     * high frame rate cannot go off (close_high_frame_rate_under_freeSync). Gated like VRR.
     */
    static final String FS = "fs";
    /**
     * Items of the stock game bar of some models: colour space (menu values 0 Native, 1 BT.2020, 2 Adobe RGB, 3 DCI-P3, 4 Rec.709; the
     * device Io maps its wire values) and HDR (0 off, 1 dynamic tone mapping, 2 HGIG; offered only while the device
     * answers, e.g. HDR10 content). Gated like VRR: shown only after the device's getter answered.
     */
    static final String CS = "cs", HDR = "hdr";
    /**
     * Screen shift (stock xhplayer SCREEN_OFFSET, ScreenOffsetDialog): a band over the 21:9 / 32:9 picture, UP / DOWN
     * move it 3 UI lines, a long OK restores the frame of the aspect ratio, BACK leaves it. Refused on picking unless the
     * aspect ratio is 21:9 or 32:9 (MutexManager toast_not_support_screen_offset); shown only where the aspect item is.
     */
    static final String SO = "so";
    /**
     * Menu theme (stock xhplayer MENU_THEME, the last row of every stock list): which console picture the status card
     * shows. Auto (the default) picks it from the device behind the port; a manual pick is kept per HDMI port. No
     * vendor call.
     */
    static final String TH = "theme";
    /** The groups of the dock: Speed, Picture, Sound, Over the game, then Menu (the theme). */
    static final String[][] GROUPS = {{LAT, VRR, HFR, FS}, {PIC, CS, DARK, SR, AR, SO, HDR}, {SND}, {AIM, FPS}, {TH}};
    static final String[] ORDER = {LAT, VRR, HFR, FS, PIC, CS, DARK, SR, AR, SO, HDR, SND, AIM, FPS, TH};
    /** Items whose vendor calls Lumen already used and proved, or that need no vendor call. */
    static final String[] PROVEN = {LAT, HFR, SR, AR, AIM, FPS, TH};
    /** Items with vendor calls new in Lumen (the stock menu sends them): behind the capability check. */
    static final String[] GATED = {VRR, PIC, DARK, SND, CS, HDR, FS};

    static final int BAD = Integer.MIN_VALUE;

    /** Snap.hdr codes (stock getHdrType); every device's GameMenu.Io fills Snap.hdr in these. */
    static final int HDR_SDR = 0, HDR_HDR10 = 1, HDR_DOLBY_VISION = 2, HDR_HLG = 4, HDR_HDR10_PLUS = 5, HDR_VIVID = 6;
    /** Snap.ar raw aspect codes (stock 664: 0 4:3, 1 16:9, 2 Auto, 4 Original); the Io fills Snap.ar in these. */
    static final int AR_4_3 = 0, AR_16_9 = 1, AR_AUTO = 2, AR_ORIGINAL = 4;

    /** Values of an item in the menu (index into its option list); the aim tile has its own popup. */
    static int count(String k) {
        switch (k) {
            case PIC: return 5;
            case CS: return 5;
            case HDR: return 3;
            case SND: return sounds;
            case FPS: return 4;
            case AR: return 4;          // Auto, 16:9, 21:9, 32:9 (the wide two only with the profile's ar_wide)
            case AIM: case SO: return 0;
            case TH: return GmTheme.THEMES.length;
            default: return 2;
        }
    }

    /** Value indexes drawn in the performance yellow (stock Boost look): turbo, VRR on, HFR on. */
    static boolean isPerf(String k, int v) {
        return (LAT.equals(k) || VRR.equals(k) || HFR.equals(k)) && v == 1;
    }

    static boolean isGated(String k) {
        for (String g : GATED) if (g.equals(k)) return true;
        return false;
    }

    // ================================================================== capabilities
    /**
     * Which tiles this unit has: those of its profile, the gated ones once their getter has answered with a value of the stock in this
     * boot. One that does not answer for a moment stays, its value is not known then. The projector closes an item whose read-back has
     * disagreed, and says so with every read ({@link GameMenu.Snap#closed}).
     */
    static final class Caps {
        /** Every gated item, and whether its getter has answered. */
        private final Map<String, Boolean> gated = new LinkedHashMap<>();
        private java.util.Set<String> closed = java.util.Collections.emptySet();
        /** The device profile's game_menu.items (null: every item); an item the profile lacks is never shown. */
        private java.util.Set<String> allowed;

        Caps() { for (String g : GATED) gated.put(g, false); }

        /** A getter answered {@code raw}. */
        void onRead(String k, int raw) { if (gated.containsKey(k) && plain(k, raw) != BAD) gated.put(k, true); }

        void close(java.util.Collection<String> items) { closed = new java.util.HashSet<>(items); }

        void allow(java.util.Collection<String> items) {
            allowed = items == null ? null : new java.util.HashSet<>(items);
        }

        /** Items the device profile gates (game_menu.gated): hidden until their getter answered in range. */
        void gate(java.util.Collection<String> items) { if (items != null) for (String k : items) gated.putIfAbsent(k, false); }

        boolean visible(String k) {
            if (SO.equals(k) && !visible(AR)) return false;      // the shift moves the aspect item's wide frame
            return (allowed == null || allowed.contains(k)) && !closed.contains(k) && gated.getOrDefault(k, true);
        }
    }

    /** The visible tiles in dock order. */
    static List<String> visibleOrder(Caps c) {
        List<String> out = new ArrayList<>();
        for (String k : ORDER) if (c.visible(k)) out.add(k);
        return out;
    }

    /** Visible groups (index into GROUPS) with their visible tiles; an empty group is left out. */
    static List<String[]> visibleGroups(Caps c) {
        List<String[]> out = new ArrayList<>();
        for (int g = 0; g < GROUPS.length; g++) {
            List<String> ks = new ArrayList<>();
            for (String k : GROUPS[g]) if (c.visible(k)) ks.add(k);
            if (ks.isEmpty()) continue;
            String[] row = new String[ks.size() + 1];
            row[0] = Integer.toString(g);
            for (int i = 0; i < ks.size(); i++) row[i + 1] = ks.get(i);
            out.add(row);
        }
        return out;
    }

    // ================================================================== raw vendor values <-> menu values
    /**
     * Menu value of a raw getter reply, BAD when outside the stock range. Stock maps 300 / 298 -1 to 0 and the sound
     * getter's 0 to off (GameModeApi getVrrState / getPictureMode / getGameSoundEffect).
     */
    static int plain(String k, int raw) {
        switch (k) {
            case VRR: return raw == -1 ? 0 : (raw == 0 || raw == 1) ? raw : BAD;
            case PIC: return raw == -1 ? 0 : (raw >= 0 && raw <= 4) ? raw : BAD;
            case DARK: case FS: return (raw == 0 || raw == 1) ? raw : BAD;
            case SND: return (raw == 0 || raw == SND_OFF) ? 0 : (raw > SND_OFF && raw < SND_OFF + sounds) ? raw - SND_OFF : BAD;
            case CS: return raw >= 0 && raw <= 4 ? raw : BAD;
            case HDR: return raw >= 0 && raw <= 2 ? raw : BAD;
            default: return raw;
        }
    }

    /** The stock game sound values in menu order: wire SND_OFF + index (190 off, 191 surround, 192 story, 193, 194). */
    static final String[] SOUNDS = {"off", "surround", "story", "clarity", "balanced"};
    static final int SND_OFF = 190;
    /** How many of SOUNDS this device offers (profile game_menu.sound, at least the first 3). */
    private static int sounds = 3;

    /** GameMenu.install: the device profile's game sound list (a prefix of SOUNDS, at least off, surround, story). */
    static void setSounds(int n) {
        if (n < 3 || n > SOUNDS.length) throw new IllegalArgumentException("game sounds " + n);
        sounds = n;
    }

    /**
     * Wire value of setGamingSoundEffectMode for a menu value: 190 off, 191 surround, 192 story, and on a device whose
     * stock has them 193 clarity, 194 balanced.
     */
    static int sndWire(int v) {
        if (v < 0 || v >= sounds) throw new IllegalArgumentException("sound " + v);
        return SND_OFF + v;
    }

    /** The menu value of what the projector reads after a write of {@code k}, BAD for none of the menu's. */
    static int read(String k, int raw) {
        if (raw == BAD || !AR.equals(k)) return raw == BAD ? BAD : plain(k, raw);
        int v = arOf(raw);
        return v < 0 ? BAD : v;
    }

    /** Response speed of a 647 option: 1 turbo (2, 3), 0 standard (0, 1), BAD otherwise. */
    static int latOf(int opt) { return (opt == 2 || opt == 3) ? 1 : (opt == 0 || opt == 1) ? 0 : BAD; }

    /** HFR of a 647 option: 1 on (1, 2), 0 off (0, 3), BAD otherwise. */
    static int hfrOf(int opt) { return (opt == 1 || opt == 2) ? 1 : (opt == 0 || opt == 3) ? 0 : BAD; }

    /** 648 option for a speed and an HFR choice (stock setHighFrameRate: 0<->1, 3<->2). */
    static int option(int lat, int hfr) {
        if (lat == 1) return hfr == 1 ? 2 : 3;
        return hfr == 1 ? 1 : 0;
    }

    /** 665 wire of the menu aspect values; -1 = not offered (the wide two until the live check). */
    static final int[] AR_WIRE = {2, 1};
    /** Wire values of 21:9 and 32:9 (profile game_menu.ar_wide; empty: the two options stay hidden). */
    private static int[] wideWire = {};

    /** GameMenu.install: the device profile's 21:9 / 32:9 wire values (null or empty: not offered). */
    static void setWideWire(java.util.List<Integer> w) {
        if (w == null || w.isEmpty()) { wideWire = new int[0]; return; }
        if (w.size() != 2) throw new IllegalArgumentException("ar_wide " + w);
        wideWire = new int[] {w.get(0), w.get(1)};
    }

    static int wideCount() { return wideWire.length; }

    static int arWire(int v) {
        if (v >= 0 && v < AR_WIRE.length) return AR_WIRE[v];
        if (v >= 2 && v - 2 < wideWire.length) return wideWire[v - 2];
        return -1;
    }

    /** Menu aspect of a 664 reply: 0 Auto, 1 16:9, 2 / 3 wide; -1 another value (4:3, Original: the HDMI page). */
    static int arOf(int raw) {
        for (int i = 0; i < AR_WIRE.length; i++) if (AR_WIRE[i] == raw) return i;
        for (int i = 0; i < wideWire.length; i++) if (wideWire[i] == raw) return 2 + i;
        return -1;
    }

    /** Colour space menu values (0 Native, 1 BT.2020, 2 Adobe RGB, 3 DCI-P3, 4 Rec.709) in GmView order. */
    static final String[] CS_TOKENS = {"native", "bt2020", "adobe", "p3", "bt709"};
    /** The colour spaces this device's stock offers (profile game_menu.cs; stock COLOR_SPACE_V2 has no Adobe RGB). */
    private static boolean[] csOffered = {true, true, true, true, true};

    /** GameMenu.install: the device profile's colour space list (tokens of CS_TOKENS, null or empty: all five). */
    static void setCsOptions(java.util.Collection<String> tokens) {
        boolean[] o = new boolean[CS_TOKENS.length];
        boolean any = false;
        for (int i = 0; i < CS_TOKENS.length; i++) {
            o[i] = tokens == null || tokens.isEmpty() || tokens.contains(CS_TOKENS[i]);
            any |= o[i];
        }
        if (!any) throw new IllegalArgumentException("colour spaces " + tokens);
        csOffered = o;
    }

    /** Whether option {@code i} of item {@code k} is offered on this device. */
    static boolean optionOffered(String k, int i) {
        if (AR.equals(k)) return arWire(i) >= 0;
        if (TH.equals(k)) return i >= 0 && i < GmTheme.THEMES.length && GmTheme.DRAWN[i];
        if (CS.equals(k)) return i >= 0 && i < csOffered.length && csOffered[i];
        return i >= 0 && i < count(k);
    }

    /** The offered options of an item, in order. */
    static List<Integer> options(String k) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < count(k); i++) if (optionOffered(k, i)) out.add(i);
        return out;
    }

    // ================================================================== state and stock rules
    /** What the menu knows: value per item (BAD = unknown) and the HDMI signal. */
    static final class State {
        final Map<String, Integer> v = new LinkedHashMap<>();
        int width, height;
        /** The signal's HDR type (Snap.hdr, HDR_ codes), -1 = unknown. */
        int hdr = -1;

        State() { for (String k : ORDER) v.put(k, BAD); }

        int get(String k) { Integer x = v.get(k); return x == null ? BAD : x; }

        void set(String k, int x) { v.put(k, x); }
    }

    static final int OK = 0, R_VRR_WIDE = 1, R_AR_VRR = 2, R_HFR_VRR = 4, R_NOT_OFFERED = 5, R_VRR_SPEED = 6,
            R_HDR_SIGNAL = 7, R_FS_SPEED = 8, R_FS_WIDE = 9, R_HFR_FS = 10, R_SO_RATIO = 11;

    /** The device's stock allows VRR only at top speed (the unit's own stock value, else profile game_menu.vrr_top_speed). */
    private static boolean vrrTopSpeed;

    /** GameMenu.install: the device's VRR rule ({@link #vrrRule}). */
    static void setVrrTopSpeed(boolean on) { vrrTopSpeed = on; }

    /**
     * The VRR rule of a unit: the value its own stock files give ({@code unit}, read at start as the stock reads it, so
     * one image follows every stock version), the profile's when the unit gives none (null).
     */
    static boolean vrrRule(Boolean unit, boolean profile) { return unit != null ? unit : profile; }

    /**
     * Stock refusal (xhplayer MutexManager / OtherViewModel): OK or the reason a change is refused.
     *  VRR on while a wide format is shown; any aspect change while VRR is on; a wide format without a 3840 x 2160
     *  signal; HFR off while VRR is on; a value that this device does not offer; VRR on below top speed where the stock allows it
     *  only there (xhplayer MutexManager: Feature.getVrrRequiresTopSpeed() and not isTopSpeedMode, toast
     *  vrr_requires_top_speed); the HDR item without an HDR10 signal ({@link #popupRefused}).
     */
    static int refuse(String k, int v, State s) {
        if (!optionOffered(k, v) && !AIM.equals(k)) return R_NOT_OFFERED;
        int p = popupRefused(k, s);
        if (p != OK) return p;
        int vrr = s.get(VRR), ar = s.get(AR);
        if (vrrTopSpeed && VRR.equals(k) && v == 1 && s.get(LAT) != 1) return R_VRR_SPEED;
        if (VRR.equals(k) && v == 1 && ar >= 2) return R_VRR_WIDE;
        if (HFR.equals(k) && v == 0 && s.get(FS) == 1) return R_HFR_FS;
        if (HFR.equals(k) && v == 0 && vrr == 1) return R_HFR_VRR;
        return OK;
    }

    /**
     * Stock refusal when the item itself is picked (xhplayer MutexManager.mutex, before its popup opens): the HDR item
     * only while the signal is HDR10 (PictureUtils.isPlayingHDR10, getHdrType 1), else toast hdr_settings_mutex;
     * FreeSync below top speed where VRR needs it (freesync_requires_top_speed), then with 21:9 / 32:9 (vrr_mutex).
     */
    static int popupRefused(String k, State s) {
        if (HDR.equals(k) && s.hdr != HDR_HDR10) return R_HDR_SIGNAL;
        if (AR.equals(k) && s.get(VRR) == 1) return R_AR_VRR;       // stock toast_close_vrr_retry on picking the item
        if (SO.equals(k) && s.get(AR) < 2) return R_SO_RATIO;       // stock isSupportScreenOffsetRatio: 21:9 / 32:9 only
        if (FS.equals(k)) {
            if (vrrTopSpeed && s.get(LAT) != 1) return R_FS_SPEED;
            if (s.get(AR) >= 2) return R_FS_WIDE;
        }
        return OK;
    }

    /**
     * Stock asks before Turbo, which resets the keystone to the full frame (QuickPanelController.onGameSpeed):
     * only when the keystone is not known to be the full frame already.
     */
    static boolean askTurbo(int curLat, int newLat, Boolean fullFrame) {
        return newLat == 1 && curLat != 1 && !Boolean.TRUE.equals(fullFrame);
    }

    // ================================================================== presets
    static final int P_COMPETE = 0, P_BALANCE = 1, P_STORY = 2, PRESETS = 3;

    /** Values of a preset; items not listed keep their value. */
    static Map<String, Integer> preset(int p) {
        Map<String, Integer> m = new LinkedHashMap<>();
        switch (p) {
            case P_COMPETE:
                m.put(LAT, 1); m.put(VRR, 1); m.put(HFR, 1); m.put(PIC, 1); m.put(DARK, 1); m.put(SND, 1);
                break;
            case P_BALANCE:
                m.put(LAT, 0); m.put(VRR, 0); m.put(HFR, 1); m.put(PIC, 0); m.put(DARK, 0); m.put(SR, 0); m.put(SND, 0);
                break;
            case P_STORY:
                m.put(LAT, 0); m.put(VRR, 0); m.put(HFR, 0); m.put(PIC, 2); m.put(DARK, 0); m.put(SR, 1); m.put(SND, 2);
                break;
            default:
                throw new IllegalArgumentException("preset " + p);
        }
        return m;
    }

    /** Pseudo item of a plan step that writes the speed and HFR together (one 648 option). */
    static final String SPEED = "speed";

    /** One write of a preset: item (or SPEED) and its menu value (for SPEED: the 648 option). */
    static final class Step {
        final String key;
        final int value;

        Step(String key, int value) { this.key = key; this.value = value; }

        @Override public String toString() { return key + "=" + value; }
    }

    /**
     * The writes of preset {@code p} from state {@code s}, in a safe order, only for visible items whose value
     * differs: a wide format goes to Auto before VRR is turned on, VRR goes off before HFR may
     * go off, speed and HFR are one 648 option, VRR on after it (the vendor raises HFR itself), the game picture before
     * dark scenes (dark scenes are stored per game picture), then super resolution and sound.
     */
    static List<Step> plan(int p, State s, Caps c) {
        Map<String, Integer> want = preset(p);
        List<Step> out = new ArrayList<>();
        int vrrNow = s.get(VRR);
        boolean vrrVisible = c.visible(VRR);
        Integer vrrWant = vrrVisible ? want.get(VRR) : null;
        if (vrrWant != null && vrrWant == 1 && s.get(AR) >= 2) out.add(new Step(AR, 0));
        if (vrrWant != null && vrrWant == 0 && vrrNow != 0) out.add(new Step(VRR, 0));      // also when it is not known: it may be on
        int lat = s.get(LAT), hfr = s.get(HFR);
        int latW = want.containsKey(LAT) ? want.get(LAT) : lat;
        int hfrW = want.containsKey(HFR) ? want.get(HFR) : hfr;
        boolean vrrStaysOn = vrrNow == 1 && (vrrWant == null || vrrWant == 1);
        if (hfrW == 0 && (vrrStaysOn || s.get(FS) == 1)) hfrW = 1; // stock: HFR cannot go off while VRR or FreeSync is on
        if (vrrWant != null && vrrWant == 1) hfrW = 1;            // VRR needs HFR
        if (latW != BAD && hfrW != BAD && (latW != lat || hfrW != hfr)) out.add(new Step(SPEED, option(latW, hfrW)));
        if (vrrWant != null && vrrWant == 1 && vrrNow != 1) out.add(new Step(VRR, 1));
        for (String k : new String[] {PIC, DARK, SR, SND}) {
            Integer w = want.get(k);
            if (w == null || !c.visible(k)) continue;
            if (w != s.get(k) || (DARK.equals(k) && hasStep(out, PIC))) out.add(new Step(k, w));
        }
        return out;
    }

    private static boolean hasStep(List<Step> l, String k) {
        for (Step st : l) if (st.key.equals(k)) return true;
        return false;
    }

    /** The preset whose every visible item equals the state, or -1. */
    static int presetMatch(State s, Caps c) {
        for (int p = 0; p < PRESETS; p++) {
            boolean all = true;
            for (Map.Entry<String, Integer> e : preset(p).entrySet()) {
                if (!c.visible(e.getKey())) continue;
                if (s.get(e.getKey()) != e.getValue()) { all = false; break; }
            }
            if (all) return p;
        }
        return -1;
    }

    // ================================================================== frame counter
    static final int FPS_OFF = 0, FPS_LEFT = 1, FPS_CENTRE = 2, FPS_RIGHT = 3;

    /** Frames per second shown by the counter from 662's frame rate (1/100 Hz), -1 when there is no signal. */
    static int fpsShown(int frameRateCenti) {
        if (frameRateCenti <= 0 || frameRateCenti > 50000) return -1;
        return Math.round(frameRateCenti / 100f);
    }
}
