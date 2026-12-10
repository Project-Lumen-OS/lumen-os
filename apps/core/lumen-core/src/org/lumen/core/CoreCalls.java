// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.netapi.Projector;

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
         * One verb for {@code client} (the calling app, CoreCalls.Caller.who); null = no such verb. Results under
         * CoreProtocol keys; a throw answers "failed". A capability that changes the unit (the light) keeps a lease that
         * ends by itself when the client stops calling (its own watchdog) and on {@link #clientGone}.
         */
        Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception;

        /** The client died or let go: undo what it left behind (the light back, a capture closed). */
        default void clientGone(Object client) {}
    }

    /** Who calls, as the binder door classified the calling app by its signer. */
    public static final class Caller {
        /** Signed by the Lumen module key. */
        public final boolean module;
        /** Signed by this image's platform key (Lumen Store, the projector app itself). */
        public final boolean platform;
        /** For the log: the calling uid and package. */
        public final String who;

        public Caller(boolean module, boolean platform, String who) {
            this.module = module;
            this.platform = platform;
            this.who = who;
        }

        public boolean trusted() { return module || platform; }

        @Override public String toString() {
            return who + (module ? " module" : "") + (platform ? " platform" : "");
        }
    }

    private final Supplier<Projector> projector;
    private final Supplier<String> serialSha256;
    private final Supplier<Long> lumenCode;
    private final Map<String, Capability> capabilities;

    /**
     * @param projector    the menu engine of the projector app (null until the app built it)
     * @param serialSha256 the sha256 of the unit's serial number (the catalog's tester access), "" when unknown
     * @param lumenCode    the Lumen version code of the image (the catalog's version ranges), 0 when unknown
     */
    public CoreCalls(Supplier<Projector> projector, Supplier<String> serialSha256, Supplier<Long> lumenCode,
            Map<String, Capability> capabilities) {
        this.projector = projector;
        this.serialSha256 = serialSha256;
        this.lumenCode = lumenCode;
        this.capabilities = capabilities;
    }

    public Map<String, Object> call(Caller who, String op, Map<String, Object> args) {
        if (who == null || !who.trusted()) return error(CoreProtocol.ERR_DENIED);
        if (op == null) return error(CoreProtocol.ERR_UNKNOWN_OP);
        try {
            switch (op) {
                case CoreProtocol.OP_INFO: return info();
                case CoreProtocol.OP_FEATURES: return features();
                case CoreProtocol.OP_READ: return read(str(args, CoreProtocol.KEY_ID));
                case CoreProtocol.OP_SET:
                case CoreProtocol.OP_RUN:
                case CoreProtocol.OP_OPEN: return act(op, args);
                default: return capability(op, args, who);
            }
        } catch (NotReady e) {
            return error(CoreProtocol.ERR_NOT_READY);
        }
    }

    /** A client of the capabilities is gone (its package removed or stopped): every capability undoes what it left. */
    public void clientGone(Object client) {
        for (Capability c : capabilities.values()) {
            try {
                c.clientGone(client);
            } catch (RuntimeException ignored) {
                // the next capability still gets it
            }
        }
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
        r.put(CoreProtocol.KEY_MODEL, orEmpty(i.get("model")));
        r.put(CoreProtocol.KEY_LUMEN, orEmpty(i.get("build")));
        r.put(CoreProtocol.KEY_SERIAL_SHA256, orEmpty(serialSha256.get()));
        Long code = lumenCode.get();
        r.put(CoreProtocol.KEY_LUMEN_CODE, code == null ? 0L : code);
        r.put(CoreProtocol.KEY_CAPABILITIES, capabilities.keySet().toArray(new String[0]));
        return r;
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
        Map<String, String> all = engine().read();
        Map<String, Object> r = ok();
        if (id != null) {
            String v = all.get(id);
            if (v == null) return error(CoreProtocol.ERR_BAD_ARGS);
            r.put(CoreProtocol.KEY_VALUE, v);
            return r;
        }
        r.put(CoreProtocol.KEY_IDS, all.keySet().toArray(new String[0]));
        r.put(CoreProtocol.KEY_VALUES, all.values().toArray(new String[0]));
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
        Object client = who.who;
        try {
            Map<String, Object> r = c.call(op.substring(name.length() + 1), args, client);
            if (r == null) return error(CoreProtocol.ERR_UNKNOWN_OP);
            Map<String, Object> out = ok();
            out.putAll(r);
            return out;
        } catch (Exception e) {
            return error(CoreProtocol.ERR_FAILED);
        }
    }

    static Map<String, Object> outcome(Projector.Outcome o) {
        switch (o.kind) {
            case DONE: return ok();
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
        List<String> l = new ArrayList<>(capabilities.keySet());
        Collections.sort(l);
        return l;
    }
}
