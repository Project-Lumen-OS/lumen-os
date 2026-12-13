// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lumen OS Live's "Restart and reinstall with VERSION" (LiveNext): the version checked, the request to the boot gate's
 * root step (lumen_ota.sh next) and its answer read. Plain Java, a fake property store and clock; the root step itself:
 * tools/devices/test/lumen_ota_test.sh live_next*, the stock side: apps/installer test/LiTests.java "next:".
 */
public final class LiveNextTest {
    static int pass, fail;

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + name); }
    }

    /** Props of a unit: setprop log, the gate answering after {@code after} ms with {@code answer} ("" = never). */
    static class Unit implements Finish.Props, Finish.Clock {
        final Map<String, String> p = new HashMap<>();
        final List<String> log = new ArrayList<>();
        long now = 5_000, requestedAt = -1;
        String answer = "ok";
        long after = 200;
        int requests;
        boolean refuseSet, startOnlyOnResend;

        @Override public String get(String k) { String v = p.get(k); return v == null ? "" : v; }

        @Override public boolean set(String k, String v) {
            if (refuseSet) return false;
            log.add(k + "=" + v);
            p.put(k, v);
            if (LiveNext.REQUEST.equals(k) && LiveNext.REQUEST_VALUE.equals(v)) {
                requests++;
                if (!startOnlyOnResend || requests > 1) requestedAt = now;
            }
            return true;
        }

        @Override public long now() { return now; }

        @Override public void pause(long ms) {
            now += ms;
            if (requestedAt >= 0 && now - requestedAt >= after && !answer.isEmpty()) p.put(LiveNext.ANSWER, answer);
        }

        int index(String entry) { return log.indexOf(entry); }
    }

    public static void main(String[] a) {
        // the versions it asks for: ours only (lumen_ota.sh next and the installer accept them)
        for (String v : new String[] { "1.0.10", "1.0.10-beta3", "2.11.0", "1.0.10-beta2-fix" }) check("ours: " + v, LiveNext.ok(v));
        for (String v : new String[] { null, "", "1.0", "1.0.10.", "1.0.x", "1.0.10-Beta2", "1.0.10;reboot", "1.0.10 x", "v1.0.10",
                "1.0.10-beta2-0123456789012345678901234567890123" }) {
            check("not ours: " + v, !LiveNext.ok(v));
        }

        // the plain case: the version, the request, the answer
        Unit u = new Unit();
        check("ok: the request is there", LiveNext.ask(u, u, "1.0.10-beta2") == LiveNext.Result.OK);
        check("ok: one request", u.requests == 1);
        check("the version is set before the request", u.index(LiveNext.VERSION + "=1.0.10-beta2") >= 0
                && u.index(LiveNext.VERSION + "=1.0.10-beta2") < u.index(LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE));
        check("the old answer is cleared before the request",
                u.index(LiveNext.ANSWER + "=") >= 0 && u.index(LiveNext.ANSWER + "=") < u.index(LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE));
        check("the request is cleared first (init fires on a change)",
                u.index(LiveNext.REQUEST + "=") >= 0 && u.index(LiveNext.REQUEST + "=") < u.index(LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE));
        check("the gate's request property and value", "sys.lumen.ota.request".equals(LiveNext.REQUEST) && "next".equals(LiveNext.REQUEST_VALUE)
                && "sys.lumen.ota.next".equals(LiveNext.ANSWER) && "sys.lumen.ota.next_version".equals(LiveNext.VERSION));

        // an old ok never counts
        u = new Unit();
        u.p.put(LiveNext.ANSWER, "ok");
        u.answer = "";
        check("an old ok: no answer, timeout", LiveNext.ask(u, u, "1.0.10") == LiveNext.Result.TIMEOUT);
        check("the wait is bounded", u.now - 5_000 >= LiveNext.WAIT_MS && u.now - 5_000 < LiveNext.WAIT_MS + 1_000);

        // refused by the gate (a trial no more, no models, a write)
        for (String bad : new String[] { "bad:not_live", "bad:models ''", "bad:write" }) {
            u = new Unit();
            u.answer = bad;
            check(bad + ": refused", LiveNext.ask(u, u, "1.0.10") == LiveNext.Result.REFUSED);
        }

        // a version not ours: nothing set at all
        u = new Unit();
        check("not ours: refused", LiveNext.ask(u, u, "1.0.10;reboot") == LiveNext.Result.REFUSED && u.log.isEmpty());

        // a property refused (SELinux)
        u = new Unit();
        u.refuseSet = true;
        check("setprop refused: refused", LiveNext.ask(u, u, "1.0.10") == LiveNext.Result.REFUSED);

        // the first request lost (init busy): asked once more after RESEND_MS, not more
        u = new Unit();
        u.startOnlyOnResend = true;
        check("a lost request: asked again, ok", LiveNext.ask(u, u, "1.0.10") == LiveNext.Result.OK && u.requests == 2);
        u = new Unit();
        u.startOnlyOnResend = true;
        u.answer = "";
        check("never answered: two requests, timeout", LiveNext.ask(u, u, "1.0.10") == LiveNext.Result.TIMEOUT && u.requests == 2);

        System.out.println("LiveNextTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
