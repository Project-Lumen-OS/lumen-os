// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * What a style of the game picture puts on the screen on this unit, by the vendor's own table.
 *
 * <p>The vendor has two layers in its game picture: the values that it keeps for picture mode 4, which the rows of the picture settings read
 * and write, and the table of the style. setGamePictureMode puts that table on the hardware and leaves the kept values as they were, so
 * the rows go on showing those. They are on the screen again as soon as the vendor loads the picture mode: after another input, and
 * after the game mode was off and on, where it does not take the same style a second time ("enPicMode is same, no need to set"). The same code
 * is in the vendor library of the Z9X V6.15.62 and of the TITAN 1.3.38. So a style that Lumen sends is written into the kept values too
 * ({@link #keep}): the rows say what is on the screen, and it stays there.
 */
public interface GameStyles {
    /** A value that the table does not tell. */
    int UNKNOWN = -1;

    /** The values of {@code style} (0 .. 4) on HDMI {@code port} in the order of {@link PictureValues#single}, null without a table. HAL thread. */
    int[] values(int style, int port);

    /**
     * The values of {@code style} into those that the vendor keeps for the game picture on screen. Only what reads another value is sent,
     * and nothing for a row that does not answer. Returns how many were sent.
     */
    static int keep(int[] style, PictureValues p) {
        int n = 0;
        for (int i = 0; style != null && i < PictureValues.SINGLES; i++) {
            if (!PictureValues.valid(style[i])) continue;
            try {
                int now = p.single(i);
                if (now == style[i] || !PictureValues.valid(now)) continue;
                p.setSingle(i, style[i]);
                n++;
            } catch (Exception e) {
                // this projector has no such row, or it does not answer
            }
        }
        return n;
    }
}
