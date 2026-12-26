// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.Context;
import android.os.PowerManager;
import android.util.Log;

import org.lumen.core.LightGovernor;
import org.lumen.projector.Ui;

import java.util.concurrent.Executor;

/**
 * The light during a screensaver on a family whose light Lumen Core holds: the screensaver is one more hand on the same governor as the
 * modules of the Store ({@link LightGovernor#lower}). So the call is the runtime one that stores nothing, the light is never above the
 * level of the user, it is marked before it goes down and comes back after a crash, and no module dims against it.
 *
 * <p>When the projector goes to sleep out of a screensaver nothing is sent to a vendor that is asleep already: the governor parks the
 * light and gives it back at the wake.
 */
public final class GovernedLight implements ScreensaverLight {
    /** The family's word on the light now. */
    public interface Rule {
        /** Why the light has to stay as it is, null when it may go down. On the thread of the vendor. */
        String stays() throws Exception;
    }

    private static final String TAG = "LumenLamp";

    private final Context app;
    private final LightGovernor light;
    private final Executor vendor;
    private final Rule rule;

    public GovernedLight(Context app, LightGovernor light, Executor vendor, Rule rule) {
        this.app = app;
        this.light = light;
        this.vendor = vendor;
        this.rule = rule;
    }

    @Override public void lower(int level, Runnable done) {
        vendor.execute(() -> {
            try {
                String why = Screensaver.running() ? rule.stays() : "the screensaver is over";
                if (why != null) Log.i(TAG, "screensaver light: left as it is, " + why);
                else Log.i(TAG, "screensaver light: level " + level + ", lowered " + light.lower(this, light.full() * level / LEVELS));
                if (!Screensaver.running()) light.handBack(this);           // it ended meanwhile
            } catch (Exception e) {
                Log.w(TAG, "screensaver light: " + e);
            }
            Ui.main().post(done);
        });
    }

    @Override public void giveBack() {
        PowerManager pm = app.getSystemService(PowerManager.class);
        if (pm != null && !pm.isInteractive()) return;                      // the wake does it
        vendor.execute(() -> {
            try {
                light.handBack(this);
            } catch (Exception e) {
                Log.w(TAG, "screensaver light back: " + e + " (marked, tried again at the next wake or start)");
            }
        });
    }
}
