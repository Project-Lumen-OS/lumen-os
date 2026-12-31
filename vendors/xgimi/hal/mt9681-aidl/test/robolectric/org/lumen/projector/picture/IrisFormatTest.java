// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.PowerManager;
import android.widget.FrameLayout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.lumen.aipq.FormatIris;
import org.lumen.hdmi.TvEvents;
import org.lumen.menu.FeatureId;
import org.lumen.menu.LampOff;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.AfCardOverlay;
import org.lumen.projector.AfTipsOverlay;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.LensMemory;
import org.lumen.projector.geometry.LensMemoryStore;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.MenuTokens;
import org.lumen.projector.parts.lensmemory.LensMemoryPart;
import org.lumen.projector.power.Mt9681LampOff;
import org.lumen.testkit.NamedResources;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** Separate iris for SDR and HDR on every projector with an iris, from the event of the vendor to the call that moves the motor. The rule itself: FormatIrisTest. */
public final class IrisFormatTest extends Mt9681Evening {
    private static final FeatureId SWITCH = FeatureId.PICTURE_IRIS_FORMAT, IRIS = FeatureId.PICTURE_IRIS;
    private static final int HDR10_PLUS = 5, GAME_PICTURE = 4, BRIGHT = 40, F2 = 20, F4 = 40, F5_5 = 55, F7 = 70;
    /** Longer than SDR has to stay, and longer than a film in HDR waits, each with the look behind the move. */
    private static final long PAUSE_IS_OVER = 20_000, FILM_HAS_BEGUN = 4_000;
    private static final String TO_F2 = "SetIrisLevel 20", TO_F7 = "SetIrisLevel 70";

    private final Object page = new Object();

    @After public void nobodyLooks() {
        ReflectionHelpers.setStaticField(IrisLooks.class, "sApp", null);
        ReflectionHelpers.setStaticField(AfCardOverlay.class, "sShown", false);
        ReflectionHelpers.setStaticField(AfTipsOverlay.class, "shown", null);
        GeometryOwner.closed(page);
    }

    private void unit(String model) {
        on(model);
        IrisLooks.install(app);
    }

    private void goes(FeatureId row, String value) {
        Result r = yes(row, value);
        assertWithMessage(row + " " + value + " " + r.reason).that(r.kind).isEqualTo(ResultKind.DONE);
    }

    private static void event(int type) { IrisLooks.onTvEvent(TvEvents.HDR, "Hdrtype:" + type); }

    /** Another format is on screen for {@code ms}: what the vendor got. A picture in HDR that ends here was a long one and no preview. */
    private static List<String> film(int type, long ms) {
        if (type == SDR) ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
        settle();
        sent();
        content(type);
        event(type);
        pass(ms);
        return sent();
    }

    /** f/2.0 in SDR and {@code hdr} in HDR, and SDR is on screen. */
    private void twoStops(String hdr) {
        goes(SWITCH, "on");
        film(HDR10, FILM_HAS_BEGUN);
        goes(IRIS, hdr);
        film(SDR, PAUSE_IS_OVER);
    }

    private void anX50() {
        unit("g0111");
        twoStops("f7");
    }

    // ------------------------------------------------------------------ on every model
    @Test public void offNobodyIsAsked() {
        everyModelWith(IRIS, m -> {
            IrisLooks.install(app);
            assertWithMessage(m).that(shows(SWITCH)).isEqualTo("off");
            assertWithMessage(m).that(read().note(SWITCH)).isNull();
            FakeVendor.asked();
            for (int type : new int[] {HDR10, SDR}) {
                content(type);
                event(type);
                IrisLooks.soon();
                pass(FILM_HAS_BEGUN);
            }
            assertWithMessage(m).that(FakeVendor.asked()).isEmpty();
        });
    }

    @Test public void everyModelWithAnIrisHasOneForSdrAndOneForHdr() {
        everyModelWith(IRIS, m -> {
            unit(m);
            NamedResources.texts(Map.of("lumen_m_iris_format_hdr", "HDR has %1$s", "lumen_m_iris_format_sdr", "SDR has %1$s"));
            sent();
            done(m + ", nothing moves", yes(SWITCH, "on"));
            String other = StockLight.of(code(m)).irisTokens().stream().filter(s -> s.startsWith("f3")).findFirst().get();
            String there = "SetIrisLevel " + MenuTokens.IRIS.number(other);
            assertWithMessage(m + ", the same iris in both").that(film(HDR10, FILM_HAS_BEGUN)).isEmpty();
            goes(IRIS, other);
            assertWithMessage(m).that(read().note(SWITCH)).isEqualTo("SDR has lumen_m_iris_f2");
            assertWithMessage(m).that(film(SDR, PAUSE_IS_OVER)).containsExactly(TO_F2);
            MenuState now = read();
            assertWithMessage(m).that(now.get(IRIS)).isEqualTo("f2");
            assertWithMessage(m).that(now.note(SWITCH)).isEqualTo("HDR has lumen_m_iris_" + other);
            assertWithMessage(m).that(film(HDR10, FILM_HAS_BEGUN)).containsExactly(there);
            sent();
            done(m + ", the iris stays", yes(SWITCH, "off"));
            assertWithMessage(m).that(film(SDR, PAUSE_IS_OVER)).isEmpty();
            assertWithMessage(m).that(shows(IRIS)).isEqualTo(other);
        });
    }

    // ------------------------------------------------------------------ the format
    @Test public void everyKindOfHdrIsHdr() {
        anX50();
        for (int type : new int[] {HDR10, DOLBY, HLG, HDR10_PLUS}) {
            assertWithMessage("" + type).that(film(type, FILM_HAS_BEGUN)).containsExactly(TO_F7);
            assertWithMessage("" + type).that(film(SDR, PAUSE_IS_OVER)).containsExactly(TO_F2);
        }
    }

    /** The vendor calls a film HDR10 before it knows that it is Dolby Vision. The iris waits for the last word, as the mark of HDR10 does. */
    @Test public void theFormatHasToSettle() {
        anX50();
        sent();
        for (int i = 0; i < 5; i++) {
            content(HDR10);
            event(HDR10);
            pass(500);
        }
        assertThat(sent()).isEmpty();
        assertThat(film(DOLBY, FILM_HAS_BEGUN)).containsExactly(TO_F7);
    }

    @Test public void anAppBetweenTwoFilmsMovesNothing() {
        anX50();
        film(HDR10, FILM_HAS_BEGUN);
        for (int i = 0; i < 3; i++) {
            assertThat(film(SDR, 10_000)).isEmpty();
            assertThat(film(DOLBY, FILM_HAS_BEGUN)).isEmpty();
        }
    }

    /** A new signal and a new picture mode bring another format too, without the event of the format. */
    @Test public void everyEventOfAPictureCounts() {
        anX50();
        sent();
        content(HDR10);
        IrisLooks.onTvEvent(TvEvents.SIGNAL, "status:1");
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).isEmpty();
        IrisLooks.onTvEvent(TvEvents.SIGNAL, "status:3");
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).containsExactly(TO_F7);
        content(SDR);
        IrisLooks.onTvEvent(TvEvents.PICTURE_MODE, "picturemode:9");
        pass(PAUSE_IS_OVER);
        assertThat(sent()).containsExactly(TO_F2);
    }

    @Test public void aVendorThatRefusesIsAskedTwice() {
        anX50();
        FakeVendor.stubborn("SetIrisLevel", true);
        assertThat(film(HDR10, PAUSE_IS_OVER)).containsExactly(TO_F7, TO_F7);
        assertThat(film(HDR10, PAUSE_IS_OVER)).isEmpty();
    }

    // ------------------------------------------------------------------ when nothing may move
    @Test public void whileSomebodyHasTheLensItWaits() {
        anX50();
        for (int who = 0; who < 3; who++) {
            if (who == 0) GeometryOwner.opened(GeometryOwner.Tool.MEMORY, page);
            else if (who == 1) ReflectionHelpers.setStaticField(AfCardOverlay.class, "sShown", true);
            else ReflectionHelpers.setStaticField(AfTipsOverlay.class, "shown", new FrameLayout(app));
            FakeVendor.asked();
            content(HDR10);
            event(HDR10);
            pass(PAUSE_IS_OVER);
            assertWithMessage(who + ": not even asked").that(FakeVendor.asked()).isEmpty();
            nobodyHasIt();
            pass(FILM_HAS_BEGUN);
            assertWithMessage("" + who).that(sent()).containsExactly(TO_F7);
            film(SDR, PAUSE_IS_OVER);
        }
    }

    private void nobodyHasIt() {
        GeometryOwner.closed(page);
        ReflectionHelpers.setStaticField(AfCardOverlay.class, "sShown", false);
        ReflectionHelpers.setStaticField(AfTipsOverlay.class, "shown", null);
    }

    /** A film in 3D can begin before the iris of the film in HDR has gone. The end of 3D has no event. */
    @Test public void in3dItWaitsForTheEndOf3d() {
        anX50();
        film(HDR10, FILM_HAS_BEGUN);
        FakeVendor.answers("getCurrent3DFormat", 2);
        assertThat(film(SDR, PAUSE_IS_OVER)).isEmpty();
        read();
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).isEmpty();
        goes(FeatureId.PICTURE_3D, "off");
        sent();
        read();
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).containsExactly(TO_F2);
    }

    @Test public void aGameHasTheIrisThatIsThere() {
        anX50();
        input(HDMI_2);
        game(ON, 0);
        assertThat(film(HDR10, FILM_HAS_BEGUN)).isEmpty();
        game(OFF, 0);
        pictureMode(GAME_PICTURE);
        IrisLooks.onTvEvent(TvEvents.PICTURE_MODE, "picturemode:4");
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).isEmpty();
        pictureMode(SPORT);
        IrisLooks.onTvEvent(TvEvents.PICTURE_MODE, "picturemode:9");
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).containsExactly(TO_F7);
    }

    /** The stock closes the row of the iris there. The iris of HDR does not come, and that of SDR comes back, for the user could not put it right. */
    @Test public void inAPictureModeThatClosesTheRowOnlyTheIrisOfSdrComes() {
        anX50();
        for (int mode : new int[] {OFFICE, PERFORMANCE}) {
            pictureMode(mode);
            assertThat(film(HDR10, FILM_HAS_BEGUN)).isEmpty();
            pictureMode(SPORT);
            IrisLooks.onTvEvent(TvEvents.PICTURE_MODE, "picturemode:9");
            pass(FILM_HAS_BEGUN);
            assertThat(sent()).containsExactly(TO_F7);
            pictureMode(mode);
            assertWithMessage("a computer in this mode, after a film").that(film(SDR, PAUSE_IS_OVER)).containsExactly(TO_F2);
            goes(SWITCH, "off");
            sent();
            refused("" + mode, choose(SWITCH, "on"), PicturePageSequences.irisLock(mode, StockLight.of(code("g0111"))));
            pictureMode(SPORT);
            twoStops("f7");
        }
    }

    /** The bright mode of an RS30 has f/2.0 whatever was chosen. That is no choice of the user, and behind it his own iris comes back. */
    @Test public void aModeThatForcesItsIrisTakesNothingFromTheUser() {
        unit("g0155");
        twoStops("f7");
        goes(IRIS, "f5_5");
        pictureMode(BRIGHT);
        FakeVendor.answers("GetIrisLevel", F2);
        assertThat(film(HDR10, FILM_HAS_BEGUN)).isEmpty();
        assertThat(film(SDR, PAUSE_IS_OVER)).isEmpty();
        new LensMemoryStore(app).put("snap.1", "s1;3;0;0;0;0;" + F7 + ";7;-");
        assertThat(recall()).isEqualTo(LensMemory.Recall.DONE);
        assertThat(PictureHolds.iris().stop(FormatIris.Group.SDR)).isEqualTo(F5_5);
        sent();
        pictureMode(SPORT);
        IrisLooks.onTvEvent(TvEvents.PICTURE_MODE, "picturemode:9");
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).containsExactly("SetIrisLevel " + F5_5);
    }

    /** Somebody listens to music in the dark. */
    @Test public void whileTheUserHasTheLightOffItWaits() {
        anX50();
        film(HDR10, FILM_HAS_BEGUN);
        LampOff light = Mt9681LampOff.get(app);
        light.turnOff(ok -> { });
        pass(1_000);
        assertThat(light.isOff()).isTrue();
        assertThat(film(SDR, PAUSE_IS_OVER)).isEmpty();
        light.turnOn();
        pass(PAUSE_IS_OVER);
        assertThat(sentOf("SetIrisLevel")).containsExactly(TO_F2);
    }

    // ------------------------------------------------------------------ a vendor that does not answer
    /** A home screen after a film: the vendor has no further event that could bring another look. */
    @Test public void aLookWithoutAnAnswerComesAgain() {
        anX50();
        film(HDR10, FILM_HAS_BEGUN);
        FakeVendor.loses("getHdrType", true);
        assertThat(film(SDR, 5_000)).isEmpty();
        FakeVendor.loses("getHdrType", false);
        pass(PAUSE_IS_OVER);
        assertThat(sent()).containsExactly(TO_F2);
        FakeVendor.loses("getHdrType", true);
        film(HDR10, PAUSE_IS_OVER);
        FakeVendor.asked();
        pass(PAUSE_IS_OVER);
        assertWithMessage("and not for ever").that(FakeVendor.asked()).isEmpty();
    }

    @Test public void anIrisThatGetsLostGoesOutOnceMore() {
        anX50();
        FakeVendor.loses("SetIrisLevel", true);
        assertThat(film(HDR10, PAUSE_IS_OVER)).containsExactly(TO_F7, TO_F7);
        film(SDR, PAUSE_IS_OVER);
        FakeVendor.loses("SetIrisLevel " + F7, true);
        FakeVendor.loses("SetIrisLevel", false);
        assertThat(film(HDR10, 2_000)).containsExactly(TO_F7);
        FakeVendor.loses("SetIrisLevel " + F7, false);
        pass(PAUSE_IS_OVER);
        assertThat(sent()).containsExactly(TO_F7);
        assertThat(FakeVendor.answer("GetIrisLevel")).isEqualTo(F7);
    }

    // ------------------------------------------------------------------ the light
    /** The level that is right at the iris of now may be brighter than the stock at the next one, which comes from another thread. */
    @Test public void noLevelGoesOutForAnIrisThatHasMovedMeanwhile() {
        anX50();
        List<Thread> film = new ArrayList<>();
        also("GetIrisLevel", () -> {
            if (!film.isEmpty()) return;
            film.add(new Thread(() -> {
                try {
                    PictureChecks.irisSend(new PictureGmpf(), F7, code("g0111"));
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }));
            film.get(0).start();
            ended(film.get(0), 300);
        });
        sent();
        goes(FeatureId.LAMP, "9");
        ended(film.get(0), 60_000);
        assertThat(sent()).containsExactly("setDlpLumensLevel 9", TO_F7).inOrder();
    }

    private static void ended(Thread t, long ms) {
        try {
            t.join(ms);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    @Test public void aProjectorThatSleepsMovesNothing() {
        anX50();
        FakeVendor.asked();
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(false);
        content(HDR10);
        event(HDR10);
        pass(PAUSE_IS_OVER);
        assertThat(FakeVendor.asked()).isEmpty();
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(true);
        IrisLooks.soon();
        pass(FILM_HAS_BEGUN);
        assertThat(sent()).containsExactly(TO_F7);
    }

    // ------------------------------------------------------------------ the lens memory
    @Test public void aStoredLensPositionBringsItsIrisToThePictureOnScreen() {
        anX50();
        also("executeNimbleOpticalPos", () -> FakeVendor.answers("GetIrisLevel", F4));
        assertThat(recall()).isEqualTo(LensMemory.Recall.DONE);
        assertThat(film(HDR10, FILM_HAS_BEGUN)).containsExactly(TO_F7);
        assertThat(film(SDR, PAUSE_IS_OVER)).containsExactly("SetIrisLevel " + F4);
        assertThat(FakeVendor.answer("GetIrisLevel")).isNotEqualTo(F2);
        assertThat(film(HDR10, FILM_HAS_BEGUN)).containsExactly("SetIrisLevel " + F7);
    }

    /** The lens goes to the first stored position. */
    private LensMemory.Recall recall() {
        LensMemory memory = ReflectionHelpers.callInstanceMethod(new LensMemoryPart(), "memory", ClassParameter.from(Context.class, app));
        LensMemory.Recall[] came = {null};
        MenuHost.halThread().execute(() -> {
            try {
                came[0] = memory.recall(1);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        settle();
        return came[0];
    }
}
