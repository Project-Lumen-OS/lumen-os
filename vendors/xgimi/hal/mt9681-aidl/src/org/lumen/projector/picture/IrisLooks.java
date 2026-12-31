// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.aipq.FormatIris;
import org.lumen.aipq.PictureHold;
import org.lumen.hdmi.TvEvents;
import org.lumen.menu.FeatureId;
import org.lumen.projector.AfCardOverlay;
import org.lumen.projector.AfTipsOverlay;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.power.Mt9681LampOff;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.ScreenState;
import org.lumen.projector.video.VideoFormatRules;

/**
 * When the option Separate iris for SDR and HDR ({@link FormatIris}) looks at the picture on screen: once the format has settled after an event of the
 * vendor that can bring another one, as the mark of HDR10 does, for the vendor names HDR10 for a moment before HDR10+ or Dolby Vision; after a start
 * of the vendor; when the screen goes on. While the option is off nobody is asked. While a page, a stored lens position, an auto keystone or an
 * autofocus has the lens, or the user has the light off, the look waits, and that costs no call to the vendor. A look that got no answer comes again,
 * for on a quiet screen the vendor has no further event.
 */
public final class IrisLooks {
    private static final String TAG = "LumenIris";
    private static final long AGAIN_MS = 3_000;
    /** So many looks in a row without an answer get another one. */
    private static final int LOST_MAX = 3;
    private static final Runnable LOOK = IrisLooks::look;

    private static volatile Context sApp;
    /** The events so far, for a look that ends after a newer one. Main thread. */
    private static int sEvents;
    /** The looks without an answer since the last event or answer. Main thread. */
    private static int sLost;

    private IrisLooks() {}

    /** Process start. A model without an iris never looks. */
    public static void install(Context c) {
        if (StockLight.has(Unit.model(), FeatureId.PICTURE_IRIS)) sApp = c.getApplicationContext();
    }

    /** A TV event of the vendor. Any thread. */
    public static void onTvEvent(int type, String msg) {
        if (type == TvEvents.HDR || PictureHold.trigger(type, msg)) soon();
    }

    /** The picture on screen may be another one. Any thread. */
    public static void soon() {
        if (sApp == null || !PictureHolds.iris().on()) return;
        Ui.main().post(() -> {
            sEvents++;
            sLost = 0;
            in(VideoFormatRules.SETTLE_MS);
        });
    }

    /** What the vendor does not tell of is over, such as 3D: an iris that waited for it moves now. HAL thread. */
    public static void free() {
        if (PictureHolds.iris().waits()) soon();
    }

    /** The lens has come to a stored position, with the iris {@code brought}, null: nobody knows which. Any thread. */
    public static void placed(Integer brought) {
        if (sApp == null || !PictureHolds.iris().on()) return;
        HalThread.post("iris of a lens position", g -> PictureHolds.iris().placed(of(g), brought));
    }

    /** One look waits at a time. */
    private static void in(long ms) {
        Ui.main().removeCallbacks(LOOK);
        Ui.main().postDelayed(LOOK, ms);
    }

    private static void look() {
        if (!ScreenState.now(sApp).isOn()) return;                          // the next start of the screen brings a look
        if (GeometryOwner.taken() || AfCardOverlay.isShown() || AfTipsOverlay.isShown() || PowerActions.isBusy() || Mt9681LampOff.get(sApp).isOff()) {
            in(AGAIN_MS);
            return;
        }
        int events = sEvents;
        HalThread.post("iris of the format", g -> {
            boolean answered = false;
            long next = AGAIN_MS;
            try {
                next = PictureHolds.iris().look(of(g), SystemClock.uptimeMillis());
                answered = true;
            } finally {
                then(events, answered, next);
            }
        });
    }

    /** Behind a look: the next one, unless an event has brought its own meanwhile. */
    private static void then(int events, boolean answered, long next) {
        Ui.main().post(() -> {
            if (events != sEvents) return;
            sLost = answered ? 0 : sLost + 1;
            if (next != FormatIris.NEVER && sLost <= LOST_MAX) in(next);
        });
    }

    private static FormatIris.Iris of(Clients g) {
        return new UnitIris(g.picture, g.stereo, g.hdmi, Unit.model()) {
            @Override public int send(int stop) throws Exception {
                int back = super.send(stop);
                Log.i(TAG, "another format is on screen: iris " + stop + ", read back " + back);
                ProjectorMenu.moved();
                return back;
            }
        };
    }
}
