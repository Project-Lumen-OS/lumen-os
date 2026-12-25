// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.view.KeyEvent;

import org.lumen.menu.LampOff;
import org.lumen.projector.dream.DreamSettings;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.power.LampOffHal;
import org.lumen.projector.power.PowerUi;
import org.lumen.voice.MicKey;

/** The keys of the remotes on the gmpf families (Z9X, RS 20, HB): the focus motor and the vendor through HalController, whose gates stay with it. */
final class GmpfKeys implements KeyActions {
    /** Posts; the stop goes out only while the motor moves. */
    @Override public void motorStop(Context c) { HalController.get(c).motor().stop(); }

    @Override public LampOff lampOff(Context c) { return LampOffHal.get(c); }

    @Override public boolean power(Context c, KeyEvent ev, boolean beganAsleep) { return PowerUi.onGlobalKey(c, ev, beganAsleep); }

    @Override public boolean eyeKey(Context c, KeyEvent ev) { return EyeGuard.onGlobalKey(ev); }

    @Override public void mic(Context c, KeyEvent ev, boolean beganAsleep, boolean setupDone) { MicKey.key(c, ev, beganAsleep, setupDone); }

    /** Two presses within a second are one. */
    @Override public void autofocus(Context c) { Hal.requestAutofocus(c); }

    @Override public void keystone(Context c) { Hal.requestKeystone(c, false); }

    @Override public void manualFocus(Context c) { ManualFocusWindow.open(c); }

    @Override public boolean motorKey(KeyEvent ev) { return XgimiRemote.sent(ev); }

    /** The motor asks for the vendor itself. */
    @Override public boolean focusStepRefused(Context c, boolean say) { return false; }

    @Override public void focusStep(Context c, int way, boolean first) {
        MotorController motor = HalController.get(c).motor();
        if (first) motor.start(way);
        else motor.feed();
    }

    /** The user's own switch: Android's stays on, because "off" is a black screensaver of ours here (dream.IdleOwner). */
    @Override public boolean screensaver(Context c) { return DreamSettings.isEnabled(c); }

    @Override public void appSlot(Context c, int slot) { AppSlots.launch(c, slot); }
}
