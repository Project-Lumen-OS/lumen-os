// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.List;

import org.lumen.menu.LensPulse;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.geometry.Way;

/**
 * The network API's zoom and lens shift steps of the MT9681 family (ProjectorFeatures.LensSteps, apps/core/lumen-menu
 * the design notes): the zoom and lens shift screen's own engines, run as that screen runs them for a few presses
 * and BACK, with no window (plain Java, host-tested; LensActivity runs it on the screen's thread "lumen-lens", so a screen
 * opened meanwhile waits for it). 2026-12-11,
 * a direct command where stock moves these motors only inside its screen.
 *
 * <p>Zoom: LensOpen.open (147(1), 104, 112(false), zoomStart(0) and the dial reads), Zoom.step per press at most one
 * every Zoom.DEBOUNCE_MS (setKstPrepare(true, 2) at the first), then the screen's close: Zoom.close (47 after an optical
 * change, zoomFinish(0), setKstPrepare(false, 2)) and LensOpen.leave (147(0)). Lens shift: the same open, the shift page
 * (Zoom.hide, 112(true)), the lens read (LensFollow), each press LensHold.press held LensPulse.SHIFT_MS and LensHold.stop
 * (setTiltShiftMove(5), setTiltShiftCompensation), the lens read again, then Zoom.close, LensHold.hide
 * (setKstPrepare(false, 1)) and 147(0). The motors keep the
 * vendor's own end stops and the dial's bounds; every close step runs even when an earlier one failed.
 */
final class DirectLens {
    private final ZoomHal h;
    private final Zoom zoom;
    private final LensOpen screen;
    private final LensHold shift;
    private final LensPulse.Sleeper sleep;
    /** What the last run could not send (for the log), empty when everything went. */
    final java.util.ArrayList<String> problems = new java.util.ArrayList<>();

    DirectLens(ZoomHal h, Zoom zoom, LensOpen screen, LensHold shift, LensPulse.Sleeper sleep) {
        this.h = h;
        this.zoom = zoom;
        this.screen = screen;
        this.shift = shift;
        this.sleep = sleep;
    }

    /** The zoom direction of a word: bigger = the screen's RIGHT (-1), smaller = LEFT (+1); 0 for any other word. */
    static int zoomDir(String dir) {
        return ProjectorFeatures.LensSteps.BIGGER.equals(dir) ? -1 : ProjectorFeatures.LensSteps.SMALLER.equals(dir) ? 1 : 0;
    }

    /** The arrow of a shift word (the picture's direction; LensHold turns it for the put mode), null for any other. */
    static Way shiftKey(String dir) {
        switch (dir == null ? "" : dir) {
            case ProjectorFeatures.LensSteps.UP: return Way.UP;
            case ProjectorFeatures.LensSteps.DOWN: return Way.DOWN;
            case ProjectorFeatures.LensSteps.LEFT: return Way.LEFT;
            case ProjectorFeatures.LensSteps.RIGHT: return Way.RIGHT;
            default: return null;
        }
    }

    /**
     * {@code steps} zoom presses: DONE when at least one moved the lens, AT_END refused when the first found the dial at
     * its end, FAILED when the dial could not be read or the vendor refused the first.
     */
    ProjectorFeatures.Result zoom(String dir, int steps) {
        int d = zoomDir(dir);
        if (d == 0) return ProjectorFeatures.Result.failed(null);
        problems.clear();
        problems.addAll(screen.open());
        int moved = 0;
        ZoomResult last = ZoomResult.UNKNOWN;
        try {
            if (zoom.ready()) {
                for (int i = 0; i < steps; i++) {
                    if (i > 0) sleep.sleep(Zoom.DEBOUNCE_MS);
                    last = zoom.step(d);
                    if (last != ZoomResult.MOVED) break;
                    moved++;
                }
            } else {
                problems.add("zoom not ready: " + zoom.problem());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            problems.add("zoom step: " + e);
        }
        close(false);
        if (moved > 0) return ProjectorFeatures.Result.done(null);
        if (last == ZoomResult.AT_MAX || last == ZoomResult.AT_MIN) {
            return ProjectorFeatures.Result.refused(ProjectorFeatures.LensSteps.AT_END, null);
        }
        return ProjectorFeatures.Result.failed(null);
    }

    /**
     * {@code steps} short presses of one arrow on the shift page: DONE when every press ran to its stop, AT_END refused when
     * the lens stood at that end before the first one, FAILED also when the vendor said no and the lens stands where it
     * stood.
     */
    ProjectorFeatures.Result shift(String dir, int steps) {
        Way k = shiftKey(dir);
        if (k == null) return ProjectorFeatures.Result.failed(null);
        problems.clear();
        problems.addAll(screen.open());
        int n = 0;
        boolean atEnd = false, stood = false;
        try {
            zoom.hide();
            h.shiftPage(true);
            LensFollow lens = new LensFollow(h);
            lens.open();
            atEnd = LensHold.spent(k, lens.read());
            if (!atEnd) n = LensPulse.run(new LensPulse.Motor() {
                @Override public void start() throws Exception { shift.press(k); }

                @Override public void stop() throws Exception { shift.stop(); }
            }, steps, LensPulse.SHIFT_MS, sleep);
            if (n > 0 && shift.refused()) {
                lens.read();
                stood = lens.state(shift) == LensFollow.State.REFUSED;
            }
        } catch (Exception e) {
            problems.add("shift: " + e);
        }
        close(true);
        if (atEnd) return ProjectorFeatures.Result.refused(ProjectorFeatures.LensSteps.AT_END, null);
        return n == steps && !stood ? ProjectorFeatures.Result.done(null) : ProjectorFeatures.Result.failed(null);
    }

    /** The screen's close (LensActivity.closeAll): the shift stops, Zoom.close, LensHold.hide, 147(0); each on its own. */
    private void close(boolean shiftPage) {
        if (shiftPage) {
            try {
                shift.stop();
            } catch (Exception e) {
                problems.add("shift stop: " + e);
            }
        }
        try {
            zoom.close();
        } catch (Exception e) {
            problems.add("zoom close: " + e);
        }
        try {
            shift.hide();
        } catch (Exception e) {
            problems.add("shift hide: " + e);
        }
        String left = screen.leave();
        if (left != null) problems.add(left);
    }

    List<String> problems() {
        return problems;
    }
}
