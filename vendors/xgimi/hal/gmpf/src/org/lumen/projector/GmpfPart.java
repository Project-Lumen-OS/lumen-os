// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.menu.FeatureId;

/**
 * An optional part of this app on the gmpf families of XGIMI: a screen that some of their projectors have and others do not. Its classes
 * are one feature of the recipe (gmpf.features), and the class {@code Parts} of the family or the model names the parts of its app. The menu
 * and the start ask {@code Parts.ALL}, never a part by its name, so an app without a part has nothing of it.
 */
public interface GmpfPart {
    /** The row of the menu that opens its screen. */
    FeatureId screen();

    /** Main thread. {@code back} brings the menu back, null when the screen was not opened from the menu. */
    void open(Context app, Runnable back);

    /** The start of the app. */
    void start(Context app);
}
