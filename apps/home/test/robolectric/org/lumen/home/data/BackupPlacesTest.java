// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.ContentResolver;
import android.content.ContextWrapper;
import android.provider.Settings;

import java.io.File;
import java.nio.file.Files;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.model.BackupFile;
import org.lumen.home.model.HomeLayout;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** The backup of the menus: saved means that the file is there and says it, restored that Android has taken every part. */
@RunWith(RobolectricTestRunner.class)
public final class BackupPlacesTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private BackupPlaces.Place drive;

    @Before public void aDrive() throws Exception {
        drive = new BackupPlaces.Place(Files.createTempDirectory("drive").toFile(), "USB", true);
        Settings.Secure.putString(app.getContentResolver(), HomeLayout.KEY, "mine");
    }

    private String layout() { return Settings.Secure.getString(app.getContentResolver(), HomeLayout.KEY); }

    @Test public void whatIsSavedComesBack() throws Exception {
        assertThat(BackupPlaces.save(app, drive)).isTrue();
        assertThat(BackupPlaces.reset(app)).isTrue();
        assertThat(layout()).isNull();
        BackupFile.Backup b = BackupFile.read(new String(Files.readAllBytes(drive.file().toPath()), "UTF-8"));
        assertThat(BackupPlaces.restore(app, b)).isTrue();
        assertThat(layout()).isEqualTo("mine");
    }

    /** The new file does not get its name. Android's own writer keeps quiet about that. */
    @Test public void aDriveThatDoesNotTakeTheFileIsNoBackup() throws Exception {
        assertThat(new File(drive.file(), "something").mkdirs()).isTrue();
        assertThat(BackupPlaces.save(app, drive)).isFalse();
    }

    /** A part that a backup has no room for would come back as the default. */
    @Test public void aPartThatDoesNotFitIsNoBackup() {
        Settings.Secure.putString(app.getContentResolver(), HomeLayout.KEY, "x".repeat(BackupFile.MAX_PART + 1));
        assertThat(BackupPlaces.save(app, drive)).isFalse();
        assertThat(drive.file().exists()).isFalse();
    }

    @Test public void whatAndroidDoesNotTakeIsNotRestored() {
        ContextWrapper refuses = new ContextWrapper(app) {
            @Override public ContentResolver getContentResolver() { throw new SecurityException("no settings now"); }
        };
        BackupFile.Backup b = BackupFile.read(BackupFile.write(Map.of(HomeLayout.KEY, "other"), "T0001", 1));
        assertThat(BackupPlaces.restore(refuses, b)).isFalse();
        assertThat(BackupPlaces.reset(refuses)).isFalse();
        assertThat(layout()).isEqualTo("mine");
    }
}
