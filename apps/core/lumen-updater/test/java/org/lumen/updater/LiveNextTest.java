// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Lumen OS Live's "Restart and reinstall with VERSION" (LiveNext): the version checked, the request to the boot gate's
 * root step (lumen_ota.sh next) and its answer read. Plain Java, a fake property store and clock; the root step itself:
 * LiveTrialTest of :ota-image.
 */
public final class LiveNextTest {
    /** Props of a unit: setprop log, the gate answering after {@code after} ms with {@code answer} ("" = never). */
    static class Unit implements Finish.Props, Finish.Clock {
        final Map<String, String> p = new HashMap<>();
        final List<String> log = new ArrayList<>();
        long now = 5_000, requestedAt = -1;
        String answer = "ok";
        long after = 200;
        int requests;
        final List<Long> requestTimes = new ArrayList<>();
        /** A write ("key=value") that is refused the second time. */
        String refused;
        boolean refuseSet, startOnlyOnResend;

        @Override public String get(String k) { String v = p.get(k); return v == null ? "" : v; }

        @Override public boolean set(String k, String v) {
            if (refuseSet || (k + "=" + v).equals(refused) && requests == 1) return false;
            log.add(k + "=" + v);
            p.put(k, v);
            if (LiveNext.REQUEST.equals(k) && LiveNext.REQUEST_VALUE.equals(v)) {
                requests++;
                requestTimes.add(now);
                if (!startOnlyOnResend || requests > 1) requestedAt = now;
            }
            return true;
        }

        @Override public long now() { return now; }

        @Override public void pause(long ms) throws InterruptedException {
            now += ms;
            if (requestedAt >= 0 && now - requestedAt >= after && !answer.isEmpty()) p.put(LiveNext.ANSWER, answer);
        }

        int index(String entry) { return log.indexOf(entry); }
    }

    @Test
    void theVersionsItAsksFor() {
        // the versions it asks for: ours only (lumen_ota.sh next and the installer accept them)
        for (String v : new String[] { "1.0.10", "1.0.10-beta3", "2.11.0", "1.0.10-beta2-fix" }) assertWithMessage("ours: " + v)
                .that(LiveNext.ok(v)).isTrue();
        for (String v : new String[] { null, "", "1.0", "1.0.10.", "1.0.x", "1.0.10-Beta2", "1.0.10;reboot", "1.0.10 x", "v1.0.10",
                "1.0.10-beta2-0123456789012345678901234567890123" }) {
            assertWithMessage("not ours: " + v).that(LiveNext.ok(v)).isFalse();
        }
        String longest = "1.0.10-" + "a".repeat(33);
        assertWithMessage("40 characters are the most").that(LiveNext.ok(longest) && !LiveNext.ok(longest + "a")).isTrue();
    }

    @Test
    void aSystemWithoutMetadataNeverFindsTheRequest() {
        assertWithMessage("two halves").that(LiveNext.offered("1.0.10", "")).isTrue();
        assertWithMessage("one half").that(LiveNext.offered("1.0.10", "cache")).isFalse();
        assertWithMessage("not ours").that(LiveNext.offered("v1.0.10", "")).isFalse();
    }

    @Test
    void theRequest() {
        // the plain case: the version, the request, the answer
        Unit u = new Unit();
        assertWithMessage("ok: the request is there").that(LiveNext.ask(u, u, "1.0.10-beta2")).isEqualTo(LiveNext.Result.OK);
        assertWithMessage("ok: one request").that(u.requests).isEqualTo(1);
        assertWithMessage("the version is set before the request").that(u.index(LiveNext.VERSION + "=1.0.10-beta2") >= 0
                && u.index(LiveNext.VERSION + "=1.0.10-beta2") < u.index(LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE)).isTrue();
        assertWithMessage("the old answer is cleared before the request")
                .that(u.index(LiveNext.ANSWER + "=") >= 0 && u.index(LiveNext.ANSWER + "=") < u.index(LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE)).isTrue();
        assertWithMessage("the request is cleared first (init fires on a change)")
                .that(u.index(LiveNext.REQUEST + "=") >= 0 && u.index(LiveNext.REQUEST + "=") < u.index(LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE)).isTrue();
        assertWithMessage("the gate's request property and value").that("sys.lumen.ota.request".equals(LiveNext.REQUEST) && "next".equals(LiveNext.REQUEST_VALUE)
                && "sys.lumen.ota.next".equals(LiveNext.ANSWER) && "sys.lumen.ota.next_version".equals(LiveNext.VERSION)).isTrue();
    }

    @Test
    void anOldAnswerDoesNotCount() {
        // an old ok never counts
        Unit u = new Unit();
        u.p.put(LiveNext.ANSWER, "ok");
        u.answer = "";
        assertWithMessage("an old ok: no answer, timeout").that(LiveNext.ask(u, u, "1.0.10")).isEqualTo(LiveNext.Result.TIMEOUT);
        assertWithMessage("the wait is bounded").that(u.now).isEqualTo(5_000 + LiveNext.WAIT_MS);
        assertWithMessage("asked at once and after three seconds").that(u.requestTimes).containsExactly(5_000L, 5_000L + LiveNext.RESEND_MS).inOrder();
    }

    @Test
    void theGateRefuses() {
        // refused by the gate (a trial no more, no models, a write)
        for (String bad : new String[] { "bad:not_live", "bad:models ''", "bad:write" }) {
            Unit u = new Unit();
            u.answer = bad;
            assertWithMessage(bad + ": refused").that(LiveNext.ask(u, u, "1.0.10")).isEqualTo(LiveNext.Result.REFUSED);
        }
    }

    @Test
    void aVersionThatIsNotOurs() {
        // a version not ours: nothing set at all
        Unit u = new Unit();
        assertWithMessage("not ours: refused").that(LiveNext.ask(u, u, "1.0.10;reboot") == LiveNext.Result.REFUSED && u.log.isEmpty()).isTrue();
    }

    @Test
    void aRefusedProperty() {
        // a property refused (SELinux)
        Unit u = new Unit();
        u.refuseSet = true;
        assertWithMessage("setprop refused: refused").that(LiveNext.ask(u, u, "1.0.10")).isEqualTo(LiveNext.Result.REFUSED);
    }

    @Test
    void aPropertyRefusedTheSecondTime() {
        for (String write : new String[] {LiveNext.REQUEST + "=", LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE}) {
            Unit u = new Unit();
            u.startOnlyOnResend = true;
            u.refused = write;
            assertWithMessage(write).that(LiveNext.ask(u, u, "1.0.10")).isEqualTo(LiveNext.Result.REFUSED);
        }
    }

    @Test
    void anInterruptIsNoAnswer() {
        Unit u = new Unit() {
            @Override public void pause(long ms) throws InterruptedException { throw new InterruptedException(); }
        };
        assertWithMessage("no answer was seen").that(LiveNext.ask(u, u, "1.0.10")).isEqualTo(LiveNext.Result.TIMEOUT);
        assertWithMessage("the mark of the interrupt stays").that(Thread.interrupted()).isTrue();
    }

    @Test
    void aLostRequest() {
        // the first request lost (init busy): asked once more after RESEND_MS, not more
        Unit u = new Unit();
        u.startOnlyOnResend = true;
        assertWithMessage("a lost request: asked again, ok").that(LiveNext.ask(u, u, "1.0.10") == LiveNext.Result.OK && u.requests == 2).isTrue();
        u = new Unit();
        u.startOnlyOnResend = true;
        u.answer = "";
        assertWithMessage("never answered: two requests, timeout")
                .that(LiveNext.ask(u, u, "1.0.10") == LiveNext.Result.TIMEOUT && u.requests == 2).isTrue();
    }
}
