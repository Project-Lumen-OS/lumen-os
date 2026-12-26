// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;
import android.view.View;

import org.lumen.menu.FeatureId;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.cec.CecPage;
import org.lumen.projector.cec.CecSwitches;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;

/**
 * Play 6 (dragon_healthy): the device pages shown INSIDE the shared menu (MenuController.Pages
 * section 8). They carry the Play 6 rows the module has no id for, with the calls and rules of the old Play 6 panel:
 *  - sound.eq: the equalizer of the built-in speaker (PeqPage), only while it can work;
 *  - settings.ambient_speaker (pending in menu.json until the module has the id): the stock ambient speaker page;
 *  - settings.cec: the shared HDMI-CEC page (apps/core/lumen-cec).
 * Built once per menu (ProjectorMenu drops the menu, and these pages with it, when its window closes); the menu's pages API
 * (R6) for repaint, close and the setup gate. Main thread; every HAL call on p6-hal through
 * Hal.query.
 */
final class Play6MenuPages implements MenuController.Pages {
    private static final String TAG = "LumenMenu";
    private static final long CHOICE_COMMIT_MS = 500;

    private final Context app;
    /** The menu these pages belong to (MenuController.Pages: given with every page call). */
    private MenuController menu;
    private Page speaker, cec;
    private PeqPage eq;
    private Play6Snapshot snap = new Play6Snapshot();

    // ambient speaker
    private NavRow spkOn;
    private ChoiceRow ambColor, ambEffect, ambLevel, lidRow;
    private TextRow ambDesc;

    Play6MenuPages(Context c) { app = c.getApplicationContext(); }

    @Override
    public Page page(FeatureId id, MenuController menu) {
        this.menu = menu;
        switch (id) {
            case SOUND_EQ: return eq();
            case SETTINGS_AMBIENT_SPEAKER: return speaker();
            case SETTINGS_CEC: return cec();
            default: return null;                     // input, mirroring and the rest: Play6Features.open
        }
    }

    private String s(int res) { return app.getString(res); }

    private static CharSequence[] labels(Context c, int... res) {
        CharSequence[] out = new CharSequence[res.length];
        for (int i = 0; i < res.length; i++) out[i] = c.getString(res[i]);
        return out;
    }

    private static void visible(View v, boolean show) {
        if (v != null) v.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    // ================================================================== reads and writes

    private void refresh(int parts) {
        Hal.query((g, g2) -> Play6Snapshot.read(g, g2, parts), v -> {
            snap = v == null || !Hal.isReady() ? new Play6Snapshot() : v;
            apply();
        });
    }

    /** A user change on p6-hal, then {@code parts} read back. */
    private void change(String what, int parts, Hal.Task t) {
        if (!Hal.isReady()) { Ui.toast(app, R.string.toast_not_ready); return; }
        boolean queued = Hal.run((g, g2) -> {
            try {
                t.run(g, g2);
                Log.i(TAG, what);
            } catch (Throwable e) {
                Log.w(TAG, what + ": " + e);
                Ui.main().post(() -> Ui.toast(app, R.string.toast_failed));
            }
        });
        if (!queued) Ui.toast(app, R.string.toast_not_ready);
        refresh(parts);
    }

    private void apply() {
        if (eq != null) applyEq();
        if (speaker != null) applySpeaker();
        if (menu != null) menu.refreshPage(null);
    }

    // ================================================================== sound.eq

    private Page eq() {
        PeqEngine engine = PeqEngine.get();
        if (eq == null && engine != null) eq = new PeqPage(app, engine, () -> refresh(Play6Snapshot.SOUND));
        return eq == null ? null : eq.page();
    }

    private void applyEq() { eq.show(0, Hal.isReady() && Boolean.TRUE.equals(snap.eqOk), null); }

    // ================================================================== HDMI-CEC

    private Page cec() {
        if (cec == null) cec = CecPage.of(app, menu, new CecSwitches());
        return cec;
    }

    // ================================================================== the ambient speaker

    private Page speaker() {
        if (speaker != null) return speaker;
        Page p = new Page(s(R.string.p6_spk_page));
        spkOn = p.add(new NavRow(app, s(R.string.p6_ambsp_on), () -> {
            if (menu == null || !menu.setupDone("ambient speaker")) return;
            menu.closeThen(() -> org.lumen.projector.speaker.SpeakerMode.openAmbient(app));
        }).setChevron(false));
        ambColor = p.add(new P6ChoiceRow(app, s(R.string.p6_amb_color), labels(app, R.string.p6_amb_c_orange,
                R.string.p6_amb_c_blue, R.string.p6_amb_c_yellow, R.string.p6_amb_c_green, R.string.p6_amb_c_pink,
                R.string.p6_amb_c_purple, R.string.p6_amb_c_colorful, R.string.p6_amb_c_none),
                (row, i) -> org.lumen.projector.ambient.AmbientChoice.setColor(app, i)));
        ambEffect = p.add(new P6ChoiceRow(app, s(R.string.p6_amb_effect), labels(app, R.string.p6_amb_e_standard,
                R.string.p6_amb_e_always, R.string.p6_amb_e_rhythm),
                (row, i) -> org.lumen.projector.ambient.AmbientChoice.setMode(app, i)));
        CharSequence[] levels = new CharSequence[11];
        levels[0] = s(R.string.p6_amb_level_same);
        for (int i = 1; i <= 10; i++) levels[i] = Integer.toString(i);
        ambLevel = p.add(new P6ChoiceRow(app, s(R.string.p6_amb_level), levels,
                (row, i) -> org.lumen.projector.ambient.AmbientChoice.setLevel(app, i)));
        ambLevel.setCommitDelay(CHOICE_COMMIT_MS);
        ambColor.setWraps(true);                     // named colours and effects go round, the level stops
        ambEffect.setWraps(true);
        lidRow = p.add(new P6ChoiceRow(app, s(R.string.p6_lid), labels(app, R.string.p6_lid_off, R.string.p6_lid_speaker),
                (row, i) -> {
                    if (snap.slideFunc == null || i < 0 || i > 1) { refresh(Play6Snapshot.AMBIENT); return; }
                    change("IGmpf2 69 slide function " + i, Play6Snapshot.AMBIENT, (g, g2) -> {
                        if (!g2.setSlideFunction(i)) throw new IllegalStateException("IGmpf2 69 returned false");
                    });
                }));
        lidRow.setCommitDelay(CHOICE_COMMIT_MS);
        ambDesc = p.add(new TextRow(app, s(R.string.p6_amb_desc_one)));
        for (View v : new View[] {spkOn, ambColor, ambEffect, ambLevel, lidRow, ambDesc}) v.setVisibility(View.GONE);
        p.setOnShown(() -> refresh(Play6Snapshot.ROOT | Play6Snapshot.AMBIENT));
        speaker = p;
        return p;
    }

    /** The speaker rows with the image's A2DP sink role, the light rows while IGmpf2 71 reads true, the lid row once 70 read. */
    private void applySpeaker() {
        boolean ok = Hal.isReady();
        boolean amb = ok && snap.gmpf2 && Hal.hasGmpf2() && Boolean.TRUE.equals(snap.ambientOk);
        boolean spk = ok && org.lumen.projector.speaker.SpeakerMode.supported();
        visible(spkOn, spk || amb);
        visible(ambDesc, spk || amb);
        for (View v : new View[] {ambColor, ambEffect, ambLevel}) visible(v, amb);
        ambColor.setSelected(org.lumen.projector.ambient.AmbientChoice.colorIndex(app));
        ambEffect.setSelected(org.lumen.projector.ambient.AmbientChoice.modeIndex(app));
        ambLevel.setSelected(org.lumen.projector.ambient.AmbientChoice.level(app));
        Integer lid = amb ? snap.slideFunc : null;
        visible(lidRow, lid != null);
        if (lid != null) lidRow.setSelected(lid == 0 ? 0 : 1);
    }
}
