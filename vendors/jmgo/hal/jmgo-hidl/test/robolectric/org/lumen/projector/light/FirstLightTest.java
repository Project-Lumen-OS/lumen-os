// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.Disk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The light of the first look belongs to its boot. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class FirstLightTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test public void aRestartOfTheAppFindsItAndTheNextBootDoesNot() {
        assertThat(new FirstLight(app, "boot 1").first()).isNull();
        new FirstLight(app, "boot 1").keep("R400G350B380C0");
        assertThat(new FirstLight(app, "boot 1").first()).isEqualTo("R400G350B380C0");
        assertThat(new FirstLight(app, "boot 2").first()).isNull();
    }

    @Test public void aBootWithoutANameKeepsNothing() {
        assertThat(new FirstLight(app, "").keep("R400G350B380C0")).isTrue();
        assertThat(new FirstLight(app, "").first()).isNull();
    }

    @Test public void itSaysWhetherTheDiskHasIt() {
        Disk disk = new Disk(app);
        disk.full(true);
        assertThat(new FirstLight(disk, "boot 1").keep("R400G350B380C0")).isFalse();
        assertThat(new FirstLight(disk, "boot 1").first()).isNull();
        disk.full(false);
        assertThat(new FirstLight(disk, "boot 1").keep("R400G350B380C0")).isTrue();
        disk.powerCut();
        assertThat(new FirstLight(disk, "boot 1").first()).isEqualTo("R400G350B380C0");
    }
}
