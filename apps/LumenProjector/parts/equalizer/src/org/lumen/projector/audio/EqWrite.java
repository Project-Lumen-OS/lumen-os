// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

/**
 * What the equalizer sends for one reason (plain Java).
 *
 * <p>The stock firmware has no equalizer for the user, so a flat curve costs no call that stock does not make. With a flat
 * curve only the user turns the filters off; every other reason does it only when Lumen had turned them on.
 */
enum EqWrite {
    /** No call, the filters off, the whole curve and then the filters on. */
    NOTHING, OFF, CURVE;

    /** Why it is looked at: something may have taken the curve away, a vendor call just did, the user changed it. */
    enum Reason { AGAIN, VENDOR_CALL, USER }

    /** {@code on}: Lumen turned the equalizer on; {@code justSent}: this very curve went out a moment ago. */
    static EqWrite of(Reason why, boolean flat, boolean on, boolean justSent) {
        if (flat) return why == Reason.USER || on ? OFF : NOTHING;
        return why == Reason.AGAIN && on && justSent ? NOTHING : CURVE;
    }
}
