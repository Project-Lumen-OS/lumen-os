// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.util.HashMap;
import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;

/**
 * What the Brightness meter card reads besides the frame, each through Lumen Core and each at most once per its
 * period (every read costs the vendor service time; Core limits them again): the signal (signal.info: the input's size,
 * rate and HDR kind, the picture on the chip, and the receiver's format and HDR metadata where Core gives them), the
 * user's light level (light.user, per mille of full: the laser level the projector is set to), and the dynamic black
 * switch (the menu's read of the first of {@link #DBLE_ROWS} this unit's menu has: the dynamic black page's switch of
 * the X50 and TITAN firmware v1.3.38, else the older single row). Vendor reads only: nothing here writes a setting. A
 * value Core does not give stays absent and its field is hidden. Plain Java, one thread.
 */
public final class Reads {
    /** How often each value is read again. */
    public static final long SIGNAL_MS = 2000, LIGHT_MS = 2000, DBLE_MS = 5000;
    /** The menu's dynamic black switch: the v1.3.38 page's switch, the single row of the other firmware. */
    public static final String[] DBLE_ROWS = {"picture.db_page.switch", "picture.dynamic_black"};

    private Map<String, Object> signal = new HashMap<>();
    private int light = -1;
    private Boolean dble;
    private long signalAt = Long.MIN_VALUE, lightAt = Long.MIN_VALUE, dbleAt = Long.MIN_VALUE;

    /** Reads again what is due at {@code now}. */
    public void refresh(CorePort core, long now) {
        if (due(signalAt, SIGNAL_MS, now)) {
            signalAt = now;
            Map<String, Object> r = core.call(CoreProtocol.CAP_SIGNAL + ".info", new HashMap<>());
            signal = CorePort.ok(r) ? r : new HashMap<>();
        }
        if (due(lightAt, LIGHT_MS, now)) {
            lightAt = now;
            Map<String, Object> r = core.call(CoreProtocol.CAP_LIGHT + ".user", new HashMap<>());
            int u = CorePort.ok(r) ? CorePort.i(r, CoreProtocol.KEY_USER, -1) : -1;
            light = u < 0 || u > 1000 ? -1 : u;
        }
        if (due(dbleAt, DBLE_MS, now)) {
            dbleAt = now;
            for (String row : DBLE_ROWS) {
                Map<String, Object> a = new HashMap<>();
                a.put(CoreProtocol.KEY_ID, row);
                Map<String, Object> r = core.call(CoreProtocol.OP_READ, a);
                Object v = CorePort.ok(r) ? r.get(CoreProtocol.KEY_VALUE) : null;
                dble = "on".equals(v) ? Boolean.TRUE : "off".equals(v) ? Boolean.FALSE : null;
                if (dble != null) break;
            }
        }
    }

    private static boolean due(long at, long period, long now) { return at == Long.MIN_VALUE || now - at >= period; }

    /** The user's light in per mille of full, -1 unknown. */
    public int light() { return light; }

    /** The dynamic black switch: on, off, or null when this unit's menu has no such row. */
    public Boolean dble() { return dble; }

    /** An int of the signal answer, -1 when absent. */
    public int signalInt(String key) {
        Object v = signal.get(key);
        return v instanceof Integer ? (Integer) v : v instanceof Long ? (int) (long) (Long) v : -1;
    }

    /** A token of the signal answer, null when absent or empty. */
    public String signalText(String key) {
        Object v = signal.get(key);
        return v instanceof String && !((String) v).isEmpty() ? (String) v : null;
    }

    /** For host tests: the values as Core would have answered them. */
    public static Reads of(Map<String, Object> signal, int light, Boolean dble) {
        Reads r = new Reads();
        r.signal = signal == null ? new HashMap<>() : signal;
        r.light = light;
        r.dble = dble;
        r.signalAt = r.lightAt = r.dbleAt = Long.MAX_VALUE / 2;
        return r;
    }
}
