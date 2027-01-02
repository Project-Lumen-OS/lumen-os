// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.lumen.projector.SetterGuard.of;
import static org.lumen.projector.SetterGuard.to;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.AidlTransport;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.KstPoint;
import org.lumen.projector.hal.ShiftDir;
import org.lumen.projector.picture.PictureModes;
import org.lumen.testkit.WordParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * What the gmpf services of a Z9X HB get from the setters that take a number: every one of the stock, and no other. And what a model of the
 * line whose stock switches a feature off gets of it: nothing.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeServices.class, WordParcel.class})
public final class AidlGuardTest {
    private GmpfClient g;
    private Gmpf2Client g2;
    private SetterGuard guard;

    @Before public void aVendor() throws Exception {
        Vendor.reset();
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        guard = SetterGuard.aidl("hb-v6.16.24");
        on("G0130");
        g = new GmpfClient((type, value) -> { });
        g2 = new Gmpf2Client();
    }

    @After public void over() throws Exception {
        guard.close();
        on("G0130");
    }

    /** The tables of a model of the line, read as at the start of the app. */
    private static void on(String model) throws Exception {
        Path data = Path.of(System.getProperty("lumen.root"), "devices", model.toLowerCase(Locale.ROOT), "hal");
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "rows", ClassParameter.from(String.class, Files.readString(data.resolve("model_features.tsv"))));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "init", ClassParameter.from(String.class, model), ClassParameter.from(String.class, "<features/>"));
        PictureModes.load(() -> Files.newInputStream(data.resolve("picture_modes.tsv")));
    }

    @Test public void thePictureGetsTheValuesOfItsOwnTree() { guard.picture(g, of(10, 1, 9, 29, 26, 5), of(0, 16), of(0, 1)); }

    @Test public void theProfessionalPagesAndTheGameMenu() { guard.pages(g, g2); }

    @Test public void theEyeProtectionNeedsItsReader() { guard.eyeProtectionNeedsItsReader(g); }

    @Test public void theCallsOfThisLine() {
        guard.only("switchInputSource(#)", to(0, 2), g::switchInputSource);
        guard.only("setElderColorLevel(#)", to(0, 2), g::setElderColorLevel);
        guard.only("getHdmiHwConfig(#)", of(1, 2), g::getHdmiHwConfig);
        guard.only("enable3D(#)", to(1, 3), g::enable3DRuntime);
        guard.only("restoreWinByAspRatio(#)", of(0, 1, 2, 4, 5, 6), g::restoreWinByAspRatio);
        guard.only("uiAkDisplay(#)", of(106, 107, 109, 113, 114, 115, 116, 118), g::uiAkDisplay);
        guard.only("setScreenRotation(5, *", to(1, 100), v -> g2.rotateScreen(true, v / 10f));
        guard.only("setScreenRotation(6, *", to(1, 100), v -> g2.rotateScreen(false, v / 10f));
        guard.sends("setCecWakeUp(1)", v -> g.setCecWakeUp(true));
        guard.sends("getCecWakeUpState()", v -> g.getCecWakeUp());
        guard.sends("goToSleep(0, 0)", v -> g.strPrepareSleep());
        guard.only("setDigitalZoomStep(#)", to(-200, 200), g::setDigitalZoomStep);
        guard.sends("setEcoState(1)", v -> g.setEcoState(true));
    }

    @Test public void theZ6xProHasNoBoost() throws Exception {
        guard.sends("setLensDispMode(1)", v -> g2.setBoost(true));
        on("G0147");
        guard.never("the Boost", v -> g2.setBoost(true));
        guard.sends("setLensDispMode(0)", v -> g2.setBoost(false));                // the way out of it stays open
        guard.only("setDlpLumensMode(#)", of(16, 17), g::setColorTemp);
    }

    /** No motor for the zoom, no high frame rate, and corners that count in the pixels of the interface. */
    @Test public void theZ6xProGetsNothingThatItsHardwareDoesNotHave() throws Exception {
        guard.only("setGameModeOption(#)", to(0, 3), v -> g.setGameModeOption(GameModeOption.fromWire(v)));
        assertThat(KstPoint.fullFrame().toString()).endsWith("{TL 0,0 TR 3839,0 BR 3839,2159 BL 0,2159}");
        on("G0147");
        guard.only("setGameModeOption(#)", of(0, 3), v -> g.setGameModeOption(GameModeOption.fromWire(v)));
        guard.never("the lens", v -> g.zoomHome());
        guard.never("the lens", v -> g.setOpticalZoomStep(1));
        guard.sends("setKstPrepare(1, 2)", v -> g2.setKstPrepareForZoom(true));     // the digital zoom has the same session
        assertThat(KstPoint.fullFrame().toString()).endsWith("{TL 0,0 TR 1919,0 BR 1919,1079 BL 0,1079}");
        assertThrows(IllegalArgumentException.class, () -> new KstPoint().set(KstPoint.TR, 3839, 0));
    }

    /** The corners lie in the store of its vendor, which bends the video by them itself: they are set, read for Turbo and taken away, and what the vendor starts by itself can be switched off. */
    @Test public void theZ6xProSetsItsCornersAndTakesThemAway() throws Exception {
        on("G0147");
        guard.only("setCorrectKeystoneFullPiont(0, *", to(0, 1919), v -> {
            KstPoint p = KstPoint.fullFrame();
            p.set(KstPoint.TL, v, 0);
            g.applyKeystonePoints(p);
        });
        guard.sends("autoKst()", v -> g.autoKst());
        guard.sends("getCorrectKeystoneFullPiont(0)", v -> g.getKeystonePoints());
        guard.sends("correctKeystoneReset(0); getCurrentKeystoneMode()", v -> g.resetKeystoneStock());
        guard.sends("setAccTriggerAK(0)", v -> g.setMoveAk(false));
        guard.sends("savePowerOnAKFlag(0)", v -> g.setPowerOnAk(false));
    }

    /** The bright Z6X of the 5th generation: the two light modes and the picture modes of its own tree, no lens, no high frame rate, and nobody touches the level of the light and the color space. */
    @Test public void theZ6xOfTheFifthGenerationGetsTheNumbersOfItsOwnTree() throws Exception {
        on("G0113");
        guard.only("setDlpLumensMode(#)", of(9, 24), g::setColorTemp);
        guard.only("setPictureMode(0, #)", of(10, 1, 9, 28, 5), g::setPictureMode);
        guard.only("setGameModeOption(#)", of(0, 3), v -> g.setGameModeOption(GameModeOption.fromWire(v)));
        guard.never("the lens", v -> g.zoomHome());
        guard.never("the lens", v -> g.setOpticalZoomStep(1));
        guard.never("the Boost", v -> g2.setBoost(true));
        guard.never("the level of the light", g::setLampLevel);
        guard.never("the level of the light", v -> g.getLampLevel());
        for (ColorSpace space : ColorSpace.values()) guard.never("the color space", v -> g.setColorSpace(space));
        guard.never("the color space", v -> g.getColorSpaceRaw(0, 1));
        assertThat(KstPoint.fullFrame().toString()).endsWith("{TL 0,0 TR 1919,0 BR 1919,1079 BL 0,1079}");
    }

    /** Off in the table is off for everybody: the menu, a module, the network, a key. */
    @Test public void aFeatureThatIsOffSendsNothing() {
        off("AUTO_KEYSTONE", v -> g.autoKst());
        off("CURTAIN_FIT", v -> g.setCurtainFit(true));
        off("OBSTACLE_AVOID", v -> g.setObstacleAvoid(true));
        off("OPTICAL_ZOOM", v -> g.zoomHome());
        off("OPTICAL_ZOOM", v -> g.setOpticalZoomStep(1));
        off("OPTICAL_ZOOM", v -> g.setOpticalZoomLimitStep(0));
        off("DIGITAL_ZOOM", g::setDigitalZoomStep);
        ReflectionHelpers.setField(AidlFeatures.F.DIGITAL_ZOOM, "offByModel", true);
        off("OPTICAL_ZOOM", v -> g2.setKstPrepareForZoom(true));                    // the session of both kinds of zoom
        ReflectionHelpers.setField(AidlFeatures.F.DIGITAL_ZOOM, "offByModel", false);
        off("COLOR_TEMP", v -> g.setColorTemp(0));
        off("KEYSTONE_RESET", v -> g.resetKeystoneStock());
        off("MANUAL_KEYSTONE", v -> g.checkKeystonePoints(KstPoint.fullFrame()));
        off("MANUAL_KEYSTONE", v -> g.applyKeystonePoints(KstPoint.fullFrame()));
        off("ROTATION", v -> g2.getScreenRotation());
        off("ROTATION", v -> g2.rotateScreen(true, 1f));
    }

    /** The sounds of a game are no calls of this line, and the others nobody has proven on a unit of it. */
    @Test public void whatThisLineDoesNotHaveSendsNothing() {
        guard.never("the sound of a game", g2::setGameSound);
        guard.never("the shift of the picture", v -> g.shiftPicture(ShiftDir.UP, false));
        guard.never("the distance sensor", v -> g.getTofDistance());
    }

    private void off(String feature, SetterGuard.Setter s) {
        AidlFeatures.F f = AidlFeatures.F.valueOf(feature);
        ReflectionHelpers.setField(f, "offByModel", true);
        guard.never(feature, s);
        ReflectionHelpers.setField(f, "offByModel", false);
    }
}
