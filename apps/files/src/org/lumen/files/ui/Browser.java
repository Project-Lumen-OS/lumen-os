// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import org.lumen.files.R;
import org.lumen.files.data.Volumes;
import org.lumen.files.model.Clip;
import org.lumen.files.model.Entry;
import org.lumen.files.model.Fs;
import org.lumen.files.model.LocKind;
import org.lumen.files.model.LocalFs;
import org.lumen.files.model.Nav;
import org.lumen.files.model.Search;
import org.lumen.files.model.Selection;
import org.lumen.files.model.Sort;
import org.lumen.files.model.Sorter;
import org.lumen.files.model.Walk;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * Where Files is and what lies there: the drives, the way in ({@link Nav}), the rows of the place in their order, those that
 * are picked and those that wait to be pasted. It reads on the thread that it is given; everything else is the main thread's.
 */
final class Browser {
    static final int MAX_ROWS = 500, FOUND_LIMIT = 1000;

    private final Context mContext;
    private final Handler mMain;
    private final ExecutorService mIo;
    private final Words mWords;
    private final Consumer<String> mShow;
    private final Collator mCol = Collator.getInstance();
    /** Counts the places that were read; the reading thread asks whether its own is still wanted. */
    private volatile int mSeq;
    private boolean mClosed;

    final Nav nav = new Nav();
    final Selection picked = new Selection();
    /** What "paste here" would put down, null for nothing. */
    Clip clip;
    Sort sort = Sort.NAME;
    List<Volumes.Volume> volumes = new ArrayList<>();
    List<Entry> rows = new ArrayList<>();
    /** Rows that were left out of a long list. */
    int cut;
    /** What stands under the rows in place of more of them, null for nothing. */
    String note;
    boolean loading;

    /** {@code show} draws the rows, with the focus on the one of this name. */
    Browser(Context c, Handler main, ExecutorService io, Words words, Consumer<String> show) {
        mContext = c;
        mMain = main;
        mIo = io;
        mWords = words;
        mShow = show;
        mCol.setStrength(Collator.SECONDARY);
    }

    /** The screen is gone: nobody waits for an answer any more. */
    void close() {
        mClosed = true;
        mSeq++;
    }

    // ------------------------------------------------------------------ the drives

    /** Looks for the drives; {@code then} runs when they are there. */
    void findVolumes(Runnable then) {
        if (mClosed) return;
        final Context app = mContext.getApplicationContext();
        mIo.execute(() -> {
            List<Volumes.Volume> v = Volumes.list(app);
            mMain.post(() -> {
                if (mClosed) return;
                volumes = v;
                then.run();
            });
        });
    }

    /** The drive that holds {@code path}, the innermost one; null for none. */
    Volumes.Volume volumeOf(String path) {
        Volumes.Volume best = null;
        for (Volumes.Volume v : volumes) {
            if (v.fs.holds(path) && (best == null || v.place.root.length() > best.place.root.length())) best = v;
        }
        return best;
    }

    /** {@code fs} is a drive that is no longer there. */
    boolean gone(Fs fs) {
        return fs instanceof LocalFs && volumeOf(((LocalFs) fs).root().getAbsolutePath()) == null;
    }

    /** The drive that the place lies on, null for another kind of place. */
    Volumes.Volume here() {
        Nav.Loc t = nav.top();
        return t == null || !(t.fs instanceof LocalFs) ? null : volumeOf(((LocalFs) t.fs).root().getAbsolutePath());
    }

    // ------------------------------------------------------------------ the place

    boolean at(LocKind kind) {
        return nav.top() != null && nav.top().kind == kind;
    }

    /** The store that a row lies in: that of the place, or of the drive that a search has found it on. */
    Fs fsOf(Entry e) {
        Nav.Loc t = nav.top();
        if (t != null && t.fs != null) return t.fs;
        Volumes.Volume v = volumeOf(e.path);
        return v == null ? null : v.fs;
    }

    /** The store of the picked rows. */
    Fs pickedFs() {
        List<Entry> items = picked.items();
        return items.isEmpty() ? null : fsOf(items.get(0));
    }

    /** A row has this name already. */
    boolean taken(String name) {
        for (Entry r : rows) if (r.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    /** What was asked for the place shown at {@code seq} is still wanted. */
    boolean current(int seq) {
        return seq == mSeq;
    }

    int seq() {
        return mSeq;
    }

    // ------------------------------------------------------------------ reading

    /** Reads the place anew; the focus goes to the row {@code focus}. */
    void load(String focus) {
        if (mClosed) return;
        final int seq = ++mSeq;
        final Nav.Loc t = nav.top();
        if (t == null) return;
        loading = t.kind != LocKind.NETWORK;
        note = null;
        if (!loading) rows = new ArrayList<>();
        mShow.accept(focus);
        if (!loading) return;
        final List<Volumes.Volume> drives = new ArrayList<>(volumes);
        final Sort order = sort;
        mIo.execute(() -> {
            Read r = read(t, drives, order, seq);
            mMain.post(() -> {
                if (seq != mSeq || mClosed) return;
                rows = r.rows;
                cut = r.cut;
                note = r.note;
                loading = false;
                picked.keepOnly(rows);
                mShow.accept(focus);
            });
        });
    }

    /** What reading a place has given. */
    private static final class Read {
        List<Entry> rows = new ArrayList<>();
        String note;
        int cut;
    }

    private Read read(Nav.Loc t, List<Volumes.Volume> drives, Sort order, int seq) {
        Read r = new Read();
        try {
            if (t.kind == LocKind.FOLDER) {
                r.rows = t.fs.list(t.path);
                Sorter.sort(r.rows, order, mCol::compare);
            } else {
                Walk.Found f = new Walk.Found();
                walk(t, drives, seq, f);
                r.rows = f.entries;
                Sorter.sort(r.rows, t.kind == LocKind.CATEGORY && order == Sort.NAME ? Sort.DATE : order, mCol::compare);
                if (f.more) r.note = mContext.getString(R.string.files_more_found);
            }
            r.cut = Sorter.cap(r.rows, MAX_ROWS);
        } catch (IOException e) {
            r.note = mWords.error(e);
        } catch (RuntimeException e) {
            Log.w(FilesActivity.TAG, "list " + t.path, e);
            r.note = mContext.getString(R.string.files_failed, String.valueOf(e.getMessage()));
        }
        return r;
    }

    /** The files of a kind on all drives, or those that a search finds: below its folder, without one on all drives. */
    private void walk(Nav.Loc t, List<Volumes.Volume> drives, int seq, Walk.Found into) {
        String q = Search.norm(t.query);
        boolean search = t.kind == LocKind.SEARCH, scoped = search && t.fs instanceof LocalFs;
        for (Volumes.Volume v : drives) {
            if (scoped && !t.fs.same(v.fs)) continue;
            Walk.into(v.fs, scoped ? t.path : v.place.root, scoped ? t.label : v.place.label,
                    search ? e -> Search.matches(e.name, q) : e -> e.kind == t.category.kind, FOUND_LIMIT, () -> seq != mSeq, into);
        }
    }
}
