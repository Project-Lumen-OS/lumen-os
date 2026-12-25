// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.provider.Settings;

/** Whether the first setup is over: nothing of Lumen OS may open an app or a page over it before that. Any thread. */
public final class FirstSetup {
    private FirstSetup() {}

    /** Lumen Setup writes both flags at its end, and so did Google's setup wizard. */
    public static boolean done(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.USER_SETUP_COMPLETE, 0) == 1
                && Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.TV_USER_SETUP_COMPLETE, 0) == 1;
    }
}
