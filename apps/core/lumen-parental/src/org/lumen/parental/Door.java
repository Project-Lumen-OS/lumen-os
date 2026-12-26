// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

/** What the child lock says to the start of an app ({@link ParentalClient#door}). */
public enum Door {
    /** The caller starts it. */
    OPEN,
    /** The password screen is in front and starts it after the right password. The caller does nothing. */
    ASKED,
    /** Lumen Home, which has the lock, did not answer. The caller starts nothing and says that the app cannot be opened now. */
    UNKNOWN
}
