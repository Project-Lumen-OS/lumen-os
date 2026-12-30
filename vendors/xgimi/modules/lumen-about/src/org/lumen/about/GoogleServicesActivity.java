// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * The address of the page Google services that Settings > About opens (AboutProvider names this class, so it is exported): the settings open only an activity of the app that gives them the
 * rows, and the page is one of the installer of the image ({@code GoogleActivity} in vendors/xgimi/apps/live-installer), which has the list and the download. No screen of its own.
 */
public final class GoogleServicesActivity extends Activity {
    static final String INSTALLER = "org.lumen.dsuinstall", ACTION = INSTALLER + ".action.GOOGLE";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            startActivity(new Intent(ACTION).setPackage(INSTALLER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Log.w("LumenAbout", "no page of the Google services: " + e.getMessage());
        }
        finish();
    }
}
