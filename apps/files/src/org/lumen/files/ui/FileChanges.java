// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import org.lumen.files.R;
import org.lumen.files.model.Archive;
import org.lumen.files.model.ArchiveFormat;
import org.lumen.files.model.Clip;
import org.lumen.files.model.Entry;
import org.lumen.files.model.Fs;
import org.lumen.files.model.LocKind;
import org.lumen.files.model.NameProblem;
import org.lumen.files.model.Names;
import org.lumen.files.model.Nav;
import org.lumen.files.model.Outcome;
import org.lumen.files.model.Transfer;
import org.lumen.files.model.TransferOp;
import org.lumen.ui.TvFocus;
import org.lumen.ui.page.Ask;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/** What changes the files on a drive, each after its question or with its name: a new folder, a new name, delete, paste, unpack. */
final class FileChanges {
    /** Left free on a drive that an archive is unpacked to. */
    private static final long ROOM_MARGIN = 64L << 20;

    private final Context mContext;
    private final Handler mMain;
    private final ExecutorService mIo;
    private final Words mWords;
    private final Browser mBrowser;
    private final Ask mCard;
    private final Jobs mJobs;

    FileChanges(Context c, Handler main, ExecutorService io, Words words, Browser b, Ask card, Jobs jobs) {
        mContext = c;
        mMain = main;
        mIo = io;
        mWords = words;
        mBrowser = b;
        mCard = card;
        mJobs = jobs;
    }

    private String text(int id, Object... values) {
        return mContext.getString(id, values);
    }

    // ------------------------------------------------------------------ names

    /** Asks for a name until it is one that can be had; {@code same}: the row's own, which it may keep. */
    private void askName(int title, String now, int ok, String same, int selected, Consumer<String> then) {
        mCard.form(text(title), null, new Ask.Field[] { new Ask.Field(text(R.string.net_name), now, "") }, text(ok), text(R.string.files_cancel), v -> {
            String n = v[0].trim();
            NameProblem p = n.equals(same) ? null : Names.check(n, x -> !x.equalsIgnoreCase(same) && mBrowser.taken(x));
            if (p != null) return mWords.problem(p);
            mCard.hide();
            if (!n.equals(same)) then.accept(n);
            return null;
        });
        mCard.select(selected);
    }

    /** A change that takes no time worth a card: {@code focus} is the row that it is about afterwards, or {@code failed} when it was not done. */
    private void change(Callable<Boolean> c, String focus, String failed) {
        mIo.execute(() -> {
            boolean ok;
            try {
                ok = c.call();
            } catch (Exception x) {
                Log.w(FilesActivity.TAG, "change of " + failed, x);
                ok = false;
            }
            final boolean done = ok;
            mMain.post(() -> {
                if (!done) TvFocus.toast(mContext, text(R.string.files_failed, failed), true);
                mBrowser.load(done ? focus : failed);
            });
        });
    }

    void rename(Fs fs, Entry e) {
        String parent = fs.parent(e.path);
        if (parent == null) return;
        int stem = e.dir() ? e.name.length() : Names.stem(e.name).length();
        askName(R.string.files_rename, e.name, R.string.save, e.name, stem, n -> change(() -> fs.rename(e.path, fs.child(parent, n)), n, e.name));
    }

    void newFolder() {
        Nav.Loc t = mBrowser.nav.top();
        if (!mBrowser.at(LocKind.FOLDER) || !t.fs.writable()) {
            TvFocus.toast(mContext, text(R.string.files_read_only), true);
            return;
        }
        String name = Names.free(text(R.string.files_new_folder), mBrowser::taken);
        askName(R.string.files_new_folder, name, R.string.files_create, null, name.length(), n -> change(() -> {
            t.fs.mkdir(t.fs.child(t.path, n));
            return true;
        }, n, n));
    }

    // ------------------------------------------------------------------ jobs

    void delete(Fs fs, List<Entry> items) {
        if (items.isEmpty()) return;
        String q = items.size() == 1 ? text(R.string.files_delete_confirm, items.get(0).name) : text(R.string.files_delete_many, items.size());
        mCard.confirmLoss(q, text(R.string.files_cannot_undo), text(R.string.files_delete), text(R.string.files_cancel), () ->
                mJobs.run(R.string.files_deleting, stop -> new Jobs.End(Transfer.delete(fs, items, stop), null, text(R.string.files_done_delete, items.size()))));
    }

    /** The rows that wait land in the folder on screen. */
    void paste() {
        Nav.Loc t = mBrowser.nav.top();
        Clip c = mBrowser.clip;
        if (c == null || t == null || !c.fits(t.fs, t.path)) return;
        mBrowser.clip = null;
        mBrowser.source = c.from;
        boolean move = c.op == TransferOp.MOVE;
        mJobs.run(move ? R.string.files_moving : R.string.files_copying_title, stop -> {
            Transfer tr = new Transfer(c.from, t.fs, c.op, c.items, t.path, stop, mJobs::progress);
            Outcome o = tr.run();
            return new Jobs.End(o, tr.made.isEmpty() ? null : new File(tr.made.get(0)).getName(),
                    text(move ? R.string.files_done_move : R.string.files_done_copy, c.items.size()));
        });
    }

    /** {@code e} is an archive that can be unpacked beside itself. */
    static boolean unpacks(Fs fs, Entry e) {
        return ArchiveFormat.of(e.name) != null && fs.writable();
    }

    void unpack(Fs fs, Entry e) {
        ArchiveFormat f = ArchiveFormat.of(e.name);
        String parent = fs.parent(e.path);
        if (f == null || parent == null) return;
        String folder = Names.stem(e.name);
        mCard.confirm(text(R.string.files_unpack), text(R.string.files_unpack_confirm, folder), text(R.string.files_unpack), text(R.string.files_cancel), () ->
                mJobs.run(R.string.files_unpacking, stop -> {
                    String name = Names.free(folder, n -> exists(fs, fs.child(parent, n)));
                    String into = fs.child(parent, name);
                    fs.mkdir(into);
                    long free = fs.free(parent);
                    long room = free < 0 ? Long.MAX_VALUE : Math.max(0, free - ROOM_MARGIN);
                    Outcome o;
                    try (InputStream in = fs.read(e.path)) {
                        o = Archive.extract(in, f, fs, into, e.size, room, stop, mJobs::progress);
                    }
                    if (o != Outcome.DONE) Transfer.removeAll(fs, into);
                    return new Jobs.End(o, name, text(R.string.files_done_unpack, name));
                }));
    }

    private static boolean exists(Fs fs, String path) {
        try {
            return fs.stat(path) != null;
        } catch (IOException e) {
            return true;
        }
    }
}
