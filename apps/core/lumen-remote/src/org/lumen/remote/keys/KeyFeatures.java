// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.util.Log;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * The features of this projector from its device profile (devices/&lt;c&gt;/menu.json, in the app as
 * assets/lumen_menu/menu.json, the same file the shared menu reads): an action of a function not every stock has
 * (KeyTable ACTION_FEATURE, the 3D window) is offered only where the profile names that feature. No profile = none.
 * {@link #GAME_MENU} is no feature of the profile but there where its game menu is on.
 */
final class KeyFeatures {
    static final String PROFILE = "lumen_menu/menu.json", GAME_MENU = "game_menu";

    private KeyFeatures() {}

    static Set<String> of(Context c) {
        try (Reader in = new InputStreamReader(c.getAssets().open(PROFILE), StandardCharsets.UTF_8)) {
            JsonObject profile = JsonParser.parseReader(in).getAsJsonObject();
            Set<String> has = new HashSet<>(profile.getAsJsonObject("features").keySet());
            JsonObject game = profile.getAsJsonObject(GAME_MENU);
            if (game != null && game.get("enabled").getAsBoolean()) has.add(GAME_MENU);
            return has;
        } catch (Throwable t) {
            Log.i(KeyBinds.TAG, "no device profile: " + t);
            return new HashSet<>();
        }
    }
}
