// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.provider.Settings;
import android.util.Log;

/**
 * What the setting of the home screen ({@link HomeApp#SETTING}) said at one moment. "Nobody has chosen" and "it could not be read" are two
 * answers: whoever took the second for the first would write over the choice of the user, or take it away when he puts back what was there.
 */
public final class HomeChoice {
    /** The word of the setting, null when there is none, and when it could not be read. */
    public final String word;
    /** Android has answered. Without it nothing is known, and the setting is left as it is. */
    public final boolean read;

    private HomeChoice(String word, boolean read) {
        this.word = word;
        this.read = read;
    }

    /** Any thread. */
    public static HomeChoice read(Context c) {
        try {
            ContentResolver cr = c.getContentResolver();
            String word = Settings.Secure.getString(cr, HomeApp.SETTING);
            if (word != null) return new HomeChoice(word, true);
            // null is also what Settings gives when its provider does not answer. A query tells the two apart: no cursor, or one without a value
            try (Cursor q = cr.query(Settings.Secure.getUriFor(HomeApp.SETTING), new String[] {Settings.NameValueTable.VALUE}, null, null, null)) {
                if (q != null) return new HomeChoice(q.moveToFirst() ? q.getString(0) : null, true);
            }
        } catch (RuntimeException e) {
            Log.w("LumenLauncher", "the choice of the home screen: " + e);
        }
        return new HomeChoice(null, false);
    }

    /** The home screen that the user chose. Null when nobody has, when the word names none, and when it could not be read. */
    public HomeApp app() { return HomeApp.of(word); }

    /** Android says that there is no choice, or none that this version knows. */
    public boolean nobody() { return read && app() == null; }

    /** Writes back what was there, also a word that this version does not know. What was not read is not written. */
    public void putBack(Context c) {
        if (read) Settings.Secure.putString(c.getContentResolver(), HomeApp.SETTING, word);
    }
}
