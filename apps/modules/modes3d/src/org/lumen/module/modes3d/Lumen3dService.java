// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.modes3d;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.lumen.moduleapi.ModuleService;

/**
 * The 3D module's run service: Lumen Core binds it while the row's mode is not off and Android is awake (ModuleService:
 * the session and the events); the rule is {@link Modes3d}, polled every Modes3d.POLL_MS. A refusal's reason is a short
 * notice on screen.
 */
public final class Lumen3dService extends ModuleService {
    private Modes3d rule;
    private volatile Thread loop;

    @Override protected String tag() { return "Lumen3dModule"; }

    @Override protected void begin() {
        Handler main = new Handler(Looper.getMainLooper());
        rule = new Modes3d(link, name -> main.post(() -> {
            int id = getResources().getIdentifier(name, "string", getPackageName());
            if (id != 0) Toast.makeText(this, id, Toast.LENGTH_LONG).show();
        }), getPackageName());
        rule.begin();
        Thread t = new Thread(this::run, "lumen-3d");
        t.setDaemon(true);
        loop = t;
        t.start();
    }

    private void run() {
        try {
            while (loop == Thread.currentThread()) {
                Thread.sleep(Modes3d.POLL_MS);
                try {
                    rule.poll();
                } catch (RuntimeException e) {
                    Log.w(tag(), "poll: " + e);
                }
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }

    @Override protected void onEvent(String name, String value) {
        Modes3d r = rule;
        if (r != null) r.event(name, value);
    }

    @Override protected void end() {
        Thread t = loop;
        loop = null;
        if (t != null) t.interrupt();
        Modes3d r = rule;
        if (r != null) r.end();
    }
}
