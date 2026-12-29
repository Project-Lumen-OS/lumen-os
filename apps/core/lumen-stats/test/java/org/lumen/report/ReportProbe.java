// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * The way of the tests into the real report queue and sender:
 * ReportSender is package-private.
 */
public final class ReportProbe {
    private ReportProbe() {}

    /** The automatic kinds, as their wire names. */
    public static final String[] AUTOMATIC = {ReportKind.CRASH.wire, ReportKind.ANR.wire, ReportKind.BOOT.wire};

    /** One report of the wire kind into the app's real queue (a small zip, as AutoReports hands it over). */
    public static void enqueue(Context c, String wire) throws IOException {
        File zip = new File(c.getCacheDir(), "probe-" + wire + ".zip");
        Files.write(zip.toPath(), new byte[] {'P', 'K', 5, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        ReportSender.enqueue(c, zip, ReportKind.of(wire));
    }

    /** The real send of every due report (the job service's call). */
    public static long sendDue(Context c) {
        return ReportSender.sendDue(c);
    }

    /** What a report says about which projector it is from, "" for nothing. */
    public static String unit(Context c) {
        return ReportSender.unit(c);
    }

    public static int queued(Context c) {
        return ReportSender.queued(c);
    }

    /** The upload addresses the sender reads (ro.lumen.report.url, persist.lumen.report.url). */
    public static String urls() {
        return String.valueOf(ReportConfig.urls());
    }
}
