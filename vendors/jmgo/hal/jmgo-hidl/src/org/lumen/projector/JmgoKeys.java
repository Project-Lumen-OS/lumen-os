// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.view.KeyEvent;

import org.lumen.menu.LampOff;
import org.lumen.projector.dream.DreamSettings;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.power.JmgoLampOff;
import org.lumen.projector.power.PowerKey;
import org.lumen.voice.MicKey;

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

    /** The key of the stock's own assistant (MIC_KEY). What the remote hears comes over {@link org.lumen.projector.remote.JmgoRemoteMic}. */
    @Override public void mic(Context c, KeyEvent ev, boolean beganAsleep) { MicKey.key(c, ev, beganAsleep); }

    /** Asked for by voice: the stock has both in closed libraries, and nobody is told that it is done. */
    @Override public void autofocus(Context c) { Ui.toast(c, R.string.toast_failed); }

    @Override public void keystone(Context c) { Ui.toast(c, R.string.toast_failed); }

    @Override public boolean screensaver(Context c) { return DreamSettings.isEnabled(c); }

    @Override public void appSlot(Context c, int slot) { AppSlots.launch(c, slot); }
}
