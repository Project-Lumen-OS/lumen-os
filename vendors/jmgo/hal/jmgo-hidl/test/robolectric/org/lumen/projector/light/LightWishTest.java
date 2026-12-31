// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The level of the user belongs to the boots after the one in which he chose it, once each. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class LightWishTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test public void eachBootGetsItOnce() {
        assertThat(new LightWish(app, "boot 1").due()).isEqualTo(0);
        new LightWish(app, "boot 1").chosen(8);
        assertThat(new LightWish(app, "boot 1").due()).isEqualTo(0);
        LightWish next = new LightWish(app, "boot 2");
        assertThat(next.due()).isEqualTo(8);
        next.done();
        assertThat(new LightWish(app, "boot 2").due()).isEqualTo(0);
        assertThat(new LightWish(app, "boot 3").due()).isEqualTo(8);
    }

    @Test public void aBootWithoutANameGetsNone() {
        new LightWish(app, "boot 1").chosen(8);
        assertThat(new LightWish(app, "").due()).isEqualTo(0);
    }
}
