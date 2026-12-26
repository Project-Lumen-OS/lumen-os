// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.system.OldImage;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The other projectors move the settings of an image from before the names of today. The app of the Play 6 never did, so its old files are older than its settings. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = OldImage.class)
public final class Play6UpdateTest {
    @Test public void anOldFileDoesNotTakeThePlaceOfTheSettings() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("z9x_panel", Context.MODE_PRIVATE).edit().putInt("volume", 1).commit();
        app.getSharedPreferences("lumen_panel", Context.MODE_PRIVATE).edit().putInt("volume", 2).commit();
        OldImage.replaced();
        Family.modules().oldPreferences(app);
        assertThat(app.getSharedPreferences("lumen_panel", Context.MODE_PRIVATE).getInt("volume", 0)).isEqualTo(2);
    }
}
