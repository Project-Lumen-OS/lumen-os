// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import java.util.ArrayList;
import java.util.List;

/**
 * The CEC message history of {@code dumpsys hdmi_control} (HdmiCecController keeps the last 250 messages and 5 V
 * events): the one place an app can see a received CEC message on Android 14, read with DUMP ({@link CecDump}). Lines:
 * {@code [R] time=2026-11-26 11:32:34 message=<InActive Source> 80:9D:10:00}, {@code [S] ... (ACK)},
 * {@code [H] time=... hotplug port=1 connected=false}.
 */
public final class CecLog {
    /** One history line: received 'R', sent 'S' or a 5 V change 'H'. */
    public static final class Entry {
        public final char dir;
        /** Message header and opcode, -1 when the line has none (a 5 V event, a polling message). */
        public final int initiator, destination, opcode;
        public final int[] params;
        /** 5 V event: the port and whether a device is plugged in now. */
        public final int port;
        public final boolean connected;
        /** The line's {@code time=} as the framework prints it ("2026-11-26 11:32:34", local time), "" without one. */
        public final String time;

        Entry(char dir, int initiator, int destination, int opcode, int[] params, int port, boolean connected, String time) {
            this.dir = dir;
            this.initiator = initiator;
            this.destination = destination;
            this.opcode = opcode;
            this.params = params;
            this.port = port;
            this.connected = connected;
            this.time = time == null ? "" : time;
        }

        /** {@link #time} in epoch milliseconds in the time zone {@code zone} (the projector's own), -1 without one. */
        public long millis(java.util.TimeZone zone) {
            if (!time.matches("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}")) return -1;
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT);
            f.setLenient(false);
            f.setTimeZone(zone);
            try {
                return f.parse(time).getTime();
            } catch (java.text.ParseException e) {
                return -1;
            }
        }
    }

    private CecLog() {}

    /** Every history entry of a dump, oldest first. */
    public static List<Entry> entries(String dump) {
        List<Entry> out = new ArrayList<>();
        for (String line : dump.split("\n")) {
            Entry e = parse(line);
            if (e != null) out.add(e);
        }
        return out;
    }

    /** One history line, null for any other line. */
    public static Entry parse(String line) {
        String l = line.trim();
        if (!l.startsWith(" time=", 3) || l.charAt(0) != '[' || l.charAt(2) != ']') return null;
        char dir = l.charAt(1);
        String time = l.length() >= 28 ? l.substring(9, 28) : "";      // "time=" + yyyy-MM-dd HH:mm:ss
        if (dir == 'H') {
            int p = l.indexOf("hotplug port=");
            int c = l.indexOf(" connected=");
            if (p < 0 || c < p) return null;
            try {
                int port = Integer.parseInt(l.substring(p + 13, c));
                return new Entry(dir, -1, -1, -1, new int[0], port, l.startsWith("true", c + 11), time);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (dir != 'R' && dir != 'S') return null;
        int m = l.indexOf("message=<");
        int close = m < 0 ? -1 : l.indexOf("> ", m);
        if (close < 0) return null;
        String[] b = l.substring(close + 2).split(" ")[0].split(":");
        int[] v = new int[b.length];
        try {
            for (int i = 0; i < b.length; i++) v[i] = Integer.parseInt(b[i], 16);
        } catch (NumberFormatException e) {
            return null;
        }
        int[] params = new int[Math.max(0, v.length - 2)];
        System.arraycopy(v, Math.min(2, v.length), params, 0, params.length);
        return new Entry(dir, v[0] >> 4, v[0] & 0xF, v.length > 1 ? v[1] : -1, params, -1, false, time);
    }
}
