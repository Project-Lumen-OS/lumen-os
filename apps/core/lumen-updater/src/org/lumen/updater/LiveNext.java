// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.regex.Pattern;

/**
 * Lumen OS Live's "Restart and reinstall with VERSION" (LiveScreen NEWER). A trial cannot write itself while it runs:
 * the projector's own system installs it (the stock gsid), so this leaves a request there and restarts. Plain Java:
 * host test LiveNextTest.
 * <ol>
 * <li>the boot gate's root step (lumen_ota.sh next, asked by {@value #REQUEST}={@value #REQUEST_VALUE} with the version
 *     in {@value #VERSION}, answered in {@value #ANSWER}) writes /metadata/lumen_live_next: the version and the models
 *     of this image, the one store both systems read;</li>
 * <li>after "ok" the updater restarts the projector; a trial starts once, so the stock system comes up;</li>
 * <li>there the Lumen OS Live app (its NextReceiver, 1.0.16 and newer) reads and removes the request, opens
 *     its screen and prepares that build in place of this one, keeping its apps and settings when the projector can
 *     (it erases nothing without the user's word).</li>
 * </ol>
 */
final class LiveNext {
    private LiveNext() {}

    /** The version asked for (a Lumen OS version: {@link #ok}). */
    static final String VERSION = "sys.lumen.ota.next_version";
    /** The gate's request property (lumen_ota.rc: request=next starts lumen_ota_next) and its value. */
    static final String REQUEST = Finish.REQUEST, REQUEST_VALUE = "next";
    /** The gate's answer: ok or bad:<why> (bad:not_live outside a trial). */
    static final String ANSWER = "sys.lumen.ota.next";
    /** How long the step waits for the gate (it writes one small file), how often it reads, when it asks again. */
    static final long WAIT_MS = 10_000, STEP_MS = 100, RESEND_MS = 3_000;

    /** a Lumen OS version, as lumen_ota.sh next accepts it (1.0.10, 1.0.10-beta3) */
    private static final Pattern OURS = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+(-[0-9a-z]+)*");

    enum Result {
        /** The request is there: restart now. */
        OK,
        /** The gate refused (not a trial, no models, a write failed), a property was refused, or no version of ours. */
        REFUSED,
        /** No answer within the wait (an image without the step). */
        TIMEOUT
    }

    /** The version may be asked for (one of ours, not longer than the gate takes). */
    static boolean ok(String version) { return version != null && version.length() <= 40 && OURS.matcher(version).matches(); }

    /**
     * The screen offers it. {@code spare} is {@link ViaAreas#SPARE}: a projector with one half has a maker's system that knows no /metadata, and
     * its trial starts by a jump with another partition in that place. The Live app in the maker's system then finds no request, so the
     * way by hand is the only one there.
     */
    static boolean offered(String version, String spare) { return ok(version) && spare.isEmpty(); }

    /**
     * Asks the gate to leave the request and waits for its answer (worker thread only). A fresh answer is one seen
     * after this request: the answer is cleared first, so an old "ok" never counts; the restart is the caller's.
     */
    static Result ask(Finish.Props p, Finish.Clock c, String version) {
        if (!ok(version)) return Result.REFUSED;
        long start = c.now();
        // an init trigger needs the value to change: cleared first (it may still be "finish", "probe" or "next")
        if (!p.set(ANSWER, "") || !p.set(VERSION, version) || !p.set(REQUEST, "") || !p.set(REQUEST, REQUEST_VALUE)) {
            return Result.REFUSED;
        }
        boolean resent = false;
        try {
            while (true) {
                String a = p.get(ANSWER).trim();
                if ("ok".equals(a)) return Result.OK;
                if (a.startsWith("bad:")) return Result.REFUSED;
                long waited = c.now() - start;
                if (waited >= WAIT_MS) return Result.TIMEOUT;
                if (!resent && waited >= RESEND_MS) {
                    resent = true;
                    if (!p.set(REQUEST, "") || !p.set(REQUEST, REQUEST_VALUE)) return Result.REFUSED;
                }
                c.pause(STEP_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.TIMEOUT;
        }
    }
}
