// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * {@link Shown}: while an install job runs, the states it passes through before
 * update_engine starts (the last check, the download's end, an offer a newer build put back) are shown as the install,
 * never as a new offer with its buttons (a tester's X50, 2026-12-01: "Install now / Later" came back for 10 s after the
 * download, then the install started by itself). Without a running job every state shows as it is.
 */
public final class ShownTest {
    @Test
    void theInstallFromItsLastCheckOn() {
        for (UpdateState s : UpdateState.values()) {
            assertWithMessage("no install job: " + s + " as it is").that(Shown.of(s, false)).isEqualTo(s);
            assertWithMessage("no install job: " + s + " not preparing").that(Shown.preparing(s, false)).isFalse();
        }
        UpdateState[] prep = {UpdateState.DOWNLOADED, UpdateState.CHECKING, UpdateState.AVAILABLE};
        for (UpdateState s : prep) {
            assertWithMessage("install job, " + s + ": preparing").that(Shown.preparing(s, true)).isTrue();
            assertWithMessage("install job, " + s + ": shown as the install").that(Shown.of(s, true)).isEqualTo(UpdateState.INSTALLING);
        }
        // the job's own screens, its end and the states no install passes through stay as they are
        UpdateState[] own = {UpdateState.IDLE, UpdateState.DOWNLOADING, UpdateState.PAUSED, UpdateState.INSTALLING,
                UpdateState.READY, UpdateState.ERROR};
        for (UpdateState s : own) {
            assertWithMessage("install job, " + s + ": not preparing").that(Shown.preparing(s, true)).isFalse();
            assertWithMessage("install job, " + s + ": as it is").that(Shown.of(s, true)).isEqualTo(s);
        }
        assertWithMessage("a new UpdateState needs its place in Shown here").that(prep.length + own.length).isEqualTo(UpdateState.values().length);
    }
}
