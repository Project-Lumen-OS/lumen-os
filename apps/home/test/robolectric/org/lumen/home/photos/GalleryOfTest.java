// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.atomic.AtomicBoolean;

/** The daily work of the Gallery, for a test of another package. */
public final class GalleryOfTest {
    private GalleryOfTest() { }

    public static void refresh(Context c, AtomicBoolean stop) { GalleryJob.refresh(c, stop); }

    /** The screensaver setting that makes the Gallery the chosen one. */
    public static String component() { return new ComponentName("org.lumen.home", GalleryDreamService.class.getName()).flattenToString(); }
}
