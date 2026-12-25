// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

/** Host test of StrNoticeRules (HB beta6: why deep sleep is blocked) against the real StrGate blocker texts. */
public final class StrNoticeTest {
    static int n, bad;
    static void eq(String what, Object got, Object want) {
        n++;
        if (want == null ? got != null : !want.equals(got)) { bad++; System.out.println("FAIL " + what + ": got " + got + ", want " + want); }
    }

    public static void main(String[] a) {
        eq("none", StrNoticeRules.kind(null), null);
        eq("usb udc", StrNoticeRules.kind(StrGate.B_USB + " (udc configured)"), StrNoticeKind.USB);
        eq("usb bare", StrNoticeRules.kind(StrGate.B_USB), StrNoticeKind.USB);
        eq("update", StrNoticeRules.kind(StrGate.B_OTA_BUSY), StrNoticeKind.UPDATE);
        eq("update check", StrNoticeRules.kind(StrGate.B_OTA_UNMARKED), StrNoticeKind.UPDATE_CHECK);
        eq("kill switch", StrNoticeRules.kind(StrGate.B_ALLOW_STR), StrNoticeKind.OFF);
        eq("unknown text", StrNoticeRules.kind("something else"), null);
        // USB notice once per connection
        eq("usb first", StrNoticeRules.usbNoticeDue(StrNoticeKind.USB, false), true);
        eq("usb again", StrNoticeRules.usbNoticeDue(StrNoticeKind.USB, true), false);
        eq("no usb", StrNoticeRules.usbNoticeDue(null, false), false);
        eq("update is not usb", StrNoticeRules.usbNoticeDue(StrNoticeKind.UPDATE, false), false);
        System.out.println("StrNoticeTest: " + (n - bad) + "/" + n + " passed");
        if (bad != 0) System.exit(1);
    }
}
