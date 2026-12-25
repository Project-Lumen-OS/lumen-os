// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

import org.lumen.projector.KeyReceiver;
import org.lumen.projector.R;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;

/**
 * MODULE "screensaver" (v6.2): the "Screensaver" section on the quick panel's All settings page,
 * added through the panel's extension point (registered by {@link DreamLamp#install}), so no panel
 * file is edited. Rows: on/off, start after, screensaver light, turn off after, show (Lumen OS 1.0.1:
 * the living sky or the clock, both ways; it replaces "Use the clock screensaver"; 1.1: also Lumen Home's
 * Gallery and Photos), choose photos (opens the Photos screensaver's page; while it is installed), start screensaver.
 *
 * Main thread. Reads are cheap Settings lookups; every write goes through {@link DreamSettings},
 * which runs it on "lumen-lamp". No HAL call here (the lamp level is applied by DreamLamp while
 * dreaming).
 */
final class DreamPanelRows implements MenuController.Extension {
    private static final String TAG = "LumenDream";

    private Context app;
    private ToggleRow enabled;
    private ChoiceRow delay, light, sleep;
    /** "Show  < Live landscape | Gallery | Photos | Clock >" (DreamDefaults.showChoices: the clock alone without Home). */
    private ChoiceRow show;
    private DreamShown[] showChoices;
    private NavRow startNow;
    private int[] delayMin;
    private int[] lampChoices;
    private long[] sleepMs;

    @Override
    public void addRows(Context c, Page page) {
        app = c.getApplicationContext();
        delayMin = DreamSettings.delayChoicesMin();
        lampChoices = DreamSettings.lampChoices();
        sleepMs = DreamSettings.sleepChoicesMs();

        page.add(new HeaderRow(app, app.getString(R.string.dream_section)));
        enabled = page.add(new ToggleRow(app, app.getString(R.string.dream_enabled), (row, wanted) -> {
            try {
                row.setPending(true);
                DreamSettings.setEnabled(app, wanted, this::refresh);
            } catch (Throwable t) {
                Log.w(TAG, "enabled row: " + t);
            }
        }));
        page.add(new TextRow(app, app.getString(R.string.dream_enabled_summary)));

        CharSequence[] delayLabels = new CharSequence[delayMin.length];
        for (int i = 0; i < delayMin.length; i++) delayLabels[i] = DreamSettings.minutesLabel(app, delayMin[i]);
        delay = page.add(new ChoiceRow(app, app.getString(R.string.dream_delay), delayLabels, (row, i) -> {
            try {
                if (i >= 0 && i < delayMin.length) DreamSettings.setDelayMin(app, delayMin[i], this::refresh);
            } catch (Throwable t) {
                Log.w(TAG, "delay row: " + t);
            }
        }));

        CharSequence[] lightLabels = new CharSequence[lampChoices.length];
        for (int i = 0; i < lampChoices.length; i++) lightLabels[i] = DreamSettings.lampLabel(app, lampChoices[i]);
        light = page.add(new ChoiceRow(app, app.getString(R.string.dream_light), lightLabels, (row, i) -> {
            try {
                if (i >= 0 && i < lampChoices.length) DreamSettings.setLampLevel(app, lampChoices[i]);
            } catch (Throwable t) {
                Log.w(TAG, "light row: " + t);
            }
        }));
        page.add(new TextRow(app, app.getString(R.string.dream_light_summary)));

        CharSequence[] sleepLabels = new CharSequence[sleepMs.length];
        for (int i = 0; i < sleepMs.length; i++) sleepLabels[i] = DreamSettings.sleepLabel(app, sleepMs[i]);
        sleep = page.add(new ChoiceRow(app, app.getString(R.string.dream_sleep_after), sleepLabels, (row, i) -> {
            try {
                if (i >= 0 && i < sleepMs.length) DreamSettings.setSleepMs(app, sleepMs[i], this::refresh);
            } catch (Throwable t) {
                Log.w(TAG, "sleep row: " + t);
            }
        }));

        // the names of Home's screensavers as TvSettings lists them (Lumen Home's labels), the clock as ours
        boolean hasPhotos = DreamSettings.photosInstalled(app);
        showChoices = DreamDefaults.showChoices(DreamSettings.skyInstalled(app), DreamSettings.galleryInstalled(app), hasPhotos);
        CharSequence[] showLabels = new CharSequence[showChoices.length];
        for (int i = 0; i < showChoices.length; i++) showLabels[i] = label(showChoices[i]);
        show = page.add(new ChoiceRow(app, app.getString(R.string.dream_show), showLabels, (row, i) -> {
            try {
                if (i < 0 || i >= showChoices.length) return;
                ComponentName dream = dream(showChoices[i]);
                Log.i(TAG, "panel: show " + dream.flattenToShortString());
                DreamSettings.makeActive(app, dream, this::refresh);
            } catch (Throwable t) {
                Log.w(TAG, "show row: " + t);
            }
        })).setCommitDelay(400);                              // quick LEFT/RIGHT presses: one write
        show.setWraps(true);                                   // named screensavers go round, the times above stop
        if (hasPhotos) {
            page.add(new NavRow(app, app.getString(R.string.dream_photos_choose), () -> {   // usable while off too
                try {
                    Log.i(TAG, "panel: choose photos");
                    DreamSettings.openPhotos(app);
                } catch (Throwable t) {
                    Log.w(TAG, "choose photos row: " + t);
                }
            }));
        }
        startNow = page.add(new NavRow(app, app.getString(R.string.dream_start_now), () -> {
            try {
                if (!KeyReceiver.isSetupComplete(app)) {
                    Log.i(TAG, "setup not complete: start screensaver ignored");
                    return;
                }
                DreamSettings.startNow(app);
            } catch (Throwable t) {
                Log.w(TAG, "start now row: " + t);
            }
        })).setChevron(false);
        refresh();
    }

    @Override
    public void onPageShown() {
        refresh();
    }

    private void refresh() {
        if (app == null || enabled == null) return;
        try {
            boolean on = DreamSettings.isEnabled(app);
            enabled.setPending(false);
            enabled.setChecked(on);
            delay.setSelected(indexOf(delayMin, DreamSettings.getDelayMin(app)));
            light.setSelected(indexOf(lampChoices, DreamSettings.lampLevel()));
            long ms = DreamSettings.getSleepMs(app);
            int si = -1;
            for (int i = 0; i < sleepMs.length; i++) if (sleepMs[i] == ms || (sleepMs[i] < 0 && ms < 0)) si = i;
            sleep.setSelected(si);
            light.setRowEnabled(on);
            show.setSelected(DreamDefaults.indexOf(showChoices, DreamSettings.shown(app)));  // another dream: "—"
            show.setRowEnabled(on);
            if (startNow != null) startNow.setRowEnabled(on);   // startNow() does nothing while off
        } catch (Throwable t) {
            Log.w(TAG, "screensaver rows: " + t);
        }
    }

    private CharSequence label(DreamShown d) {
        switch (d) {
            case SKY: return DreamSettings.skyLabel(app);
            // listed only while installed, so Home's label is there; the row's own name if it went meanwhile
            case GALLERY: return DreamSettings.dreamLabel(app, DreamSettings.GALLERY, app.getString(R.string.lumen_gallery));
            case PHOTOS: return DreamSettings.dreamLabel(app, DreamSettings.PHOTOS, app.getString(R.string.dream_photos_choose));
            default: return app.getString(R.string.dream_label);
        }
    }

    private static ComponentName dream(DreamShown d) {
        switch (d) {
            case SKY: return DreamSettings.SKY;
            case GALLERY: return DreamSettings.GALLERY;
            case PHOTOS: return DreamSettings.PHOTOS;
            default: return DreamSettings.CLOCK;
        }
    }

    private static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return -1;
    }
}
