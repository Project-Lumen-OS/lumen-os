// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.wallcolor;

/**
 * The log lines of the wall colour adaptation (tag {@link WallColor#TAG}, kept whole in Lumen problem reports: the
 * image's log keeper never caps a Lumen* tag and the report takes every line of org.lumen apps). One line per vendor
 * call and its answer, per vendor message (what it says and the message itself, cut to {@link #RAW_MAX} characters)
 * and per thing the user is shown, so a failed adaptation can be read from a report. Plain Java, host-tested.
 */
final class WallColorLog {
    /** The longest part of a vendor message kept in a line (a show message carries the four corner points). */
    static final int RAW_MAX = 200;

    private WallColorLog() {}

    /** A vendor call is sent. */
    static String call(WallColorStep s) {
        return "call " + s;
    }

    /** A vendor call's answer: true when the vendor took it. */
    static String answer(WallColorStep s, boolean ok) {
        return s + " ok=" + ok;
    }

    /** A vendor message (event 11001) as it came and as it was read; {@code e} null when it was not read. */
    static String event(String raw, WallColorEvent e) {
        String head = e == null ? "event not read" : e.cmd.equals(WallColorEvent.RESULT)
                ? "event result status=" + e.status + " code=" + e.code
                : "event " + e.cmd + " trans=" + e.trans;
        return head + " raw=" + raw(raw);
    }

    /** What the user is shown. */
    static String shown(String what) {
        return "shown " + what;
    }

    /** A message on screen: its name and the vendor code it stands for. */
    static String message(WallColorMessage m) {
        return shown("message " + m + " (code " + m.code + ")");
    }

    /** The message on one line, cut to RAW_MAX characters with the full length named. */
    static String raw(String raw) {
        if (raw == null) return "null";
        String one = raw.replace('\n', ' ').replace('\r', ' ');
        return one.length() <= RAW_MAX ? one : one.substring(0, RAW_MAX) + "... (" + one.length() + " chars)";
    }
}
