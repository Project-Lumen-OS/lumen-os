// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** After which restarts the remote only sleeps, because nobody at the remote started them. */
final class BootReasonTest {
    @Test void aRestartOfTheSystemItselfIsUnattended() {
        for (String reason : new String[] {"reboot,lumen-ota", "reboot,lumen-ota-rollback", "reboot,lumen-ota-stuck", "reboot,lumen-core",
                "reboot,lumen-uires", "reboot,lumen-uires-fallback", "reboot,fastboot", "reboot,from_fastboot", "bootloader", "reboot,RescueParty",
                "reboot,z9x-ota", "reboot,z9x-ota-rollback", "reboot,z9x-uires"}) {           // the last three: from an older image
            assertWithMessage(reason).that(BootReason.unattended(reason, "", "", "")).isEqualTo(reason);
            assertWithMessage(reason).that(BootReason.unattended("", null, " " + reason + " ")).isEqualTo(reason);
        }
    }

    @Test void aRestartOfTheUserIsNot() {
        assertThat(BootReason.unattended("reboot,userrequested", "reboot,userrequested", "", "reboot")).isNull();
        assertThat(BootReason.unattended("cold", "", "", "")).isNull();
        assertThat(BootReason.unattended("watchdog", "kernel_panic")).isNull();
        assertThat(BootReason.unattended("", null, " ")).isNull();
        assertThat(BootReason.unattended((String[]) null)).isNull();
    }
}
