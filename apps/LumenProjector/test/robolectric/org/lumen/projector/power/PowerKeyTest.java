// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.view.KeyEvent;

import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.host.PartsStart;
import org.robolectric.shadows.ShadowSystemProperties;

/** The remote's power key on a projector: which presses reach the power menu and the sleep. */
public final class PowerKeyTest extends Projector {
    private static final String MENU = "window Tiles", SLEEP = "sleep: power key";

    /** The setting "Sleep": a short press sleeps, the hold opens the power menu. */
    @Before
    public void sleepFirst() {
        app.getSharedPreferences("lumen_power_key", Context.MODE_PRIVATE).edit().putString("short", "sleep").commit();
        pass(10_000);
    }

    @Test
    public void aShortPressSleeps() {
        press(100);
        assertThat(did).containsExactly(SLEEP);
    }

    @Test
    public void theHoldOpensThePowerMenu() {
        press(800);
        assertThat(did).containsExactly(MENU);
    }

    @Test
    public void aShortPressInTheOpenMenuIsItsSleep() {
        path.curtain = true;
        press(800);
        pass(1_000);
        press(100);
        pass(1_000);
        assertThat(did).containsExactly(MENU, "black", "sleep: power menu").inOrder();
    }

    @Test
    public void whatRefusesTheMenuKeepsItClosed() {
        path.refused = "auto keystone runs";
        press(800);
        assertThat(did).isEmpty();
        press(100);
        assertThat(did).containsExactly(SLEEP);
    }

    @Test
    public void aPressUnderACurtainDoesNothing() {
        path.covered = "the curtain was up";
        press(100);
        press(800);
        assertThat(did).isEmpty();
    }

    @Test
    public void aPressWhileAnActionRunsDoesNothing() {
        press(100);
        press(100);
        press(800);
        assertThat(did).containsExactly(SLEEP);
    }

    @Test
    public void noPressActsWhileTheProjectorStarts() {
        ShadowSystemProperties.override("sys.boot_completed", "");
        press(100);
        press(800);
        assertThat(did).isEmpty();
    }

    /** The press waited until the parts of the app ran. The power menu would open seconds after it, and counts to a power off. */
    @Test
    public void aPressFromTheStartOfTheAppDoesNothing() {
        PartsStart.expected();
        long down = android.os.SystemClock.uptimeMillis();
        pass(5_000);
        PartsStart.over();
        PowerKey.on(app, new KeyEvent(down, down, KeyEvent.ACTION_DOWN, PowerKey.KEYCODE, 0), false);
        PowerKey.on(app, new KeyEvent(down, down + 100, KeyEvent.ACTION_UP, PowerKey.KEYCODE, 0), false);
        assertThat(did).isEmpty();
        press(100);
        assertThat(did).containsExactly(SLEEP);
    }

    @Test
    public void aPressWithTheLightTurnedOffOnlyGivesItBack() {
        path.lampOff.turnOff(ok -> { });
        press(100);
        assertThat(did).containsExactly("light on");
    }

    // ------------------------------------------------------------------ the wake
    @Test
    public void withoutACurtainTheWakeLastsUntilTheLightIsOn() {
        path.lightOn = false;
        screenOff();
        screenOn();
        pass(2_500);
        press(100);
        assertThat(did).containsExactly("light?", "light?");
        path.lightOn = true;
        pass(1_000);
        press(100);
        assertThat(did).containsExactly("light?", "light?", "light?", SLEEP).inOrder();
    }

    @Test
    public void aCurtainCoversTheWakeAndTheLightIsNotAsked() {
        path.curtain = true;
        screenOff();
        screenOn();
        pass(1_400);
        press(100);
        assertThat(did).isEmpty();
        pass(100);
        press(100);
        pass(1_000);
        assertThat(did).containsExactly("black", SLEEP).inOrder();
    }

    /** SCREEN_ON is still on its way when the next event of the waking press arrives. */
    @Test
    public void aPressBeforeAndroidToldOfTheWakeBelongsToIt() {
        screenOff();
        display(true);
        press(100);
        pass(1_000);
        press(100);
        assertThat(did).containsExactly("light?");
    }

    @Test
    public void thePressThatBeganAsleepDoesNothing() {
        long down = android.os.SystemClock.uptimeMillis();
        PowerKey.on(app, new KeyEvent(down, down, KeyEvent.ACTION_DOWN, PowerKey.KEYCODE, 0), true);
        PowerKey.on(app, new KeyEvent(down, down + 100, KeyEvent.ACTION_UP, PowerKey.KEYCODE, 0), false);
        assertThat(did).isEmpty();
    }

    @Test
    public void theTimerOpensOnItsOwn() {
        PowerKey.showTimer(app);
        assertThat(did).containsExactly("window TimerCard");
    }
}
