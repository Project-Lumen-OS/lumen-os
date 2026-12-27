// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

/** How often the panel reads one item ({@link Need}). */
public enum ReadSpeed {
    /** for the small card too, every Need.FAST_MS */
    CARD,
    /** for the small card too, every Need.SLOW_MS (settings that move only by hand: range, aspect) */
    CARD_SLOW,
    /** only while the full panel is open, every Need.SLOW_MS */
    DETAIL,
    /** only while the full panel is open, once per opening or input change (the port and its EDID do not move) */
    ONCE
}
