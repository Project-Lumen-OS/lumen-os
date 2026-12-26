// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import android.content.Context;
import android.content.Intent;

/** The child lock of Lumen Home, as a test wants it. */
public final class ParentalClient {
    public static Door says = Door.OPEN;

    private ParentalClient() {}

    public static Door door(Context c, String key, Intent then) { return says; }
}
