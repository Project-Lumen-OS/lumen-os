// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.projector.geometry.HeldMotor.Written;

/** A motor without a timeout of its own: every way out of a held key is a stop, also when calls get lost. */
public final class HeldMotorTest {
    private final List<String> sent = new ArrayList<>();
    private boolean lost, diskFull;
    private final OwedCalls owed = new OwedCalls(new OwedCalls.Memory(), (key, e) -> { });
    private final HeldMotor.Mark disk = owed.mark("motor");
    /** The mark of the motor, written down with the calls. */
    private final HeldMotor.Mark mark = new HeldMotor.Mark() {
        @Override public boolean owed() { return disk.owed(); }

        @Override public boolean owe() {
            sent.add("owed");
            return disk.owe() && !diskFull;
        }

        @Override public void paid() {
            sent.add("paid");
            disk.paid();
        }
    };

    private final HeldMotor.Drive drive = new HeldMotor.Drive() {
        @Override public void start(int way) throws Exception { send("start " + way); }

        @Override public void stop() throws Exception { send("stop"); }
    };
    private final HeldMotor motor = new HeldMotor(drive, disk, Written.AFTER_THE_START);

    private void send(String call) throws IOException {
        sent.add(call);
        if (lost) throw new IOException("lost");
    }

    @Test
    public void repeatsSendNothingAndFeedTheWatchdog() throws Exception {
        assertThat(motor.timer()).isEqualTo(-1);
        assertThat(motor.way()).isEqualTo(-1);
        motor.press(1);
        assertThat(motor.way()).isEqualTo(1);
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
        assertThat(motor.timeUp()).isFalse();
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

    /** Nobody else stops the motor, so the retries only become slower. */
    @Test
    public void aLostStopIsNeverGivenUp() throws Exception {
        motor.press(1);
        lost = true;
        assertThrows(IOException.class, motor::stop);
        for (int i = 1; i < HeldMotor.QUICK_RETRIES; i++) {
            assertThat(motor.timer()).isEqualTo(HeldMotor.RETRY_MS);
            assertThrows(IOException.class, motor::timeUp);
        }
        assertThat(motor.stopLost()).isEqualTo(HeldMotor.QUICK_RETRIES);
        assertThrows(IOException.class, motor::timeUp);
        assertThat(motor.timer()).isEqualTo(HeldMotor.SLOW_RETRY_MS);
        assertThrows(IOException.class, motor::stop);                  // a key up begins the quick ones again
        assertThat(motor.timer()).isEqualTo(HeldMotor.RETRY_MS);
        lost = false;
        assertThat(motor.timeUp()).isTrue();
        assertThat(motor.stopLost()).isEqualTo(0);
    }

    @Test
    public void theMarkCoversTheMotorOnBothSides() throws Exception {
        HeldMotor before = new HeldMotor(drive, mark, Written.BEFORE_THE_START);
        before.press(1);
        before.stop();
        assertThat(sent).containsExactly("owed", "start 1", "stop", "paid").inOrder();
        sent.clear();
        HeldMotor after = new HeldMotor(drive, mark, Written.AFTER_THE_START);
        after.press(1);
        after.stop();
        assertThat(sent).containsExactly("start 1", "owed", "stop", "paid").inOrder();
    }

    /** A full disk: no later process could stop the motor. */
    @Test
    public void withoutAMarkTheMotorDoesNotRun() throws Exception {
        diskFull = true;
        HeldMotor before = new HeldMotor(drive, mark, Written.BEFORE_THE_START);
        assertThrows(HeldMotor.NotWritten.class, () -> before.press(1));
        assertThat(sent).containsExactly("owed", "paid").inOrder();
        assertThat(before.running()).isFalse();
        assertThat(before.timer()).isEqualTo(-1);
        sent.clear();
        HeldMotor after = new HeldMotor(drive, mark, Written.AFTER_THE_START);
        assertThrows(HeldMotor.NotWritten.class, () -> after.press(1));
        assertThat(sent).containsExactly("start 1", "owed", "stop", "paid").inOrder();
        assertThat(after.running()).isFalse();
    }

    @Test
    public void theNextProcessStopsWhatADeadOneLeftRunning() throws Exception {
        motor.press(1);
        HeldMotor next = new HeldMotor(drive, disk, Written.AFTER_THE_START);
        assertThat(next.moving()).isFalse();
        assertThat(next.running()).isTrue();
        assertThat(next.stop()).isTrue();
        assertThat(next.stop()).isFalse();
        assertThat(sent).containsExactly("start 1", "stop").inOrder();
    }

    @Test
    public void aVendorThatIsGoneIsLeftAloneButStaysOwed() throws Exception {
        motor.press(1);
        motor.gone();
        assertThat(motor.timer()).isEqualTo(-1);
        assertThat(motor.moving()).isFalse();
        assertThat(motor.stop()).isTrue();                             // the next connection
        assertThat(sent).containsExactly("start 1", "stop").inOrder();
    }
}
