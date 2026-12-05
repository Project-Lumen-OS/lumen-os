// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.view;

import android.content.Context;
import android.graphics.Canvas;

/** Host stub: a fixed-size view the render test draws with a Java2D Canvas. */
public class View {
    public static final int LAYOUT_DIRECTION_LTR = 0, LAYOUT_DIRECTION_RTL = 1;
    private final Context context;
    private int width = 1920, height = 1080;
    public int invalidations;

    public View(Context c) { context = c; }

    public Context getContext() { return context; }

    public int getWidth() { return width; }

    public int getHeight() { return height; }

    /** Not Android: the size the window would give. */
    public void layoutForTest(int w, int h) { width = w; height = h; }

    public void setFocusable(boolean f) {}

    public void invalidate() { invalidations++; }

    public boolean removeCallbacks(Runnable r) { return true; }

    public boolean postDelayed(Runnable r, long ms) { return true; }

    protected void onDraw(Canvas c) {}

    /** As Android's: public, so a view's own private draw(Canvas) fails here as it fails in the app build. */
    public void draw(Canvas c) { onDraw(c); }

    /** Not Android: draw now. */
    public void drawForTest(Canvas c) { onDraw(c); }
}
