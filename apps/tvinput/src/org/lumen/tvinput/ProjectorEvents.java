// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * Copyright (C) 2026 Z9X project.
 */
package org.lumen.tvinput;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.system.ProjectorApp;

/**
 * v6.2: tells the projector app (its game.HdmiEventReceiver, signature permission
 * org.lumen.projector.permission.HDMI_EVENT) when an HDMI port starts or stops being shown through
 * this TIS, and when HDMI-CEC devices come and go, so it can recognise a game console and apply or
 * restore its game profile. One explicit broadcast per change; nothing is sent when the projector app
 * does not take it. The projector re-syncs from HdmiStateProvider anyway, so a lost
 * broadcast is harmless. Any thread; never throws.
 *
 * Extras: port (int 1|2), active (boolean), reason ("session" | "cec_added" | "cec_removed").
 */
final class ProjectorEvents {
    private static final String TAG = "LumenHdmiEvents";

    private ProjectorEvents() {}

    static void send(Context c, int port, boolean active, String reason) {
        Intent i = new Intent(ProjectorApp.HDMI_EVENT)
                .putExtra("port", port)
                .putExtra("active", active)
                .putExtra("reason", reason);
        if (ProjectorApp.send(c.getApplicationContext(), i)) {
            Log.i(TAG, "HDMI " + port + " active=" + active + " (" + reason + ")");
        }
    }
}
