// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static org.lumen.audio.OutputDevice.ARC;
import static org.lumen.audio.OutputDevice.AUTO;
import static org.lumen.audio.OutputDevice.BT;
import static org.lumen.audio.OutputDevice.OPTICAL;
import static org.lumen.audio.OutputDevice.SPEAKER;
import static org.lumen.audio.OutputDevice.USB;
import static org.lumen.audio.OutputDevice.WIRED;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * What the sound output rows say, the same on every projector. Plain Java. {@link SoundOutput} gives the facts.
 *
 * The rows: Auto and Speaker always. The optical jack always where the model has one (no plug is sensed, stock lists it
 * always). The soundbar while it is known: an ARC or eARC output now, a CEC audio system in the framework's list, or one of
 * them seen since the start of the process. Bluetooth, the 3.5 mm jack and USB while connected, a jack that senses no plug
 * always. The chosen output always.
 * Why the soundbar stays: ARC drops while the soundbar listens to another input or System Audio is off, and comes back some
 * four seconds after the soundbar is asked again. Rows made only from AudioManager lost it in that gap.
 */
public final class OutputRules {
    /** The values of digital_output_format (stock MtkAudio), stock order. */
    public static final String PCM = "pcm", BYPASS = "bypass", FORMAT_AUTO = "auto";
    public static final String[] FORMATS = {PCM, BYPASS, FORMAT_AUTO};
    /**
     * So long after the user's choice its row is marked although media does not play there yet: the Bluetooth stack makes
     * the device active or the soundbar brings ARC back. Shorter than the last read of the open menu after a choice
     * (lumen-menu OutputRefresh), so that a choice the framework refused does not stay marked.
     */
    static final long SETTLE_MS = 5_000;
    private static final String[] KINDS = {AUTO, SPEAKER, OPTICAL, ARC, BT, WIRED, USB};
    /**
     * Which output the listener hears when one media route names several: what they wear or plugged in, then the soundbar, then
     * the projector itself. The optical jack last: the audio policies list it as attached without a plug, so it counts only when
     * the route is it alone.
     *
     * Why not the order of the route: AOSP 14 adds an available HDMI ARC / eARC and SPDIF to every media route (enginedefault
     * Engine.cpp, STRATEGY_MEDIA, "ARC, SPDIF and AUX_LINE can co-exist with others"), and getDevicesForAttributes returns it
     * ordered by pointer (managerdefinitions DeviceDescriptor.h). With a soundbar on ARC the route of connected headphones is
     * {bt_a2dp, hdmi_arc} in any order: the first entry said ARC, and the headphones showed connected and stayed silent.
     */
    public static final List<String> HEARD = Collections.unmodifiableList(Arrays.asList(BT, WIRED, USB, ARC, SPEAKER, OPTICAL));

    private OutputRules() {}

    /** What the listener hears of the outputs of one route ({@link #HEARD}), null when none of them is known. */
    static String heard(Collection<String> route) {
        for (String k : HEARD) if (route.contains(k)) return k;
        return null;
    }

    /** The stored choice, Auto when there is none or this projector does not have that output. */
    static String kind(String stored, Jack jack, boolean optical) {
        for (String k : KINDS) if (k.equals(stored) && (optical || !OPTICAL.equals(k)) && (jack != Jack.NONE || !WIRED.equals(k))) return k;
        return AUTO;
    }

    /**
     * The stored format, null when none was chosen. The gmpf projectors used to store PCM, PASSTHROUGH and AUTO, the MT9681
     * ones the wire value. Now all store the wire value, and both are read.
     */
    static String format(String stored) {
        if (stored == null) return null;
        switch (stored) {
            case PCM: case "PCM": return PCM;
            case BYPASS: case "PASSTHROUGH": return BYPASS;
            case FORMAT_AUTO: case "AUTO": return FORMAT_AUTO;
            default: return null;
        }
    }

    static List<String> kinds(Collection<String> connected, boolean soundbar, String chosen, Jack jack, boolean optical) {
        List<String> out = new ArrayList<>();
        for (String k : KINDS) {
            boolean there = AUTO.equals(k) || SPEAKER.equals(k) || connected.contains(k) || k.equals(chosen) || ARC.equals(k) && soundbar;
            if (OPTICAL.equals(k)) there = optical;
            if (WIRED.equals(k)) there = jack == Jack.MANUAL || there && jack == Jack.SENSED;
            if (there) out.add(k);
        }
        return out;
    }

    /**
     * The format row: with ARC or eARC up, while the soundbar is the choice and known (the gap above: the format goes out
     * again when ARC is back), or with the optical jack chosen (stock sends the format for a SPDIF path too).
     */
    static boolean formatShown(boolean arcNow, boolean soundbar, String chosen) {
        return arcNow || soundbar && ARC.equals(chosen) || OPTICAL.equals(chosen);
    }

    /**
     * The row a menu marks. A choice the framework refused, or whose output is away, must not look as if it played: stock
     * shows the real output too. An unknown route says nothing against the choice.
     */
    static String shown(String chosen, String routed, boolean settling) {
        return routed == null || settling || chosen.equals(routed) ? chosen : AUTO;
    }

    /**
     * {@code scan}: the outputs now; {@code addr}: the stored address of the choice; {@code settling}: the choice is younger
     * than {@link #SETTLE_MS}; {@code seen}: a soundbar was there since the start.
     */
    static OutputState state(OutputDevice.Scan scan, String chosen, String addr, boolean settling, boolean seen, Jack jack,
                             boolean optical, String format) {
        List<String> connected = new ArrayList<>();
        for (OutputDevice d : scan.connected) connected.add(d.kind);
        boolean arcNow = connected.contains(ARC), soundbar = arcNow || scan.soundbar || seen;
        List<OutputDevice> rows = new ArrayList<>();
        for (String k : kinds(connected, soundbar, chosen, jack, optical)) {
            String stored = k.equals(chosen) ? addr : "";
            OutputDevice d = scan.find(k, stored);
            if (d == null) d = new OutputDevice(k, stored, null, false, AUTO.equals(k) || SPEAKER.equals(k));
            rows.add(d);
        }
        String shown = shown(chosen, scan.playingKind, settling);
        return new OutputState(chosen, scan.playingKind, shown, rows, format, formatShown(arcNow, soundbar, chosen));
    }
}
