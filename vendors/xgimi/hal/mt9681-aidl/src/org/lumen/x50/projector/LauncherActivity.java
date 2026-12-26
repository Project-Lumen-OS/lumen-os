// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Activity;
import android.os.Bundle;

import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.QuickPanel;

/**
 * The tile "Projector" of a launcher (the row of apps in Lumen Home, the apps of Android TV): it opens the menu as the gear does, past the same checks, and over the eye
 * protection its card. Launchers keep the place of a tile by this name.
 */
public final class LauncherActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Unit.known()) QuickPanel.show(getApplicationContext(), null);
        finish();
    }
}
