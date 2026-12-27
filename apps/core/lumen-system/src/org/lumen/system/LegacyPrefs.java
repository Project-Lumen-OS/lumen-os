// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The SharedPreferences files an app saved under a name of an image before the round 2 rename (platform/image/lumen_legacy_names.tsv)
 * move to their names by function, once: {@link #migrate} is the first call of the app's
 * Application.onCreate, before any getSharedPreferences, so no SharedPreferencesImpl holds a file while it moves.
 *
 * <p>The names come from the one table of old names the image carries, {@link #TABLE}: rows
 * {@code prefs OLD NEW migrate}. A file under the old name is always the
 * newest one (only an app of an image before the rename writes it: the first update, or a rollback to such an image
 * and an update again), so it replaces a file under the new name. Its backup ({@code OLD.xml.bak}, which
 * SharedPreferencesImpl restores over the file at load) is the file when it is there. Both storages: the credential
 * protected one and the device protected one (some keep the geometry there). An image without the
 * table (none exists: Store apps never reach an image older than the round, catalog min_lumen) moves nothing.
 */
public final class LegacyPrefs {
    /** The table on the image (platform/image/lumen_legacy_names.tsv). */
    public static final String TABLE = "/system/etc/lumen/legacy_names.tsv";

    private LegacyPrefs() { }

    /** Moves every old preferences file of this app to its new name, in both storages; never throws. */
    public static void migrate(Context c) {
        try {
            List<String[]> rows = rows(new File(TABLE));
            if (rows.isEmpty()) return;
            move(c.getDataDir(), rows);
            move(c.createDeviceProtectedStorageContext().getDataDir(), rows);
        } catch (RuntimeException e) {
            android.util.Log.w("LegacyPrefs", "move failed: " + e);
        }
    }

    /** The prefs rows of TABLE with the way migrate: {OLD, NEW} each; none when the file is missing. */
    static List<String[]> rows(File table) {
        List<String[]> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader(table))) {
            for (String l; (l = r.readLine()) != null; ) {
                String[] f = l.split("\t");
                if (f.length >= 4 && f[0].equals("prefs") && f[3].equals("migrate") && ok(f[1]) && ok(f[2])) {
                    out.add(new String[]{f[1], f[2]});
                }
            }
        } catch (IOException e) {
            return out;
        }
        return out;
    }

    /** A file name of one word: no path, nothing hidden. */
    private static boolean ok(String n) {
        return n.matches("[A-Za-z0-9_]+");
    }

    /** Moves each OLD.xml of DATA/shared_prefs to NEW.xml; the number of files moved. */
    static int move(File data, List<String[]> rows) {
        if (data == null) return 0;
        File dir = new File(data, "shared_prefs");
        int n = 0;
        for (String[] r : rows) {
            File old = new File(dir, r[0] + ".xml");
            File oldBak = new File(dir, r[0] + ".xml.bak");
            File now = new File(dir, r[1] + ".xml");
            File nowBak = new File(dir, r[1] + ".xml.bak");
            if (oldBak.exists()) {
                old.delete();
                if (!oldBak.renameTo(old)) continue;
            }
            if (!old.exists()) continue;
            if (!nowBak.delete() && nowBak.exists()) continue;     // Android would read that one over the file that moves: again at the next start
            if (old.renameTo(now)) n++;                             // in place of an older one, in one step
        }
        return n;
    }
}
