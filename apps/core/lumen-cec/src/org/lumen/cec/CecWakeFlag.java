// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.cec;

import java.util.List;

/**
 * The projector vendor's own "turn on with an HDMI device" flag and the rule that keeps it equal to the HDMI-CEC page,
 * as stock does. Plain Java; {@code CecVendorWake} runs it.
 *
 * <p>What the flag does: the vendor HDMI-CEC HAL drops a received {@code <Standby>} before
 * Android while it is off ("Alice, turn off" does nothing), and the vendor arms the PM CEC wake source from it
 * (libporting PlatformSys::setCecWakeUp: bit 11 of the PM wakeup config, the kernel's cec0, the same switch as
 * /sys/mtk_pm/wakeup_source/cec0). Stock writes it from its two settings rows (newsettings SignalRepository): "turn on
 * with an HDMI device" writes the row's value (setDeviceAutoStart), "HDMI-CEC" off writes off (setCEC); its TV service
 * keeps the value in its own database and writes it again at every start of the service. The Lumen page keeps the
 * wake row's value while HDMI-CEC is off (the row is greyed), so the flag here is {@link #wanted}: on exactly when both
 * rows are on, written after every write of either row and at every start of the projector app ({@link #atStart}: the
 * vendor's stored value then follows the rows again even if a switch changed elsewhere). A real power off writes it
 * off ({@link #holdOff}: no CEC cold start) and the next start puts the rows' value back
 * ({@link #release}). On a family whose own HDMI-CEC page reads and writes the flag (its stock sequences:
 * there are no rows here to take it from), the power off keeps the flag's value first and the next start writes that
 * value back ({@link #holdOffKeeping}, {@link #releaseKept}).
 */
public final class CecWakeFlag {
    private CecWakeFlag() {}

    /** The vendor flag of one projector family (its HAL calls). Any thread but the main thread. */
    public interface Vendor {
        /** The flag now (stock getCecWakeUpState). */
        boolean read() throws Exception;

        /** Stock setCecWakeUp(on). */
        void write(boolean on) throws Exception;

        /**
         * Stock getWakeUpSource: the id of the PM wake source of the last resume (libporting PlatformSys
         * getWakeupSource reads /sys/mtk_pm/wakeup_reason/id itself, no root here). Null = this family cannot tell.
         */
        default Integer wakeSource() throws Exception {
            return null;
        }
    }

    /** Where the power-off hold keeps its marks (the app's prefs). */
    public interface Marks {
        /** Written off by a power off and not put back yet. */
        boolean held();

        /** False: not on the disk. */
        boolean setHeld(boolean held);

        /** The flag before that power off ({@link #holdOffKeeping}); null = unknown or none. */
        Boolean kept();

        /** False: not on the disk. */
        boolean setKept(Boolean on);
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
     * A row changed somewhere else than on the page (the settings of Android TV): as {@link #follow}, but a flag that has the value
     * already is left alone. The page's own write is told here too, after its {@link #follow}.
     */
    public static boolean catchUp(Vendor v, Boolean master, Boolean wake, String why, List<String> log) {
        if (v != null && master != null && wake != null) {
            try {
                if (v.read() == wanted(master, wake)) return true;
            } catch (Exception e) {
                log.add("vendor wake flag not read (" + why + "): " + e);
            }
        }
        return follow(v, master, wake, why, log);
    }

    /**
     * Every start of the projector app: a flag held off by a power off gets the rows' value back ({@link #release}),
     * otherwise the flag := {@link #wanted} of the rows as they are now. True when written; the caller retries a start
     * that did not go through (vendor service not up yet).
     */
    public static boolean atStart(Vendor v, Marks m, Boolean master, Boolean wake, String why, List<String> log) {
        if (v == null) return false;
        if (m.held()) return release(v, m, master, wake, log);
        return follow(v, master, wake, why, log);
    }

    /**
     * A real power off: the flag off now (the vendor disarms the PM CEC wake), put back by {@link #release}. A mark that was not kept costs
     * nothing here: every start writes what the two rows say.
     */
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
     * broadcast must not keep the off of the first), then {@link #holdOff}. There is no other place that knows it, so a flag whose value the disk
     * did not take is left as it is.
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
            if (!m.setKept(before) || !m.setHeld(true)) {
                log.add("vendor wake flag left alone (power off): its value could not be kept");
                m.setHeld(false);
                return false;
            }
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
