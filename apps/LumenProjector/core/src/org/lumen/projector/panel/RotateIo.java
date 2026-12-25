// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.geometry.CardIo;

/** The picture rotation of one kind of projector, for {@link RotatePanel}. On the vendor's thread. */
public interface RotateIo extends CardIo {
    /** {smallest, largest, now} in degrees, clockwise positive. Throws when the vendor's answer makes no dial. */
    float[] rotation() throws Exception;

    /** Turns the picture by {@code deg}. False: the vendor refused. */
    boolean rotate(boolean clockwise, float deg) throws Exception;

    /** The vendor gave the angles: this projector has the rotation. */
    default void supported() { }
}
