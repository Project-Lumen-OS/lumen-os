// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

/** Host checks of the control API decisions (Control): sh test/run_core.sh runs them after CoreTest. */
public final class ControlTest {
    private static int pass, fail;

    private static void eq(String name, Object want, Object got) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (ok) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL " + name + ": want " + want + " got " + got);
        }
    }

    public static void main(String[] a) {
        // which setting a call changes
        eq("set_quality is not a switch", null, Control.settingOf(Control.SET_QUALITY));
        eq("follow_name is not a switch", null, Control.settingOf(Control.FOLLOW_NAME));
        // the casting screen's quality row steps through every choice and back to the first
        eq("1080p 60 then 1080p 30", WfdQuality.P1080_30, WfdQuality.P1080_60.next());
        eq("1080p 30 then 720p", WfdQuality.P720_60, WfdQuality.P1080_30.next());
        eq("720p then 1080p 60", WfdQuality.P1080_60, WfdQuality.P720_60.next());
        eq("LEFT: 1080p 60 back to 720p", WfdQuality.P720_60, WfdQuality.P1080_60.step(-1));
        eq("LEFT: 720p back to 1080p 30", WfdQuality.P1080_30, WfdQuality.P720_60.step(-1));
        eq("set_enabled changes enabled", Control.ENABLED, Control.settingOf(Control.SET_ENABLED));
        eq("set_ask changes ask", Control.ASK, Control.settingOf(Control.SET_ASK));
        eq("state changes nothing", null, Control.settingOf(Control.STATE));
        eq("unknown method changes nothing", null, Control.settingOf("set_name"));
        eq("null method changes nothing", null, Control.settingOf(null));
        eq("method names are exact", null, Control.settingOf("SET_ENABLED"));
        // switch values
        eq("1 is on", Boolean.TRUE, Control.parseSwitch("1"));
        eq("0 is off", Boolean.FALSE, Control.parseSwitch("0"));
        eq("true is not a value", null, Control.parseSwitch("true"));
        eq("empty is not a value", null, Control.parseSwitch(""));
        eq("null is not a value", null, Control.parseSwitch(null));
        eq("2 is not a value", null, Control.parseSwitch("2"));
        // status line
        eq("off wins over everything", ReceiverStatus.OFF, Control.status(false, true, true, "VISIBLE"));
        eq("off without a service", ReceiverStatus.OFF, Control.status(false, false, false, null));
        eq("on, service not up yet", ReceiverStatus.STARTING, Control.status(true, false, false, null));
        eq("a running session", ReceiverStatus.IN_USE, Control.status(true, true, true, "CONNECTED"));
        eq("a session wins over a Wi-Fi state", ReceiverStatus.IN_USE, Control.status(true, true, true, "WIFI_OFF"));
        eq("visible = ready", ReceiverStatus.READY, Control.status(true, true, false, "VISIBLE"));
        eq("Wi-Fi off", ReceiverStatus.NO_WIFI, Control.status(true, true, false, "WIFI_OFF"));
        eq("no Wi-Fi Direct", ReceiverStatus.UNSUPPORTED, Control.status(true, true, false, "UNSUPPORTED"));
        eq("starting", ReceiverStatus.STARTING, Control.status(true, true, false, "STARTING"));
        eq("connected without a session yet", ReceiverStatus.STARTING, Control.status(true, true, false, "CONNECTED"));
        eq("stopped", ReceiverStatus.STARTING, Control.status(true, true, false, "STOPPED"));
        eq("unknown state", ReceiverStatus.STARTING, Control.status(true, true, false, null));
        // discovery hold (AirPlay sessions): a lease in ms, 0 = release, at most 2 min, anything else changes nothing
        eq("hold_discovery changes no setting", null, Control.settingOf(Control.HOLD_DISCOVERY));
        eq("hold 90000", 90_000L, DiscoveryHold.parse("90000"));
        eq("release", 0L, DiscoveryHold.parse("0"));
        eq("a lease is capped", DiscoveryHold.MAX_MS, DiscoveryHold.parse("999999"));
        eq("no sign", null, DiscoveryHold.parse("-5"));
        eq("no text", null, DiscoveryHold.parse("1s"));
        eq("no empty", null, DiscoveryHold.parse(""));
        eq("no null", null, DiscoveryHold.parse(null));
        eq("no huge", null, DiscoveryHold.parse("12345678901"));
        DiscoveryHold h = new DiscoveryHold();
        eq("not held at first", false, h.held(1000));
        eq("a hold starts", true, h.set(1000, 90_000));
        eq("held within the lease", true, h.held(90_999));
        eq("remaining", 1L, h.remaining(90_999));
        eq("ends by itself", false, h.held(91_000));
        eq("nothing remains after it", 0L, h.remaining(91_000));
        eq("a renewal changes nothing visible", false, h.set(60_000, 90_000));
        eq("a renewal moves the end", true, h.held(149_999));
        eq("release ends it", true, h.set(70_000, 0));
        eq("released", false, h.held(70_001));
        eq("a second release changes nothing", false, h.set(70_002, 0));
        eq("a huge lease is capped", true, h.set(0, Long.MAX_VALUE / 2));
        eq("capped at MAX_MS", false, h.held(DiscoveryHold.MAX_MS));
        eq("held just before MAX_MS", true, h.held(DiscoveryHold.MAX_MS - 1));
        System.out.println("control: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
