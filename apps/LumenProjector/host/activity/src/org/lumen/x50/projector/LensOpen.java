// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.geometry.OwedCalls;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Opening the stock X50 zoom and lens shift screen (plain Java, host-tested, the screen's worker thread): SystemManager
 * 147 setPushPullScreenState(1) and ProjectorFocusManager 104 setTiltShiftKstAlgInfo once per screen, 112
 * getUitiltShiftSwithStatus(false), then the zoom page ({@link Zoom#open}).
 *
 * Every call stands on its own, as in stock: each gmpf wrapper catches the failed transaction and returns a default
 * (newsettings xgimi/hardware/gmpf/SystemManagerService.java:1510-1518, ProjectorFocusManagerService.java:1087-1094 and
 * 1165-1172, DisplayManagerService.java:997-1005), so a lens shift call the vendor refuses never keeps the zoom page
 * closed. The failures are returned for the log.
 */
final class LensOpen {
    private final ZoomHal h;
    private final Zoom zoom;
    private boolean onVendor;

    /** What a dead process can still owe of this page: the stop of the lens shift with its compensation, the end of the zoom session. */
    static List<OwedCalls.Close> owed(ZoomHal h) {
        return Arrays.asList(new OwedCalls.Close(GeometryOwed.SHIFT, () -> {
            h.shiftMove(Hal.SHIFT_STOP);
            h.shiftCompensation();
        }), new OwedCalls.Close(GeometryOwed.ZOOM, h::zoomFinish));
    }

    LensOpen(ZoomHal h, Zoom zoom) {
        this.h = h;
        this.zoom = zoom;
    }

    /** True from the first open until {@link #leave}: the vendor was told the screen is up (147(1) sent). */
    boolean onVendor() {
        return onVendor;
    }

    /** The screen comes to the front (onResume). Returns the failed steps, empty when all went through. */
    List<String> open() {
        List<String> failed = new ArrayList<>();
        if (!onVendor) {
            onVendor = true;
            GeometryOwed.owe(GeometryOwed.SCREEN);
            step(failed, "setPushPullScreenState(1)", () -> h.pushPullScreenState(1));
            step(failed, "setTiltShiftKstAlgInfo", h::shiftKstAlgInfo);
        }
        step(failed, "getUitiltShiftSwithStatus(false)", () -> h.shiftPage(false));
        step(failed, "zoom page", zoom::open);
        return failed;
    }

    /** The screen closed: 147(0) once, only when 147(1) went out. Returns the failed step or null. */
    String leave() {
        if (!onVendor) return null;
        onVendor = false;
        List<String> failed = new ArrayList<>();
        step(failed, "setPushPullScreenState(0)", () -> {
            h.pushPullScreenState(0);
            GeometryOwed.paid(GeometryOwed.SCREEN);
        });
        return failed.isEmpty() ? null : failed.get(0);
    }

    private interface Step {
        void run() throws Exception;
    }

    private static void step(List<String> failed, String what, Step s) {
        try {
            s.run();
        } catch (Exception e) {
            failed.add(what + ": " + e);
        }
    }
}
