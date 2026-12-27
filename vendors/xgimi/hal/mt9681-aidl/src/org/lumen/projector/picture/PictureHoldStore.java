// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.aipq.PictureHold;
import org.lumen.aipq.PictureHoldPrefs;

/**
 * The app's own preferences behind PictureHolds (the shared org.lumen.aipq.PictureHoldPrefs: the user's option Same
 * contrast and DBLE everywhere and its held values; nothing stored = off). Once, on the first start of a build with it:
 * if either of the two older options of the test builds (keep my AI contrast, keep my dynamic black with rainbow
 * reduction) was on, the new option is on, and the old file goes; the held values are then taken from the screen at the
 * first check (PictureHold.check).
 */
public final class PictureHoldStore extends PictureHoldPrefs {
    /** The older options' file and keys (test builds only). */
    static final String OLD_PREFS = "lumen_picture_keeps", OLD_AI = "hdr_keep_ai", OLD_BLACK = "anti_rbe_keep_black";

    public PictureHoldStore(Context c) {
        super(c);
        SharedPreferences old = c.getApplicationContext().getSharedPreferences(OLD_PREFS, Context.MODE_PRIVATE);
        if (old.contains(OLD_AI) || old.contains(OLD_BLACK)) {
            if (PictureHolds.moved(old.getBoolean(OLD_AI, false), old.getBoolean(OLD_BLACK, false), prefs.contains(PictureHold.OPTION))) {
                if (!put(PictureHold.OPTION, 1)) return;               // the old file still has the choice, for the next start
            }
            old.edit().clear().commit();
        }
    }
}
