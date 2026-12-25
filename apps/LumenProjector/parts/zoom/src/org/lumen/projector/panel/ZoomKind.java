// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.R;
import org.lumen.projector.geometry.ShiftIo;

/** What the zoom screen of one kind of projector has, and which keys: known before the vendor is asked. Main thread. */
public interface ZoomKind {
    /** The remote's gear. */
    enum Gear {
        /** A short press resets. */
        RESETS,
        /** A short press asks for it. */
        ASKS,
        /** A held one resets, a short one switches the small steps of the lens. */
        HELD,
        /** It stops what moves; there is no reset. */
        STOPS
    }

    /** It changes the size. */
    default boolean sizes() { return true; }

    ShiftIo.Kind shift();

    Gear gear();

    /** The volume keys change the size, so the arrows always move the picture. */
    default boolean volumeSizes() { return false; }

    /** The screen has the remote, or gave it back. */
    default void remote(boolean taken) { }

    /** Its name in a note. */
    default int title() { return R.string.lumen_zoom_and_shift; }

    /** The title of the page that moves the picture, and its line while there is nothing else to say; 0 = none. */
    default int shiftTitle() { return R.string.lumen_digital_shift; }

    default int shiftLine(boolean fine) { return 0; }

    /** What only this kind says; 0 = nothing. */
    default int text(ShiftIo.Says says) { return 0; }

    /** After the closing calls something of its own covers the picture, and the menu waits for it. */
    default boolean menuWaits() { return false; }

    /** Leads back to the menu, after the closing calls if {@link #menuWaits}. */
    default void back(Runnable menu) { menu.run(); }
}
