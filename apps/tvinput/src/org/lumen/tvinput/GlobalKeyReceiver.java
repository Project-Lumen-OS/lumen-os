// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * Copyright (C) 2026 Z9X project.
 */
package org.lumen.tvinput;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.KeyEvent;

/**
 * Receives ACTION_GLOBAL_BUTTON from PhoneWindowManager / GlobalKeyManager for the keys mapped to
 * org.lumen.tvinput/.GlobalKeyReceiver in the framework res/xml/global_keys.xml (static RRO on
 * "android"): KEYCODE_TV_INPUT_HDMI_1 (243), _2 (244) and _3 (245), the direct HDMI keys.
 *
 * <p>v6.1: the Source key (KEYCODE_TV_INPUT, 178) belongs to the projector app (apps/core/lumen-source: the next
 * input and a small card, as stock; X50 family: org.lumen.x50.projector), and every image's RRO routes it there.
 *
 * <p>Manifest: android:exported="false", no intent-filter. system_server (uid 1000) may deliver
 * to non-exported receivers; GLOBAL_BUTTON is a protected broadcast. The action is checked here.
 * GlobalKeyManager sends every DOWN, repeated DOWN and the UP as separate broadcasts; only a
 * non-canceled UP acts. Runs on the main thread: only cheap binder calls and startActivity.
 *
 * <p>Setup gate: while the first-run setup is not complete (HdmiInputs.isSetupComplete), the keys
 * do nothing but a short hint, so no viewer opens over SetupWraith (the framework
 * itself refuses key-started activities and HOME during setup).
 */
public class GlobalKeyReceiver extends BroadcastReceiver {
    private static final String TAG = "LumenHdmiKeys";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            handle(context, intent);
        } catch (Throwable t) {
            Log.e(TAG, "global key handling failed", t);
        }
    }

    private static void handle(Context context, Intent intent) {
        if (context == null || intent == null
                || !Intent.ACTION_GLOBAL_BUTTON.equals(intent.getAction())) {
            return;
        }
        KeyEvent event;
        try {
            event = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class);
        } catch (Throwable t) {
            event = null;
        }
        if (event == null || event.getAction() != KeyEvent.ACTION_UP || event.isCanceled()) return;
        final Context c = context.getApplicationContext();
        int keyCode = event.getKeyCode();
        Log.i(TAG, "global key " + KeyEvent.keyCodeToString(keyCode));
        if (!HdmiInputs.isSetupComplete(c)) {
            Log.i(TAG, "setup not complete: key ignored");
            HdmiInputs.notify(c, c.getString(R.string.toast_setup_running));
            return;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_TV_INPUT_HDMI_1:
                openPort(c, 1);
                break;
            case KeyEvent.KEYCODE_TV_INPUT_HDMI_2:
                openPort(c, 2);
                break;
            case KeyEvent.KEYCODE_TV_INPUT_HDMI_3:            // a remote button given HDMI 3 (X50 family)
                openPort(c, 3);
                break;
            default:
                break;
        }
    }

    private static void openPort(Context c, int port) {
        String id = HdmiInputs.findInputIdForPort(c, port);
        if (id == null) {
            try {
                HdmiInputs.notify(c, c.getString(R.string.toast_no_input, c.getString(R.string.input_label, port)));
            } catch (Throwable ignored) {
            }
            return;
        }
        HdmiInputs.openViewer(c, id, "key");
    }
}
