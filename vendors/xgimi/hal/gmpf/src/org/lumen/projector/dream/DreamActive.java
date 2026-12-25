// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

/** What happens to the active screensaver (screensaver on). */
enum DreamActive {
    /** unset or a previous default (the sky included): the default (Lumen Home's Gallery) becomes the active one */
    DEFAULT,
    /** unset, and the default is not an installed dream: the v1 default (our clock) */
    CLOCK,
    /** the default already */
    ALREADY,
    /** the user's choice (or a previous default while the default is missing): kept */
    KEEP
}
