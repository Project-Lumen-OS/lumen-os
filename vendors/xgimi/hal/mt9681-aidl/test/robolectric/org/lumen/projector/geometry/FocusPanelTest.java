// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.Screen;
import org.lumen.projector.geometry.GeometryOwner.Tool;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.ui.PanelActivity;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The manual focus of the MT9681 family in the activity of the menu: which keys close it, where it leads, how long it has the motors. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class FocusPanelTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private ActivityController<PanelActivity> window;
    private int led;

    @Before public void aProjector() {
        Screen.ofX50();
        ReflectionHelpers.setStaticField(FocusPanel.class, "sOpen", null);
        Screen.show(app, Screen.HOME);
    }

    @After public void free() {
        GeometryOwner.keystone(() -> false);
        MenuHost.host(app).dismissAll();
        settle();
        if (window != null) window.pause().stop().destroy();
        settle();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    private void open(Runnable back) {
        assertThat(FocusPanel.open(app, back)).isTrue();
        assertThat(Screen.started(app)).containsExactly("PanelActivity");
        window = Robolectric.buildActivity(PanelActivity.class).setup();
        settle();
        assertThat(FocusPanel.isOpen()).isTrue();
        assertThat(GeometryOwner.isOpen(Tool.FOCUS)).isTrue();
    }

    private static void settle() {
        Handler lens = ReflectionHelpers.getStaticField(Focuser.class, "H");
        for (int i = 0; i < 3; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            shadowOf(lens.getLooper()).idle();
        }
    }

    private void key(int action, int code) {
        window.get().dispatchKeyEvent(new KeyEvent(action, code));
        settle();
    }

    private void press(int code) {
        key(KeyEvent.ACTION_DOWN, code);
        key(KeyEvent.ACTION_UP, code);
    }

    /** The one drawn view inside the window, past the frames of the hosts. */
    private static View chart(View v) {
        View at = v;
        while (at instanceof ViewGroup && ((ViewGroup) at).getChildCount() == 1) at = ((ViewGroup) at).getChildAt(0);
        return ((ViewGroup) at).getChildAt(0);
    }

    @Test public void backClosesItWhenItGoesUpAndLeadsToTheRow() {
        open(() -> led++);
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        assertThat(FocusPanel.isOpen()).isTrue();
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        assertThat(FocusPanel.isOpen()).isFalse();
        assertThat(led).isEqualTo(1);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    @Test public void anyOtherKeyClosesItAndLeadsNowhere() {
        open(() -> led++);
        for (int stays : new int[] {KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_UNKNOWN}) press(stays);
        assertThat(FocusPanel.isOpen()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_UP);
        assertThat(FocusPanel.isOpen()).isFalse();
        assertThat(led).isEqualTo(0);
    }

    @Test public void okShowsAndHidesTheChart() {
        open(null);
        View chart = chart(window.get().findViewById(android.R.id.content));
        int before = chart.getVisibility();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(chart.getVisibility()).isNotEqualTo(before);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(chart.getVisibility()).isEqualTo(before);
        assertThat(FocusPanel.isOpen()).isTrue();
    }

    @Test public void theFocusKeyOnlyClosesIt() {
        assertThat(FocusPanel.closeOnFocusKey()).isFalse();
        open(null);
        assertThat(FocusPanel.closeOnFocusKey()).isTrue();
        settle();
        assertThat(FocusPanel.isOpen()).isFalse();
    }

    @Test public void itDoesNotOpenUnderAnAutoKeystoneNorOverTheCover() {
        GeometryOwner.keystone(() -> true);
        assertThat(FocusPanel.open(app, null)).isFalse();
        GeometryOwner.keystone(() -> false);
        Screen.show(app, Screen.GUARD, Screen.HOME);
        assertThat(FocusPanel.open(app, null)).isFalse();
        assertThat(Screen.started(app)).isEmpty();
        assertThat(FocusPanel.isOpen()).isFalse();
    }
}
