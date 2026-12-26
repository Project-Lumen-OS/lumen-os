// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/** How the running image fits the projector it runs on (Device.fit). */
enum Fit {
    /** an MT9681 image on its own model: the watch runs */
    OWN,
    /** an MT9681 image on another model: its eye protection cannot work there, the picture stays covered */
    FOREIGN,
    /** not an MT9681 image: the app stays idle */
    NONE
}
