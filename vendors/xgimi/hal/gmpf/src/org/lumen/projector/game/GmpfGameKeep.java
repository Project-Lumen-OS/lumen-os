// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;

/**
 * What the gmpf families (Z9X, RS 20, Z9X HB) keep for the game mode after the vendor's own start, at the re-send
 * moments of {@link AllmGame#reasserts} (the vendor's game mode event, a stable signal, an HDR type change), 200 ms
 * later: first the user's picture mode when the option Allow picture mode in game mode is on (core {@link GamePicture},
 * {@link GmpfGamePicture}: the pick back, then motion compensation and noise reduction off, or the held levels back when
 * game mode has ended), then the HDR pick (core {@link GameHdr}, {@link GmpfGameHdr}: a picture mode change loads that
 * mode's tone mapping). Nothing is read before the user picked something. The family adapter installs it
 * (Family.installGameKeeps) and feeds the GmTvManager events.
 */
public final class GmpfGameKeep {
    private static final String TAG = "LumenGameKeep";
    /** HAL thread: the newest check request (an older pending one is dropped) and the end of the echo window. */
    private static int sAsk;
    private static long sEchoUntil;

    private GmpfGameKeep() {}

    /** App start, once: the picks live in the app's preferences. */
    public static void install(Context c) {
        GameHdr.install(new GameHdrPrefs(c));
        GamePicture.install(new GamePicturePrefs(c));
    }

    /** The GmTvManager event sink (binder thread): only posts. */
    public static void onTvEvent(final int type, final String msg) {
        if (!AllmGame.reasserts(type, msg) || !(GameHdr.picked() || GamePicture.busy())) return;
        Hal.run((g, g2) -> ask("event " + type + " " + msg));
    }

    /** HAL thread: one check {@link AllmGame#AFTER_MS} later; a newer request replaces a pending one, an echo is dropped. */
    private static void ask(final String why) {
        if (SystemClock.uptimeMillis() < sEchoUntil) return;                                  // our own write's events
        final int ask = ++sAsk;
        Hal.runDelayed((g, g2) -> {
            if (ask != sAsk) return;
            String pic = GmpfGamePicture.keep(g, g2);
            String hdr = GameHdr.apply(GmpfGameHdr.vendor(g, g2));
            sEchoUntil = SystemClock.uptimeMillis() + AllmGame.ECHO_MS;
            Log.i(TAG, "game mode (" + why + "): picture mode: " + pic + "; HDR pick: " + hdr);
        }, AllmGame.AFTER_MS);
    }
}
