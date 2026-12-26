// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.SetterGuard.of;
import static org.lumen.projector.SetterGuard.to;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/** What IGmpf of a Play 6 gets from the setters that take a number: every one of the stock, and no other. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class Play6GuardTest {
    private Play6Gmpf g;
    private SetterGuard guard;

    @Before public void aPlay6() throws Exception {
        ShadowProcess.setPid(1_000_003);                                  // no number that a test sends
        Vendor.reset();
        PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("lumen.root"), "devices/g0058/hal/picture_modes.tsv")));
        g = new Play6Gmpf();
        assertThat(g.connect()).isTrue();
        guard = SetterGuard.hidl("vendors/xgimi/hal-tables/gmpf-hidl/play6-v1.7.116.tsv");
    }

    @After public void over() { guard.close(); }

    @Test public void thePictureGetsTheValuesOfItsOwnTree() {
        guard.picture(g, PictureModes.model().wires(org.lumen.menu.FeatureId.PICTURE_MODE), of(0, 16, 12, 6), of(1, 2));
        assertThat(PictureModes.model().wires(org.lumen.menu.FeatureId.PICTURE_MODE)).asList().doesNotContain(4);          // the vendor's own game picture
    }

    @Test public void theCallsOfThisProjector() {
        guard.only("switchInputSourceWithCallingPid(#, pid)", to(0, 1), g::switchInputSource);
        guard.only("setColorTemperature(0, #)", to(0, 3), g::setColorTemperature);
        guard.only("setGameModeOption(#)", to(0, 3), g::setGameModeOptionRaw);
        guard.only("setDlpLumensComponent_RGB_Level(buffer)", to(1, 10), v -> g.setRgbLevels(v, 5, 5));
        guard.only("setDlpLumensComponent_RGB_Level(buffer)", to(1, 10), v -> g.setRgbLevels(5, v, 5));
        guard.only("setDlpLumensComponent_RGB_Level(buffer)", to(1, 10), v -> g.setRgbLevels(5, 5, v));
        guard.only("setDigitalZoomStep(#)", to(-200, 200), g::setDigitalZoomStep);
        guard.sends("setDisplayArea(0, 0, 1920, 1080)", v -> g.setFullDisplayArea());
        guard.sends("resetPqSettings(3)", v -> g.resetCustomPicture());
        guard.sends("setCecWakeUp(1)", v -> g.setCecWakeUp(true));
        guard.sends("getCecWakeUpState()", v -> g.getCecWakeUp());
        guard.sends("goToSleep(0, 0); goToSleep(0, 1)", v -> g.haltSleep(false));
        guard.sends("goToSleep(1, 0); goToSleep(1, 1)", v -> g.haltSleep(true));
    }

    /** It has a lamp without a zoom motor. */
    @Test public void aCallThatThisProjectorDoesNotHaveSendsNothing() {
        guard.never("the way home of the zoom", v -> g.zoomHome());
        guard.never("setOpticalZoomStep", g::setOpticalZoomStep);
        guard.never("setElderColorLevel", g::setElderColorLevel);
        guard.never("a picture mode of the user", g::setCustomPictureMode);
    }
}
