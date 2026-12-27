// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.projector.geometry.Way;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.PanelTheme;

/** A card over the whole display that adjusts the picture: the corners, the zoom and the shift, the rotation. The gear is a key of its own there. */
abstract class EdgeCard extends Panel {
    /** The vendor went away before it was asked, or with the closing calls: nobody waits for it for ever. */
    static final long START_MS = 6_000, LEAVE_MS = 10_000;

    final Context app;
    final PanelHost windows;
    /** Leads back to where the card was opened, null: nowhere. */
    private final Runnable back;
    /** After BACK and after a refusal, not after HOME or a time without a key. */
    boolean leadsBack;

    EdgeCard(Context app, PanelHost windows, Runnable back) {
        this.app = app;
        this.windows = windows;
        this.back = back;
    }

    /** The way back, null when there is none. */
    final Runnable wayBack() { return leadsBack ? back : null; }

    @Override protected boolean takesMenuKey() { return true; }

    @Override protected boolean onBack() {
        leadsBack = true;
        return false;
    }

    /** The edge of the window is the edge of the picture on the wall, so it has to have every pixel of the display. */
    @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context c) { return EdgeGrid.fullscreen(c); }

    static void fadeIn(View root) {
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(PanelTheme.PANEL_FADE_MS).start();
    }

    static void fadeOut(View root, Runnable end) {
        root.animate().cancel();
        root.animate().alpha(0f).setDuration(PanelTheme.PANEL_EXIT_MS).withEndAction(end).start();
    }

    /** The way of an arrow key, null for any other. */
    static Way way(int code) {
        return switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP -> Way.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN -> Way.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT -> Way.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT -> Way.RIGHT;
            default -> null;
        };
    }
}
