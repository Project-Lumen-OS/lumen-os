// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceControl;

/**
 * A point of the screen that nobody sees and that is drawn anew for every vsync. Android asks the screen for its real vsyncs only while something is drawn. On a menu that stands still, on a film in a
 * pause and on an HDMI input it counts on by itself, up to 200 us in a second beside the screen, and the glasses would go with it: seen on an RS30 Pro Flagship, where the picture turned red and blue.
 * One thread has it from the first call to the last.
 */
final class Point implements AutoCloseable {
    private static final int SIZE = 2, ABOVE_ALL = Integer.MAX_VALUE - 1;
    private final SurfaceControl layer;
    private final Surface surface;
    private boolean other;

    Point() {
        layer = new SurfaceControl.Builder().setName("lumen:rf3d").setBufferSize(SIZE, SIZE).setFormat(PixelFormat.TRANSLUCENT).build();
        new SurfaceControl.Transaction().setLayerStack(layer, 0).setLayer(layer, ABOVE_ALL).setFrameRate(layer, 0, Surface.FRAME_RATE_COMPATIBILITY_NO_VOTE).setVisibility(layer, true).apply();
        surface = new Surface(layer);
    }

    /** Black with one step of 255 or with none, so that no picture is the same as the one before. */
    void draw() {
        Canvas c = surface.lockCanvas(null);
        c.drawColor(other ? 0x01000000 : 0, PorterDuff.Mode.SRC);
        surface.unlockCanvasAndPost(c);
        other = !other;
    }

    /** The glasses go on without it: a film keeps the beat by itself. */
    static Point orNone() {
        try {
            return new Point();
        } catch (RuntimeException e) {
            Log.w(Link.TAG, "no point on the screen: " + e);
            return null;
        }
    }

    @Override public void close() {
        surface.release();
        new SurfaceControl.Transaction().remove(layer).apply();
    }
}
