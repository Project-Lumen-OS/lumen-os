// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

enum EnforceResult {
    /** nothing to do: the full-screen mode is the user's choice, or the picture is covered already */
    ALREADY_SAFE,
    /** the picture was covered (blank) or shown again (restore) and read back */
    SWITCHED,
    /** the cover did not take (read back wrong) */
    NOT_ACCEPTED,
    /** the mode reads eye follow (or an unknown value) while no mask can be drawn: the picture must be covered */
    EYE_FOLLOW,
    /** a call failed (no service, guard, binder error, cover not started, ...) */
    HAL_ERROR
}
