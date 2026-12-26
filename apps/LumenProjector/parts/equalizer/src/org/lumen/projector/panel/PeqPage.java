// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;

import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.EqBandsRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;

/**
 * The equalizer in the menu, built from what the projector's equalizer can do ({@link PeqProfile}): the presets, and
 * where the user can draw a curve also its bands, the way back to Flat and a line that says what is saved or why nothing
 * can be changed. A page with presets only has no such line, so its row is not there while the equalizer cannot work.
 */
final class PeqPage {
    private static final String[] PRESETS = {"eq_preset_flat", "eq_preset_bass", "eq_preset_voice", "eq_preset_night", "eq_preset_custom"};
    /** The user holds an arrow: a preset is taken when it stays for this long. */
    private static final long COMMIT_MS = 300;
    private static final long NOTE_GAP_MS = 2_000;

    private final Context app;
    private final PeqEngine eq;
    private final Page page;
    private final ChoiceRow preset;
    /** Only with a curve of the user's own. */
    private TextRow hint;
    private EqBandsRow bands;
    private NavRow reset;
    /** The sound mode whose curve the page shows and changes, -1 while nothing can be changed. */
    private int mode = -1;
    private long notedAt = -NOTE_GAP_MS;

    /** {@code read}: the page is on screen and wants {@link #show}. */
    PeqPage(Context app, PeqEngine eq, Runnable read) {
        this.app = app;
        this.eq = eq;
        page = new Page(text(app, "eq_title"));
        page.setOnShown(read);
        if (eq.profile.own()) hint = page.add(new TextRow(app, ""));
        CharSequence[] names = new CharSequence[eq.profile.choices()];
        for (int i = 0; i < names.length; i++) names[i] = text(app, PRESETS[i]);
        preset = page.add(new ChoiceRow(app, text(app, eq.profile.own() ? "eq_preset" : "eq_title"), names, (row, i) -> choose(i)));
        preset.setCommitDelay(COMMIT_MS);
        preset.setWraps(true);
        if (eq.profile.own()) addCurve();
        show(-1, false, "");
    }

    /** The text resource that names a preset, {@link PeqProfile#custom} included. */
    static String name(int preset) { return PRESETS[preset]; }

    /** The name of the preset of sound mode {@code mode}, a string resource; null while the equalizer cannot work. */
    static String preset(Integer mode, Integer process, Boolean dts) {
        PeqEngine e = PeqEngine.get();
        if (e == null || mode == null || !e.profile.hasMode(mode)) return null;
        return SoundState.eqUsable(process, dts) ? name(e.setting(mode).preset) : null;
    }

    /** What its row says: {@link #preset}, that DTS has the equalizer, or null. */
    static String value(Context c, Integer mode, Integer process, Boolean dts) {
        String preset = preset(mode, process, dts);
        return preset != null ? text(c, preset) : SoundState.dtsStored(process, dts) ? text(c, "eq_off_dts") : null;
    }

    /**
     * The page after a read of the sound process, the DTS switch and the sound mode, on a projector with a curve for every mode: the
     * line above the rows says for what the curve is saved, or why there is none. {@code speaker}: the sound does not go elsewhere;
     * {@code modeName}: of {@code mode}.
     */
    void show(Integer mode, Integer process, Boolean dts, boolean speaker, CharSequence modeName) {
        int now = mode != null && eq.profile.hasMode(mode) ? mode : -1;
        boolean works = SoundState.eqUsable(process, dts);
        String line;
        if (SoundState.dtsStored(process, dts)) line = text(app, "eq_dts_note");
        else if (!works) line = text(app, "sound_unknown_hint");
        else if (now < 0) line = text(app, "eq_no_mode");
        else if (!speaker) line = text(app, "eq_speaker_only");
        else line = String.format(text(app, "eq_hint_mode"), modeName);
        show(now, works, line);
    }

    Page page() { return page; }

    private void addCurve() {
        PeqProfile p = eq.profile;
        String[] labels = new String[p.bands()];
        for (int b = 0; b < labels.length; b++) labels[b] = p.bandLabel(b);
        bands = page.add(new EqBandsRow(app, labels, p.lowest(), p.highest(), new EqBandsRow.Listener() {
            @Override public int onChange(EqBandsRow row, int band, int wanted) {
                int[] v = row.getValues();
                int old = v[band];
                v[band] = wanted;
                if (wanted > old && !p.allowed(v)) {
                    note("eq_limit");
                    return old;
                }
                preset.setSelected(p.match(v));
                return wanted;
            }

            @Override public void onLimit(EqBandsRow row, int band, boolean up) {
                if (up && band == 0) note("eq_bass_limit");             // the one band that ends before the others
            }

            @Override public void onCommit(EqBandsRow row) {
                if (mode < 0) return;
                eq.draw(mode, row.getValues());
                preset.setSelected(eq.setting(mode).preset);
            }
        }));
        bands.setFormatter(v -> PeqProfile.label(v) + " " + text(app, "eq_db"));
        bands.setHints(text(app, "eq_hint_select"), text(app, "eq_hint_adjust"));
        reset = page.add(new NavRow(app, text(app, "eq_reset"), () -> {
            if (mode < 0) return;
            eq.draw(mode, new int[p.bands()]);
            values();
            Notify.show(app, text(app, "eq_title"), text(app, "eq_reset_done"));
        }));
        reset.setChevron(false);
    }

    private void choose(int i) {
        if (mode < 0) return;
        eq.choose(mode, i);
        if (bands != null) bands.setValues(eq.setting(mode).curve());
    }

    private void note(String text) {
        long now = SystemClock.uptimeMillis();
        if (now - notedAt < NOTE_GAP_MS) return;
        notedAt = now;
        Notify.show(app, text(app, "eq_title"), text(app, text));
    }

    /**
     * After every read. {@code now}: the sound mode, -1 without one that has a curve; {@code usable}: the equalizer works
     * now; {@code why}: the line above the rows. What the user is changing at this moment stays as it is.
     */
    void show(int now, boolean usable, CharSequence why) {
        boolean can = usable && now >= 0;
        if (!SoundState.eqKeepRows(now, mode, bands != null && bands.isBusy(), preset.isCommitPending())) {
            mode = can ? now : -1;
            values();
        }
        preset.setRowEnabled(can);
        if (bands == null) {
            preset.setVisibility(can ? View.VISIBLE : View.GONE);
            return;
        }
        bands.setRowEnabled(can);
        reset.setRowEnabled(can);
        hint.setText(why);
    }

    private void values() {
        PeqEngine.Setting s = mode < 0 ? null : eq.setting(mode);
        preset.setSelected(s == null ? -1 : s.preset);
        if (bands != null) bands.setValues(s == null ? null : s.curve());
    }

    private static String text(Context c, String name) {
        return c.getString(c.getResources().getIdentifier(name, "string", c.getPackageName()));
    }
}
