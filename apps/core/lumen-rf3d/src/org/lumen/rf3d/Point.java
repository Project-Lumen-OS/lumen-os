// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceControl;

import java.util.function.Supplier;

/**
 * A point of the screen that nobody sees and that is drawn anew for every vsync. Android asks the screen for its real vsyncs only while something is drawn. On a menu that stands still, on a film in a
 * pause and on an HDMI input it counts on by itself, up to 200 us in a second beside the screen, and the glasses would go with it: on an RS30 Pro Flagship the picture turned red and blue. One thread has
 * it from the first call to the last.
 */
final class Point implements AutoCloseable {
    private final SurfaceControl layer;
    private final Surface surface;

    private Point(SurfaceControl layer) {
        this.layer = layer;
        surface = new Surface(layer);
    }

    /** Null: the glasses go on without it, for a film keeps the beat by itself. */
    static Point on(Supplier<SurfaceControl> layer) {
        try {
            return new Point(layer.get());
        } catch (RuntimeException e) {
            Log.w(Link.TAG, "no point on the screen: " + e);
            return null;
        }
    }

    /** It is the same empty picture each time. That it is a new one is enough for Android. */
    void draw() {
        Canvas c = surface.lockCanvas(null);
        c.drawColor(0, PorterDuff.Mode.CLEAR);
        surface.unlockCanvasAndPost(c);
    }

    @Override public void close() {
        surface.release();
        new SurfaceControl.Transaction().remove(layer).apply();
    }
}
