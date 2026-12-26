// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

/**
 * One incident an automatic report is about: the DropBox tag (or "bootreason", "unexpected_stop"), its time, kind and
 * process, and for an unexpected stop the plain text of unexpected_stop.txt ({@code detail}, else null) and the kernel's id of the start that
 * stopped ({@code boot}, else empty).
 */
final class Incident {
    final String tag;
    final long time;
    final ReportKind kind;
    final String process;
    final String detail;
    final String boot;

    Incident(String tag, long time, ReportKind kind, String process) {
        this(tag, time, kind, process, null, "");
    }

    Incident(String tag, long time, ReportKind kind, String process, String detail, String boot) {
        this.tag = tag;
        this.time = time;
        this.kind = kind;
        this.process = process;
        this.detail = detail;
        this.boot = boot;
    }

    /** It ended the start before this one, or one further back. The others are of this start. */
    boolean ofAnEarlierStart() {
        return Alive.STOP_TAG.equals(tag) || IncidentScan.BOOT_REASON.equals(tag) || "SYSTEM_LAST_KMSG".equals(tag);
    }

    /** One automatic report per key and day: the same crash of the same process is reported once. */
    String key() {
        return kind.wire + ":" + process;
    }

    @Override
    public String toString() {
        return tag + " " + process + " at " + time;
    }
}
