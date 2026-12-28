// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The saved screen after an update of the system, whose files all have the time of the old ones. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class SnapshotFileTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private File apk(String name, String table, String code) throws IOException {
        File f = folder.newFile(name);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f))) {
            for (String[] one : new String[][] {{"classes.dex", code}, {"resources.arsc", table}}) {
                zip.putNextEntry(new ZipEntry(one[0]));
                zip.write(one[1].getBytes());
                zip.closeEntry();
            }
        }
        assertThat(f.setLastModified(1_230_768_000_000L)).isTrue();
        return f;
    }

    @Test public void anotherTableOfResourcesIsAnotherStamp() throws IOException {
        long old = SnapshotFile.stamp(apk("a.apk", "drawable 7f03", "x"));
        assertThat(SnapshotFile.stamp(apk("b.apk", "drawable 7f02", "x"))).isNotEqualTo(old);
        assertThat(SnapshotFile.stamp(apk("c.apk", "drawable 7f03", "y"))).isEqualTo(old);
    }

    @Test public void aFileThatIsNoAppHasAStampToo() throws IOException {
        File f = folder.newFile("none.apk");
        Files.write(f.toPath(), new byte[7]);
        assertThat(SnapshotFile.stamp(f)).isEqualTo(7);
        assertThat(SnapshotFile.stamp(new File(folder.getRoot(), "missing.apk"))).isEqualTo(0);
    }

    @Test public void aCrashTakesTheSavedScreenAway() throws Exception {
        Context c = RuntimeEnvironment.getApplication().createDeviceProtectedStorageContext();
        new SnapshotFile(c).write(new HomeData());
        File saved = new File(c.getFilesDir(), "home_snapshot.bin");
        assertThat(saved.exists()).isTrue();
        SnapshotFile.drop(c);
        assertThat(saved.exists()).isFalse();
        SnapshotFile.drop(c);
    }
}
