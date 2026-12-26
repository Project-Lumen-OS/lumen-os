// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.Model;
import org.lumen.projector.panel.MenuOnScreen;

/** {@link Eyes} on the models of a gmpf family. */
public abstract class EyeEvenings extends MenuSession implements Eyes.World {
    private final String model;
    private Eyes eyes;

    EyeEvenings(GmpfFamily family, String model) {
        super(family);
        this.model = model;
    }

    @Before public final void nobodyThereYet() throws Exception {
        MenuOnScreen.install(app, Model.of(model).json);
        start(model);
        eyes = new Eyes(app, this);
    }

    @Override public final void event(int type, String value) { report(type, value); }

    @Override public final void pass(long ms) { run(ms); }

    @Override public final void die() { family.die(); }

    @Override public final List<String> sent() { return order(); }

    @Test public final void somebodyIsCoveredUntilEverybodyHasGone() { eyes.somebodyIsCoveredUntilEverybodyHasGone(); }

    @Test public final void thePictureThatTheUserTookBackStaysUntilSomebodyElseComes() { eyes.thePictureThatTheUserTookBackStaysUntilSomebodyElseComes(); }

    @Test public final void theHeldGearTurnsTheProtectionOff() { eyes.theHeldGearTurnsTheProtectionOff(); }

    @Test public final void theReaderIsEnoughWithoutTheEvent() { eyes.theReaderIsEnoughWithoutTheEvent(); }

    @Test public final void nobodyIsLeftAloneWithADeadReader() { eyes.nobodyIsLeftAloneWithADeadReader(); }

    @Test public final void whoeverIsThereWhenThePictureComesBackIsCovered() { eyes.whoeverIsThereWhenThePictureComesBackIsCovered(); }

    @Test public final void theVendorThatTurnsItsLightDownIsAskedForIt() { eyes.theVendorThatTurnsItsLightDownIsAskedForIt(); }

    @Test public final void theCameraOfTheVendorCanSeeWhoIsThere() { eyes.theCameraOfTheVendorCanSeeWhoIsThere(); }

    @Test public final void anImageThatRefusesTheVendorHasNoSwitch() { eyes.anImageThatRefusesTheVendorHasNoSwitch(); }
}
