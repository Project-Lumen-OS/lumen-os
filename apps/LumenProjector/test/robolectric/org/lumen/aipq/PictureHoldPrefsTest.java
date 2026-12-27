// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.Disk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** A dynamic black that the disk does not know of was not taken off, and nobody may switch it on later for that. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class PictureHoldPrefsTest {
    private static final String KEY = "dble_3d.0";
    private final Disk disk = new Disk(RuntimeEnvironment.getApplication());
    private final PictureHoldPrefs store = new PictureHoldPrefs(disk);

    @Test public void aValueThatIsRefusedIsNotOwed() {
        disk.full(true);
        assertThat(store.put(KEY, 1)).isFalse();
        assertThat(store.get(KEY, -1)).isEqualTo(-1);
        disk.full(false);
        assertThat(store.put(KEY, 1)).isTrue();
        disk.full(true);
        assertThat(store.put(KEY, 2)).isFalse();
        assertThat(store.get(KEY, -1)).isEqualTo(1);
        assertThat(store.put(KEY, PictureHold.NONE)).isFalse();
        assertThat(store.get(KEY, -1)).isEqualTo(PictureHold.NONE);
    }
}
