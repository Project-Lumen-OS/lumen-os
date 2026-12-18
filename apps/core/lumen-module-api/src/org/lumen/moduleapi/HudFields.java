// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * A module's fields on Lumen Core's picture HUD (Core API level 9, {@code hud.info} / {@code hud.put}, the event
 * {@link CoreProtocol#EV_HUD}): the module's own short state
 * ({@code KEY=TEXT}, at most {@link CoreProtocol#HUD_FIELDS}) is put only while the user's HUD is on, again when it
 * changed and before Core's {@link CoreProtocol#HUD_TTL_MS} runs out, never faster than {@link #PACE_MS}. A Core below
 * level 9 answers hud.info with an error: the HUD never counts as on, nothing is put. Plain Java: {@link #step} is the
 * body of the module's HUD thread (ModuleService) and host tests drive it with their own clock.
 */
public final class HudFields {
    /** One look at the fields every this long while the HUD is on (twice a second: within Core's 2 s keep). */
    public static final long PACE_MS = 500L;
    /** The same fields are put again after this long, so Core keeps them (its TTL is {@link CoreProtocol#HUD_TTL_MS}). */
    static final long KEEP_MS = CoreProtocol.HUD_TTL_MS / 2;

    private final CorePort core;
    private final Supplier<String[]> fields;
    private final LongSupplier clock;
    private volatile boolean on;
    private String sent;
    private long sentAt;

    /** @param fields the module's fields now ("KEY=TEXT"), null or empty: none to show */
    public HudFields(CorePort core, Supplier<String[]> fields, LongSupplier clock) {
        this.core = core;
        this.fields = fields;
        this.clock = clock;
    }

    /** The session began: whether the HUD is on (a Core below level 9 answers no). */
    public void begin() {
        Map<String, Object> r = core.call(CoreProtocol.CAP_HUD + "." + CoreProtocol.HUD_INFO, null);
        on = CorePort.ok(r) && CorePort.b(r, CoreProtocol.KEY_ON);
    }

    /** A Core event: the HUD turned on or off. */
    public void event(String name, String value) {
        if (CoreProtocol.EV_HUD.equals(name)) on = "on".equals(value);
    }

    /** The user's HUD is on: only then a module computes and puts its fields. */
    public boolean on() { return on; }

    /** One look: the fields put when the HUD is on and they changed or Core's keep runs out. Returns whether it put. */
    public boolean step() {
        if (!on) {
            sent = null;
            return false;
        }
        String[] f = fields.get();
        if (f == null || f.length == 0) return false;
        String text = String.join("\n", f);
        long now = clock.getAsLong();
        if (text.equals(sent) && now - sentAt < KEEP_MS) return false;
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_FIELDS, f.clone());
        Map<String, Object> r = core.call(CoreProtocol.CAP_HUD + "." + CoreProtocol.HUD_PUT, a);
        if (!CorePort.ok(r)) return false;
        if (r.containsKey(CoreProtocol.KEY_ON)) on = CorePort.b(r, CoreProtocol.KEY_ON);
        sent = text;
        sentAt = now;
        return true;
    }
}
