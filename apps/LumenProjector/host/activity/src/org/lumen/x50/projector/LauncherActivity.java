// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Activity;
import android.os.Bundle;

/**
 * The "Projector" tile of the launcher (Lumen Home apps row, Android TV apps): opens the menu as the gear does, past the
 * same checks (KeyReceiver.openMenu: the quick menu D, the old menu only over the eye-protection cover).
 */
public final class LauncherActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (App.isX50()) KeyReceiver.openMenu(getApplicationContext(), null);
        finish();
    }
}
