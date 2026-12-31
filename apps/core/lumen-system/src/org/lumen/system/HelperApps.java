// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import java.util.Set;

/**
 * Lumen's own system helpers and the service apps with a launcher entry that are no app to open, such as Google's Android TV Remote Service
 * of the Google editions (the service keeps working without its tile). The projector app's launcher entry only opens the projector menu that
 * the remote's menu key opens, so both projector packages are among them. Lumen Home hides them until the user shows one again (Customize,
 * Hidden apps), and the quick menu does not offer them.
 */
public final class HelperApps {
    public static final Set<String> PACKAGES = Set.of(
            "org.lumen.home", "com.android.tv.settings", "org.lumen.tvinput", "org.lumen.setup", "org.lumen.updater",
            "org.lumen.projector", "org.lumen.x50.projector",
            "com.android.tv.frameworkpackagestubs", "org.lineageos.setupwizard",
            // Google editions: setup, voice, remote and helper services, never a user app
            "com.google.android.tungsten.setupwraith", "com.google.android.katniss",
            "com.google.android.tv.remote.service", "com.google.android.gms", "com.google.android.gsf",
            "com.google.android.backdrop", "com.google.android.tvrecommendations", "com.google.android.apps.mediashell",
            "com.google.android.tts", "com.google.android.marvin.talkback", "com.google.android.ext.shared",
            "com.mtg.atvoverlay");

    private HelperApps() {}
}
