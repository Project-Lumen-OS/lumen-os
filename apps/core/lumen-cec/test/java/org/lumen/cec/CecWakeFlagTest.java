// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.cec;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The vendor's own "turn on with an HDMI device" flag, against the stock facts it is built from:
 * <ul>
 *   <li>newsettings SignalRepository: setDeviceAutoStart(z) writes the flag and both switches of Android, setCEC(false) writes it off.
 *       Nothing there writes at a start; the vendor's TV service writes its stored value at every start of its own.</li>
 *   <li>The vendor's HDMI-CEC HAL reads the flag for every received frame and drops a {@code <Standby>} (0x36) while it is off.</li>
 *   <li>libporting PlatformSys::setCecWakeUp arms the wake of the PM at the call; no step of the vendor's suspend or power off touches
 *       it, so a projector that is powered off with the flag on can be turned on by HDMI-CEC.</li>
 * </ul>
 */
final class CecWakeFlagTest {
    /** The flag of a vendor that may be down. */
    private static final class Fake implements CecWakeFlag.Vendor {
        boolean flag, up = true, readable = true;
        final List<Boolean> writes = new ArrayList<>();

        Fake(boolean flag) { this.flag = flag; }

        @Override public boolean read() throws Exception {
            if (!up || !readable) throw new Exception("HAL not connected");
            return flag;
        }

        @Override public void write(boolean on) throws Exception {
            if (!up) throw new Exception("HAL not connected");
            flag = on;
            writes.add(on);
        }
    }

    private static final class Marks implements CecWakeFlag.Marks {
        boolean held;
        Boolean kept;
        /** The disk takes no mark. */
        boolean refuses;

        @Override public boolean held() { return held; }

        @Override public boolean setHeld(boolean h) {
            if (!refuses) held = h;
            return !refuses;
        }

        @Override public Boolean kept() { return kept; }

        @Override public boolean setKept(Boolean on) {
            if (!refuses) kept = on;
            return !refuses;
        }
    }

    private final List<String> log = new ArrayList<>();
    private final Marks marks = new Marks();

    private boolean start(Fake v, Boolean master, Boolean wake) { return CecWakeFlag.atStart(v, marks, master, wake, "start", log); }

    @Test void itIsOnExactlyWhileBothSwitchesAre() {
        assertThat(CecWakeFlag.wanted(true, true)).isTrue();
        assertThat(CecWakeFlag.wanted(false, true)).isFalse();
        assertThat(CecWakeFlag.wanted(true, false)).isFalse();
        assertThat(CecWakeFlag.wanted(false, false)).isFalse();
    }

    @Test void aSwitchThatCannotBeReadWritesNothing() {
        Fake v = new Fake(true);
        assertThat(CecWakeFlag.follow(v, null, true, "x", log)).isFalse();
        assertThat(CecWakeFlag.follow(v, true, null, "x", log)).isFalse();
        assertThat(CecWakeFlag.catchUp(v, true, null, "x", log)).isFalse();
        assertThat(start(v, null, true)).isFalse();
        assertThat(v.writes).isEmpty();
        assertThat(CecWakeFlag.follow(null, true, true, "a projector without the flag", log)).isFalse();
    }

    @Test void aWriteThatFailsIsReported() {
        Fake v = new Fake(false);
        assertThat(CecWakeFlag.follow(v, true, true, "x", log)).isTrue();
        v.up = false;
        assertThat(CecWakeFlag.follow(v, true, false, "x", log)).isFalse();
        assertThat(log.get(1)).contains("FAILED");
        assertThat(v.flag).isTrue();
    }

    @Test void aSwitchChangedElsewhereIsWrittenOnlyIfTheFlagDiffers() {
        Fake v = new Fake(true);
        assertThat(CecWakeFlag.catchUp(v, true, true, "x", log)).isTrue();
        assertThat(v.writes).isEmpty();
        assertThat(CecWakeFlag.catchUp(v, false, true, "x", log)).isTrue();
        assertThat(v.writes).containsExactly(false);
        v.readable = false;
        assertWithMessage("a flag that cannot be read is written").that(CecWakeFlag.catchUp(v, false, true, "x", log)).isTrue();
        assertThat(v.writes).containsExactly(false, false);
    }

    @Test void everyStartWritesWhatTheSwitchesSayNow() {
        Fake v = new Fake(false);
        assertThat(start(v, true, true)).isTrue();
        assertThat(start(v, true, true)).isTrue();
        assertThat(start(v, true, false)).isTrue();
        assertThat(v.writes).containsExactly(true, true, false).inOrder();
    }

    @Test void aPowerOffTurnsItOffUntilTheNextStart() {
        Fake v = new Fake(true);
        assertThat(CecWakeFlag.holdOff(v, marks, log)).isTrue();
        assertWithMessage("no cold start by HDMI-CEC").that(v.flag).isFalse();
        assertThat(marks.held).isTrue();
        v.up = false;
        assertThat(start(v, true, true)).isFalse();
        assertWithMessage("held until a start goes through").that(marks.held).isTrue();
        v.up = true;
        assertThat(start(v, true, true)).isTrue();
        assertThat(v.flag).isTrue();
        assertThat(marks.held).isFalse();
        assertWithMessage("given back once").that(CecWakeFlag.release(v, marks, true, false, log)).isFalse();
        assertThat(v.flag).isTrue();
    }

    @Test void aPowerOffThatCannotReachTheVendorIsStillGivenBack() {
        Fake v = new Fake(true);
        v.up = false;
        assertThat(CecWakeFlag.holdOff(v, marks, log)).isFalse();
        v.up = true;
        assertThat(start(v, true, false)).isTrue();
        assertThat(v.flag).isFalse();
        assertThat(marks.held).isFalse();
    }

    // ------------------------------------------------------------------ the page of the family writes the flag

    @Test void aFlagOfThePageComesBackAsItWas() {
        for (boolean was : new boolean[] {true, false}) {
            Fake v = new Fake(was);
            CecWakeFlag.holdOffKeeping(v, marks, log);
            CecWakeFlag.holdOffKeeping(v, marks, log);              // a second broadcast must not keep the off of the first
            assertThat(v.flag).isFalse();
            assertWithMessage("whatever the switches of Android say").that(CecWakeFlag.releaseKept(v, marks, !was, !was, log)).isTrue();
            assertThat(v.flag).isEqualTo(was);
            assertThat(marks.held).isFalse();
            assertThat(marks.kept).isNull();
        }
    }

    /** Nobody else knows what the flag was, so without the mark it is left alone. */
    @Test void aFlagWhoseValueIsNotKeptIsLeftAlone() {
        Fake v = new Fake(true);
        marks.refuses = true;
        assertThat(CecWakeFlag.holdOffKeeping(v, marks, log)).isFalse();
        assertThat(v.flag).isTrue();
        assertThat(v.writes).isEmpty();
        marks.refuses = false;
        assertThat(CecWakeFlag.holdOffKeeping(v, marks, log)).isTrue();
        assertThat(v.flag).isFalse();
        assertThat(CecWakeFlag.releaseKept(v, marks, true, true, log)).isTrue();
        assertThat(v.flag).isTrue();
    }

    @Test void aFlagThatCouldNotBeReadComesBackByTheSwitches() {
        Fake v = new Fake(true);
        v.readable = false;
        CecWakeFlag.holdOffKeeping(v, marks, log);
        assertThat(marks.kept).isNull();
        assertThat(CecWakeFlag.releaseKept(v, marks, true, true, log)).isTrue();
        assertThat(v.flag).isTrue();
    }

    @Test void aKeptFlagWaitsForTheVendor() {
        Fake v = new Fake(true);
        CecWakeFlag.holdOffKeeping(v, marks, log);
        v.up = false;
        assertThat(CecWakeFlag.releaseKept(v, marks, true, true, log)).isFalse();
        assertThat(marks.held).isTrue();
        assertThat(marks.kept).isTrue();
        v.up = true;
        assertThat(CecWakeFlag.releaseKept(v, marks, true, true, log)).isTrue();
        assertWithMessage("nothing without a power off").that(CecWakeFlag.releaseKept(v, marks, true, true, log)).isFalse();
    }

    // ------------------------------------------------------------------ "Alice, turn off" of a report

    private static final Pattern RECEIVED = Pattern.compile("CEC_HAL : gmtv callback: RX_CEC_MSG, info is size:\\d+,initiator:(\\d+),destination:(\\d+),opcode:(\\d+)");
    private static final Pattern PASSED_ON = Pattern.compile("HDMI    : \\[R\\]:<[^>]+> ([0-9A-F]{2}:[0-9A-F]{2})");

    /** What the vendor's HAL gives to Android of the received frames. */
    private static List<String> passed(List<int[]> frames, boolean flag) {
        List<String> out = new ArrayList<>();
        for (int[] f : frames) if (f[2] != 0x36 || flag) out.add(String.format("%X%X:%02X", f[0], f[1], f[2]));
        return out;
    }

    /** With the flag off, as it was on that projector, the two orders of the speaker never reached Android. */
    @Test void withTheFlagTheOrderToTurnOffReachesAndroid() throws IOException {
        List<int[]> frames = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String l : Files.readAllLines(Path.of(System.getProperty("fixtures"), "report_standby.txt"))) {
            if (l.startsWith("#")) continue;
            Matcher r = RECEIVED.matcher(l), p = PASSED_ON.matcher(l);
            if (r.find()) frames.add(new int[] {Integer.parseInt(r.group(1)), Integer.parseInt(r.group(2)), Integer.parseInt(r.group(3))});
            if (p.find()) seen.add(p.group(1));
        }
        assertThat(passed(frames, false)).isEqualTo(seen);
        Fake v = new Fake(false);
        start(v, true, true);
        List<String> now = passed(frames, v.flag);
        assertThat(now).hasSize(seen.size() + 2);
        assertThat(now.stream().filter("B0:36"::equals).count()).isEqualTo(2);
    }
}
