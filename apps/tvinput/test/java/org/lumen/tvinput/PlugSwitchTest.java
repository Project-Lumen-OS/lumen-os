// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** PlugSwitch against the stock XRMService onSignalIn: no automatic switch while the HDMI player is in front. */
public final class PlugSwitchTest {
    @Test
    void noSwitchOverAPicture() {
        String h1 = "org.lumen.tvinput/.HdmiInputService/HW1";
        String h2 = "org.lumen.tvinput/.HdmiInputService/HW2";
        assertWithMessage("home screen: the plug switches").that(PlugSwitch.skipReason(h2, null)).isNull();
        assertWithMessage("HDMI 1 on screen: the plug of HDMI 2 does not switch").that(PlugSwitch.skipReason(h2, h1)).isNotNull();
        assertWithMessage("the reason names the input on screen").that(String.valueOf(PlugSwitch.skipReason(h2, h1)).contains(h1)).isTrue();
        assertWithMessage("the same input: no re-open").that(String.valueOf(PlugSwitch.skipReason(h1, h1)).startsWith("already showing")).isTrue();
        assertWithMessage("HDMI 2 on screen: the plug of HDMI 1 does not switch").that(PlugSwitch.skipReason(h1, h2)).isNotNull();
    }
}
