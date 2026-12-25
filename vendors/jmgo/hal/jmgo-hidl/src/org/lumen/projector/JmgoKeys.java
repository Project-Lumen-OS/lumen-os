// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.view.KeyEvent;

import org.lumen.projector.home.HomeSearch;
import org.lumen.projector.host.KeyActions;

/**
 * The keys of JMGO's remotes. The power key is Android's own, and the light follows the sleep (JmgoModules). The focus keys are
 * not mapped yet (manual focus needs the end stops of the unit, devices/kd11cn/README.md), and there is no window of the eye
 * protection here (the stock's guard runs in hippo and the camera app): both answer nothing.
 */
final class JmgoKeys implements KeyActions {
    /** No voice assistant (the way of this remote's microphone is not known): Lumen Home's search, which listens while the key is held where it can. */
    @Override public void mic(Context c, KeyEvent ev, boolean beganAsleep, boolean setupDone) {
        if (!setupDone || ev.getRepeatCount() > 0) return;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) HomeSearch.open(c, !beganAsleep, "mic down");
        else HomeSearch.micUp(c);
    }

    /** The menu of this family has no switch for it yet. */
    @Override public boolean screensaver(Context c) { return false; }

    @Override public void appSlot(Context c, int slot) { AppSlots.launch(c, slot); }
}
