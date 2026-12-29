// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.util.Locale;

/** Why an update ended without a new system. Whatever it was, the running one starts as before, unless {@link Why#HALF} says so. */
public final class AreaFailure extends Exception {
    public enum Why {
        /** the projector is not in the state for it */ STATE,
        /** no room for the image */ ROOM,
        /** the package or its image is not what the manifest says */ PACKAGE,
        /** the image does not fit this projector */ IMAGE,
        /** a disk that does not take or keep what is written */ DISK,
        /** the user has stopped it */ STOPPED,
        /** the table that starts was touched and could not be put right */ HALF;

        public String word() { return name().toLowerCase(Locale.ROOT); }
    }

    public final Why why;

    AreaFailure(Why why, String message) { super(message); this.why = why; }
}
