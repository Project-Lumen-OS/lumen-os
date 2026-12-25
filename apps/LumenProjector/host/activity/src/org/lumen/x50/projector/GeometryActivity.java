// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.ui.ToolActivity;
import org.lumen.ui.TvFocus;

/**
 * A page of this family that moves the picture or a motor. It has the motors (GeometryOwner) from the moment it is in front
 * until its closing calls went out ({@link #released}), and it does not open while something without a page has them: an
 * auto keystone, also one that the vendor started, a stored lens position on its way, steps of the network API.
 */
abstract class GeometryActivity extends ToolActivity {
    private final GeometryOwner.Tool tool;

    GeometryActivity(GeometryOwner.Tool tool) { this.tool = tool; }

    /** The motors are taken: the note says by what, and nothing opens. Main thread. */
    static boolean refused(Context c) {
        GeometryOwner.Refusal why = GeometryOwner.refusal();
        if (why == null) return false;
        Log.i(Unit.TAG, "geometry page refused: " + why);
        TvFocus.toast(c, why == GeometryOwner.Refusal.KEYSTONE ? R.string.lumen_auto_keystone_is_running_try : R.string.lm_moving, false);
        return true;
    }

    @Override protected void onResume() {
        super.onResume();
        GeometryOwner.opened(tool, this);
    }

    /** The page's worker, after its closing calls. */
    final void released() { GeometryOwner.closed(this); }
}
