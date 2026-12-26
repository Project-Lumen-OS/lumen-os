// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.Model;
import org.lumen.projector.panel.MenuOnScreen;
import org.robolectric.annotation.Config;

/** The eye protection of the Play 6 ({@link Eyes}). */
@Config(shadows = FakeHwBlob.class)
public final class Play6EyeTest extends Play6Session implements Eyes.World {
    private Eyes eyes;

    @Before public void nobodyThereYet() throws Exception {
        MenuOnScreen.install(app, Model.of("g0058").json);
        run(1_000);
        eyes = new Eyes(app, this);
    }

    @Override public void event(int type, String value) { FakeHwBinder.event(type, value); }

    @Override public void pass(long ms) { run(ms); }

    @Override public void die() {
        Vendor.up = false;
        Vendor.die(true);
    }

    @Override public List<String> sent() { return order(); }

    @Override public String calls() { return "1(14|15|47|48|51|52)\\(.*"; }

    @Override public String light() { return "148(1)"; }

    @Override public String off() { return "152(0)"; }

    @Override public String isOn() { return "151"; }

    @Test public void somebodyIsCoveredUntilEverybodyHasGone() { eyes.somebodyIsCoveredUntilEverybodyHasGone(); }

    @Test public void thePictureThatTheUserTookBackStaysUntilSomebodyElseComes() { eyes.thePictureThatTheUserTookBackStaysUntilSomebodyElseComes(); }

    @Test public void theHeldGearTurnsTheProtectionOff() { eyes.theHeldGearTurnsTheProtectionOff(); }

    @Test public void theReaderIsEnoughWithoutTheEvent() { eyes.theReaderIsEnoughWithoutTheEvent(); }

    @Test public void nobodyIsLeftAloneWithADeadReader() { eyes.nobodyIsLeftAloneWithADeadReader(); }

    @Test public void whoeverIsThereWhenThePictureComesBackIsCovered() { eyes.whoeverIsThereWhenThePictureComesBackIsCovered(); }

    @Test public void theVendorThatTurnsItsLightDownIsAskedForIt() { eyes.theVendorThatTurnsItsLightDownIsAskedForIt(); }

    @Test public void theCameraOfTheVendorCanSeeWhoIsThere() { eyes.theCameraOfTheVendorCanSeeWhoIsThere(); }

    @Test public void anImageThatRefusesTheVendorHasNoSwitch() { eyes.anImageThatRefusesTheVendorHasNoSwitch(); }
}
