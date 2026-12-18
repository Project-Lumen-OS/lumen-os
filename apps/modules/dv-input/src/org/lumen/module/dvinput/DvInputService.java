// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.dvinput;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.lumen.moduleapi.ModuleService;

/**
 * The service of Dolby Vision on this input and of the Dolby Vision black level row: Lumen Core binds it while the
 * module is installed and Android is awake (the input row's tokens are never off; ModuleService: the session and the
 * events). The rules are {@link DvInputs} and {@link DvBlackRow}: started and polled every DvInputs.POLL_MS on a thread
 * of their own (a bind of Core's EDID bridge and a dv_black apply take seconds, never on the main thread). A notice is
 * a short toast.
 */
public final class DvInputService extends ModuleService {
    private DvInputs rule;
    private DvBlackRow black;
    private volatile Thread loop;

    @Override protected String tag() { return "LumenDvInput"; }

    @Override protected void begin() {
        Handler main = new Handler(Looper.getMainLooper());
        DvInputs.Notice n = name -> main.post(() -> {
            int id = getResources().getIdentifier(name, "string", getPackageName());
            if (id != 0) Toast.makeText(this, id, Toast.LENGTH_LONG).show();
        });
        rule = new DvInputs(link, n, getPackageName());
        black = new DvBlackRow(link, n, getPackageName());
        Thread t = new Thread(this::run, "lumen-dv-input");
        t.setDaemon(true);
        loop = t;
        t.start();
    }

    private void run() {
        try {
            rule.begin();
        } catch (RuntimeException e) {
            Log.w(tag(), "begin: " + e);
        }
        try {
            black.begin();
        } catch (RuntimeException e) {
            Log.w(tag(), "black begin: " + e);
        }
        try {
            while (loop == Thread.currentThread()) {
                Thread.sleep(DvInputs.POLL_MS);
                try {
                    rule.poll();
                    black.poll();
                } catch (RuntimeException e) {
                    Log.w(tag(), "poll: " + e);
                }
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }

    @Override protected void onEvent(String name, String value) {
        DvInputs r = rule;
        if (r != null) r.event(name, value);
        DvBlackRow b = black;
        if (b != null) b.event(name, value);
    }

    @Override protected void end() {
        Thread t = loop;
        loop = null;
        if (t != null) t.interrupt();
        DvInputs r = rule;
        if (r != null) r.end();
    }
}
