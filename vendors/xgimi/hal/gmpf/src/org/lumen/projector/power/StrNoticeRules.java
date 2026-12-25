// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

/**
 * HB beta6: the plain-Java decisions of {@link StrNotice} (host test test/beta6): which STR blocker it is and when the USB
 * notice is due.
 */
final class StrNoticeRules {
    private StrNoticeRules() {}

    /** The kind of a StrGate.blocker() text, null = no blocker. */
    static StrNoticeKind kind(String blocker) {
        if (blocker == null) return null;
        if (blocker.startsWith(StrGate.B_USB)) return StrNoticeKind.USB;
        if (blocker.equals(StrGate.B_OTA_BUSY)) return StrNoticeKind.UPDATE;
        if (blocker.equals(StrGate.B_OTA_UNMARKED)) return StrNoticeKind.UPDATE_CHECK;
        if (blocker.equals(StrGate.B_ALLOW_STR)) return StrNoticeKind.OFF;
        return null;
    }

    /** A USB_STATE change shows the USB notice once per connection. */
    static boolean usbNoticeDue(StrNoticeKind now, boolean shownForThisConnection) {
        return now == StrNoticeKind.USB && !shownForThisConnection;
    }
}
