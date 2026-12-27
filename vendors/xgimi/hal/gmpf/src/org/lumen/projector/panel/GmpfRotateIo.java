// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.ui.OverlayPanelHost;

/**
 * The gmpf HAL steps of the screen rotation card (RotatePanel, the stock RotateWind of the Z9X).
 * Open: IGmpf2 194(1), and the real-time keystone pauses as for the corners ({@link GmpfCorners#pauseRealtime}); IGmpf2 199 getScreenRotationInfo
 * {min, max, current, start} (checked by the client before anything moves); a turn is IGmpf2 207 setScreenRotation(5
 * clockwise | 6 counter-clockwise, deg); close: 158(0) when the angle changed (not on the HB, whose client has no such call), 194(0),
 * the keystone again. A marker in
 * device-protected storage says a card is open: after every HAL (re)connect a card a dead process left open is closed.
 */
public final class GmpfRotateIo implements RotateIo {
    private static final String TAG = RotatePanel.TAG;
    /** The card owes the end of its screen (194). */
    private static final String SCREEN = "rotate_screen";
    private static final long RECOVER_DELAY_MS = 6_000;

    private final Context app;
    private final OwedCalls owed;
    private final GmpfClient g;
    private final Gmpf2Client g2;

    private GmpfRotateIo(Context app, GmpfClient g, Gmpf2Client g2) {
        this.app = app;
        this.owed = OwedStore.calls(app);
        this.g = g;
        this.g2 = g2;
    }

    /** Main thread. */
    static void open(Context c, Runnable back) {
        Context app = c.getApplicationContext();
        RotatePanel.open(app, OverlayPanelHost.get(app), new GmpfCard<RotateIo>((g, g2) -> new GmpfRotateIo(app, g, g2)), false, back);
    }

    /** App start: closes a rotation screen a dead process left open, after every HAL (re)connect. */
    public static void install(Context app) {
        OwedStore.takeOver(app, "lumen_rotate", "session_open", SCREEN, GmpfCorners.PAUSED);
        Hal.addConnectedListener(() -> Hal.runDelayed((g, g2) -> {
            if (!GeometryOwner.isOpen(GeometryOwner.Tool.ROTATION) && OwedStore.calls(app).owed(SCREEN)) {
                Log.i(TAG, "connect: closing a rotation screen left open");
                new GmpfRotateIo(app, g, g2).close("connect", false);
            }
        }, RECOVER_DELAY_MS));
    }

    @Override
    public int refusal() { return KeystoneRule.refusal(g, g2); }

    @Override
    public boolean open(String who) throws Exception {
        if (!owed.owe(SCREEN)) return false;
        Log.i(TAG, "enter: 194(1) -> " + g2.setAdjustScreenOpen(true));
        GmpfCorners.pauseRealtime(app, g, who);
        return true;
    }

    @Override
    public boolean close(String who, boolean moved) {
        if (moved) {
            try { Log.i(TAG, "158(0) -> " + g.regenerateBootLogo()); } catch (Throwable t) { Log.w(TAG, "158: " + t); }
        }
        boolean closed = false;
        try {
            Log.i(TAG, "194(0) -> " + g2.setAdjustScreenOpen(false));
            owed.paid(SCREEN);
            closed = true;
        } catch (Exception e) {
            Log.w(TAG, "194(0), sent again after the next connection: " + e);
        }
        return GmpfCorners.resumeRealtime(app, g, who) && closed;
    }

    @Override
    public float[] rotation() throws Exception { return g2.getScreenRotation(); }

    @Override
    public boolean rotate(boolean clockwise, float deg) throws Exception { return g2.rotateScreen(clockwise, deg); }

    @Override
    public boolean badReply(Throwable t) { return t instanceof ReplyException; }
}
