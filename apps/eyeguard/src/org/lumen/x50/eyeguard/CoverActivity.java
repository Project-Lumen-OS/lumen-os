// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * The blank: the picture must not be seen because human detection should run and does not. Opaque, so Android covers the
 * picture from the start of the window on and stops the app below. It is black, and a blank notice ({@link Notice}) puts the
 * eye window with its reason on it. It has no button: it goes by itself once detection runs again or the user turns
 * protection off (the gear key over it opens the eye card of LumenProjector, the only thing that opens over it).
 */
public final class CoverActivity extends CoverWindow {
    /** main thread only */
    private static String sText;

    /** Main thread: why the picture is covered (null: black alone). */
    static void say(String text) {
        sText = text;
        settle();
    }

    @Override CoverState kind() {
        return CoverState.BLANK;
    }

    @Override String text() {
        return sText;
    }
}
