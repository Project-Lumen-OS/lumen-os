// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The finishing step (Finish, 2026-12-02): the request to the boot gate's root step (lumen_ota.sh finish), the
 * answer read, the hold of the remote only for that window, and the decision what follows. Plain Java, a fake property
 * store and clock; the root step itself: tools/devices/test/lumen_ota_finish_test.sh.
 */
public final class FinishTest {
    /** Props of a unit: setprop log, the gate answering after {@code after} ms with {@code answer} ("" = never). */
    static class Unit implements Finish.Props, Finish.Clock {
        final Map<String, String> p = new HashMap<>();
        final List<String> log = new ArrayList<>();
        long now = 1_000_000, requestedAt = -1;
        String answer = "ok";
        long after = 300;
        int requests;
        final List<Long> requestTimes = new ArrayList<>();
        /** Writes ("key=value") that are refused once so many requests are out. */
        final List<String> refused = new ArrayList<>();
        int refuseAt;
        boolean refuseSet, startOnlyOnResend, showsCopying = true;

        @Override public String get(String k) { String v = p.get(k); return v == null ? "" : v; }

        @Override public boolean set(String k, String v) {
            if (refuseSet || refused.contains(k + "=" + v) && requests == refuseAt) return false;
            log.add(k + "=" + v);
            p.put(k, v);
            if (Finish.REQUEST.equals(k) && Finish.REQUEST_VALUE.equals(v)) {
                requests++;
                requestTimes.add(now);
                if (!startOnlyOnResend || requests > 1) {
                    requestedAt = now;
                    if (showsCopying) p.put(Finish.ANSWER, "copying");
                }
            }
            return true;
        }

        @Override public long now() { return now; }

        @Override public void pause(long ms) throws InterruptedException {
            now += ms;
            if (requestedAt >= 0 && now - requestedAt >= after && !answer.isEmpty()) p.put(Finish.ANSWER, answer);
        }

        int index(String entry) { return log.indexOf(entry); }
    }

    @Test
    void onlyWithAList() {
        // the list the image names
        assertWithMessage("no list: nothing to finish").that(!Finish.needed("") && !Finish.needed("  ") && !Finish.needed(null)).isTrue();
        assertWithMessage("a list: the step is needed").that(Finish.needed("xgimiconfig") && Finish.needed(" xgimiconfig ")).isTrue();
    }

    @Test
    void theCopy() {
        // the plain case
        Unit u = new Unit();
        Finish.Result r = Finish.copy(u, u);
        assertWithMessage("ok: the copy is done").that(r).isEqualTo(Finish.Result.OK);
        assertWithMessage("ok: one request").that(u.requests).isEqualTo(1);
        int hold = -1;
        for (int i = 0; i < u.log.size(); i++) if (u.log.get(i).startsWith(Finish.HOLD + "=") && hold < 0) hold = i;
        assertWithMessage("the hold comes before the request").that(hold >= 0 && hold < u.index(Finish.REQUEST + "=" + Finish.REQUEST_VALUE)).isTrue();
        long end = Long.parseLong(u.log.get(hold).substring(Finish.HOLD.length() + 1));
        assertWithMessage("the hold ends at most 120 s ahead (the projector's cap) and after the wait")
                .that(end - 1_000_000 <= 120_000 && end - 1_000_000 >= Finish.WAIT_MS).isTrue();
        assertWithMessage("the old answer is cleared before the request")
                .that(u.index(Finish.ANSWER + "=") >= 0 && u.index(Finish.ANSWER + "=") < u.index(Finish.REQUEST + "=" + Finish.REQUEST_VALUE)).isTrue();
        assertWithMessage("the request is cleared first (init fires on a change)")
                .that(u.index(Finish.REQUEST + "=") >= 0 && u.index(Finish.REQUEST + "=") < u.index(Finish.REQUEST + "=" + Finish.REQUEST_VALUE)).isTrue();
        assertWithMessage("the hold ends with the step").that(Finish.HOLD.length() > 0 && u.get(Finish.HOLD).isEmpty()
                && u.log.get(u.log.size() - 1).equals(Finish.HOLD + "=")).isTrue();
    }

    @Test
    void theRunningHalfChanged() {
        // the running half changed in both tries of the gate
        Unit u = new Unit();
        u.answer = "bad:changed xgimiconfig";
        assertWithMessage("changed: CHANGED").that(Finish.copy(u, u)).isEqualTo(Finish.Result.CHANGED);
        assertWithMessage("changed: the hold ends").that(u.get(Finish.HOLD).isEmpty()).isTrue();
        u = new Unit();
        u.answer = "bad:write xgimiconfig";
        assertWithMessage("a write that failed: CHANGED (try again)").that(Finish.copy(u, u)).isEqualTo(Finish.Result.CHANGED);
    }

    @Test
    void theGateRefuses() {
        // a refusal of the gate (no list, a never partition, pending, sizes)
        for (String bad : new String[] {"bad:no last copy", "bad:never vbmeta", "bad:pending", "bad:xgimiconfig sizes 1/2",
                "bad:no slot suffix", "bad:"}) {
            Unit u = new Unit();
            u.answer = bad;
            assertWithMessage("refused (" + bad + "): REFUSED")
                    .that(Finish.copy(u, u) == Finish.Result.REFUSED && u.get(Finish.HOLD).isEmpty()).isTrue();
        }
    }

    @Test
    void noAnswer() {
        // no answer at all (the gate never starts): asked once more, then TIMEOUT within the hold
        Unit u = new Unit();
        u.answer = "";
        u.showsCopying = false;
        Finish.Result r = Finish.copy(u, u);
        assertWithMessage("no answer: TIMEOUT").that(r).isEqualTo(Finish.Result.TIMEOUT);
        assertWithMessage("no answer: asked once more").that(u.requests).isEqualTo(2);
        assertWithMessage("no answer: asked at once and after three seconds").that(u.requestTimes).containsExactly(1_000_000L, 1_000_000L + Finish.RESEND_MS).inOrder();
        assertWithMessage("no answer: gave up within the hold").that(u.now).isEqualTo(1_000_000 + Finish.WAIT_MS);
        assertWithMessage("no answer: the hold ends").that(u.get(Finish.HOLD).isEmpty()).isTrue();
    }

    @Test
    void aLostRequest() {
        // the first request is lost (init missed it): the second one is answered
        Unit u = new Unit();
        u.startOnlyOnResend = true;
        assertWithMessage("a lost request: asked again, ok").that(Finish.copy(u, u) == Finish.Result.OK && u.requests == 2).isTrue();
    }

    @Test
    void aSlowCopy() {
        // the gate still copies when the first answer would be late: the copying state keeps it waiting
        Unit u = new Unit();
        u.after = 60_000;
        assertWithMessage("a slow copy (60 s): still ok, one request").that(Finish.copy(u, u) == Finish.Result.OK && u.requests == 1).isTrue();
    }

    @Test
    void aCopyPastTheWait() {
        // a gate that keeps copying past the wait: TIMEOUT, never longer than the hold
        Unit u = new Unit();
        u.after = 10_000_000;
        assertWithMessage("a copy past the wait: TIMEOUT").that(Finish.copy(u, u) == Finish.Result.TIMEOUT && u.now - 1_000_000 <= 120_000).isTrue();
        assertWithMessage("a copy past the wait: one request (it runs)").that(u.requests).isEqualTo(1);
    }

    @Test
    void aRefusedProperty() {
        // the property service refuses: REFUSED at once, nothing held
        Unit u = new Unit();
        u.refuseSet = true;
        assertWithMessage("setprop refused: REFUSED").that(Finish.copy(u, u) == Finish.Result.REFUSED && u.requests == 0).isTrue();
    }

    /** The hold is taken, and then the property service refuses one of the others: the remote is free again. */
    @Test
    void aRefusalInTheMiddleEndsTheHold() {
        for (String write : new String[] {Finish.ANSWER + "=", Finish.REQUEST + "=", Finish.REQUEST + "=" + Finish.REQUEST_VALUE}) {
            Unit u = new Unit();
            u.refused.add(write);
            assertWithMessage(write).that(Finish.copy(u, u)).isEqualTo(Finish.Result.REFUSED);
            assertWithMessage(write + ": the hold ends").that(u.get(Finish.HOLD).isEmpty() && u.now == 1_000_000).isTrue();
        }
        for (String write : new String[] {Finish.REQUEST + "=", Finish.REQUEST + "=" + Finish.REQUEST_VALUE}) {
            Unit u = new Unit();
            u.startOnlyOnResend = true;
            u.refused.add(write);
            u.refuseAt = 1;
            assertWithMessage("the second " + write).that(Finish.copy(u, u)).isEqualTo(Finish.Result.REFUSED);
            assertWithMessage("the second " + write + ": the hold ends").that(u.get(Finish.HOLD).isEmpty()).isTrue();
        }
    }

    @Test
    void anInterruptEndsTheHold() {
        Unit u = new Unit() {
            @Override public void pause(long ms) throws InterruptedException { throw new InterruptedException(); }
        };
        assertWithMessage("no answer was seen").that(Finish.copy(u, u)).isEqualTo(Finish.Result.TIMEOUT);
        assertWithMessage("the mark of the interrupt stays").that(Thread.interrupted()).isTrue();
        assertWithMessage("the hold ends").that(u.get(Finish.HOLD).isEmpty()).isTrue();
    }

    @Test
    void anOldAnswerDoesNotCount() {
        // a stale answer of an earlier run is never taken for this one
        Unit u = new Unit();
        u.p.put(Finish.ANSWER, "ok");
        u.showsCopying = false;
        u.answer = "bad:changed xgimiconfig";
        assertWithMessage("a stale ok is not this run's answer").that(Finish.copy(u, u)).isEqualTo(Finish.Result.CHANGED);
    }

    @Test
    void anErrorEndsTheHold() {
        // an exception in the middle still ends the hold
        Unit x = new Unit() {
            @Override public void pause(long ms) { throw new IllegalStateException("boom"); }
        };
        boolean thrown = false;
        try {
            Finish.copy(x, x);
        } catch (IllegalStateException e) {
            thrown = true;
        }
        assertWithMessage("an exception: the hold still ends").that(thrown && x.get(Finish.HOLD).isEmpty()).isTrue();
    }
}
