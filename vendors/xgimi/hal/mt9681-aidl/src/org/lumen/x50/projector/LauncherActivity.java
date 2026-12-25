// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Activity;
import android.os.Bundle;

import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.QuickPanel;

/**
 * The "Projector" tile of the launcher (Lumen Home apps row, Android TV apps): opens the menu as the gear does, past the
 * same checks (QuickPanel: the quick menu, over the eye protection its card).
 */
public final class LauncherActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Unit.known()) QuickPanel.show(getApplicationContext(), null);
        finish();
    }
}
