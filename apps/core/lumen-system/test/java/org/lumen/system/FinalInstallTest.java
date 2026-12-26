// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** The keys of the remote rest exactly while the final install writes, and come back at every other word of the installer. */
final class FinalInstallTest {
    private static boolean writes(String live, String state) {
        Map<String, String> props = new HashMap<>();
        props.put("ro.gsid.image_running", live);
        props.put("sys.lumen.dsu.state", state);
        return FinalInstall.writes(props::get);
    }

    @Test
    void lumenOsLiveThatInstalls() { assertThat(writes("1", "installing")).isTrue(); }

    @Test
    void everyOtherWordGivesTheKeysBack() {
        for (String state : new String[] {"", "checking", "ready", "blocked", "done", "dry_done", "failed", "failed_stock_safe", "Installing", "installing ", null})
            assertWithMessage("state " + state).that(writes("1", state)).isFalse();
    }

    /** An installed system, and the original one, cannot install from within. */
    @Test
    void outsideLumenOsLiveNothingIsInstalled() {
        for (String live : new String[] {"", "0", "true", "11", null}) assertWithMessage("live " + live).that(writes(live, "installing")).isFalse();
    }
}
