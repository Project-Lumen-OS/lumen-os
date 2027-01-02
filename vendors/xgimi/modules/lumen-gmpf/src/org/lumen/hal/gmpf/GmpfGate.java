// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

/** The features a shared call needs where a projector's feature table can switch them off (GmpfRules.require). */
public enum GmpfGate {
    AUTO_KEYSTONE, CURTAIN_FIT, OBSTACLE_AVOID, MOTION, ZOOM_SHIFT, DIGITAL_ZOOM, OPTICAL_ZOOM, OFFICE_MODE, COLOR_TEMP, BOOST, ROTATION, DYNAMIC_BLACK,
    /** A zoom of any kind: the session of the vendor is the same with a lens that moves and without one. */
    ZOOM,
    /** The speeds of a game that let the input bring a high frame rate. */
    GAME_HFR,
    /** The level of the light as a setting. Without it nobody reads or writes it: no row, no screensaver, no sleep timer. */
    LIGHT_LEVEL,
    /** The color space of the picture as a setting. Without it nobody reads or writes it: no row, and nothing for the modules. */
    COLOR_SPACE
}
