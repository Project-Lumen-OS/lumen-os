// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.host.ModuleStep;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** What has to start before what in the app of a gmpf family. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class GmpfStartTest {
    private final List<String> order = new ArrayList<>();

    private void before(String first, String then, String why) {
        assertWithMessage(first).that(order).contains(first);
        assertWithMessage(then).that(order).contains(then);
        assertWithMessage(first + " before " + then + ": " + why).that(order.indexOf(first)).isLessThan(order.indexOf(then));
    }

    @Test public void whatOthersNeedComesFirst() {
        for (ModuleStep s : Family.modules().steps(null)) order.add(s.name);
        for (String path : new String[] {"Z9xAudioFixer", "AudioPathReporter"}) before(path, "SoundOutput", "the output is chosen on the path");
        before("equalizer", "AiSoundEngine", "the AI sound is written over it");
        for (String hears : new String[] {"EarcLink", "SignalPanel", "HdmiRelink", "HdmiAudio", "VideoFormat", "ProjectorMenu.installInputs"}) {
            before("GmpfTvEvents", hears, "the vendor gets its callback at the first connection");
        }
        before("OverlayHost", "AkOverlay", "its windows");
        before("PowerPolicy", "HDMI-CEC", "the standby that CEC ends");
        for (String offered : new String[] {"FamilyColorSpace", "HdmiCoreCaps"}) before(offered, "LumenCore.start", "a module asks for it at once");
        if (order.contains("RuntimeStereoHal")) before("RuntimeStereoHal", "LumenCore.start", "a module asks for it at once");
        if (order.contains("game type once")) before("game type once", "GameProfile", "the console profile runs it");
        assertWithMessage("no part twice").that(order).containsNoDuplicates();
    }
}
