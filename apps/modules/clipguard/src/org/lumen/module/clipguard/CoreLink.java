// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

import android.content.Context;
import android.os.Bundle;

/**
 * Lumen Core over its provider (authority org.lumen.core, permission org.lumen.permission.CORE; an operation is the call
 * method, its result a Bundle with "ok", else "error"). Written here on purpose: the module links no Lumen library.
 */
final class CoreLink implements Guard.Core {
    static final String AUTHORITY = "org.lumen.core";
    private final Context c;

    CoreLink(Context c) { this.c = c.getApplicationContext(); }

    private Bundle call(String op) {
        try {
            Bundle b = c.getContentResolver().call(AUTHORITY, op, null, new Bundle());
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
        return b != null && !b.getBoolean("busy", false);
    }

    @Override public void dbleBack() { call("dble.back"); }
}
