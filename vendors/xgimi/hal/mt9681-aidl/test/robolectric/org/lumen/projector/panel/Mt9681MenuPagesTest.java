// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.projector.ui.Page;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The MT9681 family adds one page to the menu, HDMI-CEC; every other page is the menu's own. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class Mt9681MenuPagesTest {
    @Test
    public void hdmiCecIsTheOnlyPageOfTheFamily() {
        NamedResources.use(R.class);
        Mt9681MenuPages pages = new Mt9681MenuPages(RuntimeEnvironment.getApplication());
        Page cec = pages.page(FeatureId.SETTINGS_CEC, null);
        assertThat(cec.rows()).isNotEmpty();
        assertThat(pages.page(FeatureId.SETTINGS_CEC, null)).isSameInstanceAs(cec);
        for (FeatureId f : FeatureId.values()) if (f != FeatureId.SETTINGS_CEC) assertThat(pages.page(f, null)).isNull();
    }
}
