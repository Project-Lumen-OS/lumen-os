/*
 * The notification of the foreground service: one line that says what the receiver does.
 * Taken out of AirPlayService, which is ported to Java from jqssun/android-airplay-server v0.0.31
 * service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.util.Log;

/** Main thread. */
final class ReceiverNotice {
    private static final String CHANNEL = "airplay";
    private static final int ID = 1;

    private final Service s;
    private String shown;

    ReceiverNotice(Service s) {
        this.s = s;
        NotificationChannel ch = new NotificationChannel(CHANNEL, s.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        s.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    /** A service started with startForegroundService must do this, even to stop. */
    void promote(String text) {
        shown = text;
        try {
            s.startForeground(ID, build(text), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (Throwable t) {
            Log.e(AirPlayService.TAG, "startForeground: " + t);
        }
    }

    /** Posted again only when its text changed. */
    void update(String text) {
        if (text.equals(shown)) return;
        shown = text;
        s.getSystemService(NotificationManager.class).notify(ID, build(text));
    }

    private Notification build(String text) {
        PendingIntent pi = PendingIntent.getActivity(s, 0,
                new Intent(s, CastActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(s, CHANNEL)
                .setSmallIcon(R.drawable.ic_airplay)
                .setContentTitle(s.getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
    }
}
