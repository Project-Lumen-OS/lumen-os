// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import org.lumen.audio.OutputDevice;
import org.lumen.audio.OutputRules;

import java.util.Collection;

/**
 * MediaPath: the vendor's path of a media route, and when a change of it takes which step of the stock switch. Plain Java.
 *
 * Paths are the stock EN_XGIMI_AUDIO_PATH wire values (libxgimiaudiopolicy threadInit, the 59 / AUDIO 2 setAudioOutput
 * argument and the HAL's xgimi_audiopath_switch_end): 0 speaker, 1 the optical (SPDIF) jack, 2 HDMI ARC or eARC,
 * 3 Bluetooth A2DP, 4 the 3.5 mm jack, 6 USB audio. The vendor HAL plays on ONE sink: on Bluetooth its loopback writes A2DP only while the sink is 3.
 */
public final class MediaPath {
    public static final int NONE = -1, SPEAKER = 0, OPTICAL = 1, ARC = 2, BT = 3, WIRED = 4, USB = 6;
    /** The 59 / AUDIO 2 value of a switch start: the vendor mutes every TV path until the next real path. */
    public static final int SWITCHING = 100;
    /** Stock threadInit: 50 x 20 ms after the last change (libxgimiaudiopolicy.so). */
    static final long STOCK_SWITCH_MS = 1_000L;
    /** Lumen 1.0.6 wait for the other switches (Bluetooth back to the speaker was silent for 2 s with 1 s). */
    static final long SHORT_SWITCH_MS = 300L;
    /** A switch_start whose switch_end did not follow within this time gets its switch_end anyway (never stay muted). */
    static final long SWITCH_END_SAFETY_MS = 6_000L;

    private MediaPath() {}

    /** The path of a media route (or of the connected outputs): what the listener hears of it ({@link OutputRules#HEARD}). NONE when none is a path. */
    static int heard(Collection<Integer> paths) {
        for (String kind : OutputRules.HEARD) if (paths.contains(of(kind))) return of(kind);
        return NONE;
    }

    /** The path of an output. */
    private static int of(String kind) {
        switch (kind) {
            case OutputDevice.SPEAKER: return SPEAKER;
            case OutputDevice.OPTICAL: return OPTICAL;
            case OutputDevice.ARC: return ARC;
            case OutputDevice.BT: return BT;
            case OutputDevice.WIRED: return WIRED;
            case OutputDevice.USB: return USB;
            default: throw new IllegalArgumentException(kind);
        }
    }

    /**
     * The stock switch start (setXgimiPathForDeviceDelay: xgimi_audiopath_switch_start=P, 59(100) and the digital format at once,
     * so that the HDMI ARC / eARC mode the user chose holds after the vendor switched its paths) on every change from a path
     * reported before to another one; nothing for the first report of a process. prev: the path reported before, NONE before it.
     */
    static boolean switchStart(int prev, int next) {
        return prev != NONE && next != NONE && prev != next;
    }

    /** The wait before 59(P) after a change: stock 1 s around a digital output (HDMI ARC, optical), 300 ms otherwise (Lumen 1.0.6). */
    static long switchDelayMs(int prev, int next) {
        return switchStart(prev, next) && (digital(prev) || digital(next)) ? STOCK_SWITCH_MS : SHORT_SWITCH_MS;
    }

    /** The outputs that carry the digital output format (stock setXgimiPathForDeviceDelay: SPDIF and ARC). */
    static boolean digital(int path) {
        return path == ARC || path == OPTICAL;
    }
}
