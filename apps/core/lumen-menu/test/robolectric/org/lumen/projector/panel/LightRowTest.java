// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.panel.MenuOnScreen.DOWN;
import static org.lumen.projector.panel.MenuOnScreen.LEFT;
import static org.lumen.projector.panel.MenuOnScreen.RIGHT;
import static org.lumen.projector.panel.MenuOnScreen.UP;

import android.app.Application;
import android.view.View;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.R;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.TextRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The brightness slider of the card with the keys of the remote: its two ends, the iris that holds the light, and a row that the device keeps closed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class LightRowTest {
    private static final long HINT_IS_GONE = 20_000;

    private final TestProjector device = new TestProjector(FeatureId.LAMP, FeatureId.LAMP_OFF, FeatureId.BOOST, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_IRIS_FORMAT,
            FeatureId.PICTURE_MODE, FeatureId.PICTURE_MEMC);
    private MenuOnScreen screen;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        Application app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"lamp\": {\"min\": 1, \"max\": 10}, \"boost\": {\"level\": 11}, \"lamp.off\": {},"
                + " \"picture.iris\": {\"options\": [\"dynamic\", \"f2\", \"f7\"], \"ordered\": true}, \"picture.iris_format\": {}, \"picture.mode\": {\"options\": [\"standard\", \"movie\"]},"
                + " \"picture.memc\": {\"options\": [\"off\", \"low\", \"high\"], \"ordered\": true}");
        device.holds.put(FeatureId.LAMP, "1");
        device.holds.put(FeatureId.BOOST, "off");
        device.holds.put(FeatureId.PICTURE_IRIS, "f2");
        device.holds.put(FeatureId.PICTURE_IRIS_FORMAT, "on");
        device.holds.put(FeatureId.PICTURE_MODE, "movie");
        device.holds.put(FeatureId.PICTURE_MEMC, "low");
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread())).show(null);
    }

    @After
    public void close() { screen.close(); }

    private SliderRow light() {
        SliderRow s = screen.slider("lamp");
        assertThat(s.requestFocus()).isTrue();
        return s;
    }

    private void level(int level) {
        device.holds.put(FeatureId.LAMP, Integer.toString(level));
        screen.refresh();
    }

    @Test
    public void leftAtTheLowestLevelAsksAndLeftAgainTurnsTheLightOff() {
        light();
        screen.press(LEFT);
        MenuOnScreen.idle(500);
        assertThat(device.sent).isEmpty();
        assertThat(screen.menu.isShowing()).isTrue();
        screen.press(LEFT);
        MenuOnScreen.idle(2_000);
        assertThat(device.sent).containsExactly("lamp.off");
        assertThat(screen.menu.isShowing()).isFalse();         // the menu goes first, the light behind it
    }

    @Test
    public void anotherKeyAHeldKeyAndTheTimeDropTheQuestion() {
        light();
        screen.press(LEFT, DOWN, UP);
        light();
        screen.press(LEFT);
        assertThat(device.sent).isEmpty();
        MenuOnScreen.idle(HINT_IS_GONE);
        screen.show(null);
        light();
        screen.press(LEFT);
        MenuOnScreen.idle(HINT_IS_GONE);
        screen.show(null);
        light();
        screen.press(LEFT);
        assertThat(device.sent).isEmpty();
        MenuOnScreen.idle(HINT_IS_GONE);
        screen.show(null);
        light();
        screen.hold(LEFT, 20);
        assertThat(device.sent).isEmpty();
    }

    @Test
    public void aMenuThatWasClosedForgetsTheQuestion() {
        light();
        screen.press(LEFT);
        screen.menu.dismiss();
        MenuOnScreen.idle(300);
        screen.show(null);
        light();
        screen.press(LEFT);
        assertThat(device.sent).isEmpty();
    }

    @Test
    public void boostIsAskedAtTheTopAndAgainOnTheWayDown() {
        level(10);
        light();
        screen.press(RIGHT);
        assertThat(device.sent).isEmpty();
        screen.press(RIGHT);
        MenuOnScreen.idle(1_000);
        assertThat(device.sent).containsExactly("boost=on");
        light();
        screen.press(LEFT);
        MenuOnScreen.idle(500);
        assertThat(device.sent).containsExactly("boost=on");
        screen.press(LEFT);
        MenuOnScreen.idle(1_000);
        assertThat(device.sent).containsExactly("boost=on", "boost=off").inOrder();
    }

    /** The device lets the light go no further than to 7 now: a press past that says why, and is no step to Boost. */
    @Test
    public void aPressPastALowerEndSaysTheReason() {
        level(7);
        device.extra = b -> b.top(FeatureId.LAMP, 7);
        screen.refresh();
        light();
        screen.press(RIGHT, RIGHT);
        MenuOnScreen.idle(300);
        assertThat(Notify.onScreen()).isFalse();
        device.extra = b -> b.top(FeatureId.LAMP, 7).note(FeatureId.LAMP, "too hot");
        screen.refresh();
        light();
        screen.press(RIGHT, RIGHT);
        MenuOnScreen.idle(300);
        assertThat(Notify.onScreen()).isTrue();
        MenuOnScreen.idle(1_000);
        assertThat(device.sent).isEmpty();
    }

    /** The dynamic iris and the narrow stops hold the light: every light row is empty and closed, and open again with the iris. */
    @Test
    public void theIrisThatHoldsTheLightClosesEveryLightRow() {
        level(7);
        assertThat(screen.slider("lamp").getValue()).isEqualTo(7);
        for (String iris : new String[] {"dynamic", "f7"}) {
            device.holds.put(FeatureId.PICTURE_IRIS, iris);
            screen.refresh();
            assertThat(screen.slider("lamp").isKnown()).isFalse();
            light();
            screen.press(LEFT, RIGHT);
            MenuOnScreen.idle(1_000);
            assertThat(device.sent).isEmpty();
        }
        device.holds.put(FeatureId.PICTURE_IRIS, "f2");
        screen.refresh();
        assertThat(screen.slider("lamp").isKnown()).isTrue();
        light();
        screen.press(RIGHT);
        MenuOnScreen.idle(1_000);
        assertThat(device.sent).containsExactly("lamp=8");
    }

    /** As under every choice: here the device names the iris that the other format has. */
    @Test
    public void theDeviceHasALineUnderTheSwitchOfTheIris() {
        screen.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        var rows = ((MenuView) screen.menu.host().current()).currentPage().rows();
        TextRow line = (TextRow) rows.get(rows.indexOf(screen.row("picture.iris_format")) + 1);
        assertThat(line.getVisibility()).isEqualTo(View.GONE);
        device.extra = b -> b.note(FeatureId.PICTURE_IRIS_FORMAT, "Iris in HDR: f/7.0");
        screen.refresh();
        assertThat(line.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(line.getText().toString()).isEqualTo("Iris in HDR: f/7.0");
        device.extra = b -> { };
        screen.refresh();
        assertThat(line.getVisibility()).isEqualTo(View.GONE);
    }

    /** The stock dims such a row and lets the focus on it. A key only says why. */
    @Test
    public void aRowThatTheDeviceKeepsClosedIsDimmedAndDoesNotMove() {
        screen.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        float open = screen.row("picture.memc").getAlpha();
        device.closed.add(FeatureId.PICTURE_MEMC);
        screen.refresh();
        ChoiceRow memc = (ChoiceRow) screen.row("picture.memc");
        assertThat(memc.getAlpha()).isLessThan(open);
        assertThat(memc.requestFocus()).isTrue();
        screen.press(RIGHT);
        MenuOnScreen.idle(1_000);
        assertThat(memc.getSelected()).isEqualTo(1);
        assertThat(memc.isFocused()).isTrue();
        assertThat(device.sent).isEmpty();
        device.closed.clear();
        screen.refresh();
        assertThat(memc.getAlpha()).isEqualTo(open);
        screen.press(RIGHT);
        MenuOnScreen.idle(1_000);
        assertThat(device.sent).containsExactly("picture.memc=high");
    }
}
