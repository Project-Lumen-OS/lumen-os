// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "cec" (Core API 8): the projector's HDMI-CEC bus as the Android framework sees it, for the
 * CEC tools module (cec-tools of lumen-modules). The projector is the TV of the bus; Android's HdmiControlService owns the
 * vendor CEC HAL and nothing else may be a second client of it, so Core only asks the framework:
 * <ul>
 *   <li>{@code info}: HDMI-CEC on, the projector's own physical address, the opcodes {@code send} takes;</li>
 *   <li>{@code devices}: the framework's list of the bus (addresses, type, vendor, power, name);</li>
 *   <li>{@code history}: the framework's own message history (what it received and sent, dumpsys hdmi_control, the one
 *       place a received message is visible on Android 14), read only when a module asks and at most once per
 *       {@link #HISTORY_MS}: a second ask within it gets the last read with {@code limited};</li>
 *   <li>{@code send}: only what the framework itself sends ({@link #SENDS}): a vendor command (0x89), standby to a
 *       device (0x36, or User Control Pressed Power Off 0x6C), selecting a device (Set Stream Path 0x86: the framework
 *       wakes it first when it sleeps) and a remote key to the active source (User Control Pressed, the keys of
 *       {@link #androidKey}); a release (0x45) needs nothing (the key was sent as a press and a release). A TV's
 *       framework has no power on of a device besides selecting it, so Power / Power On are refused like anything
 *       else it cannot send ({@code unsupported}), as are broadcasts, unknown devices and sends faster than
 *       {@link #SEND_MS}.</li>
 * </ul>
 * Nothing is held, so the kill switch has nothing to give back. The framework calls and the dump run under locks of
 * their own, never under this capability's monitor (a user report: no caller waits for another's slow call).
 */
public final class CecCap implements CoreCalls.Capability {
    /** The framework's history is a dump of system_server: at most one read a second, whoever asks. */
    public static final long HISTORY_MS = 1_000L;
    /** At most five messages a second (the bus carries about 30 short messages a second; leave it to the devices). */
    public static final long SEND_MS = 200L;
    /** A CEC message is at most 16 bytes (header, opcode, 14 operands). */
    static final int MAX_FRAME = 16;
    static final int BROADCAST = 0xF;
    static final int OP_STANDBY = 0x36, OP_UCP = 0x44, OP_UCR = 0x45, OP_SET_STREAM_PATH = 0x86, OP_VENDOR = 0x89;
    /** User Control Pressed operands that switch a device's power instead of pressing a key. */
    static final int UI_POWER = 0x40, UI_POWER_OFF = 0x6C, UI_POWER_ON = 0x6D;
    /** The opcodes {@code send} takes, as info and the limits name them. */
    public static final String SENDS = "36,44,45,86,89";

    /** One device of the framework's list (-1: the framework does not know the value). */
    public static final class Device {
        public final int logical, physical, port, type, vendor, power;
        public final String name;

        public Device(int logical, int physical, int port, int type, int vendor, int power, String name) {
            this.logical = logical;
            this.physical = physical;
            this.port = port;
            this.type = type;
            this.vendor = vendor;
            this.power = power;
            this.name = name == null ? "" : name;
        }
    }

    /** The framework side (Android: HdmiControlManager and its TV client). Every call may block for a moment. */
    public interface Unit {
        /** HDMI-CEC is on. */
        boolean enabled();

        /** The projector's own physical address, -1 unknown. */
        int physicalAddress();

        /** The logical address of the active source, -1 none or unknown. */
        int activeSource();

        /** The framework's list of the bus. */
        List<Device> devices();

        /** The framework's message history, oldest first, each {direction R | S | H, text} or {direction, text, when in
         *  epoch milliseconds as text}; null when unreadable. */
        List<String[]> history() throws Exception;

        /** One vendor command (0x89) with {@code params} to {@code logical}; false when the framework refused. */
        boolean vendorCommand(int logical, byte[] params) throws Exception;

        /** Standby to the device {@code logical} (the framework's power off of a remote device: one Standby). */
        boolean standby(int logical) throws Exception;

        /** Selects the device {@code logical} (the projector switches to it: Set Stream Path on the bus, and the
         *  framework wakes a device in standby with a Power key first). */
        boolean select(int logical) throws Exception;

        /** A press and release of the Android key {@code keyCode}, which the framework sends to the active source. */
        boolean key(int keyCode) throws Exception;
    }

    private final Unit unit;
    private final LongSupplier clock;
    /** The dump's own lock and the send's: one reader and one sender at a time, never under this monitor. */
    private final Object historyIo = new Object(), sendIo = new Object();
    private Map<String, Object> lastHistory;
    private long historyAt;
    private boolean read;
    private long sendAt;
    private boolean sent;

    public CecCap(Unit unit, LongSupplier clock) {
        this.unit = unit;
        this.clock = clock;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        switch (verb) {
            case CoreProtocol.CEC_INFO: return info();
            case CoreProtocol.CEC_DEVICES: return devices();
            case CoreProtocol.CEC_HISTORY: return history();
            case CoreProtocol.CEC_SEND: return send(args == null ? null : args.get(CoreProtocol.KEY_FRAME));
            default: return null;
        }
    }

    @Override public String[] verbs() {
        return new String[] {CoreProtocol.CEC_INFO, CoreProtocol.CEC_DEVICES, CoreProtocol.CEC_HISTORY, CoreProtocol.CEC_SEND};
    }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("history_ms", Long.toString(HISTORY_MS));
        m.put("send_ms", Long.toString(SEND_MS));
        m.put("sends", SENDS);
        return m;
    }

    private Map<String, Object> info() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_ON, unit.enabled());
        r.put(CoreProtocol.KEY_PHYSICAL, unit.physicalAddress());
        r.put(CoreProtocol.KEY_OPTIONS, SENDS.split(","));
        return r;
    }

    private Map<String, Object> devices() {
        List<Device> ds = unit.devices();
        if (ds == null) ds = Collections.emptyList();
        int n = ds.size();
        int[] logical = new int[n], physical = new int[n], ports = new int[n], types = new int[n], vendors = new int[n],
                powers = new int[n];
        String[] names = new String[n];
        for (int k = 0; k < n; k++) {
            Device d = ds.get(k);
            logical[k] = d.logical;
            physical[k] = d.physical;
            ports[k] = d.port;
            types[k] = d.type;
            vendors[k] = d.vendor;
            powers[k] = d.power;
            names[k] = d.name;
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_LOGICAL, logical);
        r.put(CoreProtocol.KEY_PHYSICALS, physical);
        r.put(CoreProtocol.KEY_PORTS, ports);
        r.put(CoreProtocol.KEY_TYPES, types);
        r.put(CoreProtocol.KEY_VENDORS, vendors);
        r.put(CoreProtocol.KEY_POWERS, powers);
        r.put(CoreProtocol.KEY_NAMES, names);
        return r;
    }

    private Map<String, Object> history() throws Exception {
        Map<String, Object> recent = recentHistory();
        if (recent != null) return recent;
        synchronized (historyIo) {
            recent = recentHistory();                     // another caller read it while this one waited
            if (recent != null) return recent;
            List<String[]> h = unit.history();
            if (h == null) return refused(CoreProtocol.CEC_NO_HISTORY);
            List<String> dirs = new ArrayList<>(), frames = new ArrayList<>(), times = new ArrayList<>();
            for (String[] e : h) {
                if (e == null || e.length < 2 || e[0] == null || e[1] == null) continue;
                dirs.add(e[0]);
                frames.add(e[1]);
                times.add(e.length > 2 && e[2] != null && e[2].matches("[0-9]{1,15}") ? e[2] : "");
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put(CoreProtocol.KEY_DIRS, dirs.toArray(new String[0]));
            r.put(CoreProtocol.KEY_FRAMES, frames.toArray(new String[0]));
            r.put(CoreProtocol.KEY_TIMES, times.toArray(new String[0]));
            synchronized (this) {
                lastHistory = r;
                historyAt = clock.getAsLong();
                read = true;
            }
            return new LinkedHashMap<>(r);
        }
    }

    /** The last read with {@code limited} when it is younger than {@link #HISTORY_MS}, else null. */
    private synchronized Map<String, Object> recentHistory() {
        if (!read || clock.getAsLong() - historyAt >= HISTORY_MS) return null;
        Map<String, Object> r = new LinkedHashMap<>(lastHistory);
        r.put(CoreProtocol.KEY_LIMITED, true);
        return r;
    }

    private Map<String, Object> send(Object frame) throws Exception {
        int[] f = frame(frame);
        if (f == null) return refused(CoreProtocol.CEC_BAD_FRAME);
        if (!unit.enabled()) return refused(CoreProtocol.CEC_OFF);
        if (f.length < 2) return refused(CoreProtocol.CEC_UNSUPPORTED);          // a poll: the framework polls itself
        int to = f[0] & 0xF, op = f[1];
        if (to == BROADCAST) return refused(CoreProtocol.CEC_BROADCAST);
        if (op == OP_UCR) return done("released");                              // the press was a press and a release
        Send s = plan(f, to, op);
        if (s.reason != null) return refused(s.reason);
        synchronized (this) {
            long now = clock.getAsLong();
            if (sent && now - sendAt < SEND_MS) return refused(CoreProtocol.CEC_LIMITED);
            sent = true;
            sendAt = now;
        }
        boolean ok;
        synchronized (sendIo) {
            switch (s.what) {
                case "vendor_command": ok = unit.vendorCommand(to, bytes(f, 2)); break;
                case "standby": ok = unit.standby(to); break;
                case "select": ok = unit.select(s.logical); break;
                default: ok = unit.key(s.key);
            }
        }
        return ok ? done(s.what) : refused(CoreProtocol.CEC_FAILED);
    }

    /** What a valid frame asks of the framework, or why it cannot be sent. */
    private static final class Send {
        String what, reason;
        int logical = -1, key = -1;

        static Send no(String reason) {
            Send s = new Send();
            s.reason = reason;
            return s;
        }

        static Send of(String what) {
            Send s = new Send();
            s.what = what;
            return s;
        }
    }

    private Send plan(int[] f, int to, int op) {
        switch (op) {
            case OP_VENDOR:
                return f.length > 2 ? Send.of("vendor_command") : Send.no(CoreProtocol.CEC_BAD_FRAME);
            case OP_STANDBY:
                return known(to) ? Send.of("standby") : Send.no(CoreProtocol.CEC_NO_DEVICE);
            case OP_UCP: {
                if (f.length < 3) return Send.no(CoreProtocol.CEC_BAD_FRAME);
                int ui = f[2];
                if (ui == UI_POWER_OFF) return known(to) ? Send.of("standby") : Send.no(CoreProtocol.CEC_NO_DEVICE);
                // a TV's framework turns a device on only by selecting it (Set Stream Path, Power when it sleeps)
                if (ui == UI_POWER || ui == UI_POWER_ON) return Send.no(CoreProtocol.CEC_UNSUPPORTED);
                int k = androidKey(ui);
                if (k == -1) return Send.no(CoreProtocol.CEC_UNSUPPORTED);
                if (unit.activeSource() != to) return Send.no(CoreProtocol.CEC_NOT_ACTIVE);
                Send s = Send.of("key");
                s.key = k;
                return s;
            }
            case OP_SET_STREAM_PATH: {
                if (f.length < 4) return Send.no(CoreProtocol.CEC_BAD_FRAME);
                int pa = (f[2] << 8) | f[3];
                for (Device d : devices(unit)) {
                    if (d.physical == pa) {
                        Send s = Send.of("select");
                        s.logical = d.logical;
                        return s;
                    }
                }
                return Send.no(CoreProtocol.CEC_NO_DEVICE);
            }
            default:
                return Send.no(CoreProtocol.CEC_UNSUPPORTED);
        }
    }

    private boolean known(int logical) {
        for (Device d : devices(unit)) if (d.logical == logical) return true;
        return false;
    }

    private static List<Device> devices(Unit u) {
        List<Device> ds = u.devices();
        return ds == null ? Collections.emptyList() : ds;
    }

    /**
     * The Android key of a CEC UI command the framework sends back as that command (its HdmiCecKeycode table, the
     * navigation, number and media keys); -1 for the rest.
     */
    static int androidKey(int ui) {
        if (ui >= 0x20 && ui <= 0x29) return 7 + (ui - 0x20);                   // KEYCODE_0 .. KEYCODE_9
        switch (ui) {
            case 0x00: return 23;                                               // Select: KEYCODE_DPAD_CENTER
            case 0x01: return 19;                                               // Up
            case 0x02: return 20;                                               // Down
            case 0x03: return 21;                                               // Left
            case 0x04: return 22;                                               // Right
            case 0x09: return 82;                                               // Root Menu: KEYCODE_MENU
            case 0x0A: return 176;                                              // Setup Menu: KEYCODE_SETTINGS
            case 0x0D: return 4;                                                // Exit: KEYCODE_BACK
            case 0x30: return 166;                                              // Channel Up
            case 0x31: return 167;                                              // Channel Down
            case 0x44: return 126;                                              // Play: KEYCODE_MEDIA_PLAY
            case 0x45: return 86;                                               // Stop
            case 0x46: return 127;                                              // Pause
            case 0x48: return 89;                                               // Rewind
            case 0x49: return 90;                                               // Fast forward
            case 0x4B: return 87;                                               // Forward: KEYCODE_MEDIA_NEXT
            case 0x4C: return 88;                                               // Backward: KEYCODE_MEDIA_PREVIOUS
            default: return -1;
        }
    }

    /** The frame of the ask, null when it is none (1 to 16 bytes, each 0..255). */
    static int[] frame(Object v) {
        if (!(v instanceof int[])) return null;
        int[] f = (int[]) v;
        if (f.length < 1 || f.length > MAX_FRAME) return null;
        for (int b : f) if (b < 0 || b > 0xFF) return null;
        return f.clone();
    }

    private static byte[] bytes(int[] f, int from) {
        byte[] b = new byte[Math.max(0, f.length - from)];
        for (int k = 0; k < b.length; k++) b[k] = (byte) f[from + k];
        return b;
    }

    /** A history line's bytes as the dump writes them: "80:9D:10:00" (upper-case hex, colons). */
    public static String hex(int[] bytes) {
        StringBuilder b = new StringBuilder();
        for (int v : bytes) {
            if (b.length() > 0) b.append(':');
            b.append(String.format(Locale.ROOT, "%02X", v & 0xFF));
        }
        return b.toString();
    }

    private static Map<String, Object> done(String what) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_VALUE, what);
        return r;
    }

    private static Map<String, Object> refused(String why) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_REFUSED, true);
        r.put(CoreProtocol.KEY_REASON, why);
        return r;
    }
}
