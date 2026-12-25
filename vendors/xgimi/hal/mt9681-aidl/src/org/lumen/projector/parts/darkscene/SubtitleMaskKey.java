// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

/** What a remote key does in the subtitle mask editor (SubtitleMask.route, SubtitleMaskActivity). */
enum SubtitleMaskKey {
    /** close the editor: the last change saved, the menu back on the dynamic black page */
    EXIT,
    /** the first-time card's Start: the card never comes again */
    START,
    /** resize and move swap */
    TOGGLE,
    /** an arrow resizes or moves the mask, saved after a moment of quiet */
    STEP,
    /** taken, nothing happens (a key's other half, an arrow on the card or before the mask is read) */
    NONE,
    /** not the editor's key: the window's normal handling (volume, media keys) */
    PASS
}
