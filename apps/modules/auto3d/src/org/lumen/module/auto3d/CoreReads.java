// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Auto 3D's reads over Lumen Core (Core API 6): signal.info for the input on screen and its size, stereo.info for the
 * modes and the mode now, stereo.receiver for the source's 3D announcement, stereo.set and stereo.back. Plain Java: the
 * host test runs it against Core itself.
 */
public final class CoreReads implements Driver.Reads {
    private final CorePort core;
    private final LongSupplier clock;
    private List<String> modes;
    private Map<String, String> limits;

    public CoreReads(CorePort core, LongSupplier clock) {
        this.core = core;
        this.clock = clock;
    }

    @Override public long nowMs() { return clock.getAsLong(); }

    @Override public int[] signal() {
        Map<String, Object> r = core.call(CoreProtocol.CAP_SIGNAL + ".info", new HashMap<>());
        if (!CorePort.ok(r)) return null;
        return new int[] {CorePort.i(r, "port", 0), CorePort.i(r, CoreProtocol.KEY_WIDTH, 0),
                CorePort.i(r, CoreProtocol.KEY_HEIGHT, 0), CorePort.i(r, "rate_centi", 0),
                Boolean.TRUE.equals(r.get(CoreProtocol.KEY_INTERLACED)) ? 1 : 0};
    }

    @Override public int[] receiver() {
        Map<String, Object> r = core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_RECEIVER, new HashMap<>());
        if (!CorePort.ok(r) || CorePort.b(r, CoreProtocol.KEY_REFUSED)) return null;
        return new int[] {CorePort.i(r, CoreProtocol.KEY_WIDTH, 0), CorePort.i(r, CoreProtocol.KEY_HEIGHT, 0),
                CorePort.b(r, CoreProtocol.KEY_INTERLACED) ? 1 : 0, CorePort.i(r, CoreProtocol.KEY_STRUCTURE, -1)};
    }

    @Override public boolean hasReceiver() { return limits().containsKey("receiver_ms"); }

    @Override public boolean receiverPeriodic() { return "true".equals(limits().get("receiver_periodic")); }

    @Override public List<String> modes() {
        if (modes == null) {
            Map<String, Object> r = core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_INFO, new HashMap<>());
            Object o = r.get(CoreProtocol.KEY_OPTIONS);
            modes = CorePort.ok(r) && o instanceof String[] ? Arrays.asList((String[]) o) : Collections.emptyList();
        }
        return modes;
    }

    @Override public String mode() {
        Map<String, Object> r = core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_INFO, new HashMap<>());
        Object v = r.get(CoreProtocol.KEY_VALUE);
        return CorePort.ok(r) && v instanceof String ? (String) v : null;
    }

    @Override public String set(String token) {
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_VALUE, token);
        Map<String, Object> r = core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_SET, a);
        if (CorePort.ok(r) && !CorePort.b(r, CoreProtocol.KEY_REFUSED)) return null;
        Object why = r.get(CoreProtocol.KEY_REASON);
        return why instanceof String ? (String) why : CoreProtocol.STEREO_VENDOR;
    }

    @Override public void back() {
        core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_BACK, new HashMap<>());
    }

    /** The stereo capability's limits on this unit (OP_CAPS), read once. */
    private Map<String, String> limits() {
        if (limits != null) return limits;
        Map<String, String> m = new HashMap<>();
        Map<String, Object> r = core.call(CoreProtocol.OP_CAPS, new HashMap<>());
        Object n = r.get(CoreProtocol.KEY_NAMES), l = r.get(CoreProtocol.KEY_LIMITS);
        if (CorePort.ok(r) && n instanceof String[] && l instanceof String[]) {
            String[] names = (String[]) n, lim = (String[]) l;
            for (int k = 0; k < names.length && k < lim.length; k++) {
                if (!CoreProtocol.CAP_STEREO.equals(names[k])) continue;
                for (String kv : lim[k].split(";")) {
                    int e = kv.indexOf('=');
                    if (e > 0) m.put(kv.substring(0, e), kv.substring(e + 1));
                }
            }
        }
        limits = m;
        return m;
    }
}
