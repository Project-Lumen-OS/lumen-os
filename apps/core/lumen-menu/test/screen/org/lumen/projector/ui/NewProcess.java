// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import org.robolectric.util.ReflectionHelpers;

/**
 * The hosts of the panels are one for a process and keep its application, but the tests share a process. A menu in the host of an earlier test
 * reads the settings and the language of that test.
 */
public final class NewProcess {
    private NewProcess() {}

    /** The next one who asks for a host gets a new one. */
    public static void start() {
        for (String host : new String[] {"OverlayHost", "OverlayPanelHost", "ActivityPanelHost"}) {
            Class<?> c;
            try {
                c = Class.forName("org.lumen.projector.ui." + host);
            } catch (ClassNotFoundException e) {
                continue;                                      // the windows of the other kind of projector
            }
            ReflectionHelpers.setStaticField(c, "sInstance", null);
        }
    }
}
