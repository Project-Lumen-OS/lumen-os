// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

/**
 * The EDID flip of the HDMI relink ({@link HdmiRelink}) and the write back of the user's version, on the host's HAL
 * thread. Plain Java, host tested (test/EdidFlipTest).
 *
 * <p>The vendor keeps one EDID version for each input, in a storage of its own that the original system of the projector and
 * every Lumen OS on it share. Its two calls name no input: they mean the one on the window. With an app on the window the
 * read still answers a version and the write may still be taken, and neither has to do with an HDMI input. So the version
 * that is owed is kept with its port, and it counts as written back only while the vendor has that port on the window.
 * Until 2026-12-25 it had no port. Whoever left the input within the two seconds of a flip, or restarted then, kept
 * Compatible (HDMI 1.4) there for good: no HDR in the EDID but still Dolby Vision, so the sources played HDR10 in SDR, in
 * the original system as well.
 *
 * <p>The user's version is saved before the flip and stays saved until it reads back. A relink while a write back is owed
 * to its port first writes that one back and flips only when it worked, so the flipped version is never taken for the
 * user's.
 */
public final class EdidFlip {
    /** The port of what an older build owes: it did not write down which one it was. */
    static final int UNNAMED = 0;

    /** What is owed (the app's preferences on the device, a map in the test). */
    public interface Store {
        /** The user's version that is owed to {@code port}, null for none. */
        Integer owed(int port);

        /** Notes it, also over a crash. False when it could not be stored (nothing is written to the vendor then). */
        boolean owe(int port, int user);

        /** It is written back, or never can be. */
        void paid(int port);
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

    private final InputWindow window;
    private final Store store;
    private final Log log;
    private final Pause pause;

    EdidFlip(InputWindow window, Store store, Log log, Pause pause) {
        this.window = window;
        this.store = store;
        this.log = log;
        this.pause = pause;
    }

    /** Something is owed to an input, whichever it is. */
    boolean owes() {
        for (int p = UNNAMED; p <= InputWindow.MAX_PORT; p++) if (store.owed(p) != null) return true;
        return false;
    }

    /**
     * Writes back what is owed to the input on the window (read back, two attempts). True when nothing is owed to it
     * afterwards. What is owed to another input waits until that one is on the window. {@code why} names the moment in the
     * log. The vendor is asked nothing while nothing is owed at all.
     */
    boolean restore(RelinkHost.Vendor g, String why) {
        if (!owes()) return true;
        int port = window.port(g::inputSource);
        if (port == InputWindow.NONE) {
            log.info("an EDID version is owed, and no HDMI input is on the window (" + why + ")");
            return false;
        }
        // an older build did not name the input: it is the one that does not have the user's version now
        int debt = store.owed(port) != null ? port : UNNAMED;
        Integer owed = store.owed(debt);
        if (owed == null) return true;
        int user = owed;
        if (!HdmiLink.restorable(user, g.edidVersions())) {
            store.paid(debt);
            log.warn("EDID " + user + " saved by an older build is no stock value here: not written back (" + why + ")");
            return true;
        }
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                int now = g.edidVersion();
                if (now == user && debt == UNNAMED) return true;
                if (now != user) g.setEdidVersion(user);
                int back = g.edidVersion();
                if (back == user) {
                    store.paid(debt);
                    log.info("HDMI " + port + ": EDID " + user + " back (" + why + (now != user ? ", was " + now : "") + ")");
                    return true;
                }
                log.warn("HDMI " + port + ": EDID reads " + back + " after writing " + user + " (" + why + ", attempt " + attempt + ")");
            } catch (Throwable t) {
                log.warn("HDMI " + port + ": EDID " + user + " not written back (" + why + ", attempt " + attempt + "): " + t);
            }
            if (attempt < 2) pause.ms(RETRY_MS);
        }
        log.warn("HDMI " + port + ": EDID " + user + " still owed");
        return false;
    }

    /**
     * The flip of one relink: only with {@code port} on the window, and what is owed to it first (no flip while that still
     * fails). Then the user's version is saved and the other stock version written, {@code first} or else {@code second}.
     * False when nothing was written, else the caller has to {@link #restore} after the hold.
     */
    boolean flip(RelinkHost.Vendor g, int first, int second, int port) {
        if (port == InputWindow.NONE || window.port(g::inputSource) != port) {
            log.warn("HDMI " + port + " relink: it is not on the window, nothing written");
            return false;
        }
        if (!restore(g, "before a relink")) {
            log.warn("HDMI " + port + " relink: the user's EDID is still owed, no flip");
            return false;
        }
        final int user;
        final int to;
        try {
            user = g.edidVersion();
            to = HdmiLink.flipTo(user, g.edidVersions(), first, second);
        } catch (Throwable t) {
            log.warn("HDMI " + port + " relink: EDID version unreadable, nothing written: " + t);
            return false;
        }
        if (to < 0) {
            log.warn("HDMI " + port + " relink: EDID version " + user + " is not one to write back, nothing written");
            return false;
        }
        if (!store.owe(port, user)) {
            log.warn("HDMI " + port + " relink: the user's EDID version not saved, nothing written");
            return false;
        }
        try {
            boolean r = g.setEdidVersion(to);
            log.info("HDMI " + port + " relink: EDID " + user + " -> " + to + " (" + r + "), back in "
                    + HdmiLink.FLIP_HOLD_MS + " ms");
        } catch (Throwable t) {
            log.warn("HDMI " + port + " relink: EDID " + to + " not written: " + t);
        }
        return true;                                   // written back also after a failed write: it may have reached the vendor
    }
}
