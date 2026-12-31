// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;

import org.lumen.jmgo.power.DlpLight;
import org.lumen.menu.LampOff;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.PanelHost;

import java.util.function.Consumer;

/**
 * How a JMGO projector sleeps: Android's own sleep, as after a press of the system's power key. The light follows the display (DlpLight), so
 * nothing goes to the vendor from here, and there is no curtain: a wake is over when light and lasers read on.
 */
public final class JmgoSleep implements SleepPath {
    private static final TimerStyle TIMER = new TimerStyle(0, null, TimerStyle.Notice.ONE_MINUTE);

    @Override public void sleep(Context app, String why) {
        goToSleep(app);
        PowerActions.sleepSent(this::lighten);
    }

    /** Any thread. The reason is the one with which the stock sleeps (JmgoPowerManager, 4). */
    public static void goToSleep(Context c) {
        c.getSystemService(PowerManager.class).goToSleep(SystemClock.uptimeMillis(), PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
    }

    @Override public LampOff lampOff(Context app) { return JmgoLampOff.get(app); }

    @Override public PanelHost host(Context app) { return OverlayPanelHost.get(app); }

    @Override public TimerStyle timer() { return TIMER; }

    @Override public void readLight(Context app, Consumer<Boolean> answer) {
        DlpLight.get(app).read(on -> Ui.main().post(() -> answer.accept(on)));
    }
}
