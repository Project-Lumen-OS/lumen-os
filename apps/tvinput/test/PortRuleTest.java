// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * The one HDMI port state and name (PortRule) on the ports of a tester's units as they were read (2026-11-30, X50 Ultra
 * beta24: an LG soundbar on eARC HDMI 1 named "LG WOWCAST", the Box R 4K Plus asleep on HDMI 2, a CEC adapter that only
 * listens on HDMI 3; Z9X HB beta34: "LG SOUND BAR" on ARC HDMI 1), plus the cases around them: connected is +5V, or a
 * CEC device on the port (a soundbar counts), or a picture.
 */
public final class PortRuleTest {
    private static int checks, fails;

    private static void ok(String what, boolean v) {
        checks++;
        if (!v) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    private static final int TIF_CONNECTED = 0, TIF_STANDBY = 1, TIF_DISCONNECTED = 2;
    private static final int ON = PortRule.POWER_ON, STANDBY = PortRule.POWER_STANDBY,
            TO_ON = PortRule.POWER_TRANSIENT_TO_ON, TO_STANDBY = PortRule.POWER_TRANSIENT_TO_STANDBY,
            UNKNOWN = PortRule.POWER_UNKNOWN;

    /** classify for a port without a source, with or without an audio system (null: none). */
    private static int bar(int tif, Integer audioPower) {
        int power = audioPower == null ? UNKNOWN : audioPower;
        return PortRule.classify(true, tif, false, UNKNOWN, audioPower != null, power, false, false);
    }

    private static int src(int tif, int power) {
        return PortRule.classify(true, tif, true, power, false, UNKNOWN, false, false);
    }

    private static String n(int state) {
        return PortRule.name(state);
    }

    public static void main(String[] a) {
        // X50 Ultra beta24, boot of 17:03 (lumen_logs b000008, dumpsys hdmi_control / tv_input at 19:30)
        ok("X50 HDMI 1: eARC soundbar on, +5V -> on (" + n(bar(TIF_CONNECTED, ON)) + ")",
                bar(TIF_CONNECTED, ON) == PortRule.ON);
        ok("X50 HDMI 1: named after the soundbar",
                "LG WOWCAST".equals(PortRule.title(null, false, null, "LG WOWCAST")));
        ok("X50 HDMI 2: CEC box in standby -> asleep", src(TIF_CONNECTED, STANDBY) == PortRule.ASLEEP);
        ok("X50 HDMI 2: named after the box",
                "Box R 4K Plus".equals(PortRule.title(null, true, "Box R 4K Plus", null)));
        ok("X50 HDMI 3: +5V, nothing on CEC (adapter that only listens) -> on",
                bar(TIF_CONNECTED, null) == PortRule.ON);
        ok("X50 HDMI 3: no name", PortRule.title(null, false, null, null) == null);
        // Z9X HB beta34 (dumpsys at 19:37)
        ok("HB HDMI 1: ARC soundbar on, +5V -> on", bar(TIF_CONNECTED, ON) == PortRule.ON);
        ok("HB HDMI 1: named after the soundbar",
                "LG SOUND BAR".equals(PortRule.title(null, false, null, "LG SOUND BAR")));

        // an active CEC device on the port counts without +5V: a soundbar whose HDMI out sends none
        ok("soundbar on, no +5V -> on (" + n(bar(TIF_STANDBY, ON)) + ")", bar(TIF_STANDBY, ON) == PortRule.ON);
        ok("soundbar on, input disconnected -> on", bar(TIF_DISCONNECTED, ON) == PortRule.ON);
        ok("soundbar waking, no +5V -> on", bar(TIF_STANDBY, TO_ON) == PortRule.ON);
        ok("soundbar power not known yet, no +5V -> on", bar(TIF_STANDBY, UNKNOWN) == PortRule.ON);
        ok("soundbar in standby, no +5V -> asleep", bar(TIF_STANDBY, STANDBY) == PortRule.ASLEEP);
        ok("soundbar going to standby, no +5V -> asleep", bar(TIF_STANDBY, TO_STANDBY) == PortRule.ASLEEP);
        ok("soundbar in standby, +5V -> on (+5V as stock)", bar(TIF_CONNECTED, STANDBY) == PortRule.ON);
        // a stable signal counts on its own (LibreELEC laptop on X50 HDMI 3: a picture while Home said not connected)
        ok("picture, no +5V, no CEC -> on",
                PortRule.classify(true, TIF_STANDBY, false, UNKNOWN, false, UNKNOWN, true, false) == PortRule.ON);
        ok("picture over a sleeping CEC box -> on",
                PortRule.classify(true, TIF_STANDBY, true, STANDBY, false, UNKNOWN, true, false) == PortRule.ON);
        // nothing on the port
        ok("no +5V, no CEC device -> disconnected", bar(TIF_STANDBY, null) == PortRule.DISCONNECTED);
        ok("input disconnected, no CEC device -> disconnected", bar(TIF_DISCONNECTED, null) == PortRule.DISCONNECTED);
        ok("a port without an input yet -> unknown",
                PortRule.classify(false, TIF_CONNECTED, true, ON, true, ON, true, false) == PortRule.UNKNOWN);
        // the source rules stay as they were (a source going to sleep drops +5V before its CEC power says so)
        ok("source on, +5V -> on", src(TIF_CONNECTED, ON) == PortRule.ON);
        ok("source on, +5V, session without video -> no signal",
                PortRule.classify(true, TIF_CONNECTED, true, ON, false, UNKNOWN, false, true) == PortRule.NO_SIGNAL);
        ok("source on, no +5V -> asleep", src(TIF_STANDBY, ON) == PortRule.ASLEEP);
        ok("source waking, no +5V -> no signal", src(TIF_STANDBY, TO_ON) == PortRule.NO_SIGNAL);
        ok("source going to standby -> asleep", src(TIF_CONNECTED, TO_STANDBY) == PortRule.ASLEEP);
        ok("+5V, no CEC device, session without video -> no signal", PortRule.NO_SIGNAL
                == PortRule.classify(true, TIF_CONNECTED, false, UNKNOWN, false, UNKNOWN, false, true));
        // a source behind an AVR: the source decides, the AVR does not wake a sleeping source
        ok("source asleep behind an AVR that is on -> asleep",
                PortRule.classify(true, TIF_STANDBY, true, STANDBY, true, ON, false, false) == PortRule.ASLEEP);
        ok("source behind an AVR: the source's name",
                "PlayStation".equals(PortRule.title(null, true, "PlayStation", "AVR")));
        ok("source without a name behind an AVR: no name (never the AVR's)",
                PortRule.title(null, true, null, "AVR") == null);
        ok("the user's own label wins",
                "Living room".equals(PortRule.title("Living room", false, null, "LG WOWCAST")));
        ok("an empty label is no label", "LG WOWCAST".equals(PortRule.title("", false, null, "LG WOWCAST")));
        ok("a blank audio name is no name", PortRule.title(null, false, null, "  ") == null);
        // the one connected: every state but disconnected and unknown, the provider's names
        ok("connected states", PortRule.connected(PortRule.ON) && PortRule.connected(PortRule.ASLEEP)
                && PortRule.connected(PortRule.NO_SIGNAL) && !PortRule.connected(PortRule.DISCONNECTED)
                && !PortRule.connected(PortRule.UNKNOWN));
        ok("provider names", "on".equals(n(PortRule.ON)) && "asleep".equals(n(PortRule.ASLEEP))
                && "no_signal".equals(n(PortRule.NO_SIGNAL)) && "disconnected".equals(n(PortRule.DISCONNECTED))
                && "unknown".equals(n(PortRule.UNKNOWN)));
        System.out.println("PortRuleTest: " + (checks - fails) + "/" + checks + " ok");
        if (fails > 0) System.exit(1);
    }
}
