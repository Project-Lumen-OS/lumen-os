// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

/**
 * What the equalizer sends for one reason (plain Java).
 *
 * <p>The stock firmware has no equalizer for the user, so a flat curve costs no call that stock does not make: stock's
 * volume levelling is 42 alone, its choice of Harman Kardon or DTS is 44 and 27 alone. With a flat curve only the user
 * writes 51(false); every other reason writes it only when Lumen had turned the equalizer on.
 */
enum EqWrite {
    /** No call, the equalizer off (51), the curve (13 times 50, then 51). */
    NOTHING, OFF, CURVE;

    /** Why it is looked at: something may have taken the curve away, a vendor call just did, the user changed it. */
    enum Reason { AGAIN, VENDOR_CALL, USER }

    /** {@code on}: Lumen turned the equalizer on; {@code justSent}: this very curve went out a moment ago. */
    static EqWrite of(Reason why, boolean flat, boolean on, boolean justSent) {
        if (flat) return why == Reason.USER || on ? OFF : NOTHING;
        return why == Reason.AGAIN && on && justSent ? NOTHING : CURVE;
    }
}
