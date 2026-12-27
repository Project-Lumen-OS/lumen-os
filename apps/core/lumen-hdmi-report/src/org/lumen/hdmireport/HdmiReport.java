// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport;

import static org.lumen.netapi.Http.fields;

import com.google.gson.Gson;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;

/**
 * One HDMI report ("Send EDID and CEC logs for analysis" of the CEC tools and EDID info modules): exactly what is sent,
 * nothing else, built from Lumen Core's answers (OP_INFO, edid.read, cec.devices, cec.history) at one moment. The body
 * ({@link #json}) and the screen that shows it before the press ({@link #lines}) come from this one object, so the
 * screen lists every value that goes and nothing goes that it does not list:
 * <ul>
 *   <li>the projector's model, its Lumen OS version, the version of its own firmware, the unit (lumen-privacy UnitId:
 *       4 hex digits of a slow hash of the serial; Core never hands a module the serial, and the serial hash Core gives
 *       for the Store's tester rows is left out);</li>
 *   <li>the EDID each HDMI input offers a source (a source has no EDID a projector could read: which device sits on
 *       which input comes from CEC), only whole EDIDs: 128 to 512 bytes, whole 128-byte blocks, the EDID header;</li>
 *   <li>CEC: the devices the framework sees on the bus and the messages of the last {@link #WINDOW_MS} (all the
 *       framework keeps, at most {@link #MAX_MESSAGES}, when the Core gives no times: {@code timed} false);</li>
 *   <li>the user's own description, as typed (optional, at most {@link #MAX_NOTE} characters).</li>
 * </ul>
 * Never: the serial, the install id, network addresses or names, the device name the user gave, other logs. The server
 * takes exactly {@link #KEYS} and refuses anything else (README.md).
 */
public final class HdmiReport {
    public static final int VERSION = 1;
    public static final long WINDOW_MS = 10 * 60_000L;
    public static final int EDID_BLOCK = 128, EDID_MIN = 128, EDID_MAX = 512, MAX_EDIDS = 16;
    public static final int MAX_DEVICES = 16, MAX_MESSAGES = 300, MAX_NOTE = 1000, MAX_TEXT = 40;
    /** The body's keys, in this order, exactly; the parts' keys below. */
    public static final List<String> KEYS = List.of("v", "model", "lumen", "stock", "unit", "edid", "cec", "note");
    public static final List<String> EDID_KEYS = List.of("port", "name", "hex");
    public static final List<String> CEC_KEYS = List.of("timed", "devices", "messages");
    public static final List<String> DEVICE_KEYS = List.of("logical", "physical", "port", "type", "vendor", "power", "name");
    public static final List<String> MESSAGE_KEYS = List.of("t", "d", "f");
    /** The first bytes of every EDID. */
    private static final String HEADER = "00ffffffffffff00";

    /** One EDID of an input: its port, the vendor's file name and its bytes in lower-case hex. */
    public record Edid(int port, String name, String hex) { }

    /** One device of the CEC bus as the framework lists it (-1 unknown). */
    public record Device(int logical, int physical, int port, int type, int vendor, int power, String name) { }

    /** One CEC history entry: when (epoch ms, 0 unknown), R received / S sent / H 5 V change, the frame or the change. */
    public record Message(long t, String d, String f) { }

    public final String model, lumen, stock, unit, note;
    public final List<Edid> edid;
    /** CEC: false when this projector's Core gives no CEC history (nothing of CEC is then sent). */
    public final boolean cec;
    /** The messages carry times (cut to the last {@link #WINDOW_MS}); false: all the framework keeps. */
    public final boolean timed;
    public final List<Device> devices;
    public final List<Message> messages;
    /** EDID files Core gave that are not whole EDIDs (not sent; the screen says how many). */
    public final int skipped;

    private HdmiReport(String model, String lumen, String stock, String unit, List<Edid> edid, boolean cec, boolean timed,
            List<Device> devices, List<Message> messages, int skipped, String note) {
        this.model = model;
        this.lumen = lumen;
        this.stock = stock;
        this.unit = unit;
        this.edid = Collections.unmodifiableList(edid);
        this.cec = cec;
        this.timed = timed;
        this.devices = Collections.unmodifiableList(devices);
        this.messages = Collections.unmodifiableList(messages);
        this.skipped = skipped;
        this.note = note;
    }

    /**
     * The report of Core's answers at {@code now} (epoch ms): OP_INFO, edid.read, cec.devices and cec.history (any of
     * them null or refused: that part is empty). Only the values named in the class comment are taken.
     */
    public static HdmiReport of(Map<String, Object> info, Map<String, Object> edidRead, Map<String, Object> cecDevices,
            Map<String, Object> cecHistory, long now) {
        Map<String, Object> i = ok(info) ? info : Map.of(), e = ok(edidRead) ? edidRead : Map.of(), h = ok(cecHistory) ? cecHistory : Map.of();
        String[] names = strings(e, CoreProtocol.KEY_NAMES), data = strings(e, CoreProtocol.KEY_DATA);
        int[] ports = ints(e, CoreProtocol.KEY_PORTS);
        int files = names == null || ports == null || data == null ? 0 : Math.min(names.length, Math.min(ports.length, data.length));
        List<Edid> edid = new ArrayList<>();
        for (int k = 0; k < files && edid.size() < MAX_EDIDS; k++) {
            String hex = data[k] == null ? "" : data[k].toLowerCase(Locale.ROOT), name = text(names[k], "[A-Za-z0-9._-]{1," + MAX_TEXT + "}", false);
            if (!name.isEmpty() && ports[k] >= 0 && ports[k] <= 15 && whole(hex)) edid.add(new Edid(ports[k], name, hex));
        }
        String[] dirs = strings(h, CoreProtocol.KEY_DIRS), frames = strings(h, CoreProtocol.KEY_FRAMES), times = strings(h, CoreProtocol.KEY_TIMES);
        boolean cec = dirs != null && frames != null, timed = cec && times != null && times.length == frames.length;
        return new HdmiReport(text(i.get(CoreProtocol.KEY_MODEL), "[a-z0-9_]{1,32}", true),
                text(i.get(CoreProtocol.KEY_LUMEN), "[0-9A-Za-z._+-]{1,40}", false),
                text(i.get(CoreProtocol.KEY_STOCK), "[0-9A-Za-z._+-]{1,40}", false),
                text(i.get(CoreProtocol.KEY_UNIT), "[0-9a-f]{4}", false),
                edid, cec, timed, cec && ok(cecDevices) ? devices(cecDevices) : List.of(),
                cec ? messages(dirs, frames, timed ? times : null, now) : List.of(), files - edid.size(), "");
    }

    /** The history entries that go: with {@code times} those of the last {@link #WINDOW_MS}, and the newest {@link #MAX_MESSAGES}. */
    private static List<Message> messages(String[] dirs, String[] frames, String[] times, long now) {
        List<Message> out = new ArrayList<>();
        for (int k = 0; k < dirs.length && k < frames.length; k++) {
            String d = dirs[k], f = frames[k];
            if (d == null || f == null || !d.matches("[RSH]") || !frame(d, f)) continue;
            long when = times == null || times[k] == null || !times[k].matches("[0-9]{1,15}") ? 0 : Long.parseLong(times[k]);
            if (times == null || when > 0 && Math.abs(when - now) <= WINDOW_MS) out.add(new Message(when, d, f));
        }
        return out.subList(Math.max(0, out.size() - MAX_MESSAGES), out.size());
    }

    /** The same report with the user's description (trimmed, control characters but new lines out, capped). */
    public HdmiReport withNote(String text) {
        return new HdmiReport(model, lumen, stock, unit, new ArrayList<>(edid), cec, timed, new ArrayList<>(devices),
                new ArrayList<>(messages), skipped, note(text));
    }

    /** The description as it is sent. */
    public static String note(String text) {
        if (text == null) return "";
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < text.length() && b.length() < MAX_NOTE; k++) {
            char c = text.charAt(k);
            if (c == '\n' || c >= 0x20 && c != 0x7F) b.append(c);
        }
        return b.toString().trim();
    }

    /** True when there is something to look at: an EDID or the CEC history. */
    public boolean sendable() {
        return !edid.isEmpty() || cec;
    }

    /** The body as it goes to the server: {@link #KEYS} in order, nothing else. */
    public String json() {
        List<Object> e = new ArrayList<>();
        for (Edid x : edid) e.add(fields("port", x.port, "name", x.name, "hex", x.hex));
        List<Object> ds = new ArrayList<>();
        for (Device x : devices) {
            ds.add(fields("logical", x.logical, "physical", x.physical, "port", x.port,
                    "type", x.type, "vendor", x.vendor, "power", x.power, "name", x.name));
        }
        List<Object> ms = new ArrayList<>();
        for (Message x : messages) ms.add(fields("t", x.t, "d", x.d, "f", x.f));
        return new Gson().toJson(fields("v", VERSION, "model", model, "lumen", lumen, "stock", stock,
                "unit", unit, "edid", e,
                "cec", fields("timed", timed, "devices", ds, "messages", ms),
                "note", note));
    }

    /** One line of the what-is-sent screen: a text key of {@link Texts} and its values. */
    public static final class Line {
        public final String key;
        public final Object[] args;

        Line(String key, Object... args) {
            this.key = key;
            this.args = args;
        }
    }

    /**
     * The screen before the press, from the same fields as {@link #json}: every value that goes, in full (the EDID
     * bytes 16 to a line, every CEC message), and what never goes. {@code zone}: the projector's time zone for the
     * message times.
     */
    public List<Line> lines(java.util.TimeZone zone) {
        List<Line> out = new ArrayList<>();
        out.add(new Line(Texts.MODEL, model.isEmpty() ? Texts.UNKNOWN : model));
        out.add(new Line(Texts.LUMEN, lumen.isEmpty() ? Texts.UNKNOWN : lumen));
        out.add(new Line(Texts.STOCK, stock.isEmpty() ? Texts.UNKNOWN : stock));
        out.add(new Line(Texts.UNIT, unit.isEmpty() ? Texts.UNKNOWN : unit));
        if (edid.isEmpty()) out.add(new Line(Texts.NO_EDID));
        for (Edid x : edid) {
            out.add(new Line(Texts.EDID, x.port, x.name, x.hex.length() / 2));
            for (int k = 0; k < x.hex.length(); k += 32) out.add(new Line(Texts.RAW, spaced(x.hex.substring(k, Math.min(x.hex.length(), k + 32)))));
        }
        if (skipped > 0) out.add(new Line(Texts.SKIPPED, skipped));
        if (!cec) {
            out.add(new Line(Texts.NO_CEC));
        } else {
            out.add(new Line(Texts.DEVICES, devices.size()));
            for (Device x : devices) {
                out.add(new Line(Texts.RAW, String.format(Locale.ROOT, "%X  %d.%d.%d.%d  HDMI %d  type %d  vendor %06X  power %d  %s",
                        x.logical, x.physical >> 12 & 0xF, x.physical >> 8 & 0xF, x.physical >> 4 & 0xF, x.physical & 0xF,
                        x.port, x.type, x.vendor & 0xFFFFFF, x.power, x.name)));
            }
            out.add(new Line(timed ? Texts.CEC : Texts.CEC_UNTIMED, messages.size()));
            DateTimeFormatter f = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT).withZone(zone.toZoneId());
            for (Message x : messages) {
                out.add(new Line(Texts.RAW, (x.t > 0 ? f.format(Instant.ofEpochMilli(x.t)) + "  " : "") + x.d + "  " + x.f));
            }
        }
        if (!note.isEmpty()) out.add(new Line(Texts.NOTE, note));
        out.add(new Line(Texts.NEVER));
        return out;
    }

    // ---- what is taken

    /** A whole EDID: whole 128-byte blocks, 128 to 512 bytes, the EDID header first. */
    static boolean whole(String hex) {
        if (!hex.matches("([0-9a-f]{2})+")) return false;
        int n = hex.length() / 2;
        return n >= EDID_MIN && n <= EDID_MAX && n % EDID_BLOCK == 0 && hex.startsWith(HEADER);
    }

    /** A history entry's text: a CEC frame (1 to 16 bytes "80:9D:10:00") or a 5 V change ("port=1 connected=true"). */
    static boolean frame(String dir, String f) {
        return "H".equals(dir) ? f.matches("port=[0-9]{1,2} connected=(true|false)")
                : f.matches("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){0,15}");
    }

    private static List<Device> devices(Map<String, Object> d) {
        List<Device> out = new ArrayList<>();
        String[] n = strings(d, CoreProtocol.KEY_NAMES);
        int[] logical = ints(d, CoreProtocol.KEY_LOGICAL);
        if (n == null || logical == null) return out;
        int[] physical = ints(d, CoreProtocol.KEY_PHYSICALS), ports = ints(d, CoreProtocol.KEY_PORTS),
                types = ints(d, CoreProtocol.KEY_TYPES), vendors = ints(d, CoreProtocol.KEY_VENDORS),
                powers = ints(d, CoreProtocol.KEY_POWERS);
        for (int k = 0; k < logical.length && k < n.length && out.size() < MAX_DEVICES; k++) {
            if (logical[k] < 0 || logical[k] > 15) continue;                     // a CEC logical address is 0 to 15
            out.add(new Device(logical[k], range(at(physical, k), 0xFFFF), range(at(ports, k), 15), range(at(types, k), 255),
                    range(at(vendors, k), 0xFFFFFF), range(at(powers, k), 255), printable(n[k], MAX_TEXT)));
        }
        return out;
    }

    /** {@code v} when it is 0 to {@code max} (the range the server takes), else -1 (not known). */
    private static int range(int v, int max) {
        return v >= 0 && v <= max ? v : -1;
    }

    private static int[] ints(Map<String, Object> m, String key) { return m.get(key) instanceof int[] v ? v : null; }

    private static String[] strings(Map<String, Object> m, String key) { return m.get(key) instanceof String[] v ? v : null; }

    private static int at(int[] a, int k) {
        return a != null && k < a.length ? a[k] : -1;
    }

    /** A Core value as text when it matches {@code rx} (lower-cased first when asked), else "". */
    private static String text(Object v, String rx, boolean lower) {
        if (!(v instanceof String)) return "";
        String s = ((String) v).trim();
        if (lower) s = s.toLowerCase(Locale.ROOT);
        return s.matches(rx) ? s : "";
    }

    /** A device's name as the bus gave it: printable characters only, capped. */
    static String printable(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < s.length() && b.length() < max; k++) {
            char c = s.charAt(k);
            if (c >= 0x20 && c != 0x7F) b.append(c);
        }
        return b.toString().trim();
    }

    private static boolean ok(Map<String, Object> m) {
        return m != null && Boolean.TRUE.equals(m.get(CoreProtocol.KEY_OK)) && !Boolean.TRUE.equals(m.get(CoreProtocol.KEY_REFUSED));
    }

    private static String spaced(String hex) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < hex.length(); k += 2) {
            if (k > 0) b.append(k == 16 ? "  " : " ");
            b.append(hex, k, k + 2);
        }
        return b.toString();
    }
}
