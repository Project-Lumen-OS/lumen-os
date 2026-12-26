// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.CustomMode;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.signal.MenuWords;

/**
 * The menu's own words for the signal panel's picture mode and motion smoothing rows (lumen-signal MenuWords): the row
 * names and option names of {@link MenuLabels}, so the panel says exactly what the menu says, in every language the
 * menu has, and a picture mode of the user by the name it was given.
 */
public final class MenuSignalText implements MenuWords {
    @Override public String title(Context c, String feature) { return text(c, MenuLabels.title(feature)); }

    @Override public String option(Context c, String feature, String token) {
        if (FeatureId.PICTURE_MODE.id.equals(feature) && CustomModes.value(token) != null) {
            CustomMode m = CustomPictures.loaded(c).of(token);
            return m == null ? null : m.name;
        }
        return text(c, MenuLabels.option(feature, token));
    }

    private static String text(Context c, int res) { return res == 0 ? null : c.getString(res); }
}
