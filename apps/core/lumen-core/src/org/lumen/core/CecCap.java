// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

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
    public record Device(int logical, int physical, int port, int type, int vendor, int power, String name) {
        public Device {
            name = name == null ? "" : name;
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
    private long sendAt;
    private boolean sent;

    public CecCap(Unit unit, LongSupplier clock) {
        this.unit = unit;
        this.clock = clock;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        return switch (verb) {
            case CoreProtocol.CEC_INFO -> info();
            case CoreProtocol.CEC_DEVICES -> devices();
            case CoreProtocol.CEC_HISTORY -> history();
            case CoreProtocol.CEC_SEND -> {
                try {
                    yield Map.of(CoreProtocol.KEY_VALUE, send(args == null ? null : args.get(CoreProtocol.KEY_FRAME)));
                } catch (Refused e) {
                    yield CoreCalls.refused(e.getMessage());
                }
            }
            default -> null;
        };
    }

    @Override public String[] verbs() {
        return new String[] {CoreProtocol.CEC_INFO, CoreProtocol.CEC_DEVICES, CoreProtocol.CEC_HISTORY, CoreProtocol.CEC_SEND};
    }

    @Override public Map<String, String> limits() {
        return Map.of("history_ms", Long.toString(HISTORY_MS), "send_ms", Long.toString(SEND_MS), "sends", SENDS);
    }

    private Map<String, Object> info() {
        return Map.of(CoreProtocol.KEY_ON, unit.enabled(), CoreProtocol.KEY_PHYSICAL, unit.physicalAddress(), CoreProtocol.KEY_OPTIONS, SENDS.split(","));
    }

    private Map<String, Object> devices() {
        List<Device> bus = bus();
        Function<ToIntFunction<Device>, int[]> each = value -> bus.stream().mapToInt(value).toArray();
        return Map.of(CoreProtocol.KEY_LOGICAL, each.apply(Device::logical), CoreProtocol.KEY_PHYSICALS, each.apply(Device::physical),
                CoreProtocol.KEY_PORTS, each.apply(Device::port), CoreProtocol.KEY_TYPES, each.apply(Device::type),
                CoreProtocol.KEY_VENDORS, each.apply(Device::vendor), CoreProtocol.KEY_POWERS, each.apply(Device::power),
                CoreProtocol.KEY_NAMES, bus.stream().map(Device::name).toArray(String[]::new));
    }

    private List<Device> bus() {
        List<Device> bus = unit.devices();
        return bus == null ? List.of() : bus;
    }

    private Map<String, Object> history() throws Exception {
        Map<String, Object> recent = recentHistory();
        if (recent != null) return recent;
        synchronized (historyIo) {
            recent = recentHistory();                     // another caller read it while this one waited
            if (recent != null) return recent;
            List<String[]> h = unit.history();
            if (h == null) return CoreCalls.refused(CoreProtocol.CEC_NO_HISTORY);
            List<String> dirs = new ArrayList<>(), frames = new ArrayList<>(), times = new ArrayList<>();
            for (String[] e : h) {
                if (e == null || e.length < 2 || e[0] == null || e[1] == null) continue;
                dirs.add(e[0]);
                frames.add(e[1]);
                times.add(e.length > 2 && e[2] != null && e[2].matches("[0-9]{1,15}") ? e[2] : "");
            }
            Map<String, Object> r = Map.of(CoreProtocol.KEY_DIRS, dirs.toArray(new String[0]), CoreProtocol.KEY_FRAMES, frames.toArray(new String[0]),
                    CoreProtocol.KEY_TIMES, times.toArray(new String[0]));
            synchronized (this) {
                lastHistory = r;
                historyAt = clock.getAsLong();
            }
            return r;
        }
    }

    /** The last read with {@code limited} when it is younger than {@link #HISTORY_MS}, else null. */
    private synchronized Map<String, Object> recentHistory() {
        if (lastHistory == null || clock.getAsLong() - historyAt >= HISTORY_MS) return null;
        Map<String, Object> r = new HashMap<>(lastHistory);
        r.put(CoreProtocol.KEY_LIMITED, true);
        return r;
    }

    /** The message is not sent, and why (a CEC_ reason of the protocol). */
    private static final class Refused extends Exception {
        private static final long serialVersionUID = 1L;

        Refused(String why) { super(why); }
    }

    /** What a message asks of the framework: its name in the answer, and the call. */
    private record Send(String what, Callable<Boolean> order) { }

    /** Sends the message and says as what. */
    private String send(Object ask) throws Exception {
        int[] frame = frame(ask);
        if (frame == null) throw new Refused(CoreProtocol.CEC_BAD_FRAME);
        if (!unit.enabled()) throw new Refused(CoreProtocol.CEC_OFF);
        if (frame.length < 2) throw new Refused(CoreProtocol.CEC_UNSUPPORTED);      // a poll: the framework polls itself
        int to = frame[0] & 0xF;
        if (to == BROADCAST) throw new Refused(CoreProtocol.CEC_BROADCAST);
        if (frame[1] == OP_UCR) return "released";                                  // the press was a press and a release
        Send send = plan(frame, to);
        synchronized (this) {
            long now = clock.getAsLong();
            if (sent && now - sendAt < SEND_MS) throw new Refused(CoreProtocol.CEC_LIMITED);
            sent = true;
            sendAt = now;
        }
        synchronized (sendIo) {
            if (!send.order().call()) throw new Refused(CoreProtocol.CEC_FAILED);
        }
        return send.what();
    }

    private Send plan(int[] frame, int to) throws Refused {
        return switch (frame[1]) {
            case OP_VENDOR -> {
                whole(frame, 3);
                yield new Send("vendor_command", () -> unit.vendorCommand(to, bytes(frame, 2)));
            }
            case OP_STANDBY -> standby(to);
            case OP_UCP -> {
                whole(frame, 3);
                yield frame[2] == UI_POWER_OFF ? standby(to) : key(frame[2], to);
            }
            case OP_SET_STREAM_PATH -> {
                whole(frame, 4);
                int logical = device(d -> d.physical() == (frame[2] << 8 | frame[3])).logical();
                yield new Send("select", () -> unit.select(logical));
            }
            default -> throw new Refused(CoreProtocol.CEC_UNSUPPORTED);
        };
    }

    private Send standby(int to) throws Refused {
        device(d -> d.logical() == to);
        return new Send("standby", () -> unit.standby(to));
    }

    private Send key(int ui, int to) throws Refused {
        int key = androidKey(ui);
        // a TV's framework turns a device on only by selecting it (Set Stream Path, Power when it sleeps)
        if (ui == UI_POWER || ui == UI_POWER_ON || key == -1) throw new Refused(CoreProtocol.CEC_UNSUPPORTED);
        if (unit.activeSource() != to) throw new Refused(CoreProtocol.CEC_NOT_ACTIVE);
        return new Send("key", () -> unit.key(key));
    }

    /** A message of this kind has {@code length} bytes or more. */
    private static void whole(int[] frame, int length) throws Refused {
        if (frame.length < length) throw new Refused(CoreProtocol.CEC_BAD_FRAME);
    }

    /** The first device on the bus that is meant. */
    private Device device(Predicate<Device> meant) throws Refused {
        return bus().stream().filter(meant).findFirst().orElseThrow(() -> new Refused(CoreProtocol.CEC_NO_DEVICE));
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
        if (!(v instanceof int[] f) || f.length < 1 || f.length > MAX_FRAME) return null;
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
        return Arrays.stream(bytes).mapToObj(v -> String.format(Locale.ROOT, "%02X", v & 0xFF)).collect(Collectors.joining(":"));
    }
}
