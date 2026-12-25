// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** A motor without a timeout of its own: every way out of a held key is a stop, also when calls get lost. */
public final class HeldMotorTest {
    private final List<String> sent = new ArrayList<>();
    private boolean lost;

    private final HeldMotor motor = new HeldMotor(new HeldMotor.Drive() {
        @Override public void start(int way) throws Exception { send("start " + way); }

        @Override public void stop() throws Exception { send("stop"); }
    });

    private void send(String call) throws IOException {
        sent.add(call);
        if (lost) throw new IOException("lost");
    }

    @Test
    public void repeatsSendNothingAndFeedTheWatchdog() throws Exception {
        assertThat(motor.timer()).isEqualTo(-1);
        motor.press(1);
        assertThat(motor.timer()).isEqualTo(HeldMotor.WATCHDOG_MS);
        assertThat(motor.feed()).isTrue();
        motor.press(1);
        assertThat(motor.stop()).isTrue();
        assertThat(sent).containsExactly("start 1", "stop").inOrder();
        assertThat(motor.moving()).isFalse();
        assertThat(motor.timer()).isEqualTo(-1);
        assertThat(motor.feed()).isFalse();
    }

    /** A stop while nothing runs would end an autofocus of the vendor. */
    @Test
    public void nothingRunningMeansNoStop() throws Exception {
        assertThat(motor.stop()).isFalse();
        motor.timeUp();
        assertThat(sent).isEmpty();
    }

    @Test
    public void theOtherWayGoesOutAtOnce() throws Exception {
        motor.press(0);
        motor.press(1);
        motor.stop();
        assertThat(sent).containsExactly("start 0", "start 1", "stop").inOrder();
    }

    @Test
    public void withoutAKeyUpTheWatchdogStops() throws Exception {
        motor.press(1);
        motor.timeUp();
        assertThat(sent).containsExactly("start 1", "stop").inOrder();
        assertThat(motor.moving()).isFalse();
    }

    @Test
    public void aLostStartStillGetsItsStop() throws Exception {
        lost = true;
        assertThrows(IOException.class, () -> motor.press(1));
        assertThat(motor.moving()).isTrue();
        assertThat(motor.timer()).isEqualTo(HeldMotor.WATCHDOG_MS);
        lost = false;
        assertThat(motor.stop()).isTrue();
    }

    @Test
    public void aLostStopGoesOutAgainAndRepeatsDoNotDelayIt() throws Exception {
        motor.press(1);
        lost = true;
        assertThrows(IOException.class, motor::stop);
        assertThat(motor.timer()).isEqualTo(HeldMotor.RETRY_MS);
        assertThat(motor.feed()).isFalse();
        assertThat(motor.timer()).isEqualTo(HeldMotor.RETRY_MS);
        lost = false;
        motor.timeUp();
        assertThat(motor.moving()).isFalse();
        assertThat(motor.timer()).isEqualTo(-1);
    }

    @Test
    public void theRetriesEndAndAKeyUpBeginsThemAgain() throws Exception {
        motor.press(1);
        lost = true;
        assertThrows(IOException.class, motor::stop);
        int again = 0;
        while (motor.timer() >= 0) {
            assertThrows(IOException.class, motor::timeUp);
            again++;
        }
        assertThat(again).isEqualTo(HeldMotor.RETRIES);
        assertThat(motor.moving()).isTrue();                           // still owed: the next stop tries again
        assertThrows(IOException.class, motor::stop);
        assertThat(motor.timer()).isEqualTo(HeldMotor.RETRY_MS);
    }
}
