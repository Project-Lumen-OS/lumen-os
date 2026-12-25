// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.nio.file.Files;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The styles of the game picture out of a database with the two tables of the vendor; the numbers are made up. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class StyleTableTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private File vendor, copy;

    @Before public void files() {
        vendor = new File(folder.getRoot(), "xgimipq.db");
        copy = new File(folder.getRoot(), "copy.db");
    }

    /** {@code more} is run on it before it is closed. */
    private void database(String... more) {
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(vendor, null)) {
            db.execSQL("CREATE TABLE tbl_GamePicMode_Setting (u8inputSrc INTEGER, u8gamepicMode INTEGER, u8brightness INTEGER, u8contrast INTEGER, u8saturation INTEGER,"
                    + " u8sharpness INTEGER, u8nr INTEGER, u8colortemp INTEGER, PRIMARY KEY (u8inputSrc, u8gamepicMode))");
            db.execSQL("CREATE TABLE tbl_ClorTemp_Setting (u8inputSrc INTEGER, u8dlpLumensMode INTEGER, u8colorTempMode INTEGER, u32redGain INTEGER, u32greedGain INTEGER,"
                    + " u32blueGain INTEGER, u32redOffset INTEGER, u32greenOffset INTEGER, u32blueOffset INTEGER, PRIMARY KEY (u8inputSrc, u8dlpLumensMode, u8colorTempMode))");
            for (int port = 0; port <= 3; port++) for (int style = 0; style < 5; style++) {
                db.execSQL("INSERT INTO tbl_GamePicMode_Setting VALUES (" + port + "," + style + "," + (10 + port) + "," + (20 + style) + ",30,40,0," + style % 3 + ")");
            }
            for (int port = 0; port <= 3; port++) for (int light = 0; light < 5; light++) for (int temp = 0; temp < 3; temp++) {
                db.execSQL("INSERT INTO tbl_ClorTemp_Setting VALUES (" + port + "," + light + "," + temp + "," + (50 + temp) + ",61,62,63,64,65)");
            }
            for (String sql : more) db.execSQL(sql);
        }
    }

    private int[] values(int style, int port) { return StyleTable.read(vendor, copy).values(style, port); }

    @Test public void aStyleHasTheSlidersAndTheWhiteOfItsColourTemperature() throws Exception {
        database();
        byte[] before = Files.readAllBytes(vendor.toPath());
        assertThat(values(0, 1)).isEqualTo(new int[] {11, 20, 30, 40, 50, 61, 62, 63, 64, 65});
        assertThat(values(4, 3)).isEqualTo(new int[] {13, 24, 30, 40, 51, 61, 62, 63, 64, 65});
        assertWithMessage("the file of the vendor").that(Files.readAllBytes(vendor.toPath())).isEqualTo(before);
        assertThat(folder.getRoot().list()).asList().containsExactly("xgimipq.db");
    }

    @Test public void whatIsNotThereIsNotKnown() {
        database("DELETE FROM tbl_GamePicMode_Setting WHERE u8gamepicMode = 2");
        assertThat(values(2, 1)).isNull();
        assertThat(values(5, 1)).isNull();
        assertThat(values(-1, 1)).isNull();
        assertThat(values(0, 0)).isNull();
        assertThat(values(0, 4)).isNull();
    }

    /** Nobody has seen a file whose light modes differ. In one that does, the white balance would be a guess. */
    @Test public void aWhiteThatDependsOnTheLightIsNotKnown() {
        database("UPDATE tbl_ClorTemp_Setting SET u32redGain = 9 WHERE u8dlpLumensMode = 4 AND u8colorTempMode = 1");
        assertThat(values(1, 2)).isEqualTo(new int[] {12, 21, 30, 40, -1, -1, -1, -1, -1, -1});
        assertThat(values(0, 2)[4]).isEqualTo(50);
    }

    @Test public void withoutAReadableFileNothingIsKnown() throws Exception {
        assertThat(values(0, 1)).isNull();
        Files.write(vendor.toPath(), new byte[] {1, 2, 3});
        assertThat(values(0, 1)).isNull();
        assertThat(StyleTable.of(RuntimeEnvironment.getApplication(), "../G0111").values(0, 1)).isNull();
        assertThat(StyleTable.of(RuntimeEnvironment.getApplication(), null).values(0, 1)).isNull();
        assertThat(copy.exists()).isFalse();
    }
}
