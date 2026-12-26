// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * AutoPick: the output of the sound output choice "Auto", the same rule on every projector. Plain Java. An output is its
 * {@link OutputDevice} kind.
 * <ol>
 *   <li>A device connected while Auto is on plays (Bluetooth, the 3.5 mm jack, USB, HDMI ARC, the speaker; the optical jack
 *       never), and it ends what the last manual choice left.</li>
 *   <li>When it goes, or when the user chooses an output, it is forgotten.</li>
 *   <li>Without it the output of the last manual choice keeps playing while it is connected, and is forgotten once it is not.</li>
 *   <li>Else the first connected one of Bluetooth, the jack, USB, ARC, the speaker.</li>
 * </ol>
 * So with Bluetooth headphones on, a soundbar whose ARC comes up later takes the sound, and the headphones take it back
 * when they connect again; AOSP 14 instead always prefers a removable output and adds ARC to every route. The rule is the one of
 * the stock of XGIMI (libxgimiaudiopolicy Egn_setDeviceConnectionState, Egn_getDeviceForMedia, Egn_setForceUse).
 */
final class AutoPick {
    private static final List<String> CANDIDATES = Arrays.asList(OutputDevice.BT, OutputDevice.WIRED, OutputDevice.USB, OutputDevice.ARC, OutputDevice.SPEAKER);

    private String lastConnected, manual;

    /** An output of this kind was connected; auto: the stored choice is Auto (only then it counts). */
    synchronized void added(String kind, boolean auto) {
        if (!auto || !CANDIDATES.contains(kind)) return;
        lastConnected = kind;
        manual = null;
    }

    /** An output of this kind was disconnected. */
    synchronized void removed(String kind) {
        if (kind != null && kind.equals(lastConnected)) lastConnected = null;
    }

    /** The user chose an output. Auto itself and the optical jack change nothing. */
    synchronized void chose(String kind) {
        if (!CANDIDATES.contains(kind)) return;
        lastConnected = null;
        manual = kind;
    }

    /** The output Auto plays on among the connected ones, null when none is a candidate. */
    synchronized String pick(Collection<String> connected) {
        if (lastConnected != null && connected.contains(lastConnected)) return lastConnected;
        if (manual != null) {
            if (connected.contains(manual)) return manual;
            manual = null;
        }
        for (String k : CANDIDATES) if (connected.contains(k)) return k;
        return null;
    }
}
