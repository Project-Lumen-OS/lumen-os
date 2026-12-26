// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import java.util.function.UnaryOperator;

/**
 * The final install of Lumen OS writes: Lumen OS Live runs from the original system, and its installer says that it is at work. From
 * the last "Install" until the end no key of the remote may leave or cover the installer's screen, so Lumen Home and the projector app
 * ask here before they take one. The install itself runs as root in the image and never depends on an app. An image without an
 * installer never says the word.
 */
public final class FinalInstall {
    /** Where the installer says how far it is, and its word while it writes (until done, failed or failed_stock_safe). */
    public static final String STATE = "sys.lumen.dsu.state", WRITING = "installing";
    private static final String LIVE = "ro.gsid.image_running";

    private FinalInstall() {}

    /** It writes right now. {@code props} reads a property of Android, two of them: cheap, any thread. */
    public static boolean writes(UnaryOperator<String> props) {
        return "1".equals(props.apply(LIVE)) && WRITING.equals(props.apply(STATE));
    }
}
