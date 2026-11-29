// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.cec;

import java.util.List;

/**
 * The projector vendor's own "turn on with an HDMI device" flag and the rule that keeps it equal to the HDMI-CEC page,
 * as stock does (plain Java, host-tested by test/wakeflag).
 *
 * <p>What the flag does on every XGIMI stock: the vendor HDMI-CEC HAL drops a received {@code <Standby>} before
 * Android while it is off ("Alice, turn off" does nothing), and the vendor arms the PM CEC wake source from it. Stock
 * writes it only from its two settings rows (newsettings SignalRepository): "turn on with an HDMI device" writes the
 * row's value (setDeviceAutoStart), "HDMI-CEC" off writes off (setCEC). The Lumen page keeps the wake row's value
 * while HDMI-CEC is off (the row is greyed), so the flag here is {@link #wanted}: on exactly when both rows are on,
 * written after every write of either row. Units that ran Lumen before this rule kept whatever value the vendor had,
 * so {@link #syncOnce} writes it once per unit. A real power off writes it off ({@link #holdOff}: no CEC cold start,
 * decision PLAN Q13) and the next start puts the rows' value back ({@link #release}). On a family whose own
 * HDMI-CEC page reads and writes the flag (the X50 line's stock sequences: there are no rows here to take it from), the
 * power off keeps the flag's value first and the next start writes that value back ({@link #holdOffKeeping},
 * {@link #releaseKept}).
 */
public final class CecWakeFlag {
    private CecWakeFlag() {}

    /** The vendor flag of one projector family (its HAL calls). Any thread but the main thread. */
    public interface Vendor {
        /** The flag now (stock getCecWakeUpState). */
        boolean read() throws Exception;

        /** Stock setCecWakeUp(on). */
        void write(boolean on) throws Exception;
    }

    /** Where the one-time sync and the power-off hold keep their marks (the app's prefs). */
    public interface Marks {
        boolean synced();

        void setSynced();

        /** Written off by a power off and not put back yet. */
        boolean held();

        void setHeld(boolean held);

        /** The flag before that power off ({@link #holdOffKeeping}); null = unknown or none. */
        Boolean kept();

        void setKept(Boolean on);
    }

    /** The flag the two rows ask for: on while HDMI-CEC is on and "turn on with an HDMI device" is on. */
    public static boolean wanted(boolean master, boolean wake) {
        return master && wake;
    }

    /**
     * After a write of either row (and when a hold is released): the flag := {@link #wanted}. Nothing when there is no
     * vendor flag or a row value is unknown. True when written.
     */
    public static boolean follow(Vendor v, Boolean master, Boolean wake, String why, List<String> log) {
        if (v == null) return false;
        if (master == null || wake == null) {
            log.add("vendor wake flag not written (" + why + "): HDMI-CEC " + master + ", turn on with a device " + wake);
            return false;
        }
        boolean on = wanted(master, wake);
        try {
            v.write(on);
            log.add("vendor wake flag " + (on ? "on" : "off") + " (" + why + ")");
            return true;
        } catch (Exception e) {
            log.add("vendor wake flag " + (on ? "on" : "off") + " FAILED (" + why + "): " + e);
            return false;
        }
    }

    /**
     * Once per unit (the first start of this rule): the flag := {@link #wanted} of the rows as they are now (
     * default ON, devices/_image/cec_defaults.tsv). A unit whose flag is still held off by a power off waits for its
     * release. Retried at later calls until the write went through; after that never again (only the rows write it).
     */
    public static boolean syncOnce(Vendor v, Marks m, Boolean master, Boolean wake, List<String> log) {
        if (v == null || m.synced() || m.held()) return false;
        String before;
        try {
            before = v.read() ? "on" : "off";
        } catch (Exception e) {
            before = "unknown (" + e + ")";
        }
        if (!follow(v, master, wake, "one-time sync, was " + before, log)) return false;
        m.setSynced();
        return true;
    }

    /** A real power off: the flag off now (the vendor disarms the PM CEC wake), put back by {@link #release}. */
    public static boolean holdOff(Vendor v, Marks m, List<String> log) {
        if (v == null) return false;
        m.setHeld(true);
        try {
            v.write(false);
            log.add("vendor wake flag off (power off: no HDMI-CEC cold start)");
            return true;
        } catch (Exception e) {
            log.add("vendor wake flag off FAILED (power off): " + e);
            return false;
        }
    }

    /** The start after a power off: the flag := {@link #wanted} again, the mark cleared once that went through. */
    public static boolean release(Vendor v, Marks m, Boolean master, Boolean wake, List<String> log) {
        if (v == null || !m.held()) return false;
        if (!follow(v, master, wake, "start after a power off", log)) return false;
        m.setHeld(false);
        return true;
    }

    /**
     * A real power off on a family whose HDMI-CEC page owns the flag: its value is kept (once: a second shutdown
     * broadcast must not keep the off of the first), then {@link #holdOff}.
     */
    public static boolean holdOffKeeping(Vendor v, Marks m, List<String> log) {
        if (v == null) return false;
        if (!m.held()) {
            Boolean before = null;
            try {
                before = v.read();
            } catch (Exception e) {
                log.add("vendor wake flag not read before the power off: " + e);
            }
            m.setKept(before);
        }
        return holdOff(v, m, log);
    }

    /**
     * The start after such a power off: the kept value back, the marks cleared once that went through. Not known (the
     * read failed) = {@link #release} from the framework's two switches, which that page's stock setters write
     * together with the flag.
     */
    public static boolean releaseKept(Vendor v, Marks m, Boolean master, Boolean wake, List<String> log) {
        if (v == null || !m.held()) return false;
        Boolean kept = m.kept();
        if (kept == null) return release(v, m, master, wake, log);
        try {
            v.write(kept);
            log.add("vendor wake flag " + (kept ? "on" : "off") + " (start after a power off, as before it)");
        } catch (Exception e) {
            log.add("vendor wake flag " + (kept ? "on" : "off") + " FAILED (start after a power off): " + e);
            return false;
        }
        m.setHeld(false);
        m.setKept(null);
        return true;
    }
}
