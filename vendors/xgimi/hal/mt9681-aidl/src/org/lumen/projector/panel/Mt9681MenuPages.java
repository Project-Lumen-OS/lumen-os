// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.SoundSequences;
import org.lumen.projector.cec.CecPage;
import org.lumen.projector.cec.Mt9681Cec;
import org.lumen.projector.hal.SoundGmpf;
import org.lumen.projector.model.Unit;
import org.lumen.projector.ui.Page;
import org.lumen.xgimi.audio.MediaPath;
import org.lumen.xgimi.audio.PathSwitch;

/**
 * The pages of an MT9681 projector that are shown inside the shared menu: HDMI-CEC (CecPage over the driver Mt9681Cec, its calls on the
 * menu's HAL thread) and the equalizer of the sound mode in use (PeqPage). Built once for each menu, on first use.
 */
public final class Mt9681MenuPages implements MenuController.Pages {
    private final Context app;
    private Page cec;
    private PeqPage equalizer;

    public Mt9681MenuPages(Context c) {
        app = c.getApplicationContext();
    }

    @Override
    public Page page(FeatureId id, MenuController menu) {
        switch (id) {
            case SETTINGS_CEC: return cec(menu);
            case SOUND_EQ: return equalizer(menu);
            default: return null;
        }
    }

    private Page equalizer(MenuController menu) {
        PeqEngine engine = PeqEngine.get();
        if (equalizer == null && engine != null) equalizer = new PeqPage(app, engine, () -> readEqualizer(menu));
        return equalizer == null ? null : equalizer.page();
    }

    /** The page came on screen: the curve of the sound mode in use, or why there is none. */
    private void readEqualizer(MenuController menu) {
        MenuHost.halThread().execute(() -> {
            Integer mode = null, process = null;
            Boolean dts = null;
            try {
                SoundGmpf g = new SoundGmpf();
                mode = g.soundEffect();
                process = g.soundProcess();
                dts = g.dtsEffects();
            } catch (Exception e) {
                Log.w(Unit.TAG, "equalizer: " + e);
            }
            final Integer m = mode, p = process;
            final Boolean d = dts;
            MenuHost.mainThread().execute(() -> {
                int path = PathSwitch.confirmed();
                String token = SoundSequences.MODES.word(m);
                CharSequence name = token == null ? "" : app.getText(MenuLabels.option(FeatureId.SOUND_MODE, token));
                equalizer.show(m, p, d, path == MediaPath.NONE || path == MediaPath.SPEAKER, name);
                menu.refreshPage(equalizer.page());
            });
        });
    }

    /** The shared HDMI-CEC page (apps/core/lumen-cec) with the stock rows of its driver Mt9681Cec. */
    private Page cec(MenuController menu) {
        if (cec == null) cec = CecPage.of(app, menu, new Mt9681Cec(MenuHost.halThread()));
        return cec;
    }
}
