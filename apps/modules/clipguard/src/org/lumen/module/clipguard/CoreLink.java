// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

import android.content.Context;
import android.os.Binder;
import android.os.Bundle;

/**
 * Lumen Core over its provider (authority org.lumen.core, permission org.lumen.permission.CORE; an operation is the call
 * method, its result a Bundle with "ok", else "error"). Written here on purpose: the module links no Lumen library.
 */
final class CoreLink implements Guard.Core {
    static final String AUTHORITY = "org.lumen.core";
    private final Context c;

    CoreLink(Context c) { this.c = c.getApplicationContext(); }

    /** A Binder of this process: Core watches it and gives DBLE back the moment this process dies (its kill switch). */
    private final Binder token = new Binder();

    /** Opens the session (Core level 2); a level 1 Core has none and still ends the lease by its own timer. */
    void open() {
        Bundle a = new Bundle();
        a.putBinder("token", token);
        call("session.open", a);
    }

    /** Lets go: Core gives back what this module holds. */
    void close() { call("session.close", new Bundle()); }

    private Bundle call(String op) { return call(op, new Bundle()); }

    private Bundle call(String op, Bundle args) {
        try {
            Bundle b = c.getContentResolver().call(AUTHORITY, op, null, args);
            return b != null && b.getBoolean("ok", false) ? b : null;
        } catch (RuntimeException e) {                      // no Core, not trusted, Core restarting
            return null;
        }
    }

    /** True when this projector's Core gives the frame level and DBLE (an MT9681 projector with the capture). */
    boolean available() {
        Bundle b = call("frames.level");
        return b != null;
    }

    @Override public int level() {
        Bundle b = call("frames.level");
        return b == null ? -1 : b.getInt("level", -1);
    }

    @Override public boolean dbleOff() {
        Bundle b = call("dble.off");
        if (b != null && b.containsKey("dble_ms")) dbleMs = b.getInt("dble_ms", -1);
        return b != null && !b.getBoolean("busy", false);
    }

    @Override public void dbleBack() { call("dble.back"); }

    /** Core's last measured vendor DBLE call (dble_ms in the dble answers), -1 unknown. */
    private volatile int dbleMs = -1;

    @Override public int dbleMs() { return dbleMs; }

    /**
     * The first frame Core captured after frame {@code after} (level 2 Core, frames.stats: mean = APL, peak = the
     * brightest 0.05 % by the brightest channel, white = its near-white pixels of area, seq = its number, age_ms; a Core
     * with the one capture thread waits for a newer frame, at most its wait_ms); null when there is none, or on a Core
     * without per-frame numbers.
     */
    @Override public Guard.Frame frame(long after) {
        Bundle a = new Bundle();
        a.putLong("after", after);
        Bundle b = call("frames.stats", a);
        if (b == null || !b.containsKey("seq") || !b.containsKey("peak")) return null;
        return new Guard.Frame(b.getInt("mean", 0), b.getInt("peak", 0), b.getInt("white", 0), b.getInt("area", 0),
                b.getLong("seq", b.getInt("seq", 0)), b.getInt("age_ms", 0));
    }

    /** The signal's refresh in Hz from Core (signal.info rate_centi), 0 unknown. */
    float refreshHz() {
        Bundle b = call("signal.info");
        int c = b == null ? 0 : b.getInt("rate_centi", 0);
        return c > 0 ? c / 100f : 0f;
    }

    /** The projector's DBLE strength from Core (frames.info dble_level): "low", "high", "" unknown or an older Core. */
    String dbleLevel() {
        Bundle b = call("frames.info");
        String v = b == null ? null : b.getString("dble_level");
        return v == null ? "" : v;
    }

    /** True when Core gives per-frame statistics (the per-frame loop needs them). */
    boolean perFrame() { return frame(-1) != null; }
}
