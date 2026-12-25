// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Frames as the capture delivers them: R, G, B and a fourth byte that is always 255. */
final class Frames {
    static final int W = 640, H = 360;

    private Frames() {}

    static int rgb(int r, int g, int b) { return 0xff000000 | b << 16 | g << 8 | r; }

    static int grey(int v) { return rgb(v, v, v); }

    static ByteBuffer of(int w, int h, int colour) {
        ByteBuffer f = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < w * h; i++) f.putInt(i * 4, colour);
        return f;
    }

    static ByteBuffer black() { return of(W, H, grey(0)); }

    /** A rectangle of one colour in a frame that is {@code w} wide. */
    static ByteBuffer paint(ByteBuffer f, int w, int left, int top, int width, int height, int colour) {
        for (int y = top; y < top + height; y++) for (int x = left; x < left + width; x++) f.putInt((y * w + x) * 4, colour);
        return f;
    }
}
