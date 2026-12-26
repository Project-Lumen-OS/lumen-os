// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.cec.CecPage;
import org.lumen.projector.cec.CecSwitches;
import org.lumen.projector.ui.Page;

/**
 * The pages of a gmpf projector that are shown inside the shared menu: HDMI-CEC (CecPage) and the equalizer of the sound mode in
 * use (PeqPage). Built once for each menu, on first use.
 */
public final class GmpfMenuPages implements MenuController.Pages {
    private final Context app;
    private final GmpfFeatures dev;
    private MenuController menu;
    private Page cec;
    private PeqPage equalizer;

    public GmpfMenuPages(Context c, GmpfFeatures dev) {
        app = c.getApplicationContext();
        this.dev = dev;
        dev.onRead(this::showEqualizer);
    }

    @Override public Page page(FeatureId id, MenuController menu) {
        this.menu = menu;
        switch (id) {
            case SETTINGS_CEC: return cec();
            case SOUND_EQ: return equalizer();
            default: return null;
        }
    }

    private Page cec() {
        if (cec == null) cec = CecPage.of(app, menu, new CecSwitches());
        return cec;
    }

    // ================================================================== equalizer

    /** The name of the preset of the sound mode in use, a string resource; null while the equalizer cannot work. */
    static String preset(Snapshot in) { return PeqPage.preset(in.soundEffect, in.soundProcess, in.dts); }

    private Page equalizer() {
        if (equalizer == null) {
            PeqEngine e = PeqEngine.get();
            if (e == null) return null;
            equalizer = new PeqPage(app, e, () -> menu.refresh());
            showEqualizer(dev.last());
        }
        return equalizer.page();
    }

    /** After every read: the curve of the sound mode in use, or why there is none. */
    private void showEqualizer(Snapshot in) {
        if (equalizer == null) return;
        if (in == null) {
            equalizer.show(-1, false, dev.text("toast_not_ready"));
        } else {
            boolean speaker = !in.pathReported || in.path == GmpfRules.SPEAKER;
            equalizer.show(in.soundEffect, in.soundProcess, in.dts, speaker, in.soundEffect == null ? "" : dev.text(GmpfRules.soundName(in.soundEffect)));
        }
        menu.refreshPage(equalizer.page());
    }
}
