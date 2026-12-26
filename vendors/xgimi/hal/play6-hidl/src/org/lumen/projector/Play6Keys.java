// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.view.KeyEvent;

import org.lumen.menu.LampOff;
import org.lumen.projector.dream.DreamSettings;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.power.LampOffHal;
import org.lumen.projector.power.PowerUi;
import org.lumen.projector.speaker.SpeakerMode;
import org.lumen.voice.MicKey;

/** The keys of the remotes on the Play 6: nothing reaches the vendor before the start gate, and the user hears "not ready" then. */
final class Play6Keys implements KeyActions {
    @Override public void motorStop(Context c) { Play6Motor.stop(); }

    @Override public LampOff lampOff(Context c) { return LampOffHal.get(c); }

    @Override public boolean power(Context c, KeyEvent ev, boolean beganAsleep) { return PowerUi.onGlobalKey(c, ev, beganAsleep); }

    @Override public boolean eyeKey(Context c, KeyEvent ev) { return EyeGuard.onGlobalKey(ev); }

    @Override public void mic(Context c, KeyEvent ev, boolean beganAsleep, boolean setupDone) { MicKey.key(c, ev, beganAsleep, setupDone); }

    /** Two presses within a second are one. */
    @Override public void autofocus(Context c) { Hal.requestAutofocus(c); }

    @Override public void keystone(Context c) { Hal.requestKeystone(c); }

    @Override public void manualFocus(Context c) { ManualFocusWindow.open(c); }

    @Override public boolean motorKey(KeyEvent ev) { return XgimiRemote.sent(ev); }

    @Override public boolean focusStepRefused(Context c, boolean say) {
        if (Hal.isReady()) return false;
        if (say) Ui.toast(c, R.string.toast_not_ready);
        return true;
    }

    @Override public void focusStep(Context c, int way, boolean first) {
        MotorController motor = Play6Motor.get(c);
        if (first) motor.start(way);
        else motor.feed();
    }

    /** The remote's shortcut key (scancode 184), as the stock has it by default: the ambient speaker, then its next colour. */
    @Override public boolean isShortcut(KeyEvent ev) { return SpeakerMode.isShortcutKey(ev); }

    @Override public void shortcut(Context c) {
        Screensaver.end("shortcut key");                    // it lowers the light itself: from the level of the user
        SpeakerMode.shortcutKey(c);
    }

    /** The user's own switch: Android's stays on (dream.IdleOwner). */
    @Override public boolean screensaver(Context c) { return DreamSettings.isEnabled(c); }

    @Override public void appSlot(Context c, int slot) { AppSlots.launch(c, slot); }
}
