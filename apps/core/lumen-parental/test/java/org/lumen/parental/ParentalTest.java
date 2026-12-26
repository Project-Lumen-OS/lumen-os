// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Random;

import org.junit.jupiter.api.Test;

/** The parental lock: its state as a text, who asks for the password, the time limits, the password, the writes of the menu's page. */
final class ParentalTest {
    private static void ok(String what, boolean v) {
        assertWithMessage(what).that(v).isTrue();
    }

    /** Child mode with one app, 20 minutes at a time and 60 a day. */
    private static ParentalState child() {
        ParentalState s = new ParentalState();
        s.setPin("UDLR");
        s.lockOn = true;
        s.childMode = true;
        s.allowed.add("com.kids.app");
        s.sessionMin = 20;
        s.dailyMin = 60;
        return ParentalState.decode(s.encode());
    }

    @Test void theDefaultsAreThoseOfTheStock() {
        ParentalState s = new ParentalState();
        ok("defaults are stock: lock off, child range, no limits", !s.lockOn && s.range == ControlRange.CHILD_ONLY
                && s.sessionMin == 0 && s.dailyMin == 0 && !s.bootPin && !s.hasPin());
        ok("stock session list", java.util.Arrays.equals(ParentalState.SESSION_MIN, new int[]{0, 20, 30, 40, 50, 60}));
    }

    @Test void thePasswordIsKeptAsAHash() {
        ParentalState s = new ParentalState();
        s.setPin("UDLR");
        ok("the password matches only itself", s.pin("UDLR") && !s.pin("UDRL") && !s.pin("UDL") && !s.pin(null));
        ok("only the hash is kept", !s.encode().contains("UDLR"));
        ParentalState other = new ParentalState();
        other.setPin("UDLR");
        ok("the same password of two projectors is kept as two texts", s.salt.length() == 32 && !s.salt.equals(other.salt) && !s.pinHash.equals(other.pinHash));
        // what is kept on the projectors of today has to open tomorrow
        assertWithMessage("the hash").that(PinCode.hash("00ff", "UDLR")).isEqualTo("95381f3d7114dd904d386cd23d5adcfc3d7a5cfba673d3e920d193ee69181781");
    }

    @Test void theStateReadsBackFromItsText() {
        ParentalState d = child();
        ok("round trip", d.lockOn && d.childMode && d.allowed.contains("com.kids.app") && d.sessionMin == 20
                && d.dailyMin == 60 && d.pin("UDLR"));
        ok("a lock without a password reads as off", !ParentalState.decode("lock=1\n").lockOn);
        ok("a value off the lists reads as no limit", ParentalState.decode("session=33\ndaily=7\n").sessionMin == 0
                && ParentalState.decode("session=33\ndaily=7\n").dailyMin == 0);
        ok("garbage is ignored", ParentalState.decode("x\n=1\nday=abc\n") != null);
        ok("a range that is none is the one of the stock", ParentalState.decode("range=nowhere\n").range == ControlRange.CHILD_ONLY);
        ok("nothing kept yet: the defaults", !ParentalState.decode(null).lockOn);
    }

    /** A restart in the middle of the day must not give the child a new one. */
    @Test void theUseOfTheDayIsKept() {
        ParentalState s = child();
        s.day = 20261119;
        s.usedToday = 41;
        s.usedSession = 13;
        s.restUntil = 1_700_000_000_000L;
        s.bootChild = true;
        ParentalState d = ParentalState.decode(s.encode());
        ok("day, minutes, rest", d.day == 20261119 && d.usedToday == 41 && d.usedSession == 13 && d.restUntil == 1_700_000_000_000L);
        ok("child mode at power on", d.bootChild && !d.bootPin && !child().bootChild);
    }

    @Test void whoAsksForThePassword() {
        ParentalState d = child();
        ok("child mode shows only the picks and Home", ParentalRules.visible(d, "com.kids.app")
                && !ParentalRules.visible(d, "com.netflix") && ParentalRules.visible(d, ParentalRules.HOME));
        ok("child mode asks the password for others", ParentalRules.needsPin(d, "com.netflix") && !ParentalRules.needsPin(d, "com.kids.app"));
        d.childMode = false;
        ok("child range, child mode off: everything open", !ParentalRules.needsPin(d, "com.netflix") && ParentalRules.visible(d, "com.netflix"));
        d.range = ControlRange.GLOBAL;
        ok("global range: others ask, all shown", ParentalRules.needsPin(d, "com.netflix") && ParentalRules.visible(d, "com.netflix")
                && ParentalRules.needsPin(d, "input:hdmi1"));
        ParentalRules.lockOff(d);
        ok("lock off drops every control", !ParentalRules.needsPin(d, "com.netflix") && !ParentalRules.controlled(d));
    }

    @Test void theTimeLimits() {
        ParentalState t = child();
        long now = 1_000_000L;
        LimitState st = LimitState.FREE;
        for (int i = 0; i < 19; i++) st = ParentalRules.tick(t, 20261119, now += 60_000L);
        ok("19 minutes of a 20 minute session: free", st == LimitState.FREE && t.usedToday == 19);
        st = ParentalRules.tick(t, 20261119, now += 60_000L);
        ok("minute 20: the 10 minute rest", st == LimitState.SESSION_REST && t.restUntil == now + 10 * 60_000L);
        ok("rest holds 10 minutes", ParentalRules.state(t, now + 9 * 60_000L) == LimitState.SESSION_REST
                && ParentalRules.state(t, now + 10 * 60_000L + 1) == LimitState.FREE);
        st = ParentalRules.tick(t, 20261119, now + 60_000L);
        ok("no counting during the rest", st == LimitState.SESSION_REST && t.usedToday == 20);
        now += 11 * 60_000L;
        for (int i = 0; i < 40; i++) st = ParentalRules.tick(t, 20261119, now += 60_000L);
        ok("the day's 60 minutes end the day", st == LimitState.DAILY_DONE || t.usedToday >= 40);
        while (st != LimitState.DAILY_DONE) st = ParentalRules.tick(t, 20261119, now += 11 * 60_000L);
        ok("daily done", ParentalRules.state(t, now) == LimitState.DAILY_DONE);
        ParentalRules.unlockLimit(t, now);
        ok("the password unlocks the limit", ParentalRules.state(t, now) == LimitState.FREE);
        ParentalRules.tick(t, 20261120, now + 60_000L);
        ok("a new day starts at zero", t.usedToday == 1 && t.day == 20261120);
        t.childMode = false;
        ok("child range outside child mode counts nothing", ParentalRules.tick(t, 20261120, now) == LimitState.FREE && t.usedToday == 1);
    }

    @Test void theMinuteThatEndsTheDay() {
        ParentalState t = child();
        t.sessionMin = 0;
        LimitState st = LimitState.FREE;
        for (int i = 1; i < 60; i++) st = ParentalRules.tick(t, 1, i * 60_000L);
        ok("59 minutes and no limit of a session: free", st == LimitState.FREE && t.usedToday == 59 && t.restUntil == 0);
        ok("the 60th ends the day", ParentalRules.tick(t, 1, 3_600_000L) == LimitState.DAILY_DONE && t.usedToday == 60);
        ParentalRules.unlockLimit(t, 3_600_000L);
        ok("the password gives one minute more", t.usedToday == 59);
    }

    @Test void withoutALimitNothingEnds() {
        ParentalState t = child();
        t.sessionMin = t.dailyMin = 0;
        LimitState st = LimitState.FREE;
        for (int i = 1; i <= 300 && st == LimitState.FREE; i++) st = ParentalRules.tick(t, 1, i * 60_000L);
        ok("five hours", st == LimitState.FREE && t.usedToday == 300);
        ParentalRules.unlockLimit(t, 0);
        ok("nothing to unlock", t.usedToday == 300);
        t.restUntil = 5_000;
        ok("a rest holds until its end", ParentalRules.state(t, 4_999) == LimitState.SESSION_REST && ParentalRules.state(t, 5_000) == LimitState.FREE);
        ok("a clock that was set back does not make a rest of years", ParentalRules.state(t, 5_000 - ParentalRules.REST_MIN * 60_000L - 1) == LimitState.FREE);
        ParentalRules.lockOff(t);
        t.restUntil = 5_000;
        ok("without the lock there is none", ParentalRules.state(t, 0) == LimitState.FREE);
    }

    @Test void childModeAtPowerOn() {
        ParentalState b = child();
        b.childMode = false;
        b.bootChild = true;
        ParentalRules.boot(b);
        ok("child mode at power on", b.childMode && b.usedSession == 0);
    }

    @Test void aPasswordIsMadeOfArrowKeys() {
        ok("arrow keys only", PinCode.letter(19) == 'U' && PinCode.letter(20) == 'D' && PinCode.letter(21) == 'L' && PinCode.letter(22) == 'R'
                && PinCode.letter(23) == 0 && !PinCode.complete("UDLX") && PinCode.complete("LLLL"));
        ok("four of them", !PinCode.complete("UDL") && !PinCode.complete("UDLRU") && !PinCode.complete("") && !PinCode.complete(null));
    }

    @Test void theQuizHasOneRightAnswerOfFour() {
        Random r = new Random(7);
        java.util.Set<Integer> places = new java.util.TreeSet<>();
        for (int i = 0; i < 50; i++) {
            Quiz q = Quiz.next(r);
            int right = 0;
            for (int c = 0; c < q.choices.length; c++) {
                if (!q.right(q.choices[c])) continue;
                right++;
                places.add(c);
            }
            ok("one right answer of four", right == 1 && q.choices.length == 4);
            ok("a sum for an adult: " + q.a + " x " + q.b, q.a >= 12 && q.a <= 19 && q.b >= 3 && q.b <= 9 && q.answer == q.a * q.b);
            int[] sorted = q.choices.clone(), near = {q.answer, q.answer + q.b, q.answer - q.a, q.answer + 10};
            java.util.Arrays.sort(sorted);
            java.util.Arrays.sort(near);
            ok("the other three are near it", java.util.Arrays.equals(sorted, near));
        }
        ok("the right one has no place of its own", places.size() == 4);
    }

    /** The writes of the menu's page through ParentalProvider (ParentalSettings). */
    @Test void theWritesOfTheMenu() {
        ParentalState w = new ParentalState();
        ok("settings: nothing but the lock changes while it is off", !ParentalSettings.apply(w, ParentalSettings.CHILD, "1")
                && !w.childMode && !ParentalSettings.apply(w, ParentalSettings.LOCK_OFF, "1"));
        w.setPin("UUDD");
        w.lockOn = true;
        ok("settings: a stock session time", ParentalSettings.apply(w, ParentalSettings.SESSION, "30") && w.sessionMin == 30);
        ok("settings: a stock time of the day", ParentalSettings.apply(w, ParentalSettings.DAILY, "90") && w.dailyMin == 90
                && ParentalSettings.apply(w, ParentalSettings.DAILY, "0"));
        ok("settings: a time off the stock list changes nothing", !ParentalSettings.apply(w, ParentalSettings.DAILY, "45")
                && w.dailyMin == 0 && !ParentalSettings.apply(w, ParentalSettings.SESSION, "x") && w.sessionMin == 30);
        ok("settings: the range by its token only", ParentalSettings.apply(w, ParentalSettings.RANGE, "global")
                && w.range == ControlRange.GLOBAL && !ParentalSettings.apply(w, ParentalSettings.RANGE, "nowhere")
                && w.range == ControlRange.GLOBAL);
        ok("settings: switches take 1 and 0 only", ParentalSettings.apply(w, ParentalSettings.BOOT_PIN, "1") && w.bootPin
                && !ParentalSettings.apply(w, ParentalSettings.BOOT_CHILD, "yes") && !w.bootChild);
        ok("settings: each switch says whether it moved", !ParentalSettings.apply(w, ParentalSettings.BOOT_PIN, "yes") && w.bootPin
                && ParentalSettings.apply(w, ParentalSettings.BOOT_CHILD, "1") && w.bootChild && ParentalSettings.apply(w, ParentalSettings.BOOT_CHILD, "0") && !w.bootChild
                && ParentalSettings.apply(w, ParentalSettings.CHILD, "1") && w.childMode && !ParentalSettings.apply(w, ParentalSettings.CHILD, "2") && w.childMode
                && ParentalSettings.apply(w, ParentalSettings.CHILD, "0") && !w.childMode);
        ok("settings: a key that is none", !ParentalSettings.apply(w, "colour", "1") && !ParentalSettings.apply(w, null, "1") && !ParentalSettings.apply(w, ParentalSettings.CHILD, null));
        ok("settings: no app is no pick", !ParentalSettings.apply(w, ParentalSettings.ALLOW, " ") && w.allowed.isEmpty());
        ok("settings: apps of child mode", ParentalSettings.apply(w, ParentalSettings.ALLOW, "com.kids")
                && w.allowed.contains("com.kids") && ParentalSettings.apply(w, ParentalSettings.DENY, "com.kids")
                && w.allowed.isEmpty() && !ParentalSettings.apply(w, ParentalSettings.DENY, "com.kids"));
        String shown = ParentalSettings.shown(w);
        ok("settings: the shown state has no password", !("\n" + shown).contains("\nsalt=")
                && !("\n" + shown).contains("\npin=") && !shown.contains(w.pinHash) && !shown.contains(w.salt));
        ParentalState back = ParentalSettings.read(shown);
        ok("settings: the shown state reads back with the lock", back.lockOn && back.sessionMin == 30
                && back.range == ControlRange.GLOBAL && back.bootPin && !back.hasPin());
        ok("settings: turning the lock off drops every control", ParentalSettings.apply(w, ParentalSettings.LOCK_OFF, "1")
                && !w.lockOn && !ParentalSettings.read(ParentalSettings.shown(w)).lockOn);
    }
}
