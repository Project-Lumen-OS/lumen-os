// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.view.KeyEvent;

import org.lumen.menu.LampOff;
import org.lumen.projector.dream.DreamSettings;
import org.lumen.projector.home.HomeSearch;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.power.JmgoLampOff;
import org.lumen.projector.power.PowerKey;

/**
 * The keys of JMGO's remotes. The power key of a remote opens the power menu, as in the stock, and the one on the projector stays Android's
 * (vendors/jmgo/keylayout_map.tsv). The focus keys are not mapped yet (manual focus needs the end stops of the unit, devices/kd11cn/README.md),
 * and there is no window of the eye protection here (the stock's guard runs in hippo and the camera app): both answer nothing.
 */
final class JmgoKeys implements KeyActions {
    @Override public LampOff lampOff(Context c) { return JmgoLampOff.get(c); }

    @Override public boolean power(Context c, KeyEvent ev, boolean beganAsleep) {
        if (ev.getKeyCode() != KeyEvent.KEYCODE_STB_POWER) return false;
        PowerKey.on(c, ev, beganAsleep);
        return true;
    }

    /** No voice assistant (the way of this remote's microphone is not known): Lumen Home's search, which listens while the key is held where it can. */
    @Override public void mic(Context c, KeyEvent ev, boolean beganAsleep, boolean setupDone) {
        if (!setupDone || ev.getRepeatCount() > 0) return;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) HomeSearch.open(c, !beganAsleep, "mic down");
        else HomeSearch.micUp(c);
    }

    @Override public boolean screensaver(Context c) { return DreamSettings.isEnabled(c); }

    @Override public void appSlot(Context c, int slot) { AppSlots.launch(c, slot); }
}
