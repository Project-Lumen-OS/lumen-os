// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import java.io.File;
import java.util.List;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * An update from an image of before the names of today, for the test of an app that keeps settings: the test writes the preferences under the names of that
 * image, {@link #replaced} is the new process, and the app moves them itself, by the table of the images (in {@code @Config(shadows = OldImage.class)}).
 */
@Implements(LegacyPrefs.class)
public final class OldImage {
    @Implementation protected static List<String[]> rows(File onTheImage) {
        File table = new File(System.getProperty("lumen.root"), "platform/image/lumen_legacy_names.tsv");
        return Shadow.directlyOn(LegacyPrefs.class, "rows", ClassParameter.from(File.class, table));
    }

    /** The process of the older app has ended: nothing holds its preferences any more, they are only on the disk. */
    public static void replaced() {
        try {
            ReflectionHelpers.setStaticField(Class.forName("android.app.ContextImpl"), "sSharedPrefsCache", null);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }
}
