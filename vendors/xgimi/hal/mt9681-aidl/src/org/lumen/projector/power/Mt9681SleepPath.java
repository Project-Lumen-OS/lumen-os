// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.app.Instrumentation;
import android.content.Context;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.hdmi.SleepSource;
import org.lumen.menu.LampOff;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.ui.PanelHost;

import java.util.function.Consumer;

/**
 * How the MT9681 family sleeps, as stock (com.xgimi.shutdown PowerUtils.shutDownsendKeyCode): the system power key, injected
 * (INJECT_EVENTS; the app runs as android.uid.system); the framework's short press then puts the projector to sleep
 * (LumenPowerOverlay). Before the key the stock order of a sleep (SleepSource.beforeSleep): {@code <Active Source>} 0.0.0.0,
 * then VendorSleep.beforeSleep, which also asks the stock choice between this sleep and a power off; a power off sends no key.
 *
 * <p>No curtain here (an app of this family adds no overlay window): the wake is over when the light reads on. The sleep
 * timer ends as stock too, with its two notices and the same sleep.
 */
public final class Mt9681SleepPath implements SleepPath {
    private static final TimerStyle TIMER = new TimerStyle(0, null, TimerStyle.Notice.FIVE_MINUTES, TimerStyle.Notice.COUNTDOWN);

    /** On a thread of its own: the vendor's step waits for its answer. SCREEN_OFF ends the action. */
    @Override public void sleep(Context app, String why) {
        new Thread(() -> {
            try {
                SleepSource.beforeSleep(app);
                if (VendorSleep.poweringOff()) Log.i(Unit.TAG, why + ": the stock power off instead of the sleep, no key");
                else new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER);
            } catch (Throwable t) {
                Log.e(Unit.TAG, why + ", power key: " + t);
            }
        }, "lumen-standby").start();
    }

    @Override public LampOff lampOff(Context app) { return Mt9681LampOff.get(app); }

    /** The app's one activity host: never over LumenEyeGuard's cover. */
    @Override public PanelHost host(Context app) { return MenuHost.host(app); }

    @Override public TimerStyle timer() { return TIMER; }

    @Override public void readLight(Context app, Consumer<Boolean> answer) { Mt9681LampOff.readLight(app, answer); }
}
