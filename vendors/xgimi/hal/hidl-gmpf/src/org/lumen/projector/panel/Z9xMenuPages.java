// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.menu.FeatureId;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.ui.Page;

/**
 * Z9X: the device pages shown INSIDE the shared menu (MenuController.Pages), the ones the Z9X
 * 1.0.10 quick panel had: the professional picture pages (ProPicture), HDMI-CEC
 * (CecPage) and the equalizer of the current sound mode (PeqPage). Built once per menu (the menu is rebuilt on a locale
 * change).
 */
public final class Z9xMenuPages implements MenuController.Pages {
    private final Context app;
    private final SharedPreferences prefs;
    private final HidlFeatures dev;
    private MenuController menu;
    private ProPicture pro;
    private Page cec;
    private PeqPage eq;

    public Z9xMenuPages(Context c, HidlFeatures dev) {
        app = c.getApplicationContext();
        prefs = app.getSharedPreferences(QuickPanel.PREFS, Context.MODE_PRIVATE);
        this.dev = dev;
        dev.setEqListener(this::applyEq);
    }

    private String named(String name) { return dev.text(name); }

    @Override public Page page(FeatureId id, MenuController m) {
        menu = m;
        switch (id) {
            case PICTURE_PRO: return pro().page;
            case SETTINGS_CEC: return cec();
            case SOUND_EQ: return eq();
            default: return null;
        }
    }

    // ================================================================== expert picture, CEC, fit
    private ProPicture pro() {
        if (pro == null) {
            pro = new ProPicture(app, prefs, new ProPicture.Host() {
                @Override public void push(Page pg) { if (menu != null) menu.push(pg); }
                @Override public void confirm(int titleRes, CharSequence msg, int okRes, Runnable onOk) {
                    if (menu != null) menu.confirm(titleRes, msg, okRes, onOk);
                }
            });
        }
        return pro;
    }

    private Page cec() {
        if (cec == null) {
            cec = org.lumen.projector.cec.CecPage.build(app, new org.lumen.projector.cec.CecPage.Host() {
                @Override public void refreshPage(Page page) { if (menu != null) menu.refreshPage(page); }
                @Override public void closeThen(Runnable r) { if (menu != null) menu.closeThen(r); }
                @Override public void openHdmiOptions() { if (menu != null) menu.showHdmiPage(); }
                @Override public boolean setupDone(String what) { return menu == null || menu.setupDone(what); }
            }, new org.lumen.projector.cec.CecPolicyDriver());
        }
        return cec;
    }

    // ================================================================== equalizer
    /** The text that names the preset of the current sound mode while the equalizer works, else null. */
    static String eqPresetLabel(HidlMenuRules.In in) {
        PeqEngine eq = PeqEngine.get();
        if (eq == null || in == null || in.soundEffect == null || !eq.profile.hasMode(in.soundEffect)) return null;
        return SoundState.eqUsable(in.soundProcess, in.dtsOn) ? PeqPage.name(eq.setting(in.soundEffect).preset) : null;
    }

    private Page eq() {
        if (eq != null) return eq.page();
        PeqEngine engine = PeqEngine.get();
        if (engine == null) return null;
        eq = new PeqPage(app, engine, () -> { if (menu != null) menu.refresh(); });
        applyEq(dev.last());
        return eq.page();
    }

    /** Main thread, after every read: the curve of the current sound mode, or why there is none. */
    private void applyEq(HidlMenuRules.In in) {
        if (eq == null) return;
        int mode = in != null && in.soundEffect != null && PeqEngine.get().profile.hasMode(in.soundEffect) ? in.soundEffect : -1;
        boolean harman = in != null && SoundState.eqUsable(in.soundProcess, in.dtsOn);
        String why;
        if (in == null) why = named("toast_not_ready");
        else if (SoundState.dtsStored(in.soundProcess, in.dtsOn)) why = named("eq_dts_note");
        else if (!harman) why = named("sound_unknown_hint");
        else if (mode < 0) why = named("eq_no_mode");
        else if (in.soundPathActive && in.soundPath != HidlMenuRules.SPEAKER_PATH) why = named("eq_speaker_only");
        else why = dev.text("eq_hint_mode", named(HidlMenuRules.soundLabelRes(mode)));
        eq.show(mode, harman, why);
        if (menu != null) menu.refreshPage(eq.page());
    }
}
