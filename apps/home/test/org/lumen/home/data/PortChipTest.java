// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import org.lumen.hdmiports.HdmiPort;

import java.util.function.IntFunction;

/**
 * Home's input chips from the one port state, as the HDMI app reports it (lumen-hdmiports HdmiPort), down to the
 * chip's two lines. a tester's X50 Ultra beta24 on 2026-11-30: an eARC LG soundbar on HDMI 1, the Box R 4K Plus asleep on
 * HDMI 2, a CEC adapter that only listens on HDMI 3. Home said "Not connected" on HDMI 1 and HDMI 3 while the HDMI page
 * said "Connected": the chip's line worded a port state with the framework's input state words. Only an empty port
 * says "Not connected", and every line is the one wording of HdmiPort (here its text keys).
 */
final class PortChipTest {
    private PortChipTest() {}

    /** The one wording of a state, as its shared text key (HdmiPorts.words resolves the same key). */
    private static final IntFunction<String> WORDS = HdmiPort::wordKey;
    private static final String CONNECTED = "lumen_connected", ASLEEP = "lumen_asleep", NO_SIGNAL = "lumen_no_signal",
            NOT_CONNECTED = "lumen_not_connected";

    static void run() {
        // X50 beta24 at 19:31: the provider as it was (no soundbar name yet) and as it is now (PortRule names HDMI 1)
        chip(port(1, "HDMI 1 (ARC)", null, HdmiPort.ON), null, "HDMI 1 (ARC)", CONNECTED, false,
                "X50 HDMI 1, eARC soundbar, no name");
        chip(port(1, "HDMI 1 (ARC)", "LG WOWCAST", HdmiPort.ON), null, "HDMI 1 (ARC)", "LG WOWCAST", false,
                "X50 HDMI 1, the soundbar's CEC name");
        chip(port(2, "HDMI 2", "Box R 4K Plus", HdmiPort.ASLEEP), null, "HDMI 2", "Box R 4K Plus", false,
                "X50 HDMI 2, box asleep");
        chip(port(3, "HDMI 3", null, HdmiPort.ON), null, "HDMI 3", CONNECTED, false, "X50 HDMI 3, +5V without CEC");
        // the other states
        chip(port(3, "HDMI 3", null, HdmiPort.NO_SIGNAL), null, "HDMI 3", NO_SIGNAL, false, "+5V without a picture");
        chip(port(2, "HDMI 2", null, HdmiPort.ASLEEP), null, "HDMI 2", ASLEEP, false, "a device asleep without a name");
        chip(port(3, "HDMI 3", null, HdmiPort.DISCONNECTED), null, "HDMI 3", NOT_CONNECTED, true, "an empty port");
        chip(port(1, "HDMI 1 (ARC)", "LG WOWCAST", HdmiPort.DISCONNECTED), null, "HDMI 1 (ARC)", NOT_CONNECTED, true,
                "an empty port never shows a stale name");
        chip(port(1, "HDMI 1", null, HdmiPort.UNKNOWN), null, "HDMI 1", NOT_CONNECTED, true,
                "a port the HDMI app does not know yet");
        chip(port(1, null, null, HdmiPort.ON), null, "HDMI 1", CONNECTED, false, "a port without a label: HDMI n");
        // the user's own name for the input wins over the device's
        chip(port(2, "HDMI 2", "Box R 4K Plus", HdmiPort.ON), "Living room", "HDMI 2", "Living room", false,
                "the user's name of the input");
        chip(port(2, "HDMI 2", null, HdmiPort.DISCONNECTED), "Living room", "HDMI 2", NOT_CONNECTED, true,
                "the user's name of an empty input");
        // another TV input's input: its framework state as a port state, the same words
        T.ok(PortChip.ofTif(0) == HdmiPort.ON && !PortChip.off(PortChip.ofTif(0)),
                "another TV input's connected input");
        T.ok(PortChip.ofTif(1) == HdmiPort.ASLEEP, "another TV input's input in standby");
        T.ok(PortChip.ofTif(2) == HdmiPort.DISCONNECTED && PortChip.off(PortChip.ofTif(2)),
                "another TV input's input without a device");
        Card other = new Card(Card.INPUT, "com.x/.Tv", "");
        other.desc = "Tuner";
        other.state = PortChip.ofTif(0);
        PortChip.lines(other, WORDS);
        T.ok("Tuner".equals(other.title) && CONNECTED.equals(other.meta), "another TV input's chip says Connected");
        // the one connected of every app
        for (int s = HdmiPort.UNKNOWN; s <= HdmiPort.DISCONNECTED; s++) {
            T.ok(PortChip.off(s) == !HdmiPort.connected(s), "chip off is HdmiPort.connected for " + HdmiPort.name(s));
        }
        T.ok(HdmiPort.state("on") == HdmiPort.ON && HdmiPort.state("disconnected") == HdmiPort.DISCONNECTED
                && HdmiPort.state("no_signal") == HdmiPort.NO_SIGNAL && HdmiPort.state("asleep") == HdmiPort.ASLEEP
                && HdmiPort.state("x") == HdmiPort.UNKNOWN, "the provider's state names");
        T.ok(CONNECTED.equals(HdmiPort.wordKey(HdmiPort.ON)) && ASLEEP.equals(HdmiPort.wordKey(HdmiPort.ASLEEP))
                && NO_SIGNAL.equals(HdmiPort.wordKey(HdmiPort.NO_SIGNAL))
                && NOT_CONNECTED.equals(HdmiPort.wordKey(HdmiPort.DISCONNECTED))
                && NOT_CONNECTED.equals(HdmiPort.wordKey(HdmiPort.UNKNOWN))
                && NOT_CONNECTED.equals(HdmiPort.wordKey(99)), "one wording: the shared texts of the states");
        HdmiPort laptop = new HdmiPort(3, "org.lumen.tvinput/.HdmiInputService/HW3", null, "HDMI 3", null, "other",
                HdmiPort.ON, 0, 0);
        T.ok(laptop.plugged() && laptop.connected(), "a laptop with +5V is plugged and connected");
        HdmiPort pulled = new HdmiPort(1, "x/HW1", null, "HDMI 1 (ARC)", null, "other", HdmiPort.DISCONNECTED, 1, 0);
        T.ok(!pulled.plugged() && !pulled.connected(),
                "X50: cable out is TIF CONNECTED_STANDBY, not plugged (stock: state 1 = signal out)");
        HdmiPort bar = new HdmiPort(1, "x/HW1", null, "HDMI 1 (ARC)", "LG WOWCAST", "other", HdmiPort.ON, 1, 0);
        T.ok(bar.connected() && !bar.plugged(),
                "a soundbar without +5V: connected, the Source key does not step there");
        HdmiPort box = new HdmiPort(2, "x/HW2", "x/HDMI200004", "HDMI 2", "Box R 4K Plus", "player", HdmiPort.ON, 0, 0);
        T.ok("x/HDMI200004".equals(box.target()), "a CEC device opens through its own input");
    }

    private static HdmiPort port(int n, String label, String title, int state) {
        return new HdmiPort(n, "org.lumen.tvinput/.HdmiInputService/HW" + n, null, label, title, "other", state,
                state == HdmiPort.DISCONNECTED ? 1 : 0, 0);
    }

    /** The chip of {@code p} as Home builds it (InputSource.portCard, then PortChip.lines): its two lines and grey. */
    private static void chip(HdmiPort p, String custom, String title, String line, boolean off, String what) {
        Card k = new Card(Card.INPUT, p.inputId, "");
        InputSource.portCard(k, p, custom, "HDMI " + p.port);
        PortChip.lines(k, WORDS);
        boolean grey = PortChip.off(k.state);
        T.ok(title.equals(k.title) && line.equals(k.meta) && grey == off,
                what + ": \"" + k.title + " | " + k.meta + "\"" + (grey ? " off" : ""));
    }
}
