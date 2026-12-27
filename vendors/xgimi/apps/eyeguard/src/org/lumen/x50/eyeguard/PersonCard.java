// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * When the window for somebody near the lens is wanted ({@link Cover#person}; pure, host-tested): on a model whose image
 * answers the vendor with the native-UI fifo stub ({@link NuiKind#CARD}, RS30) the vendor still turns its light down itself
 * when someone is close to the lens (its safety function), and the stub reports its card command in {@link #PROP} (1 = the
 * vendor's card is up, 0 = it took it down). The window of Lumen OS stands in place of the vendor's Chinese bitmap; nothing
 * is ever sent to the vendor. {@link #MASK} is the word for a detector that leaves the light on and wants a silhouette drawn
 * (vendors/xgimi/image/nui_fifo.sh): the same window covers the whole picture then.
 */
final class PersonCard {
    static final String PROP = "sys.lumen.eyecard", CARD = "1", MASK = "mask";

    private PersonCard() {}

    /** {@code off}: the user switched eye protection off, then the window never stays, whatever the stub last said. */
    static boolean wanted(NuiState s, String prop, boolean off) {
        return !off && s != null && s.kind() == NuiKind.CARD && (CARD.equals(prop) || MASK.equals(prop));
    }
}
