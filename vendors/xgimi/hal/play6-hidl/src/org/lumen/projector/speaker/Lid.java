// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.speaker;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.ambient.AmbientLight;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.lens.LensMode;
import org.lumen.system.FirstSetup;

/**
 * The projector is closed or opened, as the vendor tells it: closed it becomes the stock ambient speaker, opened it is a projector again
 * with the brightness that it had.
 */
public final class Lid {
    private static final String TAG = SpeakerMode.TAG;

    private Lid() {}

    /**
     * The stock ambient speaker: the vendor reports closing the projector as IGmpf 227
     * event type 4 status 1 (only while IGmpf2 70 says "ambient speaker"; with "shut down" the vendor powers off by
     * itself) and opening as type 4 with another status (stock XRM MachineStateService; the same event twice is
     * ignored, as stock). Closed: the speaker mode with the ambient light of the Ambient light settings (stock
     * doubanfm AtmosphereLightService; colour "None" = the picture off), unless the setup is not finished or the
     * starry sky lens is in (stock toggleAtmosphereState). Opened: a speaker mode the lid started ends.
     * No IGmpf 174 / 175 lumens-mode change and no keystone reset on entry (stock does both; the reset would wipe
     * the user's keystone). Called once from Play6Modules (connected listener on the main thread).
     */
    public static void install(Context ctx) {
        final Context app = ctx.getApplicationContext();
        Hal.addMusicPlayerEventListener(new Hal.MusicPlayerEventListener() {
            private int lastKey = -1, lastStatus = -1;
            @Override public void onMusicPlayerEvent(int type, int keycode, int status) {
                if (type != EVENT_TYPE) return;
                if (keycode == lastKey && status == lastStatus) return;      // stock: the same event twice is ignored
                lastKey = keycode;
                lastStatus = status;
                if (status == CLOSED) closed(app); else opened(app);
            }
        });
        // a lens taken off while the projector is closed: the ambient speaker again, as stock
        LensMode.addOnLensRemoved(() -> {
            if (sClosed && !SpeakerMode.isActive() && !AmbientLight.isOpen() && FirstSetup.done(app)) light(app);
        });
    }

    private static final int EVENT_TYPE = 4, CLOSED = 1;

    /** Brightness (IGmpf 177) read when the projector was closed, until it is given back; -1 = none. p6-hal thread. */
    private static volatile int sLevel = -1;
    private static final long RESTORE_MS = 3_000;
    /** A vendor that does not answer is asked again this often. */
    private static final int RESTORE_TRIES = 10;

    /** The projector is closed (lid event type 4 status 1, until the next "opened"). */
    private static volatile boolean sClosed;

    /** The projector is closed now: BACK does not turn the light off. */
    public static boolean isClosed() { return sClosed; }

    private static void closed(Context app) {
        sClosed = true;
        Log.i(TAG, "projector closed (ambient speaker)");
        Screensaver.end("projector closed");                     // the brightness that is read next is the user's
        Hal.run((g, g2) -> {
            if (sLevel > 0) { Log.i(TAG, "closed: brightness " + sLevel + " is still to be given back"); return; }
            try { sLevel = g.getLampLevel(); Log.i(TAG, "closed: 177 brightness " + sLevel); }
            catch (Throwable t) { sLevel = -1; }
        });
        if (!FirstSetup.done(app)) { Log.i(TAG, "setup not complete: ignored"); return; }
        Hal.query((g, g2) -> g2.isIdentityOpen() && g2.isConvexLensIn(), lens -> {
            if (Boolean.TRUE.equals(lens)) { Log.i(TAG, "starry sky lens in: no ambient speaker (as stock)"); return; }
            if (!sClosed) { Log.i(TAG, "opened again before the vendor had answered"); return; }
            if (SpeakerMode.closedWhileOn()) return;
            if (!SpeakerMode.supported()) Log.i(TAG, "no A2DP sink on this image: the ambient light only");
            light(app);
        });
    }

    /**
     * After an ambient speaker session the brightness was at 3 instead of 10. Not
     * written by Lumen (the ambient brightness stays "As set"), so the vendor lowers it while the projector is
     * closed. Opening: 3 s later, when 177 reads lower than at closing, power saving is off (327) and the adapter
     * is in (238), the level of the closing is written back (176). On battery the vendor's own lowering stays. A projector that
     * is closed again before that keeps the level for the next opening.
     */
    private static void restoreLevel(int tries) {
        Runnable again = () -> { if (tries > 1) restoreLevel(tries - 1); else sLevel = -1; };
        Hal.runDelayed((g, g2) -> {
            int saved = sLevel;
            if (sClosed || saved < 1) return;                    // closed again meanwhile: the next opening gives it back
            try {
                int now = g.getLampLevel();
                boolean eco = g.getEcoState(), adapter = g.isAdapterPowered();
                Log.i(TAG, "opened: 177 brightness " + now + " (closed at " + saved + "), eco " + eco + ", adapter " + adapter);
                if (now >= 1 && now < saved && !eco && adapter) {
                    g.setLampLevel(saved);
                    Log.i(TAG, "opened: brightness back to " + saved + " (177 now " + g.getLampLevel() + ")");
                }
                sLevel = -1;
            } catch (Throwable t) {
                Log.w(TAG, "opened: brightness: " + t);
                again.run();
            }
        }, RESTORE_MS, again);
    }

    private static void opened(Context app) {
        sClosed = false;
        Log.i(TAG, "projector opened");
        restoreLevel(RESTORE_TRIES);
        if (!SpeakerMode.openedAgain() && AmbientLight.isOpen() && !SpeakerMode.supported()) AmbientLight.close();
    }

    /** The ambient speaker of the closed projector: the light with the speaker mode, alone on an image without that Bluetooth role. */
    private static void light(Context app) {
        if (SpeakerMode.supported()) SpeakerMode.openForLid(app); else AmbientLight.open(app);
    }
}
