// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The features of this projector from its device profile (devices/&lt;c&gt;/menu.json, in the app as
 * assets/lumen_menu/menu.json, the same file the shared menu reads): an action of a function not every stock has
 * (KeyTable ACTION_FEATURE, the 3D window) is offered only where the profile names that feature. No profile = none.
 * {@link #GAME_MENU} is no feature of the profile but there where its game menu is on.
 */
final class KeyFeatures {
    static final String PROFILE = "lumen_menu/menu.json", GAME_MENU = "game_menu";
    private static final Pattern GAME_MENU_ON = Pattern.compile("\"game_menu\"\\s*:\\s*\\{[^{}]*\"enabled\"\\s*:\\s*true");

    private KeyFeatures() {}

    static Set<String> of(Context c) {
        try (InputStream in = c.getAssets().open(PROFILE)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            String json = out.toString("UTF-8");
            Set<String> has = keys(json, "features");
            if (GAME_MENU_ON.matcher(json).find()) has.add(GAME_MENU);
            return has;
        } catch (Throwable t) {
            Log.i(KeyBinds.TAG, "no device profile: " + t);
            return new HashSet<>();
        }
    }

    /** The keys of the top level object {@code name} of a JSON text (strings and nesting skipped), empty if none. */
    static Set<String> keys(String json, String name) {
        Set<String> out = new HashSet<>();
        int depth = 0, objectAt = -1;
        String last = null;
        for (int i = 0; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (ch == '"') {
                int end = i + 1;
                while (end < json.length() && json.charAt(end) != '"') end += json.charAt(end) == '\\' ? 2 : 1;
                last = json.substring(i + 1, Math.min(end, json.length()));
                i = end;
            } else if (ch == ':') {
                if (objectAt >= 0 && depth == objectAt + 1 && last != null) out.add(last);
            } else if (ch == '{' || ch == '[') {
                if (ch == '{' && depth == 1 && name.equals(last) && objectAt < 0) objectAt = depth;
                depth++;
            } else if (ch == '}' || ch == ']') {
                depth--;
                if (depth == objectAt) return out;
            } else if (ch == ',') {
                last = null;
            }
        }
        return out;
    }
}
