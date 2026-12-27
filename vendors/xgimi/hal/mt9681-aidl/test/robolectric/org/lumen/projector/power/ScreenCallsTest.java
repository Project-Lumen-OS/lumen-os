// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681AfCardHost;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.Mt9681Unit;
import org.lumen.projector.ak.Mt9681AkHost;
import org.lumen.projector.geometry.Focuser;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.PowerGmpf;
import org.lumen.projector.panel.FocusCard;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.source.HdmiInfo;
import org.lumen.testkit.AppProcess;
import org.robolectric.shadows.ShadowPowerManager;

/** What the windows of the app tell an MT9681 vendor that waits for them: the card of the autofocus, the boards of the auto keystone, the focus motor, and the screen that goes off. */
public final class ScreenCallsTest extends Mt9681Evening {
    /** The app makes it once it knows its projector: a client of the vendor takes the rule of the guard with it, and needs it again after each lost call. */
    private Mt9681LampOff lamp;

    @Before public void anX50() {
        on("g0111");
        lamp = new Mt9681LampOff(new PowerGmpf(), MenuHost.halThread(), MenuHost.mainThread());
    }

    // ------------------------------------------------------------------ turn off screen
    private boolean off() {
        List<Boolean> got = new ArrayList<>();
        lamp.off(got::add);
        settle();
        assertThat(got).hasSize(1);
        return got.get(0);
    }

    @Test public void theScreenGoesOffAsTheStockTurnsItOff() {
        assertThat(off()).isTrue();
        assertThat(FakeVendor.asked()).containsExactly("setScreenOnOffWithAction 0,1", "getScreenOnOff").inOrder();
        FakeVendor.answers("setScreenOnOffWithAction", 0);
        FakeVendor.answers("getScreenOnOff", 1);
        assertThat(off()).isTrue();
        assertWithMessage("the older call, when the vendor refuses the one with a reason").that(FakeVendor.asked())
                .containsExactly("setScreenOnOffWithAction 0,1", "setScreenOnOff 0", "getScreenOnOff").inOrder();
        FakeVendor.answers("getScreenOnOff", 1);
        FakeVendor.stubborn("setScreenOnOff", true);
        assertWithMessage("a light that is still on").that(off()).isFalse();
        FakeVendor.loses("setScreenOnOffWithAction", true);
        FakeVendor.asked();
        assertThat(off()).isFalse();
        assertThat(FakeVendor.asked()).containsExactly("setScreenOnOffWithAction 0,1");
    }

    /** The eye protection may have turned it off too, and holds it until it is told. */
    @Test public void theLightComesBackAlsoFromTheEyeProtection() {
        FakeVendor.answers("getScreenOnOff", 1);
        lamp.on(() -> { });
        settle();
        assertWithMessage("it is on").that(FakeVendor.asked()).containsExactly("getScreenOnOff");
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.answers("getHumanDetectScreenOnOff", 1);
        lamp.on(() -> { });
        settle();
        assertThat(FakeVendor.asked()).containsExactly("getScreenOnOff", "getHumanDetectScreenOnOff", "setScreenOnOff 1").inOrder();
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.answers("getHumanDetectScreenOnOff", 0);
        lamp.on(() -> { });
        settle();
        assertThat(sent()).containsExactly("setHumanDetectScreenOnOff 1", "setScreenOnOff 1").inOrder();
    }

    /** The vendor's process starts again just then: the picture stayed dark until the next sleep. */
    @Test public void aVendorThatDoesNotAnswerIsAskedForTheLightAgain() {
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.loses("getScreenOnOff", true);
        lamp.on(() -> { });
        pass(5_000);
        assertThat(sent()).isEmpty();
        FakeVendor.loses("getScreenOnOff", false);
        pass(3_000);
        assertThat(sent()).contains("setScreenOnOff 1");
        pass(10_000);
        assertWithMessage("once").that(sent()).isEmpty();
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.loses("getScreenOnOff", true);
        lamp.on(() -> { });
        pass(1_000);
        lamp.off(off -> { });
        settle();
        FakeVendor.loses("getScreenOnOff", false);
        sent();
        pass(10_000);
        assertWithMessage("turned off again meanwhile").that(sent()).isEmpty();
    }

    /** The screen was off by the user when the projector went to sleep. A wake that is over before its light came leaves it for the next one. */
    @Test public void aWakeThatIsOverLightsNothing() {
        ShadowPowerManager power = shadowOf(app.getSystemService(PowerManager.class));
        Mt9681LampOff.get(app).turnOff(off -> assertThat(off).isTrue());
        settle();
        Mt9681LampOff.onScreenOff(app);
        FakeVendor.answers("getScreenOnOff", 0);
        FakeVendor.asked();
        power.turnScreenOn(false);
        Mt9681LampOff.onScreenOn(app);
        settle();
        assertThat(FakeVendor.asked()).isEmpty();
        power.turnScreenOn(true);
        Mt9681LampOff.onScreenOn(app);
        settle();
        assertThat(FakeVendor.asked()).contains("setScreenOnOff 1");
    }

    // ------------------------------------------------------------------ the cards
    /** Without the word that its card is open the vendor waits, gives up and ends without the passes of its camera. */
    @Test public void theVendorHearsOfTheCardOfItsAutofocus() {
        Mt9681AfCardHost card = new Mt9681AfCardHost(app);
        card.hal(() -> {
            try {
                card.sendUiOpen();
                card.sendStop();
                card.sendCardClosed();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        settle();
        assertThat(FakeVendor.asked()).containsExactly("sendFocusStatus 4", "sendFocusStatus 3", "sendFocusStatus 5", "sendFocusStatus 3").inOrder();
    }

    @Test public void theVendorHearsOfEachBoardOfItsAutoKeystone() {
        Mt9681AkHost host = new Mt9681AkHost();
        for (int board : new int[] {106, 107, 109, 113, 116, 118, 114, 108, 115}) {
            host.ack(board);
            settle();
            assertThat(FakeVendor.asked()).containsExactly("uiAkDisplay " + board);
        }
        for (int none : new int[] {0, 105, 110, 111, 112, 117, 119, 122}) host.ack(none);
        settle();
        assertWithMessage("the steps that the stock never answers").that(FakeVendor.asked()).isEmpty();
    }

    // ------------------------------------------------------------------ the focus
    @Test public void theFocusRunsWhileTheArrowIsHeld() {
        Focuser.enter();
        AppProcess.settle();
        assertThat(FakeVendor.asked()).containsExactly("manualFocus 17");
        Focuser.LENS.start(FocusCard.LEFT);
        Focuser.LENS.start(FocusCard.LEFT);
        AppProcess.settle();
        assertThat(FakeVendor.asked()).containsExactly("manualFocus 1");
        Focuser.LENS.start(FocusCard.RIGHT);
        Focuser.LENS.stop();
        Focuser.LENS.stop();
        AppProcess.settle();
        assertWithMessage("a stop too many would end an autofocus").that(FakeVendor.asked()).containsExactly("manualFocus 0", "manualFocus 2").inOrder();
    }

    // ------------------------------------------------------------------ the rows that open something
    @Test public void onlyAScreenOfThisModelOpens() {
        for (FeatureId none : new FeatureId[] {FeatureId.LAMP, FeatureId.BOOST, FeatureId.BLUETOOTH, FeatureId.NETWORK, FeatureId.INPUT, FeatureId.ZOOM_MOVE}) {
            assertWithMessage(none.id).that(menu.open(none, () -> { })).isFalse();
        }
        assertThat(run(FeatureId.KEYSTONE_FIT_NOW).kind).isEqualTo(ResultKind.REFUSED);
        refused("a row of another family", choose(FeatureId.LAMP_ECO, "on"), "unavailable");
    }

    /** The app of a model takes only the parts that its recipe names. */
    @Test public void aRowGoesWithThePartOfTheApp() {
        Mt9681Unit.withoutParts();
        opens();
        for (FeatureId gone : new FeatureId[] {FeatureId.ZOOM, FeatureId.ZOOM_MEMORY, FeatureId.KEYSTONE_MANUAL, FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_COLOR_UNIFORMITY,
                FeatureId.PICTURE_DB_SUBTITLE_TOP}) {
            assertWithMessage(gone.id).that(menu.implemented()).doesNotContain(gone);
            assertWithMessage(gone.id).that(menu.open(gone, () -> { })).isFalse();
        }
        assertThat(menu.implemented()).contains(FeatureId.FOCUS_MANUAL);
        for (FeatureId row : new FeatureId[] {FeatureId.SERIAL_SWITCH, FeatureId.BOOST, FeatureId.SETTINGS_HIGH_ALTITUDE}) {
            assertWithMessage(row.id).that(choose(row, "on").kind).isEqualTo(ResultKind.REFUSED);
        }
        assertThat(sent()).isEmpty();
    }

    @Test public void whatIsOnTheHdmiInput() {
        assertThat(HdmiInfo.dvi(new int[] {3840, 2160, 0, 1, 6000})).isFalse();
        assertThat(HdmiInfo.dvi(new int[] {1920, 1080, 0, 0, 6000})).isTrue();
        assertThat(HdmiInfo.dvi(null)).isNull();
        assertThat(HdmiInfo.rate(new int[] {3840, 2160, 0, 1, 6000})).isEqualTo(6000);
        assertThat(HdmiInfo.rate(new int[4])).isEqualTo(0);
    }
}
