// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemProperties;

@RunWith(RobolectricTestRunner.class)
public final class RebootTest {
    private static String requested(String value) {
        ShadowSystemProperties.override("sys.shutdown.requested", value);
        return Reboot.requested();
    }

    @Test public void mostBootLoadersTakeAnyReason() {
        assertThat(Reboot.reason("lumen-ota")).isEqualTo("lumen-ota");
        for (String asked : new String[] {"", "0", "0userrequested", "1", "1userrequested", "1shell,userrequested"}) assertThat(requested(asked)).isEqualTo(asked);
    }

    @Test public void aWordOfTheModelStandsInFrontAndIsNoPartOfTheReason() {
        ShadowSystemProperties.override(Reboot.WORD, "shell");
        assertThat(Reboot.reason("lumen-ota")).isEqualTo("shell,lumen-ota");
        assertThat(requested("1shell,userrequested")).isEqualTo("1userrequested");
        assertThat(requested("1" + Reboot.reason("lumen-ota"))).isEqualTo("1lumen-ota");
        for (String others : new String[] {"", "0", "0userrequested", "1", "1shell", "1recovery"}) assertThat(requested(others)).isEqualTo(others);
    }
}
