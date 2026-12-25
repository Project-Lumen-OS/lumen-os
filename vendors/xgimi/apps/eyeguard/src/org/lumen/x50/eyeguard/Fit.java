// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/** How the running image fits the projector it runs on (Device.fit). */
enum Fit {
    /** an X50 family image on its own model: the watch runs */
    OWN,
    /** an X50 family image on another model: its eye protection cannot work there, the picture stays covered */
    FOREIGN,
    /** not an X50 family image: the app stays idle */
    NONE
}
