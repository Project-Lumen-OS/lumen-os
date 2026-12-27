// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.View;

/**
 * Host stub of the game menu view: every method GmController calls, recorded. A redraw is any
 * invalidate() (View stub) or a call that the real GmView ends with invalidate().
 */
final class GmView extends View {
    final GmController ctl;
    int popupRows;
    GmSpot focus;

    GmView(Context c, GmController ctl) { super(c); this.ctl = ctl; }

    void enter() { }
    void exit(Runnable end) { if (end != null) end.run(); }
    void release() { }
    void onFocusMoved(GmSpot from, GmSpot to) { focus = to; invalidate(); }
    void syncFocus(GmSpot at) { focus = at; }
    void onPopup() { invalidate(); }
    void onPopupRow(int from, int to) { popupRows++; invalidate(); }
}
