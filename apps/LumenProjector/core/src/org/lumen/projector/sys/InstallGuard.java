// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.sys;

import android.os.SystemProperties;

import java.util.function.UnaryOperator;

/**
 * Lumen OS installer, final install (2026-11-11): from the press on the last "Install" until the install ends,
 * the remote must not leave or cover the installer's screen by accident. The installer locks its own screen (lock
 * task mode: no Home, no recent apps, no other app), but the global keys never reach that screen: they come here
 * (KeyReceiver), and while the install writes KeyReceiver ignores them all (quick panel, game menu, source chooser,
 * voice assistant, screensaver, app keys, focus overlay, power key), so nothing opens over the progress, and the
 * projector stays on with the progress in view. Z9X only (the HB recipe drops this file).
 *
 * The rule is the installer's own (org.lumen.dsuinstall InstallLock.writing): the system runs as the installer's
 * trial (ro.gsid.image_running=1) and the installer's state is "installing". The install itself runs as root in the
 * image and never depends on this app. Plain rule, host-tested: test/install/run.sh.
 */
public final class InstallGuard {
    static final String PROP_RUNNING = "ro.gsid.image_running";
    static final String PROP_STATE = "sys.lumen.dsu.state";
    static final String WRITING = "installing";

    private InstallGuard() {}

    /** The final install writes right now. Any thread, cheap (two property reads); false when unreadable. */
    public static boolean active() {
        try {
            return writing(k -> SystemProperties.get(k, ""));
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean writing(UnaryOperator<String> prop) {
        return writing(prop.apply(PROP_RUNNING), prop.apply(PROP_STATE));
    }

    static boolean writing(String running, String state) {
        return "1".equals(running) && WRITING.equals(state);
    }
}
