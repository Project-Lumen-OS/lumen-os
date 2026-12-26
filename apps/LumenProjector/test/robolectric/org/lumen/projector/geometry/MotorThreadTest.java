// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** The motor of a held key on a clock that the test moves: that it always stops, and that a stop nobody takes does not keep the projector busy for ever. */
@RunWith(RobolectricTestRunner.class)
public final class MotorThreadTest {
    private static final long TWO_MINUTES = 120_000, AN_HOUR = 3_600_000;

    private final List<String> sent = new ArrayList<>();
    private final OwedCalls disk = new OwedCalls(new OwedCalls.Memory(), (key, e) -> { });
    private boolean loses;

    /** A motor whose owner does something of its own after a stop, as the lens shift. */
    private final class Motor {
        final HeldMotor motor;
        final MotorThread thread;

        Motor(String name) {
            motor = new HeldMotor(new HeldMotor.Drive() {
                @Override public void start(int way) throws Exception { send(name + " " + way); }

                @Override public void stop() throws Exception { send(name + " stop"); }
            }, disk.mark(name), HeldMotor.Written.AFTER_THE_START);
            thread = new MotorThread(new Handler(Looper.getMainLooper()), motor, "test", name, () -> { if (motor.timeUp()) sent.add(name + " rests"); });
        }

        void press(int way) { thread.post("press", () -> motor.press(way)); }

        void release() { thread.post("stop", motor::stop); }
    }

    private void send(String call) throws IOException {
        sent.add(call);
        if (loses) throw new IOException("lost");
    }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private List<String> sent() {
        List<String> out = new ArrayList<>(sent);
        sent.clear();
        return out;
    }

    @Test public void aKeyThatFallsSilentStopsTheMotor() {
        Motor focus = new Motor("focus");
        focus.press(1);
        for (int i = 0; i < 20; i++) {
            pass(500);
            focus.thread.feed();
        }
        assertThat(sent()).containsExactly("focus 1");
        pass(HeldMotor.WATCHDOG_MS);
        assertThat(sent()).containsExactly("focus stop", "focus rests").inOrder();
        pass(AN_HOUR);
        assertThat(sent()).isEmpty();
    }

    /** The service answers nothing or refuses: tries for two minutes, and then rest. */
    @Test public void aStopThatNobodyTakesEndsWithTheWayOfTheMotor() {
        Motor focus = new Motor("focus");
        focus.press(1);
        pass(0);
        loses = true;
        focus.release();
        pass(10_000);
        assertThat(sent()).hasSize(1 + 1 + HeldMotor.QUICK_RETRIES);
        assertThat(focus.motor.moving()).isTrue();
        pass(TWO_MINUTES);
        assertThat(sent()).hasSize(HeldMotor.SLOW_RETRIES);
        assertThat(focus.motor.moving()).isFalse();
        assertThat(shadowOf(Looper.getMainLooper()).isIdle()).isTrue();
        pass(AN_HOUR);
        assertThat(sent()).isEmpty();
        assertThat(focus.motor.running()).isTrue();                    // owed: whoever comes next sends it
        loses = false;
        focus.release();
        pass(0);
        assertThat(sent()).containsExactly("focus stop");
        assertThat(focus.motor.running()).isFalse();
    }

    /** The screen goes off, the vendor starts again: every motor that may run stops, and one that stands is left alone. */
    @Test public void whateverMayRunStopsAndNothingElse() {
        Motor focus = new Motor("focus"), lens = new Motor("lens"), head = new Motor("head");
        focus.press(1);
        lens.press(3);
        pass(0);
        loses = true;
        lens.release();
        pass(AN_HOUR);
        assertThat(lens.motor.moving()).isFalse();
        loses = false;
        focus.press(0);
        pass(0);
        sent();
        MotorThread.stopAll("the vendor is there");
        pass(0);
        assertThat(sent()).containsExactly("focus stop", "focus rests", "lens stop", "lens rests").inOrder();
        assertThat(head.motor.running()).isFalse();
        MotorThread.stopAll("screen off");
        pass(AN_HOUR);
        assertThat(sent()).isEmpty();
    }

    /** With the first process went the key up, with the service its stop. */
    @Test public void theNextProcessStopsTheMotorAsSoonAsTheVendorIsThere() {
        new Motor("lens").press(1);
        pass(0);
        sent();
        Motor next = new Motor("lens");
        loses = true;
        MotorThread.stopAll("start");
        pass(AN_HOUR);
        loses = false;
        sent();
        MotorThread.stopAll("the vendor is there");
        pass(0);
        assertThat(sent()).contains("lens stop");
        assertThat(next.motor.running()).isFalse();
    }
}
