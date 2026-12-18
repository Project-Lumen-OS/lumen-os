// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/**
 * The state the update screen and Lumen Home's chip (StateProvider) show for the stored one. An install job
 * (UpdateService.installNewest) passes through states of an offer before update_engine starts: the last check before
 * the install (CHECKING), the download's end (DOWNLOADED), a newer build put back as the offer (AVAILABLE), plus the
 * preflight, the metadata signature and the space for the snapshots, about 10 s on the X50. Shown as they are, the
 * offer came back with its buttons for those seconds and the install then started by itself (a tester's X50,
 * 2026-12-01). While the job runs they are the install, preparing; without a job every state is shown as it is.
 * Plain Java: host test ShownTest.
 */
final class Shown {
    private Shown() {}

    /** An install job runs and {@code s} is one it passes through before update_engine starts writing. */
    static boolean preparing(UpdateState s, boolean installQueued) {
        return installQueued && (s == UpdateState.DOWNLOADED || s == UpdateState.CHECKING || s == UpdateState.AVAILABLE);
    }

    /** The state to show: INSTALLING while the install prepares, else {@code s}. */
    static UpdateState of(UpdateState s, boolean installQueued) {
        return preparing(s, installQueued) ? UpdateState.INSTALLING : s;
    }
}
