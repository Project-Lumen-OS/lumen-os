// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.view;

import android.content.Context;

/** Host stub: counts redraw requests, records the focus flags and focus requests. */
public class View {
    public int invalidations;
    public boolean focusable, focusableInTouchMode, highlight = true, focused, sounds = true;

    public View(Context c) { }

    public void invalidate() { invalidations++; }

    public void setFocusable(boolean f) { focusable = f; }

    public void setFocusableInTouchMode(boolean f) { focusableInTouchMode = f; if (f) focusable = true; }

    public void setDefaultFocusHighlightEnabled(boolean on) { highlight = on; }

    public void setSoundEffectsEnabled(boolean on) { sounds = on; }

    public void playSoundEffect(int effect) { }

    /** As Android: only a focusable view takes the focus. */
    public boolean requestFocus() { focused = focusable; return focused; }
}
