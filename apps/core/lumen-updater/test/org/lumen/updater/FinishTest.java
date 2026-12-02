// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The finishing step (Finish, 2026-12-02): the request to the boot gate's root step (lumen_ota.sh finish), the
 * answer read, the hold of the remote only for that window, and the decision what follows. Plain Java, a fake property
 * store and clock; the root step itself: tools/devices/test/lumen_ota_finish_test.sh.
 */
public final class FinishTest {
    static int pass, fail;

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + name); }
    }

    /** Props of a unit: setprop log, the gate answering after {@code after} ms with {@code answer} ("" = never). */
    static class Unit implements Finish.Props, Finish.Clock {
        final Map<String, String> p = new HashMap<>();
        final List<String> log = new ArrayList<>();
        long now = 1_000_000, requestedAt = -1;
        String answer = "ok";
        long after = 300;
        int requests;
        boolean refuseSet, startOnlyOnResend, showsCopying = true;

        @Override public String get(String k) { String v = p.get(k); return v == null ? "" : v; }

        @Override public boolean set(String k, String v) {
            if (refuseSet) return false;
            log.add(k + "=" + v);
            p.put(k, v);
            if (Finish.REQUEST.equals(k) && Finish.REQUEST_VALUE.equals(v)) {
                requests++;
                if (!startOnlyOnResend || requests > 1) {
                    requestedAt = now;
                    if (showsCopying) p.put(Finish.ANSWER, "copying");
                }
            }
            return true;
        }

        @Override public long now() { return now; }

        @Override public void pause(long ms) {
            now += ms;
            if (requestedAt >= 0 && now - requestedAt >= after && !answer.isEmpty()) p.put(Finish.ANSWER, answer);
        }

        int index(String entry) { return log.indexOf(entry); }
    }

    public static void main(String[] a) {
        // the list the image names
        check("no list: nothing to finish", !Finish.needed("") && !Finish.needed("  ") && !Finish.needed(null));
        check("a list: the step is needed", Finish.needed("xgimiconfig") && Finish.needed(" xgimiconfig "));

        // the plain case
        Unit u = new Unit();
        Finish.Result r = Finish.copy(u, u);
        check("ok: the copy is done", r == Finish.Result.OK);
        check("ok: one request", u.requests == 1);
        int hold = -1;
        for (int i = 0; i < u.log.size(); i++) if (u.log.get(i).startsWith(Finish.HOLD + "=") && hold < 0) hold = i;
        check("the hold comes before the request", hold >= 0 && hold < u.index(Finish.REQUEST + "=" + Finish.REQUEST_VALUE));
        long end = Long.parseLong(u.log.get(hold).substring(Finish.HOLD.length() + 1));
        check("the hold ends at most 120 s ahead (the projector's cap) and after the wait",
                end - 1_000_000 <= 120_000 && end - 1_000_000 >= Finish.WAIT_MS);
        check("the old answer is cleared before the request",
                u.index(Finish.ANSWER + "=") >= 0 && u.index(Finish.ANSWER + "=") < u.index(Finish.REQUEST + "=" + Finish.REQUEST_VALUE));
        check("the request is cleared first (init fires on a change)",
                u.index(Finish.REQUEST + "=") >= 0 && u.index(Finish.REQUEST + "=") < u.index(Finish.REQUEST + "=" + Finish.REQUEST_VALUE));
        check("the hold ends with the step", Finish.HOLD.length() > 0 && u.get(Finish.HOLD).isEmpty()
                && u.log.get(u.log.size() - 1).equals(Finish.HOLD + "="));

        // the running half changed in both tries of the gate
        u = new Unit();
        u.answer = "bad:changed xgimiconfig";
        check("changed: CHANGED", Finish.copy(u, u) == Finish.Result.CHANGED);
        check("changed: the hold ends", u.get(Finish.HOLD).isEmpty());
        u = new Unit();
        u.answer = "bad:write xgimiconfig";
        check("a write that failed: CHANGED (try again)", Finish.copy(u, u) == Finish.Result.CHANGED);

        // a refusal of the gate (no list, a never partition, pending, sizes)
        for (String bad : new String[] {"bad:no last copy", "bad:never vbmeta", "bad:pending", "bad:xgimiconfig sizes 1/2",
                "bad:no slot suffix", "bad:"}) {
            u = new Unit();
            u.answer = bad;
            check("refused (" + bad + "): REFUSED", Finish.copy(u, u) == Finish.Result.REFUSED && u.get(Finish.HOLD).isEmpty());
        }

        // no answer at all (the gate never starts): asked once more, then TIMEOUT within the hold
        u = new Unit();
        u.answer = "";
        u.showsCopying = false;
        r = Finish.copy(u, u);
        check("no answer: TIMEOUT", r == Finish.Result.TIMEOUT);
        check("no answer: asked once more", u.requests == 2);
        check("no answer: gave up within the hold", u.now - 1_000_000 <= Finish.WAIT_MS + Finish.STEP_MS);
        check("no answer: the hold ends", u.get(Finish.HOLD).isEmpty());

        // the first request is lost (init missed it): the second one is answered
        u = new Unit();
        u.startOnlyOnResend = true;
        check("a lost request: asked again, ok", Finish.copy(u, u) == Finish.Result.OK && u.requests == 2);

        // the gate still copies when the first answer would be late: the copying state keeps it waiting
        u = new Unit();
        u.after = 60_000;
        check("a slow copy (60 s): still ok, one request", Finish.copy(u, u) == Finish.Result.OK && u.requests == 1);

        // a gate that keeps copying past the wait: TIMEOUT, never longer than the hold
        u = new Unit();
        u.after = 10_000_000;
        check("a copy past the wait: TIMEOUT", Finish.copy(u, u) == Finish.Result.TIMEOUT && u.now - 1_000_000 <= 120_000);
        check("a copy past the wait: one request (it runs)", u.requests == 1);

        // the property service refuses: REFUSED at once, nothing held
        u = new Unit();
        u.refuseSet = true;
        check("setprop refused: REFUSED", Finish.copy(u, u) == Finish.Result.REFUSED && u.requests == 0);

        // a stale answer of an earlier run is never taken for this one
        u = new Unit();
        u.p.put(Finish.ANSWER, "ok");
        u.showsCopying = false;
        u.answer = "bad:changed xgimiconfig";
        check("a stale ok is not this run's answer", Finish.copy(u, u) == Finish.Result.CHANGED);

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
        check("an exception: the hold still ends", thrown && x.get(Finish.HOLD).isEmpty());

        System.out.println("finish passed=" + pass + " failed=" + fail);
        if (fail > 0) System.exit(1);
    }
}
