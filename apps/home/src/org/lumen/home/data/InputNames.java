// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import android.content.Context;
import android.media.tv.TvInputInfo.TvInputSettings;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.Prefs;

import java.util.HashMap;
import java.util.Map;

/**
 * The names that the user gave an input on the Lumen Home of before 18 November 2026 go into Android's own list of input names, once
 * (TvInputSettings, Settings.Secure tv_input_custom_labels). That list is the one place: the TV settings write it, the HDMI app reads it, and
 * Home, the menu and the Source key show what the HDMI app says. A name that Android has already is the newer one and stays.
 *
 * <p>Home's old list is the mark. Android answers with a new name at once and brings it to its disk up to two seconds later, so the list stays
 * until Android has had the names for {@link #SETTLE_MS} of one boot. A start or a boot that ends before that is made good by the next one, and
 * after that nothing is left to do.
 */
final class InputNames {
    /** Home's old list in its preferences: id\tname lines. */
    static final String OLD = "input_labels";
    /** When Android was given them: boot count and milliseconds of that boot. */
    static final String GIVEN = "input_labels_given";
    static final long SETTLE_MS = 10_000;

    private InputNames() {}

    /** Before the inputs are read. A lane of Home, never the main thread. */
    static void moveOnce(Context c, Prefs p) {
        if (!p.raw().contains(OLD)) return;
        try {
            Map<String, String> old = p.map(OLD);
            old.values().removeIf(name -> name.trim().isEmpty());        // Android cannot read a list with an empty name
            int boot = Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
            long now = SystemClock.elapsedRealtime();
            String[] given = p.str(GIVEN, "").split(":");
            if (old.isEmpty() || given.length == 2 && given[0].equals(Integer.toString(boot))) {
                // of this boot: what is missing in Android now the user has taken away there
                if (old.isEmpty() || now - Long.parseLong(given[1]) >= SETTLE_MS) forget(p);
                return;
            }
            Map<String, String> all = new HashMap<>(old);
            Map<String, String> newer = names(c);
            all.putAll(newer);
            if (!all.equals(newer)) write(c, all);
            if (!names(c).keySet().containsAll(old.keySet())) {
                Log.w(App.TAG, "input names: Android has not taken them, again at the next start");
                return;
            }
            p.raw().edit().putString(GIVEN, boot + ":" + now).commit();    // not kept: they are given once more, over nothing that is newer
            Log.i(App.TAG, "input names: " + old.size() + " of Home given to Android, which had " + newer.size());
        } catch (Throwable t) {
            Log.w(App.TAG, "input names: " + t + ", again at the next start");
        }
    }

    private static void forget(Prefs p) {
        if (!p.raw().edit().remove(OLD).remove(GIVEN).commit()) Log.w(App.TAG, "input names: the old list stays until the disk takes its end");
    }

    private static Map<String, String> names(Context c) { return TvInputSettings.getCustomLabels(c, UserHandle.myUserId()); }

    /** Android stores the list and then tells the inputs one by one: what counts is what it has afterwards. */
    private static void write(Context c, Map<String, String> all) {
        try {
            TvInputSettings.putCustomLabels(c, all, UserHandle.myUserId());
        } catch (RuntimeException e) {
            Log.w(App.TAG, "input names, telling the inputs: " + e);
        }
    }
}
