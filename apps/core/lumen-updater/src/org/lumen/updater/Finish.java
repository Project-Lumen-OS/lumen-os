// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/**
 * The last step of an install on an image with a last copy (ro.lumen.ota.last_copy; vendors/xgimi/modules/lumen-fwcopy
 * FwModel.lastCopy, 2026-12-02). Plain Java: host test FinishTest.
 * <p>
 * update_engine copies every partition of ro.product.ab_ota_partitions and checks each copy against the checksum it read
 * of the running half when the install began. The vendor keeps xgimiconfig mounted read-write and writes it when the
 * input or a picture setting changes, so an input switch during the multi-minute install ended it with code 20
 * (a tester's X50, 2026-12-01). Such an image keeps xgimiconfig out of that list; the install runs without the slot switch
 * (SWITCH_SLOT_ON_REBOOT=0, update_engine ends with 52, the slot stays), and this step copies it as the very last thing:
 * <ol>
 * <li>the remote is held ({@value #HOLD} = the hold's end on the elapsedRealtime clock, read by the projector app's
 *     global keys through apps/core/lumen-remote UpdateHold) and FinishScreen covers the screen: "Finishing the
 *     update", no input or picture change, for these seconds only, never during the install itself;</li>
 * <li>the boot gate's root step copies the running half's partition into the other half and checks it against the
 *     running half's content at that moment, once more when it changed meanwhile (lumen_ota.sh finish, asked by
 *     {@value #REQUEST}={@value #REQUEST_VALUE}, answered in {@value #ANSWER});</li>
 * <li>only after "ok" UpdateService asks update_engine to switch the slot (setShouldSwitchSlotOnReboot).</li>
 * </ol>
 * The hold ends with the step on every path (also an exception), and the projector app ignores a hold that is past
 * its end or more than 120 s ahead, so a crashed updater never leaves the remote held.
 */
final class Finish {
    private Finish() {}

    /** The image's last copy: comma-separated partition names, empty on images update_engine copies whole. */
    static final String LIST = "ro.lumen.ota.last_copy";
    /** The gate's request property (lumen_ota.rc: request=finish starts lumen_ota_finish) and its value. */
    static final String REQUEST = "sys.lumen.ota.request", REQUEST_VALUE = "finish";   // = Preflight.REQUEST
    /** The gate's answer: copying, then ok or bad:<why> (bad:changed / bad:write = the running half kept changing). */
    static final String ANSWER = "sys.lumen.ota.finish";
    /** The hold of the remote (apps/core/lumen-remote UpdateHold.PROP: the same name, UpdateServiceTest asks it). */
    static final String HOLD = "sys.lumen.ota.hold";
    /** How long the step waits for the gate (two tries of a 150 MB copy take about 15 s on the X50). */
    static final long WAIT_MS = 110_000;
    /** The hold's end beyond the wait: below the 120 s the projector app accepts. */
    static final long HOLD_EXTRA_MS = 5_000;
    /** How often the answer is read, and when an unanswered request is sent once more. */
    static final long STEP_MS = 100, RESEND_MS = 3_000;

    enum Result {
        /** The other half holds the running half's bytes, checked: switch the slot. */
        OK,
        /** The running half kept changing (or a write failed): nothing switched, the user may try again. */
        CHANGED,
        /** The gate refused (no list, a partition it never copies, pending, sizes) or a property was refused. */
        REFUSED,
        /** No answer within the wait. */
        TIMEOUT
    }

    interface Props {
        String get(String key);

        /** false = refused */
        boolean set(String key, String value);
    }

    interface Clock {
        /** elapsedRealtime, ms */
        long now();

        void pause(long ms) throws InterruptedException;
    }

    /** The image copies something itself before the switch ({@link #LIST} names it). */
    static boolean needed(String list) { return list != null && !list.trim().isEmpty(); }

    /**
     * Holds the remote, asks the gate for the copy and waits for its answer (worker thread only); the hold ends on
     * every path. A fresh answer is one seen after this request: the answer is cleared first, so an old "ok" of an
     * earlier run never counts.
     */
    static Result copy(Props p, Clock c) {
        long start = c.now();
        if (!p.set(HOLD, String.valueOf(start + WAIT_MS + HOLD_EXTRA_MS))) return Result.REFUSED;
        try {
            // an init trigger needs the value to change: cleared first (it is still "finish" or "probe" from before)
            if (!p.set(ANSWER, "") || !p.set(REQUEST, "") || !p.set(REQUEST, REQUEST_VALUE)) return Result.REFUSED;
            boolean started = false, resent = false;
            while (true) {
                String a = p.get(ANSWER).trim();
                if ("ok".equals(a)) return Result.OK;
                if (a.startsWith("bad:changed") || a.startsWith("bad:write")) return Result.CHANGED;
                if (a.startsWith("bad:")) return Result.REFUSED;
                if (!a.isEmpty()) started = true;              // "copying": the gate runs
                long waited = c.now() - start;
                if (waited >= WAIT_MS) return Result.TIMEOUT;
                if (!started && !resent && waited >= RESEND_MS) {
                    resent = true;
                    if (!p.set(REQUEST, "") || !p.set(REQUEST, REQUEST_VALUE)) return Result.REFUSED;
                }
                c.pause(STEP_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.TIMEOUT;
        } finally {
            p.set(HOLD, "");
        }
    }
}
