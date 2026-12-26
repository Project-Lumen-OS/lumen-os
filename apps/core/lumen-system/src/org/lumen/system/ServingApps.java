// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

import java.util.Set;
import java.util.TreeSet;

/**
 * The apps that serve Android and other apps by a setting of the user: the keyboards, the accessibility services, the listeners of the notifications, the
 * screensaver, the speech services and the assistant. Android counts them as background apps, and nothing that makes room may close them.
 */
public final class ServingApps {
    /** Settings.Secure keys with components (pkg/.Cls) in a list, by ':' or ','. */
    private static final String[] KEYS = {Settings.Secure.DEFAULT_INPUT_METHOD, Settings.Secure.ENABLED_INPUT_METHODS, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "enabled_notification_listeners", "screensaver_components", "voice_recognition_service", "voice_interaction_service", "assistant"};

    private ServingApps() {}

    /** Their packages now. */
    public static Set<String> packages(Context c) {
        Set<String> out = new TreeSet<>();
        for (String key : KEYS) {
            try {
                add(out, Settings.Secure.getString(c.getContentResolver(), key));
            } catch (RuntimeException e) {
                Log.w("LumenSystem", key + ": " + e);
            }
        }
        return out;
    }

    /** An input method stands with its languages behind it ("pkg/.Cls;123;456"), a package can stand alone. */
    private static void add(Set<String> out, String list) {
        if (list == null) return;
        for (String part : list.split("[:,]")) {
            int slash = part.indexOf('/');
            String pkg = (slash > 0 ? part.substring(0, slash) : part).trim();
            if (!pkg.isEmpty()) out.add(pkg);
        }
    }
}
