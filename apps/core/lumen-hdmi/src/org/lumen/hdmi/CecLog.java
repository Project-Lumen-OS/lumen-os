// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern PLUG = Pattern.compile("\\[H] time=.*?hotplug port=(\\d{1,9}) connected=(true)?.*");
    private static final Pattern MESSAGE = Pattern.compile("\\[([RS])] time=.*?message=<[^>]*> (\\p{XDigit}{1,2}(?::\\p{XDigit}{1,2})*)(?: .*)?");

    /** One history line, null for any other line. */
    public static Entry parse(String line) {
        String l = line.trim();
        String time = l.length() >= 28 ? l.substring(9, 28) : "";      // "time=" + yyyy-MM-dd HH:mm:ss
        Matcher plug = PLUG.matcher(l);
        if (plug.matches()) return new Entry('H', -1, -1, -1, new int[0], Integer.parseInt(plug.group(1)), plug.group(2) != null, time);
        Matcher m = MESSAGE.matcher(l);
        if (!m.matches()) return null;
        int[] v = Arrays.stream(m.group(2).split(":")).mapToInt(b -> Integer.parseInt(b, 16)).toArray();
        int[] params = v.length > 2 ? Arrays.copyOfRange(v, 2, v.length) : new int[0];
        return new Entry(m.group(1).charAt(0), v[0] >> 4, v[0] & 0xF, v.length > 1 ? v[1] : -1, params, -1, false, time);
    }
}
