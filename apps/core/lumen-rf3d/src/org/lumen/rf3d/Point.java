// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.content.Context;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

/**
 * A point of the screen that nobody sees and that is drawn anew for every vsync. Android asks the screen for its real vsyncs only while something is drawn. On a menu that stands still, on a film in a
 * pause and on an HDMI input it counts on by itself, up to 200 us in a second beside the screen, and the glasses would go with it: on an RS30 Pro Flagship the picture turned red and blue. One thread with
 * a looper has it from the first call to the last.
 */
final class Point implements AutoCloseable {
    private final WindowManager windows;
    private final View view;

    private Point(Context app, WindowManager.LayoutParams window) {
        windows = app.getSystemService(WindowManager.class);
        view = new View(app);
        windows.addView(view, window);
    }

    /** Null: the glasses go on without it, for a film keeps the beat by itself. */
    static Point on(Context app, WindowManager.LayoutParams window) {
        try {
            return new Point(app, window);
        } catch (RuntimeException e) {
            Log.w(Link.TAG, "no point on the screen: " + e);
            return null;
        }
    }

    /** It is the same empty picture each time. That it is a new one is enough for Android. */
    void draw() { view.invalidate(); }

    @Override public void close() {
        try {
            windows.removeViewImmediate(view);
        } catch (RuntimeException e) {                           // Android has taken it away already
            Log.w(Link.TAG, "the point on the screen: " + e);
        }
    }
}
