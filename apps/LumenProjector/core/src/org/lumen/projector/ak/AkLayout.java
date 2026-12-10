// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

/**
 * One auto keystone test pattern as black and white rectangles in 1920 x 1080 design pixels ({@link AkPatternSpec#W} x
 * {@link AkPatternSpec#H}): {@link AkPatternRenderer} fills the black ones as one path on white, then takes the white
 * ones out again. Pure Java, so the host tests check the same geometry the app draws. Two kinds: the lattice read from
 * the device's config.yaml ({@link AkPatternSpec}) and the measured boards ({@link AkBoards}).
 */
interface AkLayout {
    /** Black areas (adjacent rects may touch: they are drawn as one non-zero winding path, no seams). */
    void blackRects(AkPatternSpec.RectSink s);

    /** White areas cut out of the black ones afterwards (the marker data cells of the lattice); none for the boards. */
    void whiteRects(AkPatternSpec.RectSink s);

    /** A short name for the logs and the bitmap cache. */
    String key();

    /** The caption goes under the pattern (y 999 and below is free); false for a board that fills the frame. */
    boolean caption();
}
