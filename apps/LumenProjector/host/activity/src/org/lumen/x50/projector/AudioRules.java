// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.audio.SoundbarMode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The sound-output and HDMI decisions of the X50 port (plain Java, host-tested by test/HdmiAudioTest). The rules are the
 * HB ones, proven on the HB with the same audio HAL parameters (apps/LumenProjector audio/HbAudioRules, audio/HbOutputRows,
 * audio/AudioPathReporter.map, cec/HbSystemAudio; device tests), with
 * the X50 stock values (devices/g0111/stock analysis). No HAL access, no Android class.
 */
final class AudioRules {
    private AudioRules() {}

    // ------------------------------------------------------------------ AudioDeviceInfo types (AOSP values)
    static final int TYPE_BUILTIN_SPEAKER = 2;
    static final int TYPE_WIRED_HEADSET = 3;
    static final int TYPE_WIRED_HEADPHONES = 4;
    static final int TYPE_BLUETOOTH_A2DP = 8;
    static final int TYPE_HDMI_ARC = 10;
    static final int TYPE_USB_DEVICE = 11;
    static final int TYPE_LINE_DIGITAL = 6;
    static final int TYPE_BUS = 21;
    static final int TYPE_USB_HEADSET = 22;
    static final int TYPE_HDMI_EARC = 29;


    /** The values AUDIO 2 setAudioOutput may carry (Gmpf refuses every other byte). */
    static boolean isStockPath(int p) {
        return p == HdmiHal.PATH_SPEAKER || p == HdmiHal.PATH_SPDIF || p == HdmiHal.PATH_ARC || p == HdmiHal.PATH_BT || p == HdmiHal.PATH_WIRED
                || p == HdmiHal.PATH_USB || p == HdmiHal.PATH_SWITCHING;
    }

    // ------------------------------------------------------------------ sound output rows (HbOutputRows)
    static final String AUTO = "AUTO", SPEAKER = "SPEAKER", OPTICAL = "OPTICAL", ARC = "ARC", BT = "BT", WIRED = "WIRED",
            USB = "USB";
    private static final String[] EXTRA = {ARC, BT, WIRED, USB};
    static final String[] KINDS = {AUTO, SPEAKER, OPTICAL, ARC, BT, WIRED, USB};

    /** The kind of a connected output type, or null (SPDIF, the XGIMI wireless speaker ports, the speaker itself). */
    static String kindOf(int type) {
        switch (type) {
            case TYPE_HDMI_ARC:
            case TYPE_HDMI_EARC: return ARC;
            case TYPE_BLUETOOTH_A2DP: return BT;
            case TYPE_WIRED_HEADSET:
            case TYPE_WIRED_HEADPHONES: return WIRED;
            case TYPE_USB_DEVICE:
            case TYPE_USB_HEADSET: return USB;
            default: return null;
        }
    }

    /** The soundbar is known: an ARC / eARC output now, a CEC audio system listed now, or one of them seen this boot. */
    static boolean soundbarKnown(boolean arcNow, boolean cecAudioSystem, boolean seenThisBoot) {
        return arcNow || cecAudioSystem || seenThisBoot;
    }

    static List<String> kinds(Collection<String> connected, boolean soundbarKnown, String chosen) {
        return kinds(connected, soundbarKnown, chosen, false);
    }

    /**
     * The rows in UI order: Auto, Speaker, the optical jack on a model that has one (always: the plug cannot be sensed,
     * stock voice_audio_spdif is always on the page), then ARC / BT / wired / USB while connected; the stored choice
     * always.
     */
    static List<String> kinds(Collection<String> connected, boolean soundbarKnown, String chosen, boolean optical) {
        List<String> out = new ArrayList<>();
        out.add(AUTO);
        out.add(SPEAKER);
        if (optical) out.add(OPTICAL);
        for (String k : EXTRA) {
            boolean listed = connected != null && connected.contains(k);
            if (listed || (ARC.equals(k) && soundbarKnown) || k.equals(chosen)) out.add(k);
        }
        return out;
    }

    /** The next row of a CHOICE step (wraps); an unknown current choice starts at Auto. */
    static String step(List<String> kinds, String current, int dir) {
        if (kinds == null || kinds.isEmpty()) return AUTO;
        int i = Math.max(0, kinds.indexOf(current == null ? AUTO : current));
        int n = (i + (dir < 0 ? kinds.size() - 1 : 1)) % kinds.size();
        return kinds.get(n);
    }

    /**
     * The "Audio format" row: with ARC / eARC connected now, while the soundbar is the stored choice and known, or while
     * the optical jack is the choice (stock sends the format for a SPDIF path too).
     */
    static boolean formatRowVisible(boolean arcNow, boolean soundbarKnown, String chosen) {
        return arcNow || (soundbarKnown && ARC.equals(chosen)) || OPTICAL.equals(chosen);
    }

    // ------------------------------------------------------------------ digital output format (stock MtkAudio)
    /** Stock order of voice_arc_format: PCM, Passthrough, Auto = spdif_mode 0 / 1 / 2 = pcm / bypass / auto. */
    static final String[] FORMATS = {"pcm", "bypass", "auto"};
    /** Never chosen = PCM, as stock MtkAudio.init (spdif_mode empty -> 0). */
    static final String FORMAT_DEFAULT = "pcm";

    static boolean isFormat(String w) {
        for (String f : FORMATS) if (f.equals(w)) return true;
        return false;
    }

    static String formatStep(String current, int dir) {
        int i = 0;
        for (int k = 0; k < FORMATS.length; k++) if (FORMATS[k].equals(current)) i = k;
        return FORMATS[(i + (dir < 0 ? FORMATS.length - 1 : 1)) % FORMATS.length];
    }

    /** The one audio HAL parameter of a format choice (stock MtkAudio.setAudioDataFormatAndNoSave). */
    static String formatParameter(String wire) {
        if (!isFormat(wire)) throw new IllegalArgumentException("digital_output_format " + wire);
        return "digital_output_format=" + wire;
    }

    // ------------------------------------------------------------------ CEC System Audio / volume (lumen-audio SoundbarMode)
    /** System Audio for a choice: Soundbar / Auto on, the others (Speaker too, as stock) unchanged (null). */
    static Boolean systemAudioFor(String kind) {
        return SoundbarMode.systemAudioFor(kind);
    }

    /** Send a System Audio change only with CEC on, System Audio Control on, an audio system known and a mode change. */
    static boolean systemAudioChange(Boolean want, boolean cecOn, boolean controlOn, boolean avrKnown, boolean modeOn) {
        return SoundbarMode.systemAudioChange(want, cecOn, controlOn, avrKnown, modeOn);
    }

    /** CEC volume control: off for a local output, the soundbar switch for Soundbar / Auto, null = leave it. */
    static Boolean cecVolumeFor(String kind, Boolean controlOn) {
        return SoundbarMode.cecVolumeFor(kind, controlOn);
    }

    static boolean cecVolumeChange(Boolean want, Boolean current) {
        return SoundbarMode.cecVolumeChange(want, current);
    }

    // ------------------------------------------------------------------ HDMI
    /** tvinput port (TV input hardware hdmi_port 1..3) -> vendor source of TV 3 / 4; -1 for a port the X50 lacks. */
    static int sourceOfPort(int port) {
        return port >= HdmiHal.SOURCE_HDMI1 && port <= HdmiHal.SOURCE_HDMI3 ? port : -1;
    }

    /** TV 4 reads an HDMI input (1..3): the HDMI-only rows (EDID, range, game mode) may act. */
    static boolean isHdmi(int source) {
        return source >= HdmiHal.SOURCE_HDMI1 && source <= HdmiHal.SOURCE_HDMI3;
    }

    /** The port to show: the latest opened one when tvinput still shows it, else the first; -1 for none. */
    static int pickPort(int[] ports, int last) {
        if (ports == null || ports.length == 0) return -1;
        for (int p : ports) if (p == last) return p;
        return ports[0];
    }

    static int rangeStep(int read, int dir) {
        int r = read < HdmiHal.RANGE_AUTO || read > HdmiHal.RANGE_LIMITED ? HdmiHal.RANGE_AUTO : read;
        return (r + (dir < 0 ? 2 : 1)) % 3;
    }

    /** Game mode rows: 0 off, 1 on, 2 auto (stock gmuiapi DisplayManager.setGameMode levels). */
    static final int GAME_OFF = 0, GAME_ON = 1, GAME_AUTO = 2;

    /**
     * Game mode of a 148 reply {state, type, opt} (HB Gmpf2Client.gameModeOf): 2 auto (type 1), 1 on (state 0), 0 off
     * (state 1); -1 when it does not fit (null, opt differs from the 77 read just before, state or type not 0 / 1).
     */
    static int gameModeOf(int[] p, int opt77) {
        if (p == null || p.length < 3 || p[2] != opt77 || (p[0] != 0 && p[0] != 1) || (p[1] != 0 && p[1] != 1)) return -1;
        if (p[1] == 1) return GAME_AUTO;
        return p[0] == 0 ? GAME_ON : GAME_OFF;
    }

    static int gameStep(int read, int dir) {
        int r = read < GAME_OFF || read > GAME_AUTO ? GAME_OFF : read;
        return (r + (dir < 0 ? 2 : 1)) % 3;
    }

    /**
     * Whether the ALLM row is on screen for game mode LEVEL: only in Auto. Stock newsettings PictureFactory hides the
     * "switch when" choices (game_enhance_mode_switch_game_content / _device) for game mode 0 and 1, and the vendor's
     * getAllmEnableState (TV 130) answers false for any game type but auto ("gameType:%d(not auto), return false").
     */
    static boolean allmShown(int level) {
        return level == GAME_AUTO;
    }

    /**
     * Whether the game speed row (stock level title, image_mode_game_basic / _low_latency) is on screen for game mode
     * LEVEL: only On. Stock newsettings PictureFactory.handleGameModeState (supportGameModeIndependence) hides the three
     * nodes for game mode 0, shows them for 1, and for 2 (Auto) hides them when FeatureUtils.isGameMode4
     * (display_gamemode_version 3 in the feature.xml of every X50 / TITAN / RS30 / MIRA model of the 1.3.38 image).
     */
    static boolean speedShown(int level) {
        return level == GAME_ON;
    }
}
