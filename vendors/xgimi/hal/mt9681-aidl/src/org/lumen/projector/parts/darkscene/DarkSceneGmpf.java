// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.GmpfCall;

/**
 * The subtitle masks of the dynamic black page: DisplayManager 233..235, only on a firmware that has them.
 */
public final class DarkSceneGmpf extends Gmpf {
    /** DisplayManager 235 resetDynamicBlackSubtitleRegion (v1.3.38): 0 = done (stock dynamic_black_reset). */
    public int subtitleMaskReset() throws RemoteException {
        extraGuard(FeatureId.PICTURE_DB_RESET, "subtitleMaskReset");
        return call(GmpfCall.RESET_DYNAMIC_BLACK_SUBTITLE_REGION, null, Parcel::readInt);
    }

    /** DisplayManager 233: save one subtitle mask (SubtitleMask.TOP / BOTTOM, a normalized rectangle), true = 0. */
    public boolean subtitleMaskSet(int region, int[] rect) throws RemoteException {
        extraGuard(SubtitleMask.row(region), "subtitleMaskSet");
        int[] w = SubtitleMask.setWords(region, rect);
        return call(GmpfCall.SET_DYNAMIC_BLACK_SUBTITLE_REGION, p -> { for (int x : w) p.writeInt(x); },
                p -> p.readInt() == 0);
    }

    /**
     * DisplayManager 234: the saved mask of a region as {x1, y1, x2, y2}, null when none is saved (1) or the read
     * failed (stock DynamicBlackSubtitleRegionBridge.getRegion: SUCCESS 0 only).
     */
    public int[] subtitleMask(int region) throws RemoteException {
        extraGuard(SubtitleMask.row(region), "subtitleMask");
        return call(GmpfCall.GET_DYNAMIC_BLACK_SUBTITLE_REGION, p -> { p.writeInt(region); p.writeInt(SubtitleMask.POINTS); },
                p -> {
                    int r = p.readInt();
                    int n = p.readInt();
                    int[] out = new int[2 * SubtitleMask.POINTS];
                    for (int k = 0; k < n && k < SubtitleMask.POINTS; k++) {
                        if (p.readInt() == 0) return null;                 // a null element
                        int start = p.dataPosition(), size = p.readInt();
                        out[2 * k] = p.readInt();
                        out[2 * k + 1] = p.readInt();
                        p.setDataPosition(start + size);
                    }
                    return r == 0 && n == SubtitleMask.POINTS ? SubtitleMask.normalized(out) : null;
                });
    }
}
