/*
 * Who draws into the SurfaceView of MirrorActivity: the native server or the "AirPlay video" player.
 * Taken out of AirPlayService, which is ported to Java from jqssun/android-airplay-server v0.0.31
 * service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.view.Surface;

/** A Surface has a single producer, so the one before lets go of it first. Main thread. */
final class ScreenRoute {
    private static final int NONE = 0, NATIVE = 1, PLAYER = 2;

    private final NativeServer server;
    private final HlsPlayer player;
    private Surface surface;
    private Surface applied;
    private long appliedTo;                 // native server the surface was given to
    private int owner = NONE;

    ScreenRoute(NativeServer server, HlsPlayer player) {
        this.server = server;
        this.player = player;
    }

    /** The surface on the screen, null when it is destroyed. {@link #route} follows. */
    void set(Surface s) { surface = s; }

    boolean is(Surface s) { return s != null && surface == s; }

    /** The decoder of that server released the window. */
    void gone(long handle) {
        if (appliedTo == handle) appliedTo = 0;
    }

    /** Blocks until the one before is detached. */
    void route(boolean video) {
        Surface s = surface != null && surface.isValid() ? surface : null;
        int target = s == null ? NONE : (video ? PLAYER : NATIVE);
        if (target == owner && s == applied && (target != NATIVE || appliedTo == server.handle())) return;
        if (owner == PLAYER) {
            player.setSurface(null);
        } else if (owner == NATIVE && target != NATIVE && appliedTo != 0) {
            appliedTo = server.setSurface(null);
        }
        if (target == NATIVE) {
            if (player.active()) player.release();   // MediaPlayer must let go of the Surface first
            appliedTo = server.setSurface(s);
        } else if (target == PLAYER) {
            player.setSurface(s);
        }
        owner = target;
        applied = s;
    }
}
