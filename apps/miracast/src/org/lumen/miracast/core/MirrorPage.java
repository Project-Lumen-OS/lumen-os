// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

import java.util.List;

/** What the page of screen mirroring shows while the receiver is in a state, and when it turns Wi-Fi on. Plain Java. */
public final class MirrorPage {
    /** The rows, in the order of the page. */
    public enum Row { ENABLED, ASK, NAME, QUALITY }

    public final List<Row> rows;
    /** The page tells how a phone or a computer connects: only while they can. */
    public final boolean how;

    private MirrorPage(List<Row> rows, boolean how) {
        this.rows = rows;
        this.how = how;
    }

    public static MirrorPage of(ReceiverStatus st) {
        // without Wi-Fi Direct nothing on the page would change anything
        return new MirrorPage(st == ReceiverStatus.UNSUPPORTED ? List.of() : List.of(Row.values()), st == ReceiverStatus.READY);
    }

    /**
     * Whether the open page turns Wi-Fi on. Wi-Fi Direct needs the radio even when the projector is on a cable, and the
     * cable stays its network. Only while the receiver is switched on, and once per opening of the page: a user who turns
     * Wi-Fi off again while the page is open keeps it off.
     */
    public static boolean turnWifiOn(ReceiverStatus st, boolean wifiOn, boolean done) {
        return !wifiOn && !done && st != ReceiverStatus.OFF && st != ReceiverStatus.UNSUPPORTED;
    }
}
