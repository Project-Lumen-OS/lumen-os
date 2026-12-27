// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.content.Context;

import java.io.File;
import java.io.IOException;

import org.robolectric.util.ReflectionHelpers;

/**
 * The disk under the preferences of an app: it can refuse to take anything, and after a power cut only what lies on it is left. A write that was
 * not waited for ({@code apply()}) is not on it yet: Android brings it there a tenth of a second later, and the clock of a test stands still.
 */
public final class PrefsDisk {
    private final File dir, aside;

    /** {@code c}: the storage, also the device protected one. */
    public PrefsDisk(Context c) {
        dir = new File(c.getDataDir(), "shared_prefs");
        aside = new File(c.getDataDir(), "shared_prefs.aside");
    }

    /** From now on nothing gets there. What was there stays. */
    public PrefsDisk refuses() throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() || !dir.renameTo(aside) || !dir.createNewFile()) throw new IOException("cannot shut " + dir);
        return this;
    }

    /** It takes everything again. */
    public PrefsDisk accepts() throws IOException {
        if (!dir.delete() || !aside.renameTo(dir)) throw new IOException("cannot open " + dir);
        return this;
    }

    /** The app starts anew: whoever asks for preferences now gets what the disk has. */
    public static void powerCut() {
        try {
            ReflectionHelpers.setStaticField(Class.forName("android.app.ContextImpl"), "sSharedPrefsCache", null);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }
}
