// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import android.app.Activity;
import android.os.Bundle;

import org.lumen.system.ProjectorApp;

/**
 * The old address of the parental controls (action org.lumen.parental.SETTINGS, kept for anything that still opens
 * it): the parent page is the Parental controls page of the projector menu on every model (lumen-menu ParentalPage,
 * the state through {@link ParentalProvider}), so this only asks the projector app to show that page and closes.
 */
public final class ParentalActivity extends Activity {
    private static final String PAGE = "settings.parental";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ProjectorApp.show(this, PAGE);
        finish();
    }
}
