// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * The Lumen eye card (2026-12-07, pure, host-tested): on a model whose image answers the vendor with the
 * native-UI fifo stub ({@link NuiKind#CARD}, RS30) the vendor still turns the picture off itself when someone is
 * close to the lens (its safety function), and the stub reports its card command in {@link #PROP} (1 = the vendor's
 * card is up, 0 = it took it down). The card is this app's cover with its own text, in the system language, in place
 * of the vendor's Chinese bitmap. A blank episode of {@link Guard} keeps its own cover and card; nothing is ever sent
 * to the vendor.
 */
final class PersonCard {
    static final String PROP = "sys.lumen.eyecard";
    /** what was last asked of the cover (null: nothing yet, or a blank held the cover) */
    private Boolean shown;

    /**
     * The change for the cover now: TRUE show the card, FALSE take it down, null nothing to do. {@code off}: the user
     * switched eye protection off (the card never stays up then, whatever the stub last said).
     */
    Boolean step(NuiState s, String prop, boolean blanked, boolean off) {
        if (blanked) {
            shown = null;                                   // the blank's own cover and card
            return null;
        }
        boolean want = !off && s != null && s.kind == NuiKind.CARD && "1".equals(prop);
        if (shown == null && !want) {
            shown = false;
            return null;
        }
        if (shown != null && shown == want) return null;
        shown = want;
        return want;
    }
}
