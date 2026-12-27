// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.ReplyException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * What the vendor of a gmpf family expects from its system at the start of every process: a list of steps in the order that is proven on its firmware,
 * and the place in it. The family gives the list (HidlHandshake: the Z9X and the RS 20 line, AidlHandshake: the Z9X HB). {@link HalController} owns the
 * connection and gives the turns. Everything but {@link #done} runs on its "lumen-hal" thread.
 *
 * A step with a mark is done once per boot, also when the process starts again: the mark is written with the boot_id of the kernel when the step is over.
 * An unreadable boot_id is no boot, so the step is done again.
 */
final class Handshake {
    private static final String TAG = "LumenHal";
    /** For a wait that ends only with what it waits for. */
    static final long NO_LIMIT = Long.MAX_VALUE;
    private static final long CONNECT_AGAIN_MS = 500, REGISTER_AGAIN_MS = 1_000;
    private static final int REGISTER_AGAIN = 3;

    interface Send { void to(GmpfClient vendor) throws Exception; }

    interface Question { boolean yes(GmpfClient vendor) throws Exception; }

    sealed interface Step permits Wait, Connect, Call { }

    /** Asks {@code over} every {@code everyMs}, and goes on without it after {@code atMostMs}. */
    record Wait(String what, long everyMs, long atMostMs, BooleanSupplier over, String mark) implements Step {
        Wait(String what, long everyMs, long atMostMs, BooleanSupplier over) { this(what, everyMs, atMostMs, over, null); }

        Wait once(String mark) { return new Wait(what, everyMs, atMostMs, over, mark); }
    }

    /** Looks for the vendor twice a second for {@code evenlyMs}, then less and less often. */
    record Connect(long evenlyMs) implements Step { }

    /**
     * One call. One that got lost goes out again, {@code tries} times in all, and is then given up for this process. One that the vendor answered badly was
     * delivered and is not repeated, but for a {@code state}, which is sent until the vendor has taken it.
     */
    record Call(String what, int tries, Send send, String mark, boolean state, Runnable told, Question needed) implements Step {
        Call(String what, int tries, Send send) { this(what, tries, send, null, false, () -> { }, g -> true); }

        /** Several calls can have one mark: it is written after the last of them, if none was given up. */
        Call once(String mark) { return new Call(what, tries, send, mark, state, told, needed); }

        /** {@code told}: the vendor knows it from now on ({@link BootStates}). */
        Call tells(Runnable told) { return new Call(what, tries, send, mark, state, told, needed); }

        /** A state, which counts as told also when it was given up: so it goes out again after the next reconnect. */
        Call state(Runnable told) { return new Call(what, tries, send, mark, true, told, needed); }

        /** Not sent when the answer is no, or when there is none. */
        Call onlyIf(Question needed) { return new Call(what, tries, send, mark, state, told, needed); }
    }

    private final HalController hc;
    private final long againMs;
    private final List<Send> registrations;
    private final List<Step> steps;

    /** The place in {@link #steps}, -1 before the start. */
    private volatile int at = -1;
    /** Since when this step is on, and how often its call went out. */
    private long since;
    private int tried;
    private final Set<String> givenUp = new HashSet<>();
    private int registered, registerTried;

    /** {@code againMs}: the wait before a lost call goes out again. {@code registrations}: the calls that every connection needs for the focus events. */
    Handshake(HalController hc, long againMs, List<Send> registrations, Step... steps) {
        this.hc = hc;
        this.againMs = againMs;
        this.registrations = registrations;
        this.steps = List.of(steps);
    }

    /** The last step is over. Any thread. */
    boolean done() { return at >= steps.size(); }

    /** For the diagnostics. */
    String stage() {
        int now = at;
        if (now < 0) return "not started";
        if (now >= steps.size()) return "done";
        Step step = steps.get(now);
        return step instanceof Wait w ? "waiting for " + w.what : step instanceof Call c ? c.what : "connecting to the HAL";
    }

    void start() { begin(0); }

    private void begin(int step) {
        at = step;
        since = SystemClock.elapsedRealtime();
        tried = 0;
        Log.i(TAG, "handshake: " + stage());
    }

    /**
     * Goes on as far as it can. A step that is not over asks for the next turn itself, and while the vendor is away the next turn is the one after a
     * reconnect. Calls that follow each other go out in one turn; around the others there is a turn each, so that what the app has posted comes first.
     */
    void tick() {
        while (at >= 0 && !done()) {
            Step step = steps.get(at);
            boolean over = step instanceof Wait w ? waited(w) : step instanceof Call c ? called(c) : connected((Connect) step);
            if (!over) return;
            begin(at + 1);
            if (!done() && !(step instanceof Call && steps.get(at) instanceof Call)) {
                hc.again(0);
                return;
            }
        }
    }

    private boolean waited(Wait w) {
        long ms = SystemClock.elapsedRealtime() - since;
        boolean over = isMarked(w.mark) || w.over.getAsBoolean();
        if (!over && ms < w.atMostMs) {
            hc.again(w.everyMs);
            return false;
        }
        Log.i(TAG, w.what + (over ? ": there after " : ": not there, going on after ") + ms + " ms");
        if (w.mark != null) hc.markSentInThisBoot(w.mark);
        return true;
    }

    private boolean connected(Connect c) {
        if (hc.firstConnect()) return true;
        if (hc.client().refused()) {                          // no wait helps, only another vendor: the death of this one gives the next turn
            Log.e(TAG, "the vendor is not one that this Lumen OS knows: nothing is sent");
            hc.tellRefusal();
            return false;
        }
        boolean evenly = c.evenlyMs > 0 && SystemClock.elapsedRealtime() - since <= c.evenlyMs;
        hc.again(evenly ? CONNECT_AGAIN_MS : hc.nextBackoff());
        return false;
    }

    private boolean called(Call c) {
        if (!hc.isConnected()) return false;
        if (isMarked(c.mark)) {
            Log.i(TAG, c.what + ": sent in this boot already");
            c.told.run();
            return true;
        }
        if (!needed(c)) return true;
        try {
            c.send.to(hc.client());
        } catch (Throwable t) {
            if (c.state || !(t instanceof ReplyException)) return lost(c, t);
            Log.w(TAG, c.what + ": delivered with a bad answer, not repeated: " + t);
        }
        c.told.run();
        if (c.mark != null && !givenUp.contains(c.mark) && isLast(c.mark)) hc.markSentInThisBoot(c.mark);
        return true;
    }

    private boolean needed(Call c) {
        try {
            return c.needed.yes(hc.client());
        } catch (Throwable t) {
            Log.w(TAG, c.what + ": nobody knows whether it is needed, not sent: " + t);
            return false;
        }
    }

    /** True: given up. */
    private boolean lost(Call c, Throwable why) {
        tried++;
        Log.w(TAG, c.what + ": try " + tried + " of " + c.tries + ": " + why);
        if (tried < c.tries) {
            if (hc.isConnected()) hc.again(againMs);
            return false;
        }
        if (c.state) c.told.run();
        if (c.mark != null) givenUp.add(c.mark);
        return true;
    }

    private boolean isMarked(String mark) { return mark != null && hc.sentInThisBoot(mark); }

    /** No later call has the mark. */
    private boolean isLast(String mark) { return steps.subList(at + 1, steps.size()).stream().noneMatch(s -> s instanceof Call c && mark.equals(c.mark)); }

    // ------------------------------------------------------------------ the focus events

    /** Registers for them: every connection needs it anew. */
    void register() {
        registered = registerTried = 0;
        registerNext();
    }

    private void registerNext() {
        if (!hc.isConnected()) return;
        try {
            for (; registered < registrations.size(); registered++) registrations.get(registered).to(hc.client());
        } catch (ReplyException e) {                          // the vendor has it: not sent again
            Log.w(TAG, "focus events, registration " + registered + ": " + e);
            if (++registered < registrations.size()) hc.halHandler().postDelayed(this::registerNext, REGISTER_AGAIN_MS);
        } catch (Throwable t) {
            Log.w(TAG, "focus events, registration " + registered + ": " + t);
            if (hc.isConnected() && ++registerTried <= REGISTER_AGAIN) hc.halHandler().postDelayed(this::registerNext, REGISTER_AGAIN_MS);
        }
    }
}
