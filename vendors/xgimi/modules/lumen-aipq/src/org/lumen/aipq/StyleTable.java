// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import java.io.File;
import java.nio.file.Files;

/**
 * The styles of the game picture in the unit's own picture database, /mnt/vendor/xgimiconfig/MODEL/pq/xgimipq.db, which the vendor reads for
 * setGamePictureMode: tbl_GamePicMode_Setting has the sliders and the colour temperature of a style, tbl_ClorTemp_Setting the white balance of that
 * colour temperature, both on the scale of the menu. Read once per process, as the stock lists beside it are; the
 * vendor's file is only copied, never opened as a database.
 */
public final class StyleTable {
    private static final String TAG = "LumenAiPq", CONFIG = "/mnt/vendor/xgimiconfig/";
    private static final int PORTS = 3, STYLES = 5, SLIDERS = 4, VALUES = 10;
    /** A value that the table does not tell. */
    private static final int UNKNOWN = -1;

    private static String sModel;
    private static StyleTable sTable;

    /** By the HDMI port, then by the style; null for a row that is not there. */
    private final int[][][] rows = new int[PORTS + 1][STYLES][];

    private StyleTable() {}

    /** The table of the unit {@code model}; without a readable one every answer is null. */
    public static synchronized StyleTable of(Context c, String model) {
        if (sTable == null || !String.valueOf(model).equals(sModel)) {
            sModel = String.valueOf(model);
            sTable = sModel.matches("[A-Z][0-9]{4}") ? read(new File(CONFIG + sModel + "/pq/xgimipq.db"), new File(c.getCacheDir(), "styles.db")) : new StyleTable();
        }
        return sTable;
    }

    /** {@code copy} is a file of the app that is gone after it. */
    static StyleTable read(File vendor, File copy) {
        StyleTable t = new StyleTable();
        try {
            Files.write(copy.toPath(), Files.readAllBytes(vendor.toPath()));
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(copy.getPath(), null, SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
                for (int port = 1; port <= PORTS; port++) for (int style = 0; style < STYLES; style++) t.rows[port][style] = row(db, port, style);
            }
        } catch (Exception e) {
            Log.w(TAG, "the styles of the game picture are not known: " + e);
            return new StyleTable();
        } finally {
            copy.delete();
        }
        return t;
    }

    private static int[] row(SQLiteDatabase db, int port, int style) {
        int[] s = only(db, "SELECT DISTINCT u8brightness, u8contrast, u8saturation, u8sharpness, u8colortemp FROM tbl_GamePicMode_Setting"
                + " WHERE u8inputSrc = ? AND u8gamepicMode = ?", port, style);
        if (s == null) return null;
        // one row for each light mode, the same in every file seen: another one would leave the white balance unknown
        int[] w = only(db, "SELECT DISTINCT u32redGain, u32greedGain, u32blueGain, u32redOffset, u32greenOffset, u32blueOffset FROM tbl_ClorTemp_Setting"
                + " WHERE u8inputSrc = ? AND u8colorTempMode = ?", port, s[SLIDERS]);
        int[] out = new int[VALUES];
        for (int i = 0; i < VALUES; i++) out[i] = i < SLIDERS ? s[i] : w == null ? UNKNOWN : w[i - SLIDERS];
        return out;
    }

    /** The one row of an answer, null for none or several. */
    private static int[] only(SQLiteDatabase db, String sql, int a, int b) {
        try (Cursor c = db.rawQuery(sql, new String[] {String.valueOf(a), String.valueOf(b)})) {
            if (c.getCount() != 1 || !c.moveToFirst()) return null;
            int[] out = new int[c.getColumnCount()];
            for (int i = 0; i < out.length; i++) out[i] = c.getInt(i);
            return out;
        }
    }

    /**
     * Brightness, contrast, saturation, sharpness, the gains of red, green and blue and the offsets that {@code style} has on HDMI {@code port},
     * -1 for one that the table does not tell; null: not known.
     */
    public int[] values(int style, int port) {
        int[] row = port < 1 || port > PORTS || style < 0 || style >= STYLES ? null : rows[port][style];
        return row == null ? null : row.clone();
    }
}
