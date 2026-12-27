// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "dv_black" (Core API level 11): the black floor (Tmin) of the Dolby Vision display target, from RAM.
 *
 * <p>The vendor's DV config parser builds the DM target from its factory cfg overridden by a user file it writes itself
 * (one per light mode set: Tmax for the DV screen size, Tmin, Tgamma, TPrimaries per picture mode); it rewrites that
 * file from its in-memory table on every DV screen size change and reads it back at once (its config library's
 * control call). The stock files say Tmin 0.1 nit; {@link DvTarget} explains the corrected
 * {@link DvTarget#CORRECTED}. One apply ({@link #apply}), under the unit's own lock:
 * <ol>
 *   <li>{@link Unit#open}: the bridge's ONE RAM layer over every user file, writable (made the first time from what the
 *       files hold; after that it stays until the next restart, the bridge has no verb to take it away);</li>
 *   <li>{@link Unit#rebuild}: the vendor's own DV screen size call with the current size and gain: it writes its table
 *       (the size of now) into the layer;</li>
 *   <li>{@link Unit#top}: what it wrote; each file's Tmin lines set ({@link DvTarget#withTmin}, or the stock file's
 *       values back for stock), every other byte as the vendor wrote it, through {@link DvTarget#allowed};</li>
 *   <li>{@link Unit#seal}: those bytes into the layer, the layer read-only (the vendor's next write fails);</li>
 *   <li>{@link Unit#rebuild} again: the vendor reads the sealed files and pushes the DM target;</li>
 *   <li>{@link Unit#floor}: the inputs' EDID Dolby block says the matching Target Min PQ ({@link DvTarget#vsvdbMin}).</li>
 * </ol>
 * Why never an unbind: the vendor's table may hold the layer's floor (it reads the user file when its light mode set
 * changes), and its next write would put that floor into the real file; while the layer is up every write lands in RAM.
 * So the real files never see a value of Lumen's, and a restart is the full way back.
 *
 * <p>Safety, Core's: one holder; every copy through the gate (the bridge checks it again); the holder's stop, death or
 * removal ({@link #clientGone}) puts the stock floor back on the worker, again and again until the bridge, the vendor and the EDID
 * copies have all taken it ({@link #giveBack}, {@link Debt}); so does a corrected floor whose set broke off half way, and one that an
 * earlier run of the app left, unless a module asks for it soon ({@link #LEFT_MS}); a DV screen size or gain change from the menu
 * ({@link #onScreen}) re-applies what is in effect (a sealed layer would keep the old size otherwise); a size the
 * vendor wrote only into the layer is remembered ({@link Unit#stale}) and, at a start with no layer, written by the
 * vendor itself through the same call (its own table, its own floor: what its DV screen size menu does).
 *
 * <p>Threads: set, back and the worker's jobs take the unit's lock ({@link #io}) for seconds; info answers at once.
 * Never on the main thread.
 */
public final class DvBlackCap implements CoreCalls.Capability {
    /** The family's side: the image's bridge (dv verbs), the vendor's rebuild call, the EDID copy set. */
    public interface Unit {
        /** The unit's DV user files as the vendor partition holds them (name to bytes); empty: none yet. */
        Map<String, byte[]> stock() throws Exception;

        /** The RAM layer up and writable; the number of files under it, -1 refused or failed. */
        int open() throws Exception;

        /** The vendor rebuilds its DV target with its current DV screen size and gain; false when it refused. */
        boolean rebuild() throws Exception;

        /** What every layered file holds now (name to bytes). */
        Map<String, byte[]> top() throws Exception;

        /** These bytes into the layer, then the layer read-only; false when the bridge refused. */
        boolean seal(Map<String, byte[]> files) throws Exception;

        /** The files under the layer now: 0 none, -1 unknown (no dv verbs in this image). */
        int layered();

        /** The inputs' Dolby block says Target Min PQ {@code code} (-1 stock); null or the refusal. */
        String floor(int code);

        /** A DV screen size lives only in the layer (the vendor's file holds an older one): kept across restarts. */
        boolean stale();

        void stale(boolean on);
    }

    public static final String CORRECTED = CoreProtocol.DV_BLACK_CORRECTED, STOCK = CoreProtocol.DV_BLACK_STOCK;
    /** Refusal reasons (KEY_REASON). */
    public static final String BUSY = "busy", VALUE = "value", NO_FILES = CoreProtocol.DV_BLACK_NO_FILES,
            BRIDGE = "bridge", FILE = "file", HAL = CoreProtocol.DV_BLACK_HAL;

    /** So long after a restart of the app the module that held the corrected floor may ask for it again. */
    static final long LEFT_MS = 60_000L;

    private final Unit unit;
    private final Debt.Worker worker;
    /** The stock floor is owed. */
    private final Debt debt;
    /** Held across the unit's slow calls, one at a time; never together with a wait for this object's monitor. */
    private final Object io = new Object();
    /** the client whose corrected floor is in effect, null when none */
    private Object holder;
    /** the client whose set runs now */
    private Object setting;
    private int steps;
    /** what the layer holds: CORRECTED, STOCK, or null when there is no layer (the vendor's own files) */
    private String applied;
    /** the stock files, read once before the layer */
    private Map<String, byte[]> stock;
    /** The EDID copies did not take the floor of the last apply; under {@link #io} */
    private boolean edidLeft;
    private String last = "";

    /** Gone holders released on the reporting thread, once (the host tests). */
    public DvBlackCap(Unit unit) {
        this(unit, Debt.ONCE);
    }

    /** {@code worker}: where a gone holder's release, its next tries and a re-apply after a screen size change run. */
    public DvBlackCap(Unit unit, Debt.Worker worker) {
        this.unit = unit;
        this.worker = worker;
        debt = new Debt(worker, this::again);
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        return switch (verb) {
            case CoreProtocol.DV_BLACK_INFO -> info(client);
            case CoreProtocol.DV_BLACK_SET -> set(CorePort.s(args, CoreProtocol.KEY_VALUE), client);
            case CoreProtocol.DV_BLACK_BACK -> {
                release("back", client);
                yield info(client);
            }
            default -> null;
        };
    }

    @Override public String[] verbs() {
        return new String[] {CoreProtocol.DV_BLACK_INFO, CoreProtocol.DV_BLACK_SET, CoreProtocol.DV_BLACK_BACK};
    }

    @Override public Map<String, String> limits() {
        return Map.of(CoreProtocol.KEY_TMIN, DvTarget.format(DvTarget.CORRECTED), CoreProtocol.KEY_VALUE, CORRECTED + "|" + STOCK);
    }

    /** The kill switch: returns at once; the stock floor goes back on the worker. */
    @Override public void clientGone(Object client) {
        synchronized (this) {
            if (!client.equals(holder) && !client.equals(setting)) return;
        }
        worker.post(() -> release("client gone", client), 0);
    }

    /**
     * The family's start (its bridge thread, before any module asks): an app restart in this boot finds the layer of
     * the earlier run (what it holds is read back); a start with no layer and a size the vendor wrote only into an
     * earlier boot's layer has the vendor write it into its own file (its own call, its own floor).
     */
    public void startup() {
        synchronized (io) {
            int n = unit.layered();
            if (n < 0) return;                             // an image without the dv verbs
            try {
                if (n == 0) {
                    if (unit.stale() && unit.rebuild()) unit.stale(false);
                    note(null, "no layer");
                } else {
                    Map<String, byte[]> top = unit.top();
                    boolean corrected = !top.isEmpty();
                    for (byte[] t : top.values()) corrected &= DvTarget.all(t, DvTarget.CORRECTED);
                    synchronized (this) {
                        applied = corrected ? CORRECTED : STOCK;
                    }
                    if (corrected || top.isEmpty()) debt.owe(LEFT_MS);      // nobody holds it yet; and what nobody could read may be corrected
                    note(null, "layer of an earlier run: " + (corrected ? CORRECTED : STOCK));
                }
            } catch (Exception e) {
                note(null, "startup: " + e);
                if (n > 0) debt.owe(LEFT_MS);
            }
        }
    }

    /** The DV screen size or gain changed from the menu: what the layer holds is applied again with the new size. */
    public void onScreen() {
        worker.post(() -> {
            synchronized (io) {
                String a;
                boolean owed;
                synchronized (this) {
                    a = applied;
                    owed = debt.open();
                }
                if (owed) giveBack(Debt.FIRST_MS);
                else if (a != null) apply(a);
            }
        }, 0);
    }

    /** For the log and the tests: what happened last. */
    public synchronized String last() {
        return last;
    }

    /** What the layer holds now, CORRECTED, STOCK, null when there is none (the tests). */
    public synchronized String applied() {
        return applied;
    }

    private Map<String, Object> set(String mode, Object client) {
        boolean corrected = CORRECTED.equals(mode);
        if (!corrected && !STOCK.equals(mode)) return CoreCalls.refused(VALUE);
        synchronized (this) {
            if (steps > 0 || holder != null && !CoreCalls.sameApp(holder, client)) return CoreCalls.refused(BUSY);
            steps++;
            setting = client;
        }
        String why = inTurn(() -> {
            String no = corrected ? apply(mode) : giveBack(Debt.FIRST_MS);
            synchronized (this) {
                if (no == null || HAL.equals(no)) holder = corrected ? client : null;
                if (holder != null) debt.paid();                // its end pays it
            }
            // refused, and perhaps in the middle of it: the corrected floor may lie there and belongs to nobody
            if (holder() == null && BRIDGE.equals(no) && corrected) debt.owe(Debt.FIRST_MS);
            return no;
        });
        return why == null ? info(client) : CoreCalls.refused(why);
    }

    /** The corrected floor of {@code client} goes: the stock floor in the layer. */
    private void release(String why, Object client) {
        synchronized (this) {
            if (!client.equals(holder) && !client.equals(setting)) return;
            steps++;
        }
        this.<Void>inTurn(() -> {
            if (!client.equals(holder())) return null;          // its set was refused, or an earlier release did it
            String r = giveBack(Debt.FIRST_MS);
            synchronized (this) {
                holder = null;
                last = "back: " + why + (r == null ? "" : " (" + r + ")");
            }
            return null;
        });
    }

    /** Does {@code job} with the unit for itself; the caller has counted it in {@link #steps}. */
    private <T> T inTurn(Supplier<T> job) {
        try {
            synchronized (io) {
                return job.get();
            }
        } finally {
            synchronized (this) {
                steps--;
                setting = null;
            }
        }
    }

    /**
     * The stock floor into the layer, for nobody wants the corrected one any more. What did not take it (the bridge, the vendor's rebuild,
     * the EDID copies while another bind runs) is asked again in {@code next} ms, until all have or a module takes the corrected floor.
     * Under {@link #io}.
     */
    private String giveBack(long next) {
        String why = apply(STOCK);
        if (why != null || edidLeft) debt.owe(next);
        else debt.paid();
        return why;
    }

    /** The time of a try has come; nothing when a module has taken the corrected floor meanwhile. */
    private void again(long next) {
        synchronized (io) {
            synchronized (this) {
                if (!debt.open()) return;
                steps++;
            }
            try {
                giveBack(next);
            } finally {
                synchronized (this) {
                    steps--;
                }
            }
        }
    }

    /**
     * The layer holds {@code mode}'s floor with the vendor's current screen size (the steps of the class comment); under
     * {@link #io}. Null, or the refusal: NO_FILES, BRIDGE, FILE (nothing sealed); HAL (sealed, the vendor did not
     * rebuild: it reads the layer at its next rebuild).
     */
    String apply(String mode) {
        boolean corrected = CORRECTED.equals(mode);
        try {
            if (!corrected && unit.layered() == 0) {           // no layer: the vendor's own files are the stock floor
                edidLeft = unit.floor(-1) != null;
                return note(null, "stock: no layer");
            }
            Map<String, byte[]> s = stock();
            if (s.isEmpty()) return note(NO_FILES, "no Dolby Vision user file on this unit");
            if (unit.open() <= 0) return note(BRIDGE, "the layer did not open");
            boolean built = unit.rebuild();                    // the vendor writes its table (the size of now)
            Map<String, byte[]> top = unit.top();
            if (top.isEmpty() || !s.keySet().containsAll(top.keySet())) return note(BRIDGE, "layer " + top.keySet());
            Map<String, byte[]> copies;
            try {
                copies = copies(top, s, corrected);
            } catch (IllegalArgumentException x) {
                return note(FILE, x.getMessage());
            }
            if (!unit.seal(copies)) return note(BRIDGE, "the bridge refused the seal");
            // a size that the vendor's own file does not have
            if (top.entrySet().stream().anyMatch(f -> !DvTarget.sameTmax(f.getValue(), s.get(f.getKey())))) unit.stale(true);
            boolean rebuilt = unit.rebuild();                  // the vendor reads the sealed files
            String fl = unit.floor(corrected ? DvTarget.vsvdbMin(DvTarget.CORRECTED) : -1);
            edidLeft = fl != null;
            String done = mode + " files " + copies.size() + (fl == null ? "" : ", EDID floor " + fl);
            synchronized (this) {
                applied = mode;
            }
            return built && rebuilt ? note(null, done) : note(HAL, done + ", the vendor did not rebuild");
        } catch (Exception e) {
            return note(BRIDGE, mode + ": " + e);
        }
    }

    /** What each file of the layer gets for the one that the vendor has just written there. IllegalArgumentException for one that no copy fits. */
    private static Map<String, byte[]> copies(Map<String, byte[]> top, Map<String, byte[]> stock, boolean corrected) {
        Map<String, byte[]> copies = new TreeMap<>();
        top.forEach((name, now) -> {
            byte[] copy;
            try {
                copy = corrected ? DvTarget.withTmin(now, DvTarget.CORRECTED) : DvTarget.withTmins(now, DvTarget.tmins(stock.get(name)));
            } catch (IllegalArgumentException x) {
                throw new IllegalArgumentException(name + ": " + x.getMessage());
            }
            if (!DvTarget.allowed(now, copy)) throw new IllegalArgumentException(name + ": the gate refused the copy");
            copies.put(name, copy);
        });
        return copies;
    }

    private Map<String, byte[]> stock() throws Exception {
        synchronized (this) {
            if (stock != null && !stock.isEmpty()) return stock;
        }
        Map<String, byte[]> s = unit.stock();
        Map<String, byte[]> keep = new TreeMap<>();
        if (s != null) for (Map.Entry<String, byte[]> e : s.entrySet()) keep.put(e.getKey(), e.getValue().clone());
        synchronized (this) {
            stock = keep;
        }
        return keep;
    }

    private Map<String, Object> info(Object client) {
        synchronized (this) {
            return CorePort.args(CoreProtocol.KEY_VALUE, CORRECTED.equals(applied) ? CORRECTED : STOCK,
                    CoreProtocol.KEY_TMIN, DvTarget.format(DvTarget.CORRECTED), CoreProtocol.KEY_FILES, stock == null ? 0 : stock.size(),
                    CoreProtocol.KEY_HELD, client.equals(holder), CoreProtocol.KEY_BUSY, holder != null && !CoreCalls.sameApp(client, holder));
        }
    }

    /** Records the outcome for the log; returns {@code why} (a refusal or null). */
    private synchronized String note(String why, String what) {
        last = (why == null ? "" : why + ": ") + what;
        return why;
    }

    /** The holder now (the tests). */
    synchronized Object holder() {
        return holder;
    }
}
