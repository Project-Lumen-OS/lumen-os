// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.power.FakeShark;
import org.lumen.projector.light.FirstLight;
import org.lumen.testkit.Disk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The light that a screensaver borrows comes back, whatever happens to the app. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class JmgoDreamLightTest {
    private static final String LOW = "R300G300B300C0", MIDDLE = "R400G350B380C0", HIGH = "R500G400B460C0";
    private static final LightTable TABLE = LightTable.parse("1\t300\t300\t300\t0\n2\t400\t350\t380\t0\n3\t500\t400\t460\t0\n");

    private final Application app = RuntimeEnvironment.getApplication();
    private final FakeShark hal = new FakeShark();
    private final DlpBrightness level = new DlpBrightness(hal, TABLE, new FirstLight(app), ms -> { }, hal.log::add);
    private final AtomicInteger done = new AtomicInteger();

    private JmgoDreamLight start(String boot) { return new JmgoDreamLight(app, level, boot, Runnable::run, Runnable::run); }

    @After public void over() { Screensaver.end("test"); }

    @Test public void itGoesDownAndComesBack() {
        hal.currents = HIGH;
        JmgoDreamLight light = start("boot 1");
        Screensaver.started("test");
        light.lower(1, done::incrementAndGet);
        assertThat(hal.currents).isEqualTo(LOW);
        assertThat(done.get()).isEqualTo(1);
        light.giveBack();
        assertThat(hal.currents).isEqualTo(HIGH);
        hal.calls.clear();
        light.giveBack();
        assertThat(hal.calls).isEmpty();
    }

    @Test public void itNeverGoesUp() {
        hal.currents = HIGH;
        level.read();
        hal.currents = MIDDLE;
        JmgoDreamLight light = start("boot 1");
        Screensaver.started("test");
        light.lower(3, done::incrementAndGet);
        light.lower(2, done::incrementAndGet);
        light.giveBack();
        assertThat(hal.currents).isEqualTo(MIDDLE);
        assertThat(hal.calls).isEmpty();
        assertThat(done.get()).isEqualTo(2);
    }

    @Test public void aRunThatIsOverLowersNothing() {
        hal.currents = HIGH;
        start("boot 1").lower(1, done::incrementAndGet);
        assertThat(hal.currents).isEqualTo(HIGH);
        assertThat(done.get()).isEqualTo(1);
    }

    @Test public void anAppThatDiedGivesItBackInTheSameBootAlone() {
        hal.currents = HIGH;
        JmgoDreamLight light = start("boot 1");
        Screensaver.started("test");
        light.lower(1, done::incrementAndGet);
        start("boot 2");
        assertThat(hal.currents).isEqualTo(LOW);
        start("boot 1");
        assertThat(hal.currents).isEqualTo(HIGH);
    }

    /** After a crash nobody would give it back, so the light stays as the user has it. */
    @Test public void withoutItsMarkTheLightStaysAsItIs() {
        hal.currents = HIGH;
        Disk disk = new Disk(app);
        JmgoDreamLight light = new JmgoDreamLight(disk, level, "boot 1", Runnable::run, Runnable::run);
        Screensaver.started("test");
        disk.full(true);
        light.lower(1, done::incrementAndGet);
        assertThat(hal.currents).isEqualTo(HIGH);
        assertThat(done.get()).isEqualTo(1);
        light.giveBack();
        assertThat(hal.calls).isEmpty();
        disk.full(false);
        light.lower(1, done::incrementAndGet);
        assertThat(hal.currents).isEqualTo(LOW);
        disk.powerCut();
        new JmgoDreamLight(disk, level, "boot 1", Runnable::run, Runnable::run);
        assertThat(hal.currents).isEqualTo(HIGH);
    }

    /** The app died during a screensaver, over a light that was brighter than at the start: all of it comes back when the guard has looked. */
    @Test public void aLevelAboveTheStartWaitsForTheGuard() {
        hal.currents = MIDDLE;
        level.room(3, 3);
        assertThat(level.set(3)).isTrue();
        JmgoDreamLight light = start("boot 1");
        Screensaver.started("test");
        light.lower(1, done::incrementAndGet);
        level.room(DlpBrightness.START, 3);
        light = start("boot 1");
        assertThat(hal.currents).isEqualTo(MIDDLE);
        level.room(3, 3);
        light.giveBack();
        assertThat(hal.currents).isEqualTo(HIGH);
        hal.calls.clear();
        light.giveBack();
        assertThat(hal.calls).isEmpty();
    }

    /** It was too hot meanwhile: he gets what there may be, and it is not asked for again. */
    @Test public void aHeldLightIsAllThatComesBack() {
        hal.currents = HIGH;
        level.room(3, 3);
        JmgoDreamLight light = start("boot 1");
        Screensaver.started("test");
        light.lower(1, done::incrementAndGet);
        level.room(3, 2);
        light.giveBack();
        assertThat(hal.currents).isEqualTo(MIDDLE);
        level.room(3, 3);
        light.giveBack();
        assertThat(hal.currents).isEqualTo(MIDDLE);
    }

    @Test public void aLightThatDidNotComeBackIsOwedStill() {
        hal.currents = HIGH;
        JmgoDreamLight light = start("boot 1");
        Screensaver.started("test");
        light.lower(1, done::incrementAndGet);
        hal.dead = true;
        light.giveBack();
        hal.dead = false;
        light.giveBack();
        assertThat(hal.currents).isEqualTo(HIGH);
    }
}
