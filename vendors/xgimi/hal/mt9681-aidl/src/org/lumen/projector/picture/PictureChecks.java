// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.PictureHold;
import org.lumen.menu.FeatureId;
import org.lumen.projector.model.StockLight;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * When the family's user picture options are checked again: Same contrast and DBLE everywhere, Turn off DBLE in 3D and
 * Turn off rainbow reduction in 3D ({@link PictureHolds}) and
 * the light level of "Allow lowering brightness at F5.5 and F7" ({@code IrisLight}). GmTvManager event 5
 * "picturemode:N", event 0 "status:3", the screen on, the boot and an iris the user set to f/5.5 or f/7 (the vendor's
 * own threads apply the light again after the aperture moves) schedule the two checks ({@link PictureHold#CHECKS_MS})
 * while either option holds a value; nothing otherwise. The vendor sends several events for one change, and a check of the light level always
 * writes, so a newer trigger replaces the checks that still wait ({@link #trigger}). Plain Java, any thread.
 */
public final class PictureChecks {
    private PictureChecks() {}

    /** The app's checks (AiScenes), for the trigger a menu write raises (an iris the user set); null until installed. */
    private static volatile PictureHold.Later sLater;

    public static void checks(PictureHold.Later later) { sLater = later; }

    /** The light level at the narrow stops, null in an app without that part. */
    private static volatile NarrowLight sNarrow;

    public static void use(NarrowLight narrow) { sNarrow = narrow; }

    /**
     * Held by whoever sends a stop of the iris, or a light level for the stop that he has read. The menu writes on one thread, the checks and the iris of
     * another format come on the other, and a level that is right at one stop can be brighter than the stock at the next.
     */
    public static final Object IRIS = new Object();

    private static boolean narrowHolds() {
        NarrowLight n = sNarrow;
        return n != null && n.holding();
    }

    /** The light at the stop {@code iris} is a level of the user that the option holds there, and the vendor has it stored. */
    static boolean narrowOwn(PictureHal h, int iris) throws Exception {
        NarrowLight n = sNarrow;
        return n != null && n.holding() && n.free(h, iris) && h.lightLevel() == n.shown(iris);
    }

    /**
     * The iris to {@code stop}, with the light that the option holds at a narrow one. The option of this unit is known once the menu was built. After a start of the
     * app the iris can move before that, and then the laser tables are read here. HAL thread.
     */
    static int irisSend(PictureHal h, int stop, String bootModel) throws Exception {
        synchronized (IRIS) {
            NarrowLight n = sNarrow;
            boolean own = n != null && n.on() && PictureHolds.rows().contains(FeatureId.PICTURE_IRIS_LIGHT)
                    && (n.top(PicturePageSequences.IRIS_F7) > 0 || n.offer(bootModel));
            return own ? n.irisSend(h, stop, StockLight.boost(bootModel)) : PicturePageSequences.irisSend(h, stop);
        }
    }

    /** One check of that light level (PictureHold: WRITTEN, FAILED or nothing to do). HAL thread. */
    public static int narrow(PictureHal h, boolean boost) throws Exception {
        synchronized (IRIS) {
            NarrowLight n = sNarrow;
            return n == null ? PictureHold.SKIPPED : n.check(h, boost);
        }
    }

    /**
     * Whether an option holds a value now: Same contrast on, Turn off DBLE in 3D or Turn off rainbow reduction in 3D with
     * work (on, or the setting owed back), the original frame owed back by Turn off Original frame rate in 3D, or a light
     * level held at f/5.5 and f/7.
     */
    public static boolean holding() {
        return PictureHolds.on() || PictureHolds.threeD().active() || PictureHolds.rbe3d().active()
                || PictureHolds.frame3d().owes() || narrowHolds();
    }

    /** A GmTvManager event: the checks of a trigger while an option holds a value. */
    static void onTvEvent(int type, String msg, PictureHold.Later later) {
        if (holding() && PictureHold.trigger(type, msg)) schedule(later);
    }

    /** The screen on (wake from standby) and the boot (once the vendor answers): the checks while an option holds. */
    static void screenOn(PictureHold.Later later) {
        if (holding()) schedule(later);
    }

    /** The iris row took {@code iris}: f/5.5 or f/7 with a light level held gets the checks after the vendor chain. */
    public static void irisSet(int iris) {
        PictureHold.Later l = sLater;
        if (l != null && narrowHolds() && sNarrow.narrow(iris)) schedule(l);
    }

    /** The triggers so far. A check that has waited since an earlier one is not needed any more: the last one has its own two. */
    private static final AtomicInteger sTriggers = new AtomicInteger();

    /** The number of the last trigger. */
    static int trigger() { return sTriggers.get(); }

    private static void schedule(PictureHold.Later later) {
        sTriggers.incrementAndGet();
        for (long ms : PictureHold.CHECKS_MS) later.after(ms);
    }
}
