// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.function.Consumer;

/**
 * The lock of the final install (2026-11-11): from the press on the last "Install" until the install ends (the
 * success screen, then the restart) or stops (the error screen gives the keys back), the remote cannot leave or close
 * the installer by accident. Plain Java, so the host tests run it (test/LockTests.java); the Android side is
 * WriteActivity (lock task mode), InstallActivity (keys, heartbeat watch) and, in other apps, Lumen Home and the Z9X
 * projector app (their global keys), which read the same two properties.
 *
 * The install itself never depends on the screen: the init service lumen_dsu_install (image/lumen_dsu_install.rc)
 * runs RootMain as root under app_process; closing, hiding or killing the app does not stop a running install, and
 * the app only follows sys.lumen.dsu.*. The lock is there so the user keeps seeing the progress and the end.
 */
final class InstallLock {
    private InstallLock() {}

    /** RootMain's progress property; the app itself sets {@link #WRITING} when the user confirms the install. */
    static final String STATE_PROP = "sys.lumen.dsu.state";
    /** The final install writes (RootMain keeps it until done, failed or failed_stock_safe). */
    static final String WRITING = "installing";
    static final String DONE = "done";
    /** RootMain's heartbeat during install / dry: a new value every {@link #BEAT_MS} while its process lives. */
    static final String BEAT_PROP = "sys.lumen.dsu.beat";
    static final long BEAT_MS = 2_000;
    /** No new heartbeat for this long while the screen shows the install: the root side is gone, the keys come back. */
    static final long STALE_MS = 30_000;
    /** The message the app leaves in sys.lumen.dsu.msg when it gives up on a silent root side. */
    static final String STALE_MSG = "the installer stopped answering";

    /** Screen ids of InstallActivity that keep the lock: the progress and the success screen (only Restart there). */
    static final String SCREEN_PROGRESS = "progress";
    static final String SCREEN_DONE = "done";

    // android.view.KeyEvent codes (this class stays free of android.* for the host tests)
    static final int KEYCODE_DPAD_UP = 19;
    static final int KEYCODE_DPAD_DOWN = 20;
    static final int KEYCODE_DPAD_LEFT = 21;
    static final int KEYCODE_DPAD_RIGHT = 22;
    static final int KEYCODE_DPAD_CENTER = 23;
    static final int KEYCODE_VOLUME_UP = 24;
    static final int KEYCODE_VOLUME_DOWN = 25;
    static final int KEYCODE_ENTER = 66;
    static final int KEYCODE_NUMPAD_ENTER = 160;
    static final int KEYCODE_VOLUME_MUTE = 164;

    /**
     * The final install writes right now: a DSU try (ro.gsid.image_running=1) and the writing state. Lumen Home and
     * the Z9X projector app apply the same rule to the same two properties.
     */
    static boolean writing(String imageRunning, String state) {
        return "1".equals(imageRunning) && WRITING.equals(state);
    }

    /** The installer keeps its lock on this screen: the progress, then the success screen with only Restart. */
    static boolean lockedScreen(String screen) {
        return SCREEN_PROGRESS.equals(screen) || SCREEN_DONE.equals(screen);
    }

    /**
     * True: the installer eats this key on this screen (Back, Escape, Menu, the gear and every other key that could
     * close or cover it). Volume keys always pass (they never leave the screen); on the success screen the D-pad and
     * OK pass too, for its only button, Restart. Every other screen keeps the normal keys.
     */
    static boolean eats(String screen, int keyCode) {
        if (!lockedScreen(screen)) return false;
        if (volume(keyCode)) return false;
        return !(SCREEN_DONE.equals(screen) && navOrOk(keyCode));
    }

    static boolean volume(int k) {
        return k == KEYCODE_VOLUME_UP || k == KEYCODE_VOLUME_DOWN || k == KEYCODE_VOLUME_MUTE;
    }

    static boolean navOrOk(int k) {
        return k == KEYCODE_DPAD_UP || k == KEYCODE_DPAD_DOWN || k == KEYCODE_DPAD_LEFT || k == KEYCODE_DPAD_RIGHT
                || k == KEYCODE_DPAD_CENTER || k == KEYCODE_ENTER || k == KEYCODE_NUMPAD_ENTER;
    }

    /**
     * Watches RootMain's heartbeat while the progress screen polls (every 500 ms). Stale once the value has not changed
     * for {@link #STALE_MS} since the first poll or since its last change: the root side died, was stopped or never
     * started, and nobody will ever end the writing state, so the screen shows the error and gives the keys back.
     */
    static final class Watch {
        private String last;
        private long since = -1;

        boolean stale(String beat, long nowMs) {
            String b = beat == null ? "" : beat;
            if (since < 0 || !b.equals(last)) {
                last = b;
                since = nowMs;
                return false;
            }
            return nowMs - since >= STALE_MS;
        }
    }

    /**
     * RootMain (install / dry): a daemon thread that gives {@code sink} a new value every {@code periodMs} while the
     * process lives (milliseconds of the monotonic clock, never the same twice in one boot). A failing sink call is
     * skipped, the next one comes on time.
     */
    static Thread beat(Consumer<String> sink, long periodMs) {
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    sink.accept(Long.toString(System.nanoTime() / 1_000_000L));
                } catch (RuntimeException ignored) {
                    // the next beat tries again
                }
                try {
                    Thread.sleep(periodMs);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "lumen-dsu-beat");
        t.setDaemon(true);
        t.start();
        return t;
    }
}
