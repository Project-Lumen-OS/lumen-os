// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.report.ReportTexts;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * What was found about the heat and what came of it, in the log of Android and in heat.txt of every problem report. The last lines stay on the projector: one that turned
 * itself off is asked about it a day later. Any thread.
 */
final class HeatLog {
    static final String TAG = "LumenHeat";
    private static final String KEY = "log";
    private static final int LINES = 40;

    private final SharedPreferences prefs;
    private volatile Supplier<String> now = () -> "";

    HeatLog(SharedPreferences prefs) {
        this.prefs = prefs;
        ReportTexts.add("heat.txt", this::text);
    }

    /** What holds at the moment of the report, above the lines. */
    void now(Supplier<String> text) { now = text; }

    synchronized void add(String line) {
        Log.w(TAG, line);
        List<String> lines = lines();
        lines.add(Instant.now().truncatedTo(ChronoUnit.SECONDS) + ", " + SystemClock.elapsedRealtime() / 1000 + " s after the start: " + line.replace('\n', ' '));
        prefs.edit().putString(KEY, String.join("\n", lines.subList(Math.max(0, lines.size() - LINES), lines.size()))).apply();
    }

    private List<String> lines() {
        String kept = prefs.getString(KEY, "");
        return kept.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(kept.split("\n")));
    }

    synchronized String text() {
        String at = now.get();
        List<String> lines = lines();
        return (at.isEmpty() ? "" : at + "\n\n") + (lines.isEmpty() ? "nothing yet" : String.join("\n", lines)) + "\n";
    }
}
