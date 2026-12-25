// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import org.lumen.signal.HdmiRxInfo;
import org.lumen.signal.Need;
import org.lumen.signal.Signal;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalState;

/**
 * What the source on screen says about its colour space, for capability "colorspace": the port, a signal with a size, the
 * vendor's HDR type, the game flag and the label, all from the projector's one signal state.
 *
 * <p>The label is the vendor's (item COLOR_SPACE, GmTvManager 204) where the stock has the call. A family whose stock has
 * none but whose model reads the HDMI receiver, and that handed Core its own colour space control, takes it from the
 * receiver's report of the AVI InfoFrame ({@link HdmiRxInfo#colorSpaceLabel}), for the input and the picture size of this
 * moment, never a stale or another input's answer. Plain Java.
 */
public final class ColorSpaceFacts {
    /** The module looks twice, 500 ms apart: the second look must be a new one. */
    static final long FRESH_MS = 400;
    /** Except where a report stalls the picture (Z9X HB): there both looks share one. */
    static final long COSTLY_MS = 2_000;
    private static final long WAIT_MS = 1_500, REPORT_WAIT_MS = 9_000;
    private static final Need READ = Need.of(FRESH_MS, SignalItem.HDR, SignalItem.COLOR_SPACE, SignalItem.HDMI_INFO, SignalItem.GAME);

    private ColorSpaceFacts() {}

    /** This unit can name the source's colour space; {@code control}: the family has its own colour space control. */
    public static boolean labelled(SignalState s, boolean control) {
        return s != null && (s.items().contains(SignalItem.COLOR_SPACE) || (control && s.hasReceiver()));
    }

    /** One fresh look; over the apps nothing is read. */
    public static ColorSpaceCap.Facts read(SignalState s, boolean control) throws InterruptedException {
        ColorSpaceCap.Facts f = new ColorSpaceCap.Facts();
        if (s == null || (f.port = s.port()) <= 0) return f;
        Signal v = s.read(READ, WAIT_MS);
        if (v.port != f.port) return f;                       // switched meanwhile: the next look tells
        f.present = v.width > 0 && v.height > 0;
        f.hdrType = v.vendorHdr;
        f.label = v.colorSpaceCode;
        f.game = Boolean.TRUE.equals(v.game);
        if (f.label != null || !control || !f.present) return f;
        HdmiRxInfo i = s.readReceiver(s.costlyReceiver() ? COSTLY_MS : FRESH_MS, REPORT_WAIT_MS);
        if (i != null && i.usable() && i.sameSize(v.width, v.height)) f.label = i.colorSpaceLabel();
        return f;
    }
}
