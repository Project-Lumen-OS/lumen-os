// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/**
 * What the update screen shows in Lumen OS Live (Lumen OS started from the XGIMI system, {@link Dsu#running}, on a
 * model whose Target has dsuHandover). "Check for updates" checks as on an installed system, because the check only
 * reads the signed manifests. A download or an install never runs there (UpdateService refuses every job): an update
 * would go to the XGIMI system's own copies. A newer version reaches Lumen OS Live through the XGIMI system, where the
 * Lumen OS Live app prepares it. So the screen shows the check, a newer version with that way to get it, or the
 * version it runs, and never a download or install button; "Install permanently" stands beside the answer.
 */
enum LiveScreen {
    CHECKING, NEWER, CURRENT, ERROR;

    /** the screen for a state of the store; the states only an update job reaches show the version it runs */
    static LiveScreen of(UpdateState s) {
        switch (s) {
            case CHECKING: return CHECKING;
            case AVAILABLE: case PAUSED: case DOWNLOADED: return NEWER;
            case ERROR: return ERROR;
            default: return CURRENT;
        }
    }
}
