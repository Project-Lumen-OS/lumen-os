// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.text.format.DateFormat;

import org.lumen.home.App;
import org.lumen.home.R;
import org.lumen.home.data.BackupPlaces;
import org.lumen.home.ui.ContextPanel;
import org.lumen.home.ui.ListPanel;
import org.lumen.ui.TvFocus;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Predicate;

/**
 * The page Backup of Customize Home: the quick menu, All settings and Home's layout are saved to a USB drive or to Downloads,
 * brought back, or put back to how they came ({@link BackupPlaces}, on the io thread).
 */
final class BackupMenu {
    private static final String PAGE = "backup";

    private final Activity mActivity;
    private final App mApp;
    private final Handler mMain;
    private final ContextPanel mPanel;
    private final HomeContent mContent;

    BackupMenu(Activity a, App app, Handler main, ContextPanel panel, HomeContent content) {
        mActivity = a;
        mApp = app;
        mMain = main;
        mPanel = panel;
        mContent = content;
    }

    void open() {
        read(false);
    }

    /** What there is to save to and to restore; {@code again}: the page is shown already and takes the new rows. */
    private void read(boolean again) {
        final Context c = mActivity.getApplicationContext();
        mApp.io().post(() -> {
            List<BackupPlaces.Place> places = BackupPlaces.places(c);
            List<BackupPlaces.Found> found = BackupPlaces.found(c);
            mMain.post(() -> {
                if (!mPanel.isOpen() || again && !mPanel.showing(PAGE)) return;
                ArrayList<ListPanel.Item> it = rows(places, found);
                if (again) mPanel.update(it);
                else mPanel.push(mActivity.getString(R.string.hs_backup), null, it, PAGE);
            });
        });
    }

    private ArrayList<ListPanel.Item> rows(List<BackupPlaces.Place> places, List<BackupPlaces.Found> found) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(ListPanel.Item.info(R.drawable.ic_info, mActivity.getString(R.string.bk_note)));
        for (BackupPlaces.Place p : places) {
            it.add(ListPanel.Item.action(p.usb ? org.lumen.icons.R.drawable.lumen_ic_usb : org.lumen.icons.R.drawable.lumen_ic_storage,
                    mActivity.getString(R.string.bk_save, p.label), () -> save(p)).tag("bk:save:" + (p.usb ? "usb" : "local")));
        }
        if (found.isEmpty()) it.add(ListPanel.Item.info(org.lumen.icons.R.drawable.lumen_ic_restore, mActivity.getString(R.string.bk_none)));
        for (BackupPlaces.Found f : found) {
            String what = mActivity.getString(R.string.bk_restore, f.place.label);
            String when = DateFormat.getMediumDateFormat(mActivity).format(new Date(f.modified)) + " "
                    + DateFormat.getTimeFormat(mActivity).format(new Date(f.modified));
            it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_restore, what,
                    () -> confirm(what, R.string.bk_restore_go, c -> BackupPlaces.restore(c, f.backup), R.string.bk_restored)).value(when).tag("bk:restore"));
        }
        String reset = mActivity.getString(R.string.bk_reset);
        it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_delete, reset,
                () -> confirm(reset, R.string.bk_reset_go, BackupPlaces::reset, R.string.bk_reset_done)).tag("bk:reset"));
        return it;
    }

    /** Saves the backup; the page stays and offers the new file for a restore. */
    private void save(BackupPlaces.Place p) {
        final Context c = mActivity.getApplicationContext();
        mApp.io().post(() -> {
            boolean ok = BackupPlaces.save(c, p);
            mMain.post(() -> {
                TvFocus.toast(mActivity, ok ? mActivity.getString(R.string.bk_saved, p.label) : mActivity.getString(R.string.bk_failed), true);
                read(true);
            });
        });
    }

    /** A step that overwrites the user's menus: the panel starts on Cancel. After {@code go} Home is laid out anew and {@code done} is said, when {@code write} did all of it. */
    private void confirm(String title, int go, Predicate<Context> write, int done) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(ListPanel.Item.action(mActivity, R.drawable.ic_close, R.string.cancel, mPanel::pop).tag("confirm:cancel"));
        it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_check, go, () -> {
            mPanel.close();
            final Context c = mActivity.getApplicationContext();
            mApp.io().post(() -> {
                boolean all = write.test(c);
                mMain.post(() -> {
                    TvFocus.toast(mActivity, all ? done : R.string.bk_not_done, true);
                    mContent.relayout();
                });
            });
        }).tag("confirm:go"));
        mPanel.push(title, null, it);
    }
}
