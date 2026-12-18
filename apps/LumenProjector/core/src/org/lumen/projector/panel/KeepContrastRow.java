// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.View;

import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;

/**
 * The user's option Same contrast and DBLE everywhere on the Professional settings page of a gmpf projector (ProPicture:
 * Z9X, RS 20, Z9X HB; Play6MenuPages: Play 6), built once: the toggle and the maintainer's note under it, with the shared
 * texts of the MT9681 row (lumen-menu picture.keep_contrast). The toggle stores the option at once (ContrastHold.option,
 * off = stock); the page decides where the projector holds a setting and shows the pair there.
 */
final class KeepContrastRow {
    final ToggleRow row;
    final TextRow note;

    /** Adds the pair to the page after the contrast rows; {@code after} redraws the page once the option is stored. */
    KeepContrastRow(Context app, Page page, Runnable after) {
        row = page.add(new ToggleRow(app, app.getString(R.string.lumen_m_keep_contrast), (r, wanted) -> {
            if (!ContrastHold.option(wanted)) Ui.toast(app, R.string.toast_failed);
            after.run();
        }));
        note = page.add(new TextRow(app, app.getString(R.string.lumen_m_keep_contrast_note)));
    }

    /** Shown with its note and the option's state, or both GONE. */
    void show(boolean shown) {
        row.setChecked(shown ? ContrastHold.on() : null);
        row.setVisibility(shown ? View.VISIBLE : View.GONE);
        note.setVisibility(shown ? View.VISIBLE : View.GONE);
    }
}
