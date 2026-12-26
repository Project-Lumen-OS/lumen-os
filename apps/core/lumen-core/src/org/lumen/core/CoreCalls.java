// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;

/**
 * The operations of Lumen Core (lumen-module-api CoreProtocol) without Android: a trusted caller's call answered by
 * the projector app's own engines. The menu features (features, read, set, run, open) are the menu's engine through
 * {@link Projector}, the one implementation the network API drives too (lumen-menu MenuRemote): the same stock
 * refusals, writes and screens, no HAL call of its own. A family adds what only it can give (the frame stats of its
 * capture, its light) as a named {@link Capability}; "light.set" reaches the capability "light" with the verb "set".
 * An untrusted caller is denied before anything runs. Any thread; the menu engine waits for its main thread itself.
 */
public final class CoreCalls {
    /** What a family gives modules beyond the menu (one name, several verbs). */
    public interface Capability {
        /**
         * One verb for {@code client}, the calling app in its life of now ({@link Caller#life}); null = no such verb. Results under
         * CoreProtocol keys; a throw answers "failed". A capability that changes the unit (the light) keeps a lease that
         * ends by itself when the client stops calling (its own watchdog) and on {@link #clientGone}. An app that is back takes over what
         * its earlier life still holds: "busy" is only for another app ({@link CoreCalls#sameApp}).
         */
        Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception;

        /**
         * The client died or let go: undo what it left behind (the light back, a capture closed). It may come late, when the app is back
         * and has taken the same thing again: that hold is of a later life, equals none of {@code client} and stays.
         */
        default void clientGone(Object client) {}

        /** The verbs this capability answers on this unit (OP_CAPS); empty = not listed. */
        default String[] verbs() { return new String[0]; }

        /** Its limits on this unit as key -> value (OP_CAPS: what a module may ask here, e.g. the light's floor). */
        default Map<String, String> limits() { return Collections.emptyMap(); }
    }

    /** Who calls, as the binder door classified the calling app by its signer. */
    public static final class Caller {
        /** Signed by the Lumen module key. */
        public final boolean module;
        /** Signed by this image's platform key (Lumen Store, the projector app itself). */
        public final boolean platform;
        /** For the log: the calling uid and package. */
        public final String who;
        /** The calling uid, -1 unknown. */
        public final int uid;
        /** The calling package (the module whose settings Core keeps), null unknown. */
        public final String pkg;
        /**
         * Which life of the app this is: a new one begins each time Core hears that the app died or let go ({@link CoreCalls#clientGone}).
         * A capability keeps the leases under app and life (equals), so the undo of one life leaves alone what the next one has taken.
         */
        final int life;

        public Caller(boolean module, boolean platform, String who) {
            this(module, platform, who, -1, null);
        }

        public Caller(boolean module, boolean platform, String who, int uid, String pkg) {
            this(module, platform, who, uid, pkg, 0);
        }

        private Caller(boolean module, boolean platform, String who, int uid, String pkg, int life) {
            this.module = module;
            this.platform = platform;
            this.who = who;
            this.uid = uid;
            this.pkg = pkg;
            this.life = life;
        }

        /** A client known only by its uid and package (a module's death, its removal): the same app as its calls' Caller. */
        public static Caller of(int uid, String pkg) {
            return new Caller(false, false, "uid:" + uid + " " + pkg, uid, pkg);
        }

        private Caller in(int life) { return new Caller(module, platform, who, uid, pkg, life); }

        /** The app itself, whichever life: its uid, without one its log name. */
        private Object app() { return uid >= 0 ? (Object) uid : who; }

        @Override public boolean equals(Object o) {
            return o instanceof Caller && life == ((Caller) o).life && Objects.equals(app(), ((Caller) o).app());
        }

        @Override public int hashCode() { return uid; }

        public boolean trusted() { return module || platform; }

        @Override public String toString() {
            return who + (module ? " module" : "") + (platform ? " platform" : "");
        }
    }

    /** The app behind a client, the same one in every life of it. */
    static Object app(Object client) { return client instanceof Caller ? ((Caller) client).app() : client; }

    /** Two clients are the same app, perhaps in two of its lives. */
    public static boolean sameApp(Object a, Object b) { return Objects.equals(app(a), app(b)); }

    private final Supplier<Projector> projector;
    private final Supplier<String> serialSha256;
    private final Supplier<Long> lumenCode;
    private final Map<String, Capability> capabilities;
    /** The life of now of each app that ended one ({@link Caller#life}); the first one is 0. */
    private final Map<Object, Integer> lives = new ConcurrentHashMap<>();
    private volatile java.util.function.LongSupplier eventSeq = () -> 0L;
    private volatile java.util.concurrent.Executor gone = Runnable::run;
    private volatile java.util.function.Consumer<Object> heard = client -> { };
    private volatile Supplier<String> unit = () -> "", stock = () -> "";

    /**
     * @param projector    the menu engine of the projector app (null until the app built it)
     * @param serialSha256 the sha256 of the unit's serial number (what the catalog opens for single projectors), "" when unknown
     * @param lumenCode    the Lumen version code of the image (the catalog's version ranges), 0 when unknown
     */
    public CoreCalls(Supplier<Projector> projector, Supplier<String> serialSha256, Supplier<Long> lumenCode,
            Map<String, Capability> capabilities) {
        this.projector = projector;
        this.serialSha256 = serialSha256;
        this.lumenCode = lumenCode;
        this.capabilities = capabilities;
    }

    /** Core's event sequence (CoreEvents.seq): every answer carries it, so a module polls events only when it moved. */
    public void eventSeq(java.util.function.LongSupplier seq) {
        if (seq != null) eventSeq = seq;
    }

    /**
     * OP_INFO's unit (lumen-privacy UnitId of the serial, never the serial: the one value of it a module may hand to a
     * Lumen server) and stock (the projector's own firmware version the image runs on); both "" when unknown.
     */
    public void unitFacts(Supplier<String> unit, Supplier<String> stock) {
        if (unit != null) this.unit = unit;
        if (stock != null) this.stock = stock;
    }

    public Map<String, Object> call(Caller who, String op, Map<String, Object> args) {
        if (who == null || !who.trusted()) return error(CoreProtocol.ERR_DENIED);
        if (op == null) return error(CoreProtocol.ERR_UNKNOWN_OP);
        Map<String, Object> r;
        try {
            switch (op) {
                case CoreProtocol.OP_INFO: r = info(); break;
                case CoreProtocol.OP_CAPS: r = caps(); break;
                case CoreProtocol.OP_FEATURES: r = features(); break;
                case CoreProtocol.OP_READ: r = read(str(args, CoreProtocol.KEY_ID)); break;
                case CoreProtocol.OP_SET:
                case CoreProtocol.OP_RUN:
                case CoreProtocol.OP_OPEN: r = act(op, args); break;
                default: r = capability(op, args, who);
            }
        } catch (NotReady e) {
            r = error(CoreProtocol.ERR_NOT_READY);
        }
        r.put(CoreProtocol.KEY_EVENT_SEQ, eventSeq.getAsLong());
        return r;
    }

    /**
     * A client of the capabilities is gone (its package removed or stopped, its process dead): every capability undoes
     * what it left, on the family's HAL thread ({@link #goneThread}): the undo is vendor calls (the light back, the
     * capture's clear) and the gone notices come on the main thread (an unbind, a package removal), where the vendor's
     * HAL clients refuse every call. The life of the client ends here and now. Until that thread comes to the undo the app may be back,
     * and what it takes from now on is of its next life.
     */
    public void clientGone(Object client) {
        Object ended = client instanceof Caller ? ((Caller) client).in(lives.merge(app(client), 1, Integer::sum) - 1) : client;
        gone.execute(() -> {
            for (Capability c : capabilities.values()) undo(c, ended);
        });
    }

    private static void undo(Capability c, Object ended) {
        try {
            c.clientGone(ended);
        } catch (RuntimeException ignored) {
            // the next capability still gets it
        }
    }

    /** Who hears of each client that has called a capability (CoreSessions.heard: one without a session ends by its silence). */
    public void heard(java.util.function.Consumer<Object> h) {
        if (h != null) heard = h;
    }

    /** The family's HAL thread for {@link #clientGone} (none given: the caller's thread). */
    public void goneThread(java.util.concurrent.Executor e) {
        if (e != null) gone = e;
    }

    private Map<String, Object> info() {
        Map<String, Object> r = ok();
        Map<String, String> i = null;
        try {
            i = engine().info();
        } catch (NotReady e) {
            i = Collections.emptyMap();
        }
        r.put(CoreProtocol.KEY_API, CoreProtocol.API);
        r.put(CoreProtocol.KEY_API_MIN, CoreProtocol.API_MIN);
        r.put(CoreProtocol.KEY_MODEL, orEmpty(i.get("model")));
        r.put(CoreProtocol.KEY_NAME, orEmpty(i.get("name")));
        r.put(CoreProtocol.KEY_DEVICE, orEmpty(i.get("device")));
        r.put(CoreProtocol.KEY_LUMEN, orEmpty(i.get("build")));
        r.put(CoreProtocol.KEY_SERIAL_SHA256, orEmpty(serialSha256.get()));
        String u = orEmpty(unit.get());
        r.put(CoreProtocol.KEY_UNIT, u.matches("[0-9a-f]{4}") ? u : "");
        r.put(CoreProtocol.KEY_STOCK, orEmpty(stock.get()));
        Long code = lumenCode.get();
        r.put(CoreProtocol.KEY_LUMEN_CODE, code == null ? 0L : code);
        r.put(CoreProtocol.KEY_CAPABILITIES, capabilityNames().toArray(new String[0]));
        return r;
    }

    /** OP_CAPS: every capability of this unit, its verbs and its limits, sorted by name. */
    private Map<String, Object> caps() {
        List<String> names = capabilityNames();
        String[] verbs = new String[names.size()], limits = new String[names.size()];
        for (int k = 0; k < names.size(); k++) {
            Capability c = capabilities.get(names.get(k));
            verbs[k] = c == null ? "" : String.join("|", c.verbs());
            limits[k] = c == null ? "" : limits(c.limits());
        }
        Map<String, Object> r = ok();
        r.put(CoreProtocol.KEY_API, CoreProtocol.API);
        r.put(CoreProtocol.KEY_NAMES, names.toArray(new String[0]));
        r.put(CoreProtocol.KEY_VERBS, verbs);
        r.put(CoreProtocol.KEY_LIMITS, limits);
        return r;
    }

    /** "k=v;k=v" in key order (the wire of a capability's limits). */
    static String limits(Map<String, String> m) {
        if (m == null || m.isEmpty()) return "";
        List<String> keys = new ArrayList<>(m.keySet());
        Collections.sort(keys);
        StringBuilder b = new StringBuilder();
        for (String k : keys) {
            if (b.length() > 0) b.append(';');
            b.append(k).append('=').append(m.get(k));
        }
        return b.toString();
    }

    private Map<String, Object> features() throws NotReady {
        List<Projector.Feature> fs = engine().features();
        int n = fs.size();
        String[] ids = new String[n], kinds = new String[n], options = new String[n];
        int[] min = new int[n], max = new int[n];
        for (int k = 0; k < n; k++) {
            Projector.Feature f = fs.get(k);
            ids[k] = f.id;
            kinds[k] = f.kind;
            options[k] = String.join("|", f.options);
            min[k] = f.min;
            max[k] = f.max;
        }
        Map<String, Object> r = ok();
        r.put(CoreProtocol.KEY_IDS, ids);
        r.put(CoreProtocol.KEY_KINDS, kinds);
        r.put(CoreProtocol.KEY_OPTIONS, options);
        r.put(CoreProtocol.KEY_MIN, min);
        r.put(CoreProtocol.KEY_MAX, max);
        return r;
    }

    private Map<String, Object> read(String id) throws NotReady {
        Projector.Reading all = engine().reading();
        Map<String, Object> r = ok();
        if (id != null) {
            String v = all.values.get(id);
            // the projector has it and did not say it now, which is something else than a name that nobody knows
            if (v == null) return error(all.unread.contains(id) ? CoreProtocol.ERR_NOT_READY : CoreProtocol.ERR_BAD_ARGS);
            r.put(CoreProtocol.KEY_VALUE, v);
            return r;
        }
        r.put(CoreProtocol.KEY_IDS, all.values.keySet().toArray(new String[0]));
        r.put(CoreProtocol.KEY_VALUES, all.values.values().toArray(new String[0]));
        r.put(CoreProtocol.KEY_UNREAD, all.unread.toArray(new String[0]));
        return r;
    }

    private Map<String, Object> act(String op, Map<String, Object> args) throws NotReady {
        String id = str(args, CoreProtocol.KEY_ID);
        String value = str(args, CoreProtocol.KEY_VALUE);
        if (id == null || (CoreProtocol.OP_SET.equals(op) && value == null)) return error(CoreProtocol.ERR_BAD_ARGS);
        Projector p = engine();
        Projector.Outcome o = CoreProtocol.OP_SET.equals(op) ? p.set(id, value)
                : CoreProtocol.OP_RUN.equals(op) ? p.run(id) : p.open(id);
        return outcome(o);
    }

    private Map<String, Object> capability(String op, Map<String, Object> args, Caller who) {
        String name = CoreProtocol.capabilityOf(op);
        Capability c = name == null ? null : capabilities.get(name);
        if (c == null) return error(CoreProtocol.ERR_UNKNOWN_OP);
        Caller client = who.in(lives.getOrDefault(who.app(), 0));
        try {
            Map<String, Object> r = c.call(op.substring(name.length() + 1), args, client);
            if (r == null) return error(CoreProtocol.ERR_UNKNOWN_OP);
            Map<String, Object> out = ok();
            out.putAll(r);
            return out;
        } catch (Exception e) {
            return error(CoreProtocol.ERR_FAILED);
        } finally {
            // The app was switched off, or died, while this call was at work: the undo may have come before what the call took, and no other one ends that life again.
            if (lives.getOrDefault(who.app(), 0) != client.life) gone.execute(() -> undo(c, client));
            if (!CoreProtocol.CAP_SESSION.equals(name)) heard.accept(client);
        }
    }

    static Map<String, Object> outcome(Projector.Outcome o) {
        switch (o.kind) {
            case DONE: {
                Map<String, Object> r = ok();
                if (o.now != null) r.put(CoreProtocol.KEY_VALUE, o.now);
                return r;
            }
            case REFUSED: {
                Map<String, Object> r = error(CoreProtocol.ERR_REFUSED);
                if (o.reason != null) r.put(CoreProtocol.KEY_REASON, o.reason);
                return r;
            }
            case TIMEOUT: return error(CoreProtocol.ERR_TIMEOUT);
            case NOT_READY: return error(CoreProtocol.ERR_NOT_READY);
            default: return error(CoreProtocol.ERR_FAILED);
        }
    }

    private static final class NotReady extends Exception {
        private static final long serialVersionUID = 1L;
    }

    private Projector engine() throws NotReady {
        Projector p;
        try {
            p = projector.get();
        } catch (RuntimeException e) {
            throw new NotReady();
        }
        if (p == null) throw new NotReady();
        return p;
    }

    private static String str(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        return v instanceof String && !((String) v).isEmpty() ? (String) v : null;
    }

    private static String orEmpty(String s) { return s == null ? "" : s; }

    static Map<String, Object> ok() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_OK, true);
        return r;
    }

    static Map<String, Object> error(String why) {
        Map<String, Object> r = new HashMap<>();
        r.put(CoreProtocol.KEY_OK, false);
        r.put(CoreProtocol.KEY_ERROR, why);
        return r;
    }

    /** The capability names, sorted (info lists them). */
    public List<String> capabilityNames() {
        List<String> l;
        synchronized (capabilities) {
            l = new ArrayList<>(capabilities.keySet());
        }
        Collections.sort(l);
        return l;
    }
}
