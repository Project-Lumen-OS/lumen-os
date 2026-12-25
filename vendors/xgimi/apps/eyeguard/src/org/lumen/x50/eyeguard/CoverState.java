// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/** What this app holds over the picture ({@link Cover}). BLANK wins over PERSON. */
enum CoverState {
    NONE,
    /** the vendor turned its light down for somebody near the lens, and the window says so ({@link PersonActivity}) */
    PERSON,
    /** protection should run and does not: the picture must not be seen ({@link CoverActivity}) */
    BLANK
}
