// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The image's root log helper (image/lumen_report.sh, lumen_report.rc): the report app is not the system uid on every
 * model and Android 13+ gives such an app only its own log lines unless the user answers a dialog, while a report must
 * always carry the system log without asking. The app sets {@link #PROP_REQ} to a fresh token, init starts the
 * helper, the helper writes the scrubbed and size-capped logs to {@link #DIR} (readable only by this app's group) and
 * answers "&lt;token&gt; ok|busy|none|refused" in {@link #PROP_DONE}; after reading, the app sets {@link #PROP_ACK}
 * to the token and the helper removes the files. Plain Java (the properties and the clock come from the caller),
 * host-tested in ReportTest.
 */
final class RootLogs {
    static final String PROP_REQ = "sys.lumen.report.req";
    static final String PROP_DONE = "sys.lumen.report.done";
    static final String PROP_ACK = "sys.lumen.report.ack";
    /** init's state of the helper service of lumen_report.rc: running, stopped, restarting; empty = not started. */
    static final String PROP_SVC = "init.svc.lumen_report";
    static final String DIR = "/dev/lumen_report";
    /** The helper's files and the zip names they go in as (the logcat ones through LogcatFilter). */
    static final String LOGCAT = "logcat.txt", CRASH = "crash.txt", KERNEL = "kernel.txt";
    /** When each step of the helper began. It is there before the answer. */
    static final String TIMES = "times.txt";
    static final String[] DUMPSYS = {"hdmi_control", "audio", "power"};
    /**
     * A report waits this long for the helper, past it the report goes on with the app's own log. A full collection takes 1 to 5 s on an idle unit and
     * far longer on a busy one, above all in the first minutes of a start, when most automatic reports are made. Nobody waits for those, and the job
     * that makes one may run for ten minutes.
     */
    static final long TIMEOUT_MS = 90_000;
    /**
     * An automatic report no longer than this while the screen is off: Android holds a wake lock for the job, and the projector that somebody has just
     * switched off cannot sleep before the report is made. The same after a report that did not get to its end: a projector that freezes every few
     * minutes would do it in each wait again.
     */
    static final long SHORT_TIMEOUT_MS = 30_000;
    static final long POLL_MS = 100;
    /**
     * A request that no helper has taken by then is sent again. Images before the helper's mark for it (lumen_report.rc) lose
     * one that comes while the helper of another request ends, and this app can be newer than its image.
     */
    static final long AGAIN_MS = 500;
    private static final int MAX_TOKEN = 24;

    enum Answer {
        OK, BUSY, NONE, REFUSED, TIMEOUT, CANCELED;

        /** The words of the helper's answer; null for anything else. */
        static Answer of(String word) {
            switch (word) {
                case "ok": return OK;
                case "busy": return BUSY;
                case "none": return NONE;
                case "refused": return REFUSED;
                default: return null;
            }
        }
    }

    interface Props {
        String get(String key);

        void set(String key, String value);
    }

    interface Clock {
        long now();

        /** False when the report was canceled meanwhile. */
        boolean sleep(long ms);

        /** Whether the report has no more time than {@link #SHORT_TIMEOUT_MS}. */
        boolean hurry();
    }

    private static int seq;

    private RootLogs() {}

    /** A fresh token in the helper's alphabet [0-9a-z-], at most 24 characters. */
    static synchronized String token(long uptimeMs) {
        seq = (seq + 1) % 1_000_000;
        String t = Long.toString(Math.max(0, uptimeMs), 36) + "-" + Integer.toString(seq, 36);
        return t.length() <= MAX_TOKEN ? t : t.substring(t.length() - MAX_TOKEN);
    }

    /** True for a token the helper accepts (the same rule as lumen_report.sh valid()). */
    static boolean valid(String t) { return t != null && t.matches("[0-9a-z-]{1," + MAX_TOKEN + "}"); }

    /** The helper's answer to {@code token} in a done value, null while it answered another token or nothing. */
    static Answer parse(String done, String token) {
        if (done == null || token == null || !done.startsWith(token + " ")) return null;
        return Answer.of(done.substring(token.length() + 1).trim());
    }

    /** Sends the request and waits for its answer, at most {@link #TIMEOUT_MS}. Never call it on the main thread. */
    static Answer request(Props p, Clock clock, String token) {
        if (!valid(token)) return Answer.NONE;
        try {
            p.set(PROP_REQ, token);
        } catch (RuntimeException e) {
            return Answer.NONE;
        }
        long begin = clock.now(), again = begin + AGAIN_MS;
        while (true) {
            Answer a = parse(p.get(PROP_DONE), token);
            if (a != null) return a;
            long waited = clock.now() - begin;
            if (waited >= TIMEOUT_MS || waited >= SHORT_TIMEOUT_MS && clock.hurry()) return Answer.TIMEOUT;
            if (clock.now() >= again) {
                if ("stopped".equals(p.get(PROP_SVC))) p.set(PROP_REQ, token);
                again += AGAIN_MS;
            }
            if (!clock.sleep(POLL_MS)) return Answer.CANCELED;
        }
    }

    /** The helper answered {@code token} after the wait ran out and its files are still there. */
    static boolean late(Props p, File dir, String token) {
        return parse(p.get(PROP_DONE), token) == Answer.OK && fresh(dir, token);
    }

    /** True when the helper's folder holds the files of {@code token} (and not those of an older request). */
    static boolean fresh(File dir, String token) {
        try {
            byte[] b = Files.readAllBytes(new File(dir, "token").toPath());
            return new String(b, StandardCharsets.UTF_8).trim().equals(token);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Why a request got no answer in time, one line for the report's summary: init's state of the helper service
     * ({@code svc}, PROP_SVC) and the helper's last answer ({@code done}, PROP_DONE) in the helper's own words. Three
     * units sent every report of a week without the system log and the report said only "timeout": whether the helper
     * never started, still ran or answered another request decides where the fix goes. Never prints another request's
     * token, and a value that is not one of the words init or the helper write is called unreadable.
     */
    static String waitState(String svc, String done, String token) {
        String s = svc == null ? "" : svc.trim();
        String state = s.isEmpty() ? "not started in this boot" : s.matches("[a-z_]{1,24}") ? s : "unreadable";
        String d = done == null ? "" : done.trim();
        int sp = d.lastIndexOf(' ');
        String word = sp > 0 && Answer.of(d.substring(sp + 1)) != null ? d.substring(sp + 1) : "unreadable";
        String last;
        if (d.isEmpty()) {
            last = "no answer in this boot";
        } else if (sp > 0 && token != null && d.substring(0, sp).equals(token)) {
            last = "answered this request " + word + " after the wait";
        } else {
            last = "last answer " + word + " to an earlier request";
        }
        return "helper " + state + ", " + last;
    }

    /**
     * How long each step of the helper took, one line for the summary, from its {@link #TIMES}: "start 0.3 s, names.txt 0.1 s, read logcat.txt
     * 12.0 s, scrub logcat.txt not done after 20.5 s". {@code asked} and {@code now} are the uptime in ms of the request and of this look. Null without the
     * times of {@code token}: an older image, or a helper that has not begun.
     */
    static String times(String text, String token, long asked, long now) {
        if (text == null) return null;
        String[] lines = text.split("\n");
        if (token == null || !lines[0].equals(token)) return null;
        StringBuilder sb = new StringBuilder();
        String step = "start";
        long since = asked;
        for (int i = 1; i < lines.length; i++) {
            int sp = lines[i].indexOf(' ');
            if (sp < 1 || !lines[i].substring(0, sp).matches("[0-9]{1,9}\\.[0-9]{2}")) continue;   // a line that is only half written
            long at = Long.parseLong(lines[i].substring(0, sp).replace(".", "")) * 10;
            sb.append(step).append(' ').append(seconds(at - since)).append(", ");
            step = lines[i].substring(sp + 1);
            since = at;
        }
        return step.equals("ready") ? sb.append("ready").toString() : sb.append(step).append(" not done after ").append(seconds(now - since)).toString();
    }

    private static String seconds(long ms) {
        return String.format(java.util.Locale.ROOT, "%.1f s", Math.max(0, ms) / 1000.0);
    }

    /** The app read the files: the helper may remove them now. Best effort. */
    static void ack(Props p, String token) {
        try {
            p.set(PROP_ACK, token);
        } catch (RuntimeException ignored) {
            // the helper removes them after its wait anyway
        }
    }
}
