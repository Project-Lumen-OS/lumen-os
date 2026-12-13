// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import org.lumen.moduleapi.ModuleService;

/**
 * Auto 3D's run service: Lumen Core binds it while the row is on and Android is awake (ModuleService: the session and
 * the events). One step a second ({@link Driver}); a switch is a short notice on screen. Stopping (the row off, the
 * sleep, the module removed) gives back the mode Auto 3D turned on; Core's kill switch does it when the process dies.
 */
public final class LumenAuto3dService extends ModuleService {
    static final long STEP_MS = 1_000;
    private Driver driver;
    private volatile Thread loop;

    @Override protected String tag() { return "LumenAuto3d"; }

    @Override protected void begin() {
        Handler main = new Handler(Looper.getMainLooper());
        driver = new Driver(new CoreReads(link, SystemClock::uptimeMillis), new Driver.Out() {
            @Override public void notice(String name) {
                main.post(() -> {
                    int id = getResources().getIdentifier(name, "string", getPackageName());
                    if (id != 0) Toast.makeText(LumenAuto3dService.this, id, Toast.LENGTH_SHORT).show();
                });
            }

            @Override public void line(String s) { Log.i(tag(), s); }
        });
        Thread t = new Thread(this::run, "lumen-auto3d");
        t.setDaemon(true);
        loop = t;
        t.start();
    }

    private void run() {
        try {
            while (loop == Thread.currentThread()) {
                try {
                    driver.tick(true);
                } catch (RuntimeException e) {
                    Log.w(tag(), "step: " + e);
                }
                Thread.sleep(STEP_MS);
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }

    @Override protected void end() {
        Thread t = loop;
        loop = null;
        if (t != null) t.interrupt();
        Driver d = driver;
        if (d != null) d.stop();
    }
}
