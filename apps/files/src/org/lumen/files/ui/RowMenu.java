// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;

import org.lumen.files.R;
import org.lumen.files.model.Entry;
import org.lumen.files.model.Fs;
import org.lumen.files.model.Kind;
import org.lumen.files.model.LocalFs;
import org.lumen.files.model.Transfer;
import org.lumen.files.model.TransferOp;
import org.lumen.files.open.ApkFiles;
import org.lumen.ui.page.Ask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** The panel of a held OK on a file or a folder: everything that can be done with it, and its details. */
final class RowMenu {
    /** What the screen does with a row itself. */
    interface Acts {
        void open(Entry e);

        void pick(Entry e);

        void clip(TransferOp op, Fs fs, List<Entry> items);
    }

    private final Context mContext;
    private final Handler mMain;
    private final ExecutorService mIo;
    private final Words mWords;
    private final Browser mBrowser;
    private final Sheet mSheet;
    private final Ask mCard;
    private final OpenFile mOpen;
    private final FileChanges mChanges;
    private final Acts mActs;

    RowMenu(Context c, Handler main, ExecutorService io, Words words, Browser b, Sheet sheet, Ask card, OpenFile open, FileChanges changes, Acts acts) {
        mContext = c;
        mMain = main;
        mIo = io;
        mWords = words;
        mBrowser = b;
        mSheet = sheet;
        mCard = card;
        mOpen = open;
        mChanges = changes;
        mActs = acts;
    }

    void show(Entry e) {
        Fs fs = mBrowser.fsOf(e);
        if (fs == null) return;
        List<Entry> it = Collections.singletonList(e);
        boolean app = e.kind == Kind.APK;
        List<Sheet.Action> a = new ArrayList<>();
        a.add(action(app ? R.drawable.lumen_ic_install : Words.icon(e.kind), app ? R.string.files_install : R.string.files_menu_open, () -> mActs.open(e)));
        if (!e.dir() && !app) a.add(action(R.drawable.lumen_ic_open_with, R.string.files_open_with, () -> mOpen.choose(fs, e)));
        if (FileChanges.unpacks(fs, e)) a.add(action(R.drawable.lumen_ic_unarchive, R.string.files_unpack, () -> mChanges.unpack(fs, e)));
        a.add(action(R.drawable.lumen_ic_checkbox_on, R.string.files_select, () -> mActs.pick(e)));
        a.add(action(R.drawable.lumen_ic_copy, R.string.files_copy, () -> mActs.clip(TransferOp.COPY, fs, it)));
        if (fs.writable()) {
            a.add(action(R.drawable.lumen_ic_move_to, R.string.files_move, () -> mActs.clip(TransferOp.MOVE, fs, it)));
            a.add(action(R.drawable.lumen_ic_edit, R.string.files_rename, () -> mChanges.rename(fs, e)));
            a.add(action(R.drawable.lumen_ic_delete, R.string.files_delete, () -> mChanges.delete(fs, it)));
        }
        a.add(action(R.drawable.lumen_ic_info, R.string.files_details, () -> details(fs, e)));
        mSheet.show(e.name, mWords.kind(e.kind) + (!e.dir() && e.size > 0 ? ", " + mWords.size(e.size) : ""), a);
    }

    private Sheet.Action action(int icon, int label, Runnable then) {
        return new Sheet.Action(icon, mContext.getString(label), then);
    }

    // ------------------------------------------------------------------ details

    private void details(Fs fs, Entry e) {
        List<CharSequence[]> rows = new ArrayList<>();
        fact(rows, R.string.files_d_name, e.name);
        fact(rows, R.string.files_d_type, mWords.kind(e.kind) + (e.dir() || e.kind == Kind.APK ? "" : ", " + OpenFile.mime(e)));
        final int sizeRow = rows.size();
        fact(rows, R.string.files_d_size, e.dir() ? mContext.getString(R.string.files_d_counting) : mWords.size(Math.max(0, e.size)));
        if (e.modified > 0) fact(rows, R.string.files_d_date, mWords.dateAndTime(e.modified));
        fact(rows, R.string.files_d_where, e.where.isEmpty() ? String.join(" / ", mBrowser.nav.crumbs()) : e.where);
        if (e.kind == Kind.APK && fs instanceof LocalFs) app(rows, new File(e.path), fs.parent(e.path));
        mCard.info(e.name, rows.toArray(new CharSequence[0][]), mContext.getString(R.string.files_close));
        if (e.dir()) count(fs, e, sizeRow);
    }

    private void fact(List<CharSequence[]> rows, int name, CharSequence value) {
        rows.add(new CharSequence[] { mContext.getString(name), value });
    }

    /** What an app says of itself, and whether it is on the projector already. */
    private void app(List<CharSequence[]> rows, File apk, String folder) {
        PackageManager pm = mContext.getPackageManager();
        ApkFiles.Entry a = ApkFiles.read(pm, apk, new File(folder == null ? "/" : folder));
        if (a == null) return;
        fact(rows, R.string.files_d_app, a.label);
        fact(rows, R.string.files_d_package, a.pkg);
        fact(rows, R.string.files_d_version, a.versionName);
        fact(rows, R.string.files_d_installed, mContext.getString(a.installed ? R.string.usb_update : R.string.usb_new));
    }

    /** The size of a folder comes when it is counted. */
    private void count(Fs fs, Entry e, int row) {
        final int seq = mBrowser.seq();
        mIo.execute(() -> {
            String size;
            try {
                size = mWords.size(Transfer.bytes(fs, e));
            } catch (IOException x) {
                size = "";
            }
            final String s = size;
            mMain.post(() -> {
                if (mBrowser.current(seq) && mCard.shown()) mCard.value(row, s);
            });
        });
    }
}
