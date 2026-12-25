// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.cec.CecPage;
import org.lumen.projector.cec.CecPolicyDriver;
import org.lumen.projector.ui.Page;

/**
 * The pages of a gmpf projector that are shown inside the shared menu: the professional picture settings (ProPicture), HDMI-CEC
 * (CecPage) and the equalizer of the sound mode in use (PeqPage). Built once for each menu, on first use.
 */
public final class GmpfMenuPages implements MenuController.Pages {
    private final Context app;
    private final GmpfFeatures dev;
    private MenuController menu;
    private ProPicture picture;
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
            case PICTURE_PRO: return picture();
            case SETTINGS_CEC: return cec();
            case SOUND_EQ: return equalizer();
            default: return null;
        }
    }

    private Page picture() {
        if (picture == null) {
            picture = new ProPicture(app, dev.prefs, new ProPicture.Host() {
                @Override public void push(Page p) { menu.push(p); }

                @Override public void confirm(int title, CharSequence text, int ok, Runnable then) { menu.confirm(title, text, ok, then); }
            });
        }
        return picture.page;
    }

    private Page cec() {
        if (cec == null) {
            cec = CecPage.build(app, new CecPage.Host() {
                @Override public void refreshPage(Page p) { menu.refreshPage(p); }

                @Override public void closeThen(Runnable r) { menu.closeThen(r); }

                @Override public void openHdmiOptions() { menu.showHdmiPage(); }

                @Override public boolean setupDone(String what) { return menu.setupDone(what); }
            }, new CecPolicyDriver());
        }
        return cec;
    }

    // ================================================================== equalizer

    /** The name of the preset of the sound mode in use, a string resource; null while the equalizer cannot work. */
    static String preset(Snapshot in) {
        PeqEngine e = PeqEngine.get();
        if (e == null || in.soundEffect == null || !e.profile.hasMode(in.soundEffect)) return null;
        return SoundState.eqUsable(in.soundProcess, in.dts) ? PeqPage.name(e.setting(in.soundEffect).preset) : null;
    }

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
        int mode = in != null && in.soundEffect != null && PeqEngine.get().profile.hasMode(in.soundEffect) ? in.soundEffect : -1;
        boolean works = in != null && SoundState.eqUsable(in.soundProcess, in.dts);
        equalizer.show(mode, works, hint(in, works, mode));
        menu.refreshPage(equalizer.page());
    }

    private String hint(Snapshot in, boolean works, int mode) {
        if (in == null) return dev.text("toast_not_ready");
        if (SoundState.dtsStored(in.soundProcess, in.dts)) return dev.text("eq_dts_note");
        if (!works) return dev.text("sound_unknown_hint");
        if (mode < 0) return dev.text("eq_no_mode");
        if (in.pathReported && in.path != GmpfRules.SPEAKER) return dev.text("eq_speaker_only");
        return dev.text("eq_hint_mode", dev.text(GmpfRules.soundName(mode)));
    }
}
