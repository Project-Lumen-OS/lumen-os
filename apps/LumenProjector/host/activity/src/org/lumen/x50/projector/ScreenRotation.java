// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The stock picture rotation page of the X50 family (newsettings keystone/view/RotateWind), plain Java over
 * {@link GeometryHal} on the page's HAL thread (host-tested, test/GeometryTest). The dial runs from the vendor's
 * smallest to its largest angle (SystemManager 142 getScreenRotationInfo) in steps of {@link GeometryHal#ROTATE_STEP}:
 * LEFT turns counter-clockwise (134(6, step)), RIGHT clockwise (134(5, step)), at either end nothing is sent and the
 * page shows the stock limit note. The reset (stock MENU) turns back by the angle of this session in one call and reads
 * the vendor again, as RotateWind does.
 */
final class ScreenRotation {
    /** The answer of one key. */
    enum Step { DONE, LIMIT, REFUSED }

    private final GeometryHal h;
    private float min, max;
    /** Dial steps: the whole range and where the picture is now. */
    private int total, at;
    /** The angle this session turned (clockwise positive), what the reset sends back. */
    private float session;

    ScreenRotation(GeometryHal h) {
        this.h = h;
    }

    /**
     * Reads the vendor's angles (stock initData): false when the vendor answers nothing usable (the page then closes
     * with the stock unavailable note and nothing is sent). The session angle starts at 0.
     */
    boolean load() throws Exception {
        session = 0f;
        return read();
    }

    private boolean read() throws Exception {
        float[] i = h.rotationInfo();
        if (i == null || i.length < 3) return false;
        float lo = i[0], hi = i[1], cur = i[2];
        if (!(lo <= cur && cur <= hi) || hi - lo > GeometryHal.ROTATE_MAX) return false;
        min = lo;
        max = hi;
        total = Math.round((hi - lo) / GeometryHal.ROTATE_STEP);
        at = (int) ((cur - lo) / GeometryHal.ROTATE_STEP + 0.5f);        // stock: (cur - min) / step + 0.5, truncated
        return true;
    }

    /** LEFT: one step counter-clockwise. */
    Step left() throws Exception {
        if (at <= 0) return Step.LIMIT;
        if (!h.rotate(GeometryHal.ROTATE_COUNTER, GeometryHal.ROTATE_STEP)) return Step.REFUSED;
        at--;
        session -= GeometryHal.ROTATE_STEP;
        return Step.DONE;
    }

    /** RIGHT: one step clockwise. */
    Step right() throws Exception {
        if (at >= total) return Step.LIMIT;
        if (!h.rotate(GeometryHal.ROTATE_CLOCKWISE, GeometryHal.ROTATE_STEP)) return Step.REFUSED;
        at++;
        session += GeometryHal.ROTATE_STEP;
        return Step.DONE;
    }

    /**
     * The stock reset: the whole angle of this session back in one call (134(6, a) after a clockwise session, 134(5, a)
     * after a counter-clockwise one, nothing when it is 0), then the vendor is read again. False when the vendor refused.
     */
    boolean reset() throws Exception {
        float a = Math.abs(session);
        boolean ok = true;
        if (a >= GeometryHal.ROTATE_STEP) {
            ok = h.rotate(session > 0 ? GeometryHal.ROTATE_COUNTER : GeometryHal.ROTATE_CLOCKWISE, a);
        }
        if (ok) session = 0f;
        read();
        return ok;
    }

    /** The angle on the dial now, in degrees (the vendor's smallest angle plus the steps taken). */
    float angle() { return min + at * GeometryHal.ROTATE_STEP; }

    float min() { return min; }

    float max() { return max; }

    /** The angle this session turned, clockwise positive. */
    float session() { return session; }
}
