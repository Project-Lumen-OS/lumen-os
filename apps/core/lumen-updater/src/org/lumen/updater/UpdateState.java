// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.Locale;

public enum UpdateState {
    IDLE, CHECKING, AVAILABLE, DOWNLOADING, PAUSED, DOWNLOADED, INSTALLING, READY, ERROR;

    /** As Lumen Home and the projector app read it ({@link StateProvider}), the same in every language of the projector. */
    String word() { return name().toLowerCase(Locale.ROOT); }
}
