// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/** The notifications of the updater: how far the running job is, and what became of it. */
final class UpdateNotices {
    static final int PROGRESS = 1, RESULT = 2;

    private final Context c;
    private volatile long last;

    UpdateNotices(Context c) { this.c = c; }

    static void channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(Ota.NOTIF_CHANNEL, c.getString(R.string.ch_updates),
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(true);
        nm.createNotificationChannel(ch);
    }

    static PendingIntent openUi(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, UpdaterActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The one the service stands on; {@code pct} below 0: no percentage. */
    Notification progress(String title, int pct, boolean indeterminate) {
        return new Notification.Builder(c, Ota.NOTIF_CHANNEL)
                .setSmallIcon(R.drawable.ic_update).setContentTitle(title)
                .setProgress(100, Math.max(0, pct), indeterminate || pct < 0)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openUi(c)).build();
    }

    /** How far it is, at most once a second. */
    void progress(String title, int pct) {
        long now = SystemClock.elapsedRealtime();
        if (now - last < 1000) return;
        last = now;
        c.getSystemService(NotificationManager.class).notify(PROGRESS, progress(title, pct, false));
    }

    void cancel(int id) { c.getSystemService(NotificationManager.class).cancel(id); }

    /** What became of an update, or what waits for the user. */
    static void result(Context c, String title, String text) {
        channel(c);
        Notification n = new Notification.Builder(c, Ota.NOTIF_CHANNEL)
                .setSmallIcon(R.drawable.ic_update).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true).setContentIntent(openUi(c)).build();
        c.getSystemService(NotificationManager.class).notify(RESULT, n);
    }
}
