// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.util.Log;

/** The loop while a mode is chosen: Guard twelve times a second on its own thread; DBLE back when it ends. */
public final class GuardService extends Service {
    private static final String TAG = "LumenClipGuard";
    static final String PREFS = "clipguard", MODE = "mode";
    private static final long TICK_MS = 83L;
    private volatile Thread loop;

    static Guard.Mode mode(Context c) {
        return Guard.Mode.of(c.getSharedPreferences(PREFS, MODE_PRIVATE).getString(MODE, Guard.Mode.OFF.token));
    }

    /** Start or stop the loop after a choice (from the screen or at boot). */
    static void apply(Context c) {
        Intent i = new Intent(c, GuardService.class);
        if (mode(c) == Guard.Mode.OFF) c.stopService(i);
        else c.startForegroundService(i);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("clipguard", getString(R.string.clipguard_name),
                NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "clipguard").setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(getString(R.string.clipguard_running)).build();
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        if (loop == null) {
            Thread t = new Thread(this::run, TAG);
            loop = t;
            t.start();
        }
        return START_STICKY;
    }

    private void run() {
        Guard g = new Guard(new CoreLink(this), false, TICK_MS / 1000f);
        try {
            while (loop == Thread.currentThread()) {
                Guard.Mode m = mode(this);
                if (m == Guard.Mode.OFF) break;
                try {
                    g.step(m);
                } catch (Exception e) {
                    Log.w(TAG, "step: " + e);
                }
                Thread.sleep(TICK_MS);
            }
        } catch (InterruptedException e) {
            // stopped
        } finally {
            try {
                g.stop();
            } catch (Exception e) {
                Log.w(TAG, "back: " + e);
            }
        }
        stopSelf();
    }

    @Override public void onDestroy() {
        Thread t = loop;
        loop = null;
        if (t != null) t.interrupt();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
