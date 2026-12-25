// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.sys;

import android.os.SystemProperties;

/**
 * The final install of Lumen OS writes: from the last "Install" until its end no key of the remote may leave or cover the
 * screen of the installer. Android locks that screen (no Home, no recent apps, no other app), but the global keys go past it to
 * KeyReceiver, which ignores them all then: no page, no source, no app, no sleep in the middle of the write.
 *
 * <p>The rule is the installer's own (org.lumen.dsuinstall InstallLock.writing): the system runs as its trial and its state says
 * "installing". The install itself runs as root in the image and never depends on this app. A projector whose image has no
 * installer never has the state.
 */
public final class InstallGuard {
    private InstallGuard() {}

    /** The final install writes right now. Any thread, cheap (two property reads). */
    public static boolean active() {
        return "1".equals(SystemProperties.get("ro.gsid.image_running", "")) && "installing".equals(SystemProperties.get("sys.lumen.dsu.state", ""));
    }
}
