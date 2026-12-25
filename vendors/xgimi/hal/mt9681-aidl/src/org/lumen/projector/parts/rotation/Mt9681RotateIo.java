// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.rotation;

import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometrySession;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.RotateIo;

/**
 * The picture rotation of the MT9681 projectors, as the stock RotateWind (tree node picture_screen_rotation on G0111, G0100 and
 * G0155): the game rule, the window session ({@link GeometrySession}: 147(1) and the move auto keystone paused; 185(true, 0)
 * before the first turn; and back), SystemManager 142 the angles and 134 a turn, 5 clockwise and 6 against the clock.
 */
public final class Mt9681RotateIo implements RotateIo {
    private final RotationHal h;
    private final GeometrySession session;

    public Mt9681RotateIo(RotationHal h) {
        this.h = h;
        this.session = new GeometrySession(h, GeometrySession.Kind.ROTATION);
    }

    @Override public int refusal() throws Exception { return GeometrySession.gameFast(h) ? R.string.game_fast_rotation : 0; }

    @Override public boolean open(String who) throws Exception {
        session.open();
        return true;
    }

    @Override public float[] rotation() throws Exception {
        float[] a = h.rotationInfo();
        if (a == null || a.length < 3 || !(a[0] <= a[2] && a[2] <= a[1]) || a[1] - a[0] > GeometryHal.ROTATE_MAX) {
            throw new IllegalStateException("no usable angles: " + java.util.Arrays.toString(a));
        }
        return a;
    }

    /** The vendor turns by half degrees only: a rest between two of them (the picture was turned by somebody else) stays. */
    @Override public boolean rotate(boolean clockwise, float deg) throws Exception {
        float half = Math.round(deg / GeometryHal.ROTATE_STEP) * GeometryHal.ROTATE_STEP;
        if (half < GeometryHal.ROTATE_STEP) return true;
        session.key();
        return h.rotate(clockwise ? GeometryHal.ROTATE_CLOCKWISE : GeometryHal.ROTATE_COUNTER, half);
    }

    @Override public boolean close(String who, boolean moved) {
        try {
            session.close();
            return true;
        } catch (Exception e) {
            Log.w(Unit.TAG, who + ": " + e);
            return false;
        }
    }

    @Override public boolean badReply(Throwable t) { return t instanceof IllegalStateException; }
}
