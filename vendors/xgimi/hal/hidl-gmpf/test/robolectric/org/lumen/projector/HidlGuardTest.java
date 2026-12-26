// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.lumen.projector.SetterGuard.of;
import static org.lumen.projector.SetterGuard.to;

import android.os.RemoteException;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/** What IGmpf and IGmpf2 of a Z9X get from the setters that take a number: every one of the stock, and no other. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlGuardTest {
    private GmpfClient g;
    private Gmpf2Client g2;
    private SetterGuard guard;

    @Before public void aZ9x() throws Exception {
        ShadowProcess.setPid(1_000_003);                                  // no number that a test sends
        Vendor.reset();
        Vendor.second = true;
        PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("lumen.root"), "devices/g0082/hal/picture_modes.tsv")));
        g = new GmpfClient((type, value) -> { });
        assertThat(g.connect(() -> { })).isTrue();
        g2 = new Gmpf2Client();
        guard = SetterGuard.hidl("vendors/xgimi/hal-tables/gmpf-hidl/z9x-v6.15.62.tsv");
    }

    @After public void over() { guard.close(); }

    @Test public void thePictureGetsTheValuesOfItsOwnTree() { guard.picture(g, of(10, 1, 9, 26, 29, 25, 5), of(16, 17), of(0, 1, 3)); }

    @Test public void theProfessionalPagesAndTheGameMenu() {
        guard.pages(g, g2);
        guard.only("setGamingSoundEffectMode(#)", to(190, 192), g2::setGameSound);
    }

    @Test public void theEyeProtectionNeedsItsReader() { guard.eyeProtectionNeedsItsReader(g); }

    @Test public void theInputsTheSensorsAndTheGeometry() {
        guard.only("switchInputSourceWithCallingPid(#, pid)", to(0, 2), g::switchInputSource);
        guard.only("getTemperatureFromSensor(#)", to(1, 12), g::getSensorTemperature);
        guard.only("getAllmStatus(#)", of(1, 2), g2::getAllmStatus);
        guard.only("uiAkDisplay(#)", of(106, 107, 109, 113, 114, 115, 116, 118), g::uiAkDisplay);
        guard.only("setDigitalZoomStep(#)", to(-200, 200), g::setDigitalZoomStep);
        guard.only("setScreenRotation(5, *", to(1, 100), v -> g2.rotateScreen(true, v / 10f));
        guard.only("setScreenRotation(6, *", to(1, 100), v -> g2.rotateScreen(false, v / 10f));
        guard.sends("setCecWakeUp(1)", v -> g.setCecWakeUp(true));
        guard.sends("setCecWakeUp(0)", v -> g.setCecWakeUp(false));
        guard.sends("getCecWakeUpState()", v -> g.getCecWakeUp());
        guard.sends("goToSleep(0, 0)", v -> g.strPrepareSleep());
    }

    /** The senior colour, the modes of the user and the rainbow reduction are calls of the AIDL projectors. */
    @Test public void aCallThatThisProjectorDoesNotHaveSendsNothing() {
        guard.never("setElderColorLevel", g::setElderColorLevel);
        guard.never("setElderColorTone", v -> g.setElderColorTone(true));
        guard.never("DeleteCustomImageMode", g::deleteCustomPictureMode);
        guard.never("a picture mode of the user", g::setCustomPictureMode);
        guard.never("setRainbowReductionStatus", v -> g.setRainbowReductionStatus(true));
        guard.never("getHdmiHwConfig", g::getHdmiHwConfig);
    }

    /** A page of the app that asks by mistake must not wait for the vendor, which holds one lock for all of its calls. */
    @Test public void theMainThreadSendsNothing() {
        assertThrows(RemoteException.class, () -> g.setLampLevel(5));
        assertThrows(RemoteException.class, () -> g2.setGamma(4));
        assertThat(Vendor.calls()).isEmpty();
    }
}
