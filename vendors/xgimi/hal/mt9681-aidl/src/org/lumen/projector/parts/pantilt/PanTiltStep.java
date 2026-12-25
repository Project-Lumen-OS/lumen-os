// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

/** What one arrow did on the screen shift page (PanTiltMove.down). */
enum PanTiltStep {
    /** the picture moved one step */
    SHIFTED,
    /** at the edge, the head does not start (already turning, no head that way, the vendor refused) */
    EDGE,
    /** at the edge, the head started turning */
    HEAD
}
