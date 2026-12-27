// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/** Who is let in at the door of the child lock: what every app may know by itself ({@link LockSign}), and what the password opens ({@link Opening}). */
final class DoorRulesTest {
    private static final long NOW = 1_798_000_000_000L;
    private static final String BOOT = "3f1c", FILMS = "com.films", KIDS = "com.kids", HDMI1 = "input:org.lumen.tvinput/.HdmiInputService/HW1",
            HDMI2 = "input:org.lumen.tvinput/.HdmiInputService/HW2";

    private static ParentalState lock(Consumer<ParentalState> how) {
        ParentalState s = new ParentalState();
        s.setPin("UDLR");
        s.lockOn = true;
        how.accept(s);
        return s;
    }

    private static String sign(ParentalState s) { return LockSign.of(s, BOOT, false, false); }

    private static boolean open(String sign, String key) { return LockSign.open(sign, BOOT, key); }

    @Test void theSignLetsInWhateverTheRulesLetIn() {
        for (boolean on : new boolean[] {false, true}) for (boolean child : new boolean[] {false, true}) for (ControlRange range : ControlRange.values()) {
            ParentalState s = lock(x -> {
                x.lockOn = on;
                x.childMode = child;
                x.range = range;
                x.allowed.add(HDMI1);
            });
            for (String key : new String[] {FILMS, HDMI1, HDMI2, ParentalRules.HOME}) {
                assertWithMessage(on + " " + child + " " + range + " " + key).that(open(sign(s), key)).isEqualTo(!ParentalRules.needsPin(s, key));
            }
        }
    }

    /** Every app can read the sign: the apps that the parent has picked, the password and the use of the day are nobody's business. */
    @Test void theSignTellsNoMoreThanItHasTo() {
        ParentalState s = lock(x -> {
            x.childMode = true;
            x.usedToday = 41;
            x.dailyMin = 90;
            x.allowed.add(KIDS);
            x.allowed.add(HDMI1);
            x.allowed.add(HDMI2);
        });
        String sign = sign(s);
        assertThat(sign).doesNotContain(KIDS);
        assertThat(sign).doesNotContain(s.salt);
        assertThat(sign).doesNotContain(s.pinHash);
        assertThat(sign).doesNotContain("41");
        assertThat(sign).doesNotContain("90");
        assertWithMessage("a picked app is a question to Home").that(open(sign, KIDS)).isFalse();
        assertThat(open(sign, HDMI1)).isTrue();
        assertThat(open(sign, HDMI2)).isTrue();
        s.usedToday++;
        assertWithMessage("a minute of use writes no new sign").that(sign(s)).isEqualTo(sign);
    }

    @Test void whatIsNoSignIsNoYes() {
        for (String s : new String[] {null, "", "\n", LockSign.ASK, "lock=", "lock=2\n", "unlock=0\n", "lock=0x\n", "0"}) assertWithMessage(s).that(open(s, HDMI1)).isFalse();
        assertThat(open("lock=0\n", HDMI1)).isTrue();
    }

    /** Autostart can be faster than Lumen Home: what begins with the power on holds before Home has seen the start. */
    @Test void aNewStartIsKnownBeforeHomeHasSeenIt() {
        String child = sign(lock(s -> {
            s.bootChild = true;
            s.allowed.add(HDMI2);
        }));
        assertThat(LockSign.open(child, BOOT, HDMI1)).isTrue();
        assertThat(LockSign.open(child, "another", HDMI1)).isFalse();
        assertThat(LockSign.open(child, "another", HDMI2)).isTrue();

        ParentalState s = lock(x -> {
            x.bootPin = true;
            x.allowed.add(HDMI2);
        });
        assertWithMessage("the password of the power on is not typed yet").that(open(LockSign.of(s, BOOT, false, false), HDMI2)).isFalse();
        String typed = LockSign.of(s, BOOT, true, false);
        assertThat(open(typed, HDMI1)).isTrue();
        assertWithMessage("typed at the start before this one").that(LockSign.open(typed, "another", HDMI2)).isFalse();
        assertThat(LockSign.open(typed, "another", ParentalRules.HOME)).isTrue();
    }

    @Test void aTimeThatIsUsedUpHoldsForWhatIsPickedToo() {
        ParentalState s = lock(x -> {
            x.childMode = true;
            x.allowed.add(HDMI1);
        });
        String over = LockSign.of(s, BOOT, false, true);
        assertThat(open(over, HDMI1)).isFalse();
        assertThat(LockSign.limited(over)).isTrue();
        assertThat(LockSign.limited(LockSign.ASK)).isTrue();
        assertThat(LockSign.limited(sign(s))).isFalse();
        assertThat(LockSign.limited(null)).isFalse();
        assertThat(ParentalRules.asks(s, HDMI1, false, false)).isFalse();
        assertThat(ParentalRules.asks(s, HDMI1, true, false)).isTrue();
        assertThat(ParentalRules.asks(s, HDMI1, false, true)).isTrue();
        assertThat(ParentalRules.asks(s, ParentalRules.HOME, true, true)).isFalse();
        ParentalRules.lockOff(s);
        assertThat(ParentalRules.asks(s, HDMI2, true, true)).isFalse();
        assertThat(LockSign.of(s, BOOT, false, true)).isEqualTo("lock=0\n");
    }

    /** Lumen Core that came through the Store over an image whose Home has no door: what that Home tells is all there is. */
    @Test void anOlderHomeIsAskedForNothingThatItWouldHaveAsked() {
        String hdmi = ParentalRules.INPUT_PREFIX + "hdmi1";
        ParentalState s = new ParentalState();
        assertThat(ParentalRules.asksAnOlderHome(s, hdmi, NOW)).isFalse();
        s.lockOn = true;
        s.allowed.add(hdmi);
        assertThat(ParentalRules.asksAnOlderHome(s, hdmi, NOW)).isFalse();
        s.bootPin = true;                                             // picked by the parent, and still behind the password of the power on
        assertThat(ParentalRules.asksAnOlderHome(s, hdmi, NOW)).isTrue();
        s.bootPin = false;
        s.childMode = true;
        s.dailyMin = 30;
        s.usedToday = 30;                                             // the day is used up: what is picked asks too
        assertThat(ParentalRules.asksAnOlderHome(s, hdmi, NOW)).isTrue();
        s.usedToday = 29;
        assertThat(ParentalRules.asksAnOlderHome(s, hdmi, NOW)).isFalse();
        s.restUntil = NOW + 60_000;
        assertThat(ParentalRules.asksAnOlderHome(s, hdmi, NOW)).isTrue();
    }

    @Test void thePasswordLetsInOnceAndForThatOneInput() {
        Opening o = new Opening();
        assertThat(o.take(HDMI1, 0)).isFalse();
        o.give(HDMI1, 1_000);
        assertWithMessage("whoever starts it is no viewer").that(o.lasts(HDMI1)).isFalse();
        assertThat(o.take(HDMI2, 1_001)).isFalse();
        assertThat(o.take(null, 1_001)).isFalse();
        assertThat(o.take(HDMI1, 1_002)).isTrue();
        assertWithMessage("the opening lasts, also longer than an entry waits").that(o.take(HDMI1, 9_000_000)).isTrue();
        assertThat(o.lasts(HDMI1)).isTrue();
        o.end();
        assertThat(o.take(HDMI1, 1_003)).isFalse();
        assertThat(o.lasts(null)).isFalse();
    }

    @Test void anEntryThatNobodyTookIsOver() {
        Opening o = new Opening();
        o.give(HDMI1, 0);
        assertThat(o.take(HDMI1, Opening.TAKE_MS)).isFalse();
        assertWithMessage("and stays so").that(o.take(HDMI1, 1)).isFalse();
        o.give(HDMI1, 0);
        assertThat(o.take(HDMI1, Opening.TAKE_MS - 1)).isTrue();
    }

    /** An entry that was not needed, for the input was free then, must not outlive the change that closes it. */
    @Test void aChangeOfTheLockTakesAnUnusedEntryBack() {
        Opening o = new Opening();
        o.give(HDMI1, 0);
        o.close();
        assertThat(o.take(HDMI1, 1)).isFalse();
        o.give(HDMI1, 0);
        assertThat(o.take(HDMI1, 1)).isTrue();
        o.close();
        assertThat(o.lasts(HDMI1)).isFalse();
    }

    @Test void somethingElseEndsTheOpening() {
        Opening o = new Opening();
        o.give(HDMI1, 0);
        o.take(HDMI1, 1);
        o.give(FILMS, 2);
        assertWithMessage("an app was opened with the password").that(o.lasts(HDMI1)).isFalse();
        o.give(HDMI1, 0);
        o.take(HDMI1, 1);
        o.give(HDMI1, 2);
        assertWithMessage("the same once more").that(o.lasts(HDMI1)).isTrue();
        o.end(HDMI2);
        assertThat(o.lasts(HDMI1)).isTrue();
        o.end(HDMI1);
        assertThat(o.lasts(HDMI1)).isFalse();
        o.give(HDMI2, 5);
        o.end();
        assertWithMessage("Home was in front for a moment on the way from the password to the viewer").that(o.take(HDMI2, 6)).isTrue();
    }
}
