// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** What the user hears of a projector that is kept out of the deep sleep ({@link StrGateTest} has what keeps it). */
@RunWith(RobolectricTestRunner.class)
public final class StrNoticeTest {
    @Test public void everyBlockerHasItsNotice() {
        assertThat(StrNoticeRules.kind(null)).isNull();
        assertThat(StrNoticeRules.kind(StrGate.B_USB + " adb")).isEqualTo(StrNoticeKind.USB);
        assertThat(StrNoticeRules.kind(StrGate.B_OTA_BUSY)).isEqualTo(StrNoticeKind.UPDATE);
        assertThat(StrNoticeRules.kind(StrGate.B_OTA_UNMARKED)).isEqualTo(StrNoticeKind.UPDATE_CHECK);
        assertThat(StrNoticeRules.kind(StrGate.B_ALLOW_STR)).isEqualTo(StrNoticeKind.OFF);
        assertThat(StrNoticeRules.kind("something else")).isNull();
    }

    @Test public void theCableIsNamedOnceForEachConnection() {
        assertThat(StrNoticeRules.usbNoticeDue(StrNoticeKind.USB, false)).isTrue();
        assertThat(StrNoticeRules.usbNoticeDue(StrNoticeKind.USB, true)).isFalse();
        assertThat(StrNoticeRules.usbNoticeDue(StrNoticeKind.UPDATE, false)).isFalse();
        assertThat(StrNoticeRules.usbNoticeDue(null, false)).isFalse();
    }
}
