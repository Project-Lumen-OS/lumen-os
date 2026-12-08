// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

/**
 * The EDID flip of the HDMI relink ({@link HdmiRelink}) and the write back of the user's version, on the host's HAL
 * thread. Plain Java, host tested (test/EdidFlipTest).
 *
 * <p>The user's version is saved before the flip and stays saved until it reads back on the vendor. A relink while a
 * write back is still pending first writes the saved version back and flips only when that worked: it never reads
 * the vendor's version as the user's one then. Before this rule a write back that failed (the vendor answered the
 * flipped version, or the HAL was gone) was followed by the next session's relink, which saved the flipped
 * Compatible (HDMI 1.4, no HDR in the EDID) as the user's version and wrote it back for good: the vendor keeps the
 * EDID version in its own storage, so every later boot (and stock) sent HDMI 1.4 and the sources played HDR films in
 * SDR. A write back is tried again at every HAL connect and at the start of every HDMI session.
 */
public final class EdidFlip {
    /** Where the saved user version lives (the app's preferences on the device, a field in the test). */
    public interface Store {
        /** A write back is owed. */
        boolean pending();

        /** The user's version saved by the flip; any value when nothing is pending. */
        int user();

        /** Marks a write back as owed for {@code user}; false when it could not be stored (nothing is written then). */
        boolean save(int user);

        /** The write back is done (or impossible). */
        void clear();
    }

    /** What the flip and the write back report (the host's log). */
    public interface Log {
        void info(String line);

        void warn(String line);
    }

    /** Waits between two write back attempts (SystemClock.sleep on the device). */
    public interface Pause {
        void ms(long ms);
    }

    static final long RETRY_MS = 500;

    private EdidFlip() {}

    /**
     * Writes the saved user version back when one is owed (read back, two attempts); true when nothing is owed
     * afterwards. {@code why} names the moment in the log.
     */
    public static boolean restore(RelinkHost.Vendor g, Store s, Log log, Pause pause, String why) {
        if (!s.pending()) return true;
        int user = s.user();
        if (!HdmiLink.restorable(user, g.edidVersions())) {
            s.clear();
            log.warn("EDID " + user + " saved by an older build is no stock value here: not written back (" + why + ")");
            return true;
        }
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                int now = g.edidVersion();
                if (now != user) g.setEdidVersion(user);
                int back = g.edidVersion();
                if (back == user) {
                    s.clear();
                    log.info("EDID " + user + " back (" + why + (now != user ? ", was " + now : "") + ")");
                    return true;
                }
                log.warn("EDID reads " + back + " after writing " + user + " (" + why + ", attempt " + attempt + ")");
            } catch (Throwable t) {
                log.warn("EDID " + user + " not written back (" + why + ", attempt " + attempt + "): " + t);
            }
            if (attempt < 2) pause.ms(RETRY_MS);
        }
        log.warn("EDID " + user + " still pending: written back at the next HDMI session or HAL connect");
        return false;
    }

    /**
     * The flip of one relink: an owed write back first (no flip while it still fails), then the user's version
     * saved, the other stock version written. Returns the version the user's one must go back to after the hold, or
     * -1 when nothing was written (the caller then queues no write back of its own).
     */
    public static int flip(RelinkHost.Vendor g, Store s, Log log, Pause pause, int first, int second, int port) {
        if (s.pending() && !restore(g, s, log, pause, "before a relink")) {
            log.warn("HDMI " + port + " relink: the user's EDID " + s.user() + " is still owed, no flip");
            return -1;
        }
        final int user;
        final int to;
        try {
            user = g.edidVersion();
            to = HdmiLink.flipTo(user, g.edidVersions(), first, second);
        } catch (Throwable t) {
            log.warn("HDMI " + port + " relink: EDID version unreadable, nothing written: " + t);
            return -1;
        }
        if (to < 0) {
            log.warn("HDMI " + port + " relink: EDID version " + user + " is not one to write back, nothing written");
            return -1;
        }
        if (!s.save(user)) {
            log.warn("HDMI " + port + " relink: the user's EDID version not saved, nothing written");
            return -1;
        }
        try {
            boolean r = g.setEdidVersion(to);
            log.info("HDMI " + port + " relink: EDID " + user + " -> " + to + " (" + r + "), back in "
                    + HdmiLink.FLIP_HOLD_MS + " ms");
        } catch (Throwable t) {
            log.warn("HDMI " + port + " relink: EDID " + to + " not written: " + t);
        }
        return user;                                   // written back also after a failed write: it may have reached the vendor
    }
}
