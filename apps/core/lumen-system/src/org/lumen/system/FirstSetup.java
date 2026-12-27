// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;

/**
 * Whether the first setup is over: nothing of Lumen OS may open an app or a page over it before that. The one answer for every app and
 * every projector; who ends the setup is {@link SetupWizard}. Any thread.
 */
public final class FirstSetup {
    private FirstSetup() {}

    /**
     * Lumen Setup writes both flags at its end, and so did Google's setup wizard. A flag that is missing or cannot be read says that the
     * setup is not over: a key that does nothing is a smaller harm than an app over the wizard.
     */
    public static boolean done(Context c) { return Boolean.TRUE.equals(read(c)); }

    /** {@link #done}, null when Android gives no answer: for whoever does something that must not happen after a setup that is over. */
    public static Boolean read(Context c) {
        try {
            ContentResolver cr = c.getContentResolver();
            return Settings.Secure.getInt(cr, Settings.Secure.USER_SETUP_COMPLETE, 0) == 1
                    && Settings.Secure.getInt(cr, Settings.Secure.TV_USER_SETUP_COMPLETE, 0) == 1;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
