// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import android.view.KeyEvent;

import org.junit.After;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.Screen;
import org.lumen.projector.ak.AkSteps;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FocusEvents;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

/** The hint window of the screen fit on an MT9681 projector: who opens it, and the calls of the stock around it. */
public final class FitGuideTest extends Mt9681Evening {
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER, BACK = KeyEvent.KEYCODE_BACK;
    private ActivityController<FitGuideActivity> window;

    @After public void closed() {
        if (window != null) window.pause().stop().destroy();
        settle();
    }

    private void open() { open(true); }

    /** {@code keystone}: the user has the keystone after a move on. */
    private void open(boolean keystone) {
        on("g0111");
        FakeVendor.answers("getAccTriggerAK", keystone ? 1 : 0);
        Screen.show(app, Screen.HOME);
        window = Robolectric.buildActivity(FitGuideActivity.class).setup();
        settle();
        assertThat(sent()).containsExactly("temporarySwitchTrigger 2,0");
        pass(300);
    }

    private void press(int code) {
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) window.get().dispatchKeyEvent(new KeyEvent(action, code));
        settle();
    }

    @Test public void okLetsTheFitGoOn() {
        open();
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(window.get().isFinishing()).isFalse();
        pass(300);
        press(OK);
        assertThat(sent()).containsExactly("temporarySwitchTrigger 0,0", "newAutoKst 12").inOrder();
        assertThat(window.get().isFinishing()).isTrue();
    }

    @Test public void backEndsIt() {
        open();
        press(BACK);
        assertThat(sent()).containsExactly("temporarySwitchTrigger 0,0");
        assertThat(window.get().isFinishing()).isTrue();
    }

    /** Home, or the cover of the eye protection: the keystone after a move is no longer held. */
    @Test public void whatHidesItEndsIt() {
        open();
        window.pause();
        settle();
        assertThat(sent()).containsExactly("temporarySwitchTrigger 0,0");
        press(OK);
        assertThat(sent()).isEmpty();
    }

    /** The page and the start after it switch on what is owed, and so does a process that died under the window. */
    @Test public void aKeystoneThatTheUserHasOffStaysOff() {
        open(false);
        assertThat(GeometryOwed.moveAkPaused()).isFalse();
        press(BACK);
        assertThat(sent()).containsExactly("temporarySwitchTrigger 0,0");
        open(true);
        assertThat(GeometryOwed.moveAkPaused()).isTrue();
        press(BACK);
        assertThat(GeometryOwed.moveAkPaused()).isFalse();
    }

    /** The vendor asks for it in the middle of a fit, a MIRA by its row. */
    @Test public void theVendorAndTheMiraOpenIt() {
        on("g0104");
        Screen.show(app, Screen.HOME);
        Screen.started(app);
        run(FeatureId.KEYSTONE_FIT_NOW);
        assertThat(Screen.started(app)).containsExactly("FitGuideActivity");
        ReflectionHelpers.setStaticField(FocusEvents.class, "sApp", app);
        FocusEvents.onEvent(105, "another");
        assertThat(Screen.started(app)).isEmpty();
        FocusEvents.onEvent(105, AkSteps.FIT_GUIDE);
        assertThat(Screen.started(app)).containsExactly("FitGuideActivity");
        Screen.show(app, Screen.GUARD, Screen.HOME);
        FocusEvents.onEvent(105, AkSteps.FIT_GUIDE);
        assertThat(Screen.started(app)).isEmpty();
    }
}
