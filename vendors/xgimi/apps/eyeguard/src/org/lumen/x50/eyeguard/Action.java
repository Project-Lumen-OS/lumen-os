// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/** What {@link Guard} lets {@link Enforce} do, one at a time. */
enum Action {
    NONE,
    /** read which mode of eye protection the user has chosen: one of them needs no drawer */
    MODE,
    /** cover the picture, or look whether it still is */
    COVER,
    /** take the cover away */
    UNCOVER
}
