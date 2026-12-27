// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

import android.os.RemoteException;

import org.lumen.projector.hal.AspectRatio;
import org.lumen.projector.hal.PictureReset;

import java.util.Set;

/** The device rules of the shared calls: feature gates, the error of an absent call, the device's value sets. */
public interface GmpfRules {
    /** Throws, before anything is sent, when this projector has the feature off. */
    void require(GmpfGate gate, String what) throws RemoteException;

    /** The error of a call this projector does not have (nothing is sent). */
    RemoteException absent(GmpfOp op);

    /** The EDID versions setEdidVersion may send. */
    int[] edidVersions();

    /** The picture modes setPictureMode may send: those of this model's own list. */
    int[] pictureModes();

    /** The lumens modes setDlpLumensMode may send: the colour temperatures (Play 6: picture styles) of this model. */
    int[] lumensModes();

    /** The aspect ratios setAspectRatio may send: those of every stock with this HAL, unless its own says more. */
    default Set<AspectRatio> aspectRatios() { return Set.of(AspectRatio.R4_3, AspectRatio.R16_9, AspectRatio.AUTO, AspectRatio.ORIGINAL); }

    /** The resets ResetPictureToDefault may send, as for the aspect ratios. */
    default Set<PictureReset> pictureResets() { return Set.of(PictureReset.BASIC, PictureReset.PROFESSIONAL, PictureReset.ALL); }

    /** An optical zoom step needs a limit position read of 0 in the session, whatever the limit count says. */
    boolean stepNeedsLimitRead();
}
