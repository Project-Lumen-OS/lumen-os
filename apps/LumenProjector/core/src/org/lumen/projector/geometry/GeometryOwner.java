// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * Which geometry card is on screen: it owns the picture and the motors of this process until it closes. The other
 * cards, the vendor probes and the lens steps of the network API ask here. The main thread writes, any thread reads.
 */
public final class GeometryOwner {
    private GeometryOwner() {}

    public enum Tool { ZOOM, CORNERS, ROTATION }

    private static final class Open {
        final Tool tool;
        final Object card;

        Open(Tool tool, Object card) {
            this.tool = tool;
            this.card = card;
        }
    }

    private static volatile Open sOpen;

    /** The window of {@code card} is up, its session with the vendor begins. A card that was open is replaced. */
    public static void opened(Tool tool, Object card) { sOpen = new Open(tool, card); }

    /** {@code card} is gone; nothing when another one took its place. */
    public static void closed(Object card) {
        if (holds(card)) sOpen = null;
    }

    public static boolean holds(Object card) {
        Open o = sOpen;
        return o != null && o.card == card;
    }

    public static boolean isOpen(Tool tool) {
        Open o = sOpen;
        return o != null && o.tool == tool;
    }

    public static boolean busy() { return sOpen != null; }
}
