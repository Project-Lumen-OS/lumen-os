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

/** What has to start before what in the app of the MT9681 family. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class Mt9681StartTest {
    private final List<String> order = new ArrayList<>();

    private void before(String first, String then, String why) {
        assertWithMessage(first).that(order).contains(first);
        assertWithMessage(then).that(order).contains(then);
        assertWithMessage(first + " before " + then + ": " + why).that(order.indexOf(first)).isLessThan(order.indexOf(then));
    }

    @Test public void whatOthersNeedComesFirst() {
        for (ModuleStep s : Family.modules().steps(null)) order.add(s.name);
        before("GeometryOwed", "settle geometry", "it knows what a dead process left open");
        before("PictureHolds", "TvEvents", "an event sends the held values again");
        before("IrisLooks", "TvEvents", "the first connect of the vendor compares the iris with the picture on screen");
        before("PictureHolds", "Mt9681Core", "what a module left of the user's DBLE is in that store, and comes back at the start");
        before("Mt9681Core", "LumenCore.start", "Core gives the light to the modules that it binds");
        before("HdmiCoreCaps", "LumenCore.start", "a module asks for them at once");
        before("FanFamily", "LumenCore.start", "a module asks for the fans at once");
        before("GlassesFamily", "LumenCore.start", "a module asks for the glasses at once");
        before("GlassesFamily", "VendorHalt", "the chip falls silent before the vendor switches the USB hub off, where it is");
        before("Mt9681AudioPath", "SoundOutput", "the output is chosen on the path");
        before("CecVendorWake", "SleepSource", "a sleep asks the wake flag");
        before("Mt9681InputWindow", "GameMenu", "the game menu asks which input is shown");
        before("Mt9681LampOff", "PowerActions", "the power key gives the light of this boot back");
        for (String s : new String[] {"FocusEvents", "Mt9681AudioPath", "Mt9681Peq", "HdmiRelink", "Mt9681InputWindow", "Mt9681Parts", "EarcLink"}) {
            before(s, "TvEvents", "it hears of every connect of the vendor, which begins there");
        }
        assertWithMessage("no part twice").that(order).containsNoDuplicates();
    }
}
