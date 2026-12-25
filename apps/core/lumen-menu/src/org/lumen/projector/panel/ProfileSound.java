// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.audio.Jack;
import org.lumen.audio.SoundOutput;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;

/**
 * What lumen-audio's SoundOutput asks of a projector, as far as the model's menu profile answers it: whether it has a 3.5 mm
 * jack (menu.json sound.output, the option "wired") and whether that reports a plug ("jack"). The family adds what only its
 * HAL knows.
 */
public class ProfileSound implements SoundOutput.Adapter {
    private final Context app;
    private Jack jack;

    public ProfileSound(Context app) { this.app = app.getApplicationContext(); }

    @Override public synchronized Jack jack() {
        if (jack == null) {
            MenuProfile p = MenuController.profile(app);
            jack = !p.options(FeatureId.SOUND_OUTPUT).contains("wired") ? Jack.NONE : p.jackSensed() ? Jack.SENSED : Jack.MANUAL;
        }
        return jack;
    }
}
