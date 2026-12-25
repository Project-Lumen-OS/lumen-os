// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/** What one DPAD key DOWN did on the screen displacement page (PanTiltMove.down). */
enum PanTiltStep {
    /** not a DPAD key of the page */
    NONE,
    /** the picture moved one step */
    SHIFTED,
    /** at the edge, the head does not start (already turning, no head that way, the vendor refused) */
    EDGE,
    /** at the edge, the head started turning */
    HEAD
}
