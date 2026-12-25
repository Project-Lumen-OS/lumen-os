// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * Copyright (C) 2026 Z9X project.
 */
package org.lumen.tvinput;

import android.app.Activity;
import android.os.Bundle;

import org.lumen.system.ProjectorApp;

/**
 * The old address of the HDMI settings (org.lumen.tvinput/.SettingsActivity, kept for anything that still opens it):
 * the options live on the HDMI page of the projector menu (All settings, Input source, lumen-menu HdmiPage) since
 * 2026-11-24, so this only asks the projector app to show that page and closes. No screen of its own.
 */
public class SettingsActivity extends Activity {
    private static final String TAG = "LumenHdmiSettings";
    private static final String PAGE = "settings.hdmi";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Safe.run(TAG, "redirect", () -> ProjectorApp.show(this, PAGE));
        finish();
    }
}
