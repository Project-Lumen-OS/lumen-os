// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.app;

import android.content.ComponentName;
import android.provider.Settings;

/**
 * Host stub: setActiveDream writes the setting as the framework does; REFUSE makes it throw (no permission), IGNORE
 * makes it return without a change (a write that did not stick).
 */
public class DreamManager {
    public static boolean REFUSE, IGNORE;
    public static int calls;

    public void setActiveDream(ComponentName dream) {
        calls++;
        if (REFUSE) throw new SecurityException("no WRITE_DREAM_STATE");
        if (IGNORE) return;
        Settings.Secure.putString(null, "screensaver_components", dream.flattenToString());
    }
}
