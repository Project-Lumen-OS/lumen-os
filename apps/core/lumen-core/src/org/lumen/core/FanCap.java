// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "fan" (Core API level 17) for the module Cooling fan: Auto or one of the fixed steps that the stock's own menu has. The vendor turns the fans, stores the
 * choice and watches the heat ({@link Unit}); Core sends what the user has chosen, once, and knows that it is a loan.
 *
 * <p>Rules: (1) only a value of {@link #OPTIONS}; (2) one module has the fans, another one hears busy; (3) a step is never sent a second time. The vendor brings it back by itself after a
 * restart and a sleep, and it goes back to Auto for good when a sensor gets too warm. Another call would undo that, so a module that comes back with the step it had finds it in
 * force, or hears {@link CoreProtocol#FAN_CHANGED}; (4) a module that lets go, dies, is switched off or removed leaves Auto, tried again until the vendor says so ({@link Debt}). A sleep
 * ends its run too, but there the step stays, as in the stock. Whoever has not come back for it a minute after the wake or the start of Core has lost it; (5) the loan is on the
 * disk before the vendor hears of it ({@link Mark}), for the vendor stores the step as well; (6) the store of the vendor belongs to every system on this projector, and the loan only to
 * this one. So Auto goes back before another system starts ({@link #leave}). A power cut leaves no time for that.
 *
 * <p>Threads: any. The vendor takes a third of a second for a step, so its calls run one at a time under a lock of their own, and {@link #clientGone} waits for none.
 */
public final class FanCap implements CoreCalls.Capability {
    /** The family's side: the vendor's calls and what the stock asks before it sends one. */
    public interface Unit {
        /** One of {@link #OPTIONS}; null when the vendor has the fans for itself for a while (a dark screen), and then it puts back what it had before. */
        String read() throws Exception;

        /** Why the stock would not let the user change the fans now, which have {@code now}; null: it would. */
        String refuses(String now) throws Exception;

        void write(String value) throws Exception;

        /** Android is awake. */
        boolean awake();

        /** Another system comes after this one, or this one without its data. From now on no step goes out. */
        boolean leaves();
    }

    /** The loan on the disk, "PACKAGE STEP". */
    public interface Mark {
        /** "" when there is none. */
        String get();

        /** False: it was not kept. "" takes the mark away. */
        boolean set(String loan);
    }

    private static final String AUTO = CoreProtocol.FAN_AUTO;
    /** What the stock's menu offers, in its order. */
    public static final List<String> OPTIONS = Stream.concat(Stream.of(AUTO), IntStream.rangeClosed(1, 10).mapToObj(String::valueOf)).toList();
    /** So long a step waits for its module. */
    static final long CLAIM_MS = 60_000L;

    private final Unit unit;
    private final Mark mark;
    private final Debt.Worker worker;
    /** The way back to Auto of a step that nobody has any more. */
    private final Debt debt;
    /** Held across the vendor's calls, one at a time; never together with a wait for this object's monitor. */
    private final Object io = new Object();
    private Object holder;
    /** The package whose step the vendor has, and the step; null for none. Without a {@link #holder} it waits for its module, or for its way back. */
    private String pkg, step;
    /** The step was left at a sleep or by an earlier Core, and nobody has seen the projector awake since. */
    private boolean left;
    /** Under {@link #io}: the vendor did not say what came of the last call for this step. */
    private boolean unsure;

    /** {@code worker}: the thread on which a step goes back, never the main or a HAL thread. */
    public FanCap(Unit unit, Mark mark, Debt.Worker worker) {
        this.unit = unit;
        this.mark = mark;
        this.worker = worker;
        debt = new Debt(worker, this::again);
        String[] loan = mark.get().split(" ");
        if (loan.length != 2) return;
        pkg = loan[0];
        step = loan[1];
        left = true;
        debt.owe(CLAIM_MS);
    }

    @Override public String[] verbs() { return new String[] {CoreProtocol.FAN_INFO, CoreProtocol.FAN_SET}; }

    @Override public Map<String, String> limits() { return Map.of(CoreProtocol.KEY_OPTIONS, String.join(",", OPTIONS)); }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        return switch (verb) {
            case CoreProtocol.FAN_INFO -> info(client);
            case CoreProtocol.FAN_SET -> set(CorePort.s(args, CoreProtocol.KEY_VALUE), client);
            default -> null;
        };
    }

    /** The kill switch. At a sleep the step stays with the vendor, which keeps it over the standby. */
    @Override public void clientGone(Object client) {
        if (!has(client)) return;
        if (unit.awake()) {
            worker.post(() -> letGo(client), 0);
            return;
        }
        synchronized (this) {
            if (!has(client)) return;
            holder = null;
            left = true;
        }
        debt.owe(CLAIM_MS);
    }

    private Map<String, Object> info(Object client) {
        synchronized (io) {
            if (unit.leaves()) {
                leave();
                return says(client, null);                        // so the row keeps its step for the next start of this system
            }
            String now = look();
            Object h = holder();
            if (AUTO.equals(now)) release();                      // too warm: the vendor has gone back to Auto
            else if (h != null && now != null) lend(h, now);
            return says(client, now);
        }
    }

    /**
     * This system ends, and the next one has the same store of the vendor and no loan in it: Auto goes there now. With it the loan ends, and a module that has its step on the row sends it anew when
     * this system starts again. Not so when the vendor was on Auto by itself or did not say what it had: then the loan stays, and the module hears {@link CoreProtocol#FAN_CHANGED}.
     */
    public void leave() {
        synchronized (io) {
            if (!lent()) return;
            String had = look();
            if (AUTO.equals(had)) return;
            if (AUTO.equals(send(AUTO)) && had != null) lend(null, AUTO);
        }
    }

    private Map<String, Object> set(String want, Object client) throws Exception {
        if (want == null || !OPTIONS.contains(want)) return CoreCalls.refused(CoreProtocol.FAN_NOT_A_VALUE);
        synchronized (io) {
            if (busy(client)) return CoreCalls.refused(CoreProtocol.KEY_BUSY);
            if (AUTO.equals(want)) return auto(client);
            String now = unit.leaves() ? null : look();
            if (now == null) return refused(CoreProtocol.FAN_NOT_NOW, null);
            String why = null;
            if (lent(client, want) && !unsure) {
                if (!want.equals(now)) why = CoreProtocol.FAN_CHANGED;
            } else if (!want.equals(now)) {
                why = unit.refuses(now);
                if (why != null) return refused(why, now);
                if (!lend(client, want)) return refused(CoreProtocol.FAN_NOT_NOW, now);
                now = send(want);
                unsure = now == null;
                if (unsure) return refused(CoreProtocol.FAN_NOT_NOW, null);              // it may have come through, so the loan stays
                if (!want.equals(now)) why = CoreProtocol.FAN_VENDOR;
            }
            if (!lend(client, now)) return refused(CoreProtocol.FAN_NOT_NOW, now);
            return why == null ? says(client, now) : refused(why, now);
        }
    }

    /** A step that nobody has lent was chosen in the menu of the stock, or an earlier Lumen has left it. It stays, and the answer says so: whoever wants Auto then takes it first. */
    private Map<String, Object> auto(Object client) {
        letGo(client);
        String now = look();
        if (!has(client)) return says(client, now);
        if (!AUTO.equals(now)) return refused(CoreProtocol.FAN_NOT_NOW, now);     // it is tried again
        lend(null, AUTO);                                          // the vendor was there before the user, and there is nobody left to tell
        return says(client, now);
    }

    private static Map<String, Object> refused(String why, String now) {
        Map<String, Object> r = CoreCalls.refused(why);
        if (now != null) r.put(CoreProtocol.KEY_VALUE, now);
        return r;
    }

    private Map<String, Object> says(Object client, String now) {
        Map<String, Object> r = CorePort.args(CoreProtocol.KEY_OPTIONS, OPTIONS.toArray(new String[0]), CoreProtocol.KEY_HELD, client.equals(holder()),
                CoreProtocol.KEY_BUSY, busy(client));
        if (now != null) r.put(CoreProtocol.KEY_VALUE, now);
        return r;
    }

    private synchronized Object holder() { return holder; }

    private synchronized boolean lent() { return step != null; }

    /** Nobody holds the fans. What was lent is still known, until its module has heard what became of it. */
    private synchronized void release() {
        holder = null;
        left = false;
    }

    private synchronized boolean busy(Object client) { return holder != null && !CoreCalls.sameApp(holder, client); }

    /** The step is that of {@code client}, or waits for its package. */
    private synchronized boolean has(Object client) { return step != null && (holder == null ? pkg.equals(of(client)) : holder.equals(client)); }

    /** It wants the step that it had already: its run had ended at a sleep, with its process or with an earlier Core. Core may not have noticed yet. */
    private synchronized boolean lent(Object client, String want) { return want.equals(step) && pkg.equals(of(client)); }

    private static String of(Object client) { return String.valueOf(CoreCalls.pkg(client)); }

    /** Under {@link #io}: the vendor has {@code value}, for {@code client}; with Auto nobody has anything any more. False: the disk did not keep it, and all is as before. */
    private boolean lend(Object client, String value) {
        boolean auto = AUTO.equals(value);
        String who = auto ? null : of(client), what = auto ? null : value;
        if (!same(who, what) && !mark.set(auto ? "" : who + " " + what)) return false;
        synchronized (this) {
            holder = auto ? null : client;
            pkg = who;
            step = what;
            left = false;
        }
        unsure = false;
        return true;
    }

    private synchronized boolean same(String who, String what) { return what == null ? step == null : what.equals(step) && who.equals(pkg); }

    /** {@code client} wants nothing any more. */
    private void letGo(Object client) {
        synchronized (io) {
            if (has(client)) giveBack(Debt.FIRST_MS);
        }
    }

    /** The time of a try has come. From the first look at a projector that is awake the module has another {@link #CLAIM_MS} to come back. */
    private void again(long next) {
        synchronized (io) {
            boolean awake = unit.awake(), waits;
            synchronized (this) {
                if (step == null || holder != null) return;
                waits = left;
                left = !awake;
            }
            if (waits) debt.owe(CLAIM_MS);
            else giveBack(next);
        }
    }

    /**
     * Under {@link #io}: Auto, or another try in {@code next} ms. Behind a dark screen the vendor would put its step back over it, so that has to wait. If the vendor is on Auto and
     * Core has not sent it, a sensor was too warm: the loan stays, or a module that is back in a moment would send the step to a warm projector.
     */
    private void giveBack(long next) {
        release();
        String now = look();
        if (AUTO.equals(now) && !unsure) return;
        if (now != null && !AUTO.equals(now)) {
            now = send(AUTO);
            unsure = now == null;
        }
        if (AUTO.equals(now)) lend(null, AUTO);
        else debt.owe(next);
    }

    /** Under {@link #io}: what the vendor says after {@code value} was sent, which also tells whether a call that failed has come through. */
    private String send(String value) {
        try {
            unit.write(value);
        } catch (Exception e) {
            // the look tells
        }
        return look();
    }

    private String look() {
        try {
            return unit.read();
        } catch (Exception e) {
            return null;
        }
    }
}
