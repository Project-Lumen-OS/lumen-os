// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * The one HDMI port state and name (PortRule) on the ports of a tester's units as they were read (2026-11-30, X50 Ultra
 * beta24: an LG soundbar on eARC HDMI 1 named "LG WOWCAST", the Box R 4K Plus asleep on HDMI 2, a CEC adapter that only
 * listens on HDMI 3; Z9X HB beta34: "LG SOUND BAR" on ARC HDMI 1), plus the cases around them: connected is +5V, or a
 * CEC device on the port (a soundbar counts), or a picture.
 */
public final class PortRuleTest {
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

    @Test
    void thePortsOfTheTesters() {
        // X50 Ultra beta24, boot of 17:03 (lumen_logs b000008, dumpsys hdmi_control / tv_input at 19:30)
        assertWithMessage("X50 HDMI 1: eARC soundbar on, +5V -> on (" + n(bar(TIF_CONNECTED, ON)) + ")")
                .that(bar(TIF_CONNECTED, ON)).isEqualTo(PortRule.ON);
        assertWithMessage("X50 HDMI 1: named after the soundbar").that("LG WOWCAST".equals(PortRule.title(null, false, null, "LG WOWCAST"))).isTrue();
        assertWithMessage("X50 HDMI 2: CEC box in standby -> asleep").that(src(TIF_CONNECTED, STANDBY)).isEqualTo(PortRule.ASLEEP);
        assertWithMessage("X50 HDMI 2: named after the box").that("Box R 4K Plus".equals(PortRule.title(null, true, "Box R 4K Plus", null))).isTrue();
        assertWithMessage("X50 HDMI 3: +5V, nothing on CEC (adapter that only listens) -> on").that(bar(TIF_CONNECTED, null)).isEqualTo(PortRule.ON);
        assertWithMessage("X50 HDMI 3: no name").that(PortRule.title(null, false, null, null)).isNull();
        // Z9X HB beta34 (dumpsys at 19:37)
        assertWithMessage("HB HDMI 1: ARC soundbar on, +5V -> on").that(bar(TIF_CONNECTED, ON)).isEqualTo(PortRule.ON);
        assertWithMessage("HB HDMI 1: named after the soundbar")
                .that("LG SOUND BAR".equals(PortRule.title(null, false, null, "LG SOUND BAR"))).isTrue();
    }

    @Test
    void aDeviceOnTheLineCounts() {
        // an active CEC device on the port counts without +5V: a soundbar whose HDMI out sends none
        assertWithMessage("soundbar on, no +5V -> on (" + n(bar(TIF_STANDBY, ON)) + ")").that(bar(TIF_STANDBY, ON)).isEqualTo(PortRule.ON);
        assertWithMessage("soundbar on, input disconnected -> on").that(bar(TIF_DISCONNECTED, ON)).isEqualTo(PortRule.ON);
        assertWithMessage("soundbar waking, no +5V -> on").that(bar(TIF_STANDBY, TO_ON)).isEqualTo(PortRule.ON);
        assertWithMessage("soundbar power not known yet, no +5V -> on").that(bar(TIF_STANDBY, UNKNOWN)).isEqualTo(PortRule.ON);
        assertWithMessage("soundbar in standby, no +5V -> asleep").that(bar(TIF_STANDBY, STANDBY)).isEqualTo(PortRule.ASLEEP);
        assertWithMessage("soundbar going to standby, no +5V -> asleep").that(bar(TIF_STANDBY, TO_STANDBY)).isEqualTo(PortRule.ASLEEP);
        assertWithMessage("soundbar in standby, +5V -> on (+5V as stock)").that(bar(TIF_CONNECTED, STANDBY)).isEqualTo(PortRule.ON);
        // a stable signal counts on its own (LibreELEC laptop on X50 HDMI 3: a picture while Home said not connected)
        assertWithMessage("picture, no +5V, no CEC -> on")
                .that(PortRule.classify(true, TIF_STANDBY, false, UNKNOWN, false, UNKNOWN, true, false)).isEqualTo(PortRule.ON);
        assertWithMessage("picture over a sleeping CEC box -> on")
                .that(PortRule.classify(true, TIF_STANDBY, true, STANDBY, false, UNKNOWN, true, false)).isEqualTo(PortRule.ON);
    }

    /** The vendor says that nothing comes from the source, and the stream stays open for it. */
    @Test
    void aStreamWithoutASignal() {
        assertWithMessage("+5V, no CEC -> no signal")
                .that(PortRule.classify(true, TIF_CONNECTED, false, UNKNOWN, false, UNKNOWN, true, true)).isEqualTo(PortRule.NO_SIGNAL);
        assertWithMessage("a source that is on -> no signal")
                .that(PortRule.classify(true, TIF_CONNECTED, true, ON, false, UNKNOWN, true, true)).isEqualTo(PortRule.NO_SIGNAL);
        assertWithMessage("a source in standby -> asleep, OK wakes it")
                .that(PortRule.classify(true, TIF_CONNECTED, true, STANDBY, false, UNKNOWN, true, true)).isEqualTo(PortRule.ASLEEP);
        assertWithMessage("a source that never gave +5V is not gone: nobody goes home while it changes its mode")
                .that(PortRule.classify(true, TIF_STANDBY, false, UNKNOWN, false, UNKNOWN, true, true)).isEqualTo(PortRule.NO_SIGNAL);
        assertWithMessage("a soundbar alone on the port -> no signal")
                .that(PortRule.classify(true, TIF_STANDBY, false, UNKNOWN, true, ON, true, true)).isEqualTo(PortRule.NO_SIGNAL);
    }

    @Test
    void nothingThere() {
        // nothing on the port
        assertWithMessage("no +5V, no CEC device -> disconnected").that(bar(TIF_STANDBY, null)).isEqualTo(PortRule.DISCONNECTED);
        assertWithMessage("input disconnected, no CEC device -> disconnected").that(bar(TIF_DISCONNECTED, null)).isEqualTo(PortRule.DISCONNECTED);
        assertWithMessage("a port without an input yet -> unknown")
                .that(PortRule.classify(false, TIF_CONNECTED, true, ON, true, ON, true, false)).isEqualTo(PortRule.UNKNOWN);
    }

    @Test
    void aSource() {
        // the source rules stay as they were (a source going to sleep drops +5V before its CEC power says so)
        assertWithMessage("source on, +5V -> on").that(src(TIF_CONNECTED, ON)).isEqualTo(PortRule.ON);
        assertWithMessage("source on, +5V, session without video -> no signal")
                .that(PortRule.classify(true, TIF_CONNECTED, true, ON, false, UNKNOWN, false, true)).isEqualTo(PortRule.NO_SIGNAL);
        assertWithMessage("source on, no +5V -> asleep").that(src(TIF_STANDBY, ON)).isEqualTo(PortRule.ASLEEP);
        assertWithMessage("source waking, no +5V -> no signal").that(src(TIF_STANDBY, TO_ON)).isEqualTo(PortRule.NO_SIGNAL);
        assertWithMessage("source going to standby -> asleep").that(src(TIF_CONNECTED, TO_STANDBY)).isEqualTo(PortRule.ASLEEP);
        assertWithMessage("+5V, no CEC device, session without video -> no signal").that(PortRule.NO_SIGNAL
                == PortRule.classify(true, TIF_CONNECTED, false, UNKNOWN, false, UNKNOWN, false, true)).isTrue();
    }

    @Test
    void aSourceBehindAReceiver() {
        // a source behind an AVR: the source decides, the AVR does not wake a sleeping source
        assertWithMessage("source asleep behind an AVR that is on -> asleep")
                .that(PortRule.classify(true, TIF_STANDBY, true, STANDBY, true, ON, false, false)).isEqualTo(PortRule.ASLEEP);
        assertWithMessage("source behind an AVR: the source's name")
                .that("PlayStation".equals(PortRule.title(null, true, "PlayStation", "AVR"))).isTrue();
        assertWithMessage("source without a name behind an AVR: no name (never the AVR's)").that(PortRule.title(null, true, null, "AVR")).isNull();
        assertWithMessage("the user's own label wins").that("Living room".equals(PortRule.title("Living room", false, null, "LG WOWCAST"))).isTrue();
        assertWithMessage("an empty label is no label").that("LG WOWCAST".equals(PortRule.title("", false, null, "LG WOWCAST"))).isTrue();
        assertWithMessage("a blank audio name is no name").that(PortRule.title(null, false, null, "  ")).isNull();
    }

    @Test
    void namesOfTheProvider() {
        assertWithMessage("provider names").that("on".equals(n(PortRule.ON)) && "asleep".equals(n(PortRule.ASLEEP))
                && "no_signal".equals(n(PortRule.NO_SIGNAL)) && "disconnected".equals(n(PortRule.DISCONNECTED))
                && "unknown".equals(n(PortRule.UNKNOWN))).isTrue();
    }
}
