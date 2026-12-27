// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** "Turn off screen" (LampOff): the row, the power key that gives the light back and never sleeps, the focus keys, a sleep, a restart and a reboot. */
final class LampOffTest {
    /** Records the light calls, the off call answers with {@code reads}. */
    private static final class FakeLight implements LampOff.Light {
        final List<String> calls = new ArrayList<>();
        boolean reads = true;
        @Override public void off(java.util.function.Consumer<Boolean> done) { calls.add("off"); done.accept(reads); }
        /** The device does not take the light on. */
        boolean deaf;
        Runnable lit;
        @Override public void on(Runnable lit) {
            calls.add("on");
            this.lit = lit;
            if (!deaf) lit.run();
        }
    }

    /** A mark as the preferences would keep it: the boot it was set in. */
    private static final class FakeMark implements LampOff.Marker {
        String saved = "", boot = "b1";
        @Override public boolean thisBoot() { return boot.equals(saved); }
        @Override public boolean earlierBoot() { return !saved.isEmpty() && !boot.equals(saved); }
        boolean full, slow;
        Runnable answer;
        @Override public void keep(java.util.function.Consumer<Boolean> kept) {
            if (!full) saved = boot;
            answer = () -> kept.accept(!full);
            if (!slow) answer.run();
        }
        @Override public void clear() { saved = ""; }
    }

    private final FakeLight l = new FakeLight();
    private final FakeMark m = new FakeMark();
    private final LampOff o = new LampOff(l, m);

    private static boolean power(LampOff o, boolean down, int repeat, long downTime) {
        return o.eats(LampOffKey.POWER, down, repeat, downTime);
    }

    @Test void withTheLightOnNothingIsTaken() {
        o.restore();
        assertWithMessage("a fresh boot sends nothing").that(!o.isOff() && l.calls.isEmpty()).isTrue();
        assertWithMessage("the power key is the device's while the light is on").that(!power(o, true, 0, 1) && !power(o, false, 0, 1)).isTrue();
        assertWithMessage("focus keys work while the light is on").that(o.eats(LampOffKey.FOCUS, true, 0, 2)).isFalse();
    }

    @Test void theRowTurnsTheLightOffAndOnlyTheFocusKeysAreEaten() {
        boolean[] got = new boolean[1];
        o.turnOff(ok -> got[0] = ok);
        assertWithMessage("the row turns the light off").that(got[0] && o.isOff() && l.calls.equals(List.of("off"))).isTrue();
        assertWithMessage("the off light is marked for this boot").that(m.thisBoot()).isTrue();
        assertWithMessage("other keys go on as usual (stock)").that(o.eats(LampOffKey.OTHER, true, 0, 3)).isFalse();
        assertWithMessage("other keys leave the light off (stock)").that(o.isOff()).isTrue();
        assertWithMessage("focus keys are eaten (stock)").that(o.eats(LampOffKey.FOCUS, true, 0, 4) && o.eats(LampOffKey.FOCUS, false, 0, 4)).isTrue();
    }

    @Test void onePressOfThePowerKeyGivesTheLightBackAndNothingElse() {
        o.turnOff(ok -> { });
        assertWithMessage("the power DOWN is eaten").that(power(o, true, 0, 10)).isTrue();
        assertWithMessage("the power key gives the light back").that(!o.isOff() && l.calls.equals(List.of("off", "on"))).isTrue();
        assertWithMessage("the mark is cleared").that(!m.thisBoot() && !m.earlierBoot()).isTrue();
        assertWithMessage("holding that press never reaches the sleep").that(power(o, true, 1, 10) && power(o, true, 20, 10)).isTrue();
        assertWithMessage("the UP of that press is eaten (no power menu)").that(power(o, false, 0, 10)).isTrue();
        assertWithMessage("the next power press is the device's again").that(!power(o, true, 0, 11) && !power(o, false, 0, 11)).isTrue();
        assertWithMessage("one press sends one light-on").that(l.calls.size()).isEqualTo(2);

        o.turnOff(ok -> { });
        assertWithMessage("a repeat of a press that began before the light went off is the device's").that(power(o, true, 5, 12)).isFalse();
        assertWithMessage("...and leaves the light off").that(o.isOff()).isTrue();
    }

    @Test void aSleepEndsIt() {
        o.turnOff(ok -> { });
        o.onSleep();
        assertWithMessage("a sleep ends the light-off state and its mark").that(!o.isOff() && !m.thisBoot()).isTrue();
        assertWithMessage("the power key wakes / sleeps as usual after that").that(power(o, true, 0, 20)).isFalse();
        int n = l.calls.size();
        o.onSleep();
        assertWithMessage("a sleep with the light on changes nothing").that(l.calls.size() == n && !o.isOff()).isTrue();
    }

    @Test void aLightThatStayedOnIsNotMarked() {
        l.reads = false;
        boolean[] got = new boolean[] {true};
        o.turnOff(ok -> got[0] = ok);
        assertWithMessage("a failed light-off changes nothing").that(!got[0] && !o.isOff() && !m.thisBoot()).isTrue();
    }

    /** An app that starts again would leave the projector dark, so it is not darkened. */
    @Test void withoutItsMarkTheLightStaysOn() {
        m.full = true;
        boolean[] got = new boolean[] {true};
        o.turnOff(ok -> got[0] = ok);
        assertWithMessage("the row says that it did not work").that(got[0]).isFalse();
        assertWithMessage("nothing was sent").that(l.calls).isEmpty();
        assertWithMessage("no key is eaten").that(o.isOff() || o.eats(LampOffKey.FOCUS, true, 0, 4)).isFalse();
    }

    @Test void theMarkIsThereBeforeTheLightGoes() {
        m.slow = true;
        o.turnOff(ok -> { });
        assertWithMessage("the disk has not answered").that(l.calls.isEmpty() && !o.isOff()).isTrue();
        m.answer.run();
        assertWithMessage("now it goes").that(l.calls.equals(List.of("off")) && o.isOff()).isTrue();
    }

    /** The standby has the light by now: an off that comes behind it would stay for the wake. */
    @Test void aSleepBeforeTheDiskAnswersEndsItToo() {
        m.slow = true;
        boolean[] got = new boolean[] {true};
        o.turnOff(ok -> got[0] = ok);
        o.onSleep();
        m.answer.run();
        assertWithMessage("nothing is sent and nothing is owed").that(!got[0] && l.calls.isEmpty() && !o.isOff() && !m.thisBoot()).isTrue();
    }

    @Test void theMarkStaysUntilTheLightIsBack() {
        l.deaf = true;
        o.turnOff(ok -> { });
        o.turnOn();
        assertWithMessage("not back yet").that(!o.isOff() && m.thisBoot()).isTrue();
        LampOff again = new LampOff(l, m);
        again.restore();
        assertWithMessage("an app that starts again still has the power key for it").that(again.isOff()).isTrue();
        l.lit.run();
        assertWithMessage("back").that(m.thisBoot()).isFalse();
    }

    /** Off, on and off again: what the device says of the light in between belongs to the past. */
    @Test void aLightThatComesLateClearsNoNewMark() {
        l.deaf = true;
        o.turnOff(ok -> { });
        o.turnOn();
        Runnable late = l.lit;
        o.turnOff(ok -> { });
        late.run();
        assertWithMessage("off, and marked").that(o.isOff() && m.thisBoot()).isTrue();
    }

    @Test void aRestartOfTheAppKeepsIt() {
        o.turnOff(ok -> { });
        LampOff again = new LampOff(l, m);
        again.restore();
        assertWithMessage("a restart in the same boot keeps the light-off state").that(again.isOff()).isTrue();
        assertWithMessage("...and the power key still gives the light back").that(power(again, true, 0, 30)).isTrue();
    }

    @Test void aRebootGivesTheLightBackOnce() {
        o.turnOff(ok -> { });
        m.boot = "b2";
        LampOff boot2 = new LampOff(l, m);
        int n = l.calls.size();
        boot2.restore();
        assertWithMessage("a reboot never keeps the light off").that(boot2.isOff()).isFalse();
        assertWithMessage("a mark from an earlier boot gives the light back").that(l.calls.size() == n + 1 && l.calls.get(n).equals("on")).isTrue();
        assertWithMessage("...and is cleared").that(!m.earlierBoot() && !m.thisBoot()).isTrue();
        boot2.restore();
        assertWithMessage("only once").that(l.calls.size() == n + 1).isTrue();
    }
}
