// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.GmItem.AR;
import static org.lumen.projector.panel.GmItem.CS;
import static org.lumen.projector.panel.GmItem.DARK;
import static org.lumen.projector.panel.GmItem.FS;
import static org.lumen.projector.panel.GmItem.HDR;
import static org.lumen.projector.panel.GmItem.HFR;
import static org.lumen.projector.panel.GmItem.LAT;
import static org.lumen.projector.panel.GmItem.PIC;
import static org.lumen.projector.panel.GmItem.SND;
import static org.lumen.projector.panel.GmItem.SO;
import static org.lumen.projector.panel.GmItem.SR;
import static org.lumen.projector.panel.GmItem.THEME;
import static org.lumen.projector.panel.GmItem.VRR;

import org.lumen.menu.GameProfile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The rules of the game menu as plain Java (no Android, no HAL): what of the items ({@link GmItem}) this unit has, the vendor's values and the
 * menu's, what refuses what, and the writes of a preset.
 */
final class GmModel {
    private GmModel() {}

    /** A value that is not known. */
    static final int BAD = Integer.MIN_VALUE;

    /** Snap.hdr codes (stock getHdrType); every device's GameMenu.Io fills Snap.hdr in these. */
    static final int HDR_SDR = 0, HDR_HDR10 = 1, HDR_DOLBY_VISION = 2, HDR_HLG = 4, HDR_HDR10_PLUS = 5, HDR_VIVID = 6;
    /** Snap.ar raw aspect codes (stock 664: 0 4:3, 1 16:9, 2 Auto, 4 Original); the Io fills Snap.ar in these. */
    static final int AR_4_3 = 0, AR_16_9 = 1, AR_AUTO = 2, AR_ORIGINAL = 4;

    // ================================================================== what the profile of this model says (GameMenu.install)
    private static int sounds = 3;
    private static List<Integer> wideWire = List.of();
    private static Collection<String> colourSpaces = GameProfile.COLOUR_SPACES;
    private static boolean vrrTopSpeed;

    /** How many game sounds the model has: the first {@code n}, at least off, surround and story. */
    static void setSounds(int n) {
        if (n < 3 || n > SND.values.size()) throw new IllegalArgumentException("game sounds " + n);
        sounds = n;
    }

    /** The wire values of 21:9 and 32:9 (game_menu.ar_wide), null or empty: not offered. */
    static void setWideWire(List<Integer> w) {
        if (w != null && !w.isEmpty() && w.size() != 2) throw new IllegalArgumentException("ar_wide " + w);
        wideWire = w == null ? List.of() : List.copyOf(w);
    }

    /** The colour spaces that the stock of the model offers (some of GameProfile.COLOUR_SPACES), null or empty: all five. */
    static void setCsOptions(Collection<String> tokens) {
        Collection<String> some = tokens == null || tokens.isEmpty() ? GameProfile.COLOUR_SPACES : tokens;
        if (java.util.Collections.disjoint(some, GameProfile.COLOUR_SPACES)) throw new IllegalArgumentException("colour spaces " + tokens);
        colourSpaces = some;
    }

    /** The stock of the unit allows VRR only at top speed ({@link #vrrRule}). */
    static void setVrrTopSpeed(boolean on) { vrrTopSpeed = on; }

    /**
     * The VRR rule of a unit: the value its own stock files give ({@code unit}, read at start as the stock reads it, so
     * one image follows every stock version), the profile's when the unit gives none (null).
     */
    static boolean vrrRule(Boolean unit, boolean profile) { return unit != null ? unit : profile; }

    // ================================================================== what this unit has
    /**
     * Which tiles this unit has: those of its profile, the gated ones once their getter has answered with a value of the stock in this
     * boot. One that does not answer for a moment stays, its value is not known then. The projector closes an item whose read-back has
     * disagreed, and says so with every read ({@link GameMenu.Snap#closed}).
     */
    static final class Caps {
        private final Set<GmItem> gated = EnumSet.noneOf(GmItem.class), answered = EnumSet.noneOf(GmItem.class);
        private Set<GmItem> closed = Set.of(), allowed = EnumSet.allOf(GmItem.class);

        Caps() { for (GmItem i : GmItem.values()) if (i.gated) gated.add(i); }

        /** A getter answered {@code raw}. */
        void onRead(GmItem k, int raw) { if (plain(k, raw) != BAD) answered.add(k); }

        void close(Set<GmItem> items) { closed = items; }

        /** The items of the profile (game_menu.items); another one is never shown. */
        void allow(Set<GmItem> items) { allowed = items; }

        /** Items the profile gates beside those that always are (game_menu.gated). */
        void gate(Collection<GmItem> items) { gated.addAll(items); }

        boolean visible(GmItem k) {
            if (k == SO && !visible(AR)) return false;           // the shift moves the aspect item's wide frame
            return allowed.contains(k) && !closed.contains(k) && (!gated.contains(k) || answered.contains(k));
        }

        /** The visible tiles in dock order. */
        List<GmItem> tiles() {
            List<GmItem> out = new ArrayList<>();
            for (GmItem k : GmItem.values()) if (visible(k)) out.add(k);
            return out;
        }

        /** The same in their groups; a group without a tile is left out. */
        Map<GmItem.Group, List<GmItem>> groups() {
            Map<GmItem.Group, List<GmItem>> out = new EnumMap<>(GmItem.Group.class);
            for (GmItem k : tiles()) out.computeIfAbsent(k.group, g -> new ArrayList<>()).add(k);
            return out;
        }
    }

    /** Whether this unit offers value {@code v} of item {@code k}. */
    static boolean offered(GmItem k, int v) {
        if (v < 0 || v >= k.values.size()) return false;
        return switch (k) {
            case AIM, SO -> false;                               // no list
            case SND -> v < sounds;
            case AR -> arWire(v) >= 0;
            case CS -> colourSpaces.contains(GameProfile.COLOUR_SPACES.get(v));
            case THEME -> GmTheme.DRAWN[v];
            default -> true;
        };
    }

    /** The offered values of an item, in order. */
    static List<Integer> options(GmItem k) {
        List<Integer> out = new ArrayList<>();
        for (int v = 0; v < k.values.size(); v++) if (offered(k, v)) out.add(v);
        return out;
    }

    // ================================================================== raw vendor values <-> menu values
    /** The wire value of the first game sound, off. */
    static final int SND_OFF = 190;

    /**
     * Menu value of a raw getter reply, BAD when outside the stock range. Stock maps 300 / 298 -1 to 0 and the sound
     * getter's 0 to off (GameModeApi getVrrState / getPictureMode / getGameSoundEffect).
     */
    static int plain(GmItem k, int raw) {
        if (!k.gated) return raw;
        int v = switch (k) {
            case VRR, PIC -> raw == -1 ? 0 : raw;
            case SND -> raw == 0 ? 0 : raw - SND_OFF;
            default -> raw;
        };
        return v >= 0 && v < (k == SND ? sounds : k.values.size()) ? v : BAD;
    }

    /** The menu value of what the projector reads after a write of {@code k}, BAD for none of the menu's. */
    static int read(GmItem k, int raw) {
        if (raw == BAD || k != AR) return raw == BAD ? BAD : plain(k, raw);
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

    /** 665 wire of a menu aspect value; -1 = not offered. */
    static int arWire(int v) {
        if (v == 0) return AR_AUTO;
        if (v == 1) return AR_16_9;
        return v >= 2 && v - 2 < wideWire.size() ? wideWire.get(v - 2) : -1;
    }

    /** Menu aspect of a 664 reply: 0 Auto, 1 16:9, 2 / 3 wide; -1 another value (4:3, Original: the HDMI page). */
    static int arOf(int raw) {
        for (int v = 0; v < 2 + wideWire.size(); v++) if (arWire(v) == raw) return v;
        return -1;
    }

    // ================================================================== state and stock rules
    /** What the menu knows: value per item (BAD = unknown) and the HDMI signal. */
    static final class State {
        private final Map<GmItem, Integer> values = new EnumMap<>(GmItem.class);
        int width, height;
        /** The signal's HDR type (Snap.hdr, HDR_ codes), -1 = unknown. */
        int hdr = -1;

        int get(GmItem k) { return values.getOrDefault(k, BAD); }

        void set(GmItem k, int x) { values.put(k, x); }

        /** 21:9 or 32:9. */
        boolean wide() { return get(AR) >= 2; }

        /** Below top speed, or at a speed that is not known, where VRR needs it. */
        boolean tooSlow() { return vrrTopSpeed && get(LAT) != 1; }
    }

    /** Why the stock refuses value {@code v} of {@code k}, null when it takes it. The refusal of the item itself comes first ({@link #popupRefused}). */
    static GmRefusal refuse(GmItem k, int v, State s) {
        if (!offered(k, v) && k != GmItem.AIM) return GmRefusal.NOT_OFFERED;
        GmRefusal closed = popupRefused(k, s);
        if (closed != null) return closed;
        if (k == VRR && v == 1) return s.tooSlow() ? GmRefusal.VRR_SPEED : s.wide() ? GmRefusal.VRR_WIDE : null;
        if (k == HFR && v == 0) return s.get(FS) == 1 ? GmRefusal.HFR_FS : s.get(VRR) == 1 ? GmRefusal.HFR_VRR : null;
        return null;
    }

    /** Why the stock does not open the item when it is picked (xhplayer MutexManager.mutex, before its popup), null when it does. */
    static GmRefusal popupRefused(GmItem k, State s) {
        return switch (k) {
            case HDR -> s.hdr != HDR_HDR10 ? GmRefusal.HDR_SIGNAL : null;
            case AR -> s.get(VRR) == 1 ? GmRefusal.AR_VRR : null;
            case SO -> s.wide() ? null : GmRefusal.SO_RATIO;
            case FS -> s.tooSlow() ? GmRefusal.FS_SPEED : s.wide() ? GmRefusal.FS_WIDE : null;
            default -> null;
        };
    }

    /**
     * Stock asks before Turbo, which resets the keystone to the full frame (QuickPanelController.onGameSpeed):
     * only when the keystone is not known to be the full frame already.
     */
    static boolean askTurbo(int curLat, int newLat, Boolean fullFrame) {
        return newLat == 1 && curLat != 1 && !Boolean.TRUE.equals(fullFrame);
    }

    // ================================================================== writes
    /** The key of the write of speed and HFR together (one 648 option). */
    static final String SPEED = "speed";

    /** One write: {@code sent} under {@code key} to the projector, and the {@code value} that {@code item} has then. */
    record Step(String key, int sent, GmItem item, int value) {
        static Step of(GmItem item, int value) { return new Step(item.token, value, item, value); }

        /** Speed and HFR, of which the user picked {@code item}. */
        static Step speed(int lat, int hfr, GmItem item) { return new Step(SPEED, option(lat, hfr), item, item == HFR ? hfr : lat); }

        /** The projector reads {@code back} after it. */
        boolean took(int back) { return (key.equals(SPEED) ? back : read(item, back)) == sent; }

        @Override public String toString() { return key + "=" + sent; }
    }

    /**
     * The writes of preset {@code p} from state {@code s}, in a safe order, only for visible items whose value
     * differs: a wide format goes to Auto before VRR is turned on, VRR goes off before HFR may
     * go off, speed and HFR are one 648 option, VRR on after it (the vendor raises HFR itself), the game picture before
     * dark scenes (dark scenes are stored per game picture), then super resolution and sound.
     */
    static List<Step> plan(GmPreset p, State s, Caps c) {
        List<Step> out = new ArrayList<>();
        boolean vrrOn = c.visible(VRR) && p.values.get(VRR) == 1, vrrOff = c.visible(VRR) && !vrrOn;
        if (vrrOn && s.wide()) out.add(Step.of(AR, 0));
        if (vrrOff && s.get(VRR) != 0) out.add(Step.of(VRR, 0));                  // also when it is not known: it may be on
        boolean needsHfr = vrrOn || !vrrOff && s.get(VRR) == 1 || s.get(FS) == 1;    // stock: HFR cannot go off while VRR or FreeSync is on
        int lat = p.values.get(LAT), hfr = needsHfr ? 1 : p.values.get(HFR);
        if (lat != s.get(LAT) || hfr != s.get(HFR)) out.add(Step.speed(lat, hfr, LAT));
        if (vrrOn && s.get(VRR) != 1) out.add(Step.of(VRR, 1));
        boolean newPicture = c.visible(PIC) && !p.values.get(PIC).equals(s.get(PIC));
        for (GmItem k : new GmItem[] {PIC, DARK, SR, SND}) {
            Integer want = p.values.get(k);
            if (want == null || !c.visible(k)) continue;
            if (want != s.get(k) || k == DARK && newPicture) out.add(Step.of(k, want));
        }
        return out;
    }

    /** The preset whose every visible item equals the state, or null. */
    static GmPreset presetMatch(State s, Caps c) {
        for (GmPreset p : GmPreset.values()) {
            boolean all = true;
            for (Map.Entry<GmItem, Integer> e : p.values.entrySet()) all &= !c.visible(e.getKey()) || s.get(e.getKey()) == e.getValue();
            if (all) return p;
        }
        return null;
    }

    // ================================================================== frame counter
    /** The values of GmItem.FPS. */
    static final int FPS_OFF = 0, FPS_LEFT = 1, FPS_CENTRE = 2, FPS_RIGHT = 3;

    /** Frames per second shown by the counter from 662's frame rate (1/100 Hz), -1 when there is no signal. */
    static int fpsShown(int frameRateCenti) {
        if (frameRateCenti <= 0 || frameRateCenti > 50000) return -1;
        return Math.round(frameRateCenti / 100f);
    }
}
