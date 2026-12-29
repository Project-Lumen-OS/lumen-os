// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Environment;
import android.os.Process;
import android.os.storage.StorageManager;

import java.io.File;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowStorageManager;
import org.robolectric.shadows.StorageVolumeBuilder;

@RunWith(RobolectricTestRunner.class)
public final class RemovableVolumesTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final ShadowStorageManager drives = shadowOf(app.getSystemService(StorageManager.class));

    private File drive(String name, String state, boolean removable) {
        File root = new File(app.getCacheDir(), name);
        drives.addStorageVolume(new StorageVolumeBuilder(name, root, name, Process.myUserHandle(), state).setIsRemovable(removable).build());
        return root;
    }

    @Test public void onlyWhatCanBePulledOutAndReadNow() {
        drives.resetStorageVolumeList();
        assertThat(RemovableVolumes.roots(app)).isEmpty();
        drive("inside", Environment.MEDIA_MOUNTED, false);
        drive("checked", Environment.MEDIA_CHECKING, true);
        drive("pulled", Environment.MEDIA_BAD_REMOVAL, true);
        assertThat(RemovableVolumes.roots(app)).isEmpty();
        File stick = drive("stick", Environment.MEDIA_MOUNTED, true), card = drive("card", Environment.MEDIA_MOUNTED, true);
        assertThat(RemovableVolumes.roots(app)).containsExactly(stick, card);
    }
}
