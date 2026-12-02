// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/** How an install that ended with an error is shown (Outcome.installError). */
enum InstallError {
    UNKNOWN, DOWNGRADE, SPACE, CODE,
    /** update_engine's code 20 after the second try: a partition the install copies changed under it (ApplyEnd). */
    CHANGED
}
