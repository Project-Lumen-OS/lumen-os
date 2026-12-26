// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import android.content.Context;

/** The scene of the living sky as an older Home let the user choose it (SharedPreferences "sky" of org.lumen.home), "auto" by default. */
public final class SkySettings {
    private SkySettings() {}

    public static final String FILE = "sky";
    private static final String K_SCENE = "scene";

    /** {@link SkyView#AUTO} or one of {@link SkyLook#IDS}. */
    static String scene(Context c) {
        String s = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(K_SCENE, SkyView.AUTO);
        return SkyLook.sceneIndex(s) >= 0 ? s : SkyView.AUTO;
    }
}
