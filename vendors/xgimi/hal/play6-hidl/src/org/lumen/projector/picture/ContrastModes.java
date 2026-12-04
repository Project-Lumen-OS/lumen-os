// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.projector.panel.Play6MenuGates;

/**
 * The Play 6 rule of the option Same contrast and DBLE everywhere (ContrastFields.Modes): where the Play 6 stock offers
 * the held rows (stock dayao tree: local and dynamic contrast only), by the raw picture mode (IGmpf 666): local
 * contrast in Movie, TV and Custom (Play6MenuGates.memcMode, the row is GONE elsewhere), dynamic contrast in Custom
 * (Play6MenuGates.custom). Plain Java (the wire trace runs it).
 */
public final class ContrastModes {
    private ContrastModes() {}

    public static boolean writable(String field, int pictureMode) {
        if (ContrastFields.LOCAL.equals(field)) return Play6MenuGates.memcMode(pictureMode);
        if (ContrastFields.DYNAMIC.equals(field)) return Play6MenuGates.custom(pictureMode);
        return true;
    }
}
