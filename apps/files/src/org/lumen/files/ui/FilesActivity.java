// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.lumen.files.R;
import org.lumen.files.data.ServersMove;
import org.lumen.files.data.Volumes;
import org.lumen.files.model.Category;
import org.lumen.files.model.Clip;
import org.lumen.files.model.Entry;
import org.lumen.files.model.Fs;
import org.lumen.files.model.LocKind;
import org.lumen.files.model.LocalFs;
import org.lumen.files.model.Nav;
import org.lumen.files.model.Outcome;
import org.lumen.files.model.Search;
import org.lumen.files.model.Sorter;
import org.lumen.files.model.TransferOp;
import org.lumen.files.net.NetServers;
import org.lumen.files.open.ApkInstall;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.TvFocus;
import org.lumen.ui.page.Ask;
import org.lumen.ui.theme.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Files (org.lumen.files): one screen, remote first. Top: the title and the Search, Sort and New folder pills. Then the
 * places ({@link PlacesStrip}), the path ({@link PathLine}), the rows of the place ({@link FileList}) and the bottom line
 * ({@link BottomLine}). OK opens ({@link OpenFile}), holding OK (or MENU) shows the row's actions on the right ({@link RowMenu}),
 * BACK goes up. Copy, move, delete and unpack run as {@link Jobs} with a card and Cancel.
 *
 * <p>The activity has the life cycle, puts the parts together and leads from one place to the next. {@link Browser} owns
 * where the user is and what lies there. The views are made anew when the theme changes, the state stays.
 */
public class FilesActivity extends Activity {
    public static final String EXTRA_PATH = "org.lumen.files.extra.PATH";
    public static final String EXTRA_CATEGORY = "org.lumen.files.extra.CATEGORY";
    static final String TAG = "LumenFiles";

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ExecutorService mIo = Executors.newSingleThreadExecutor();
    private Words mWords;
    private Browser mBrowser;
    private Network mNetwork;
    private Errand mCounts;
    private Jobs mJobs;
    private Ask mCard;
    private ThemeFade mFade;

    // made by build()
    private FrameLayout mRoot;
    private Box mSortPill;
    private PlacesStrip mStrip;
    private PathLine mPath;
    private FileList mList;
    private FileRows mRows;
    private BottomLine mBottom;
    private Sheet mSheet;
    private OpenFile mOpen;
    private FileChanges mChanges;
    private RowMenu mRowMenu;
    private NetworkPage mNetworkPage;
    private FilesKeys mKeys;

    private final BroadcastReceiver mMedia = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Log.i(TAG, "storage " + i.getAction());
            findDrives(FilesActivity.this::drivesChanged);
        }
    };

    // ------------------------------------------------------------------ life

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        mWords = new Words(this);
        mBrowser = new Browser(this, mMain, mIo, mWords, this::show);
        mNetwork = new Network(this, mMain, this::serversChanged);
        mCounts = new Errand(mMain);
        mCard = new Ask(this, Ui.P);               // one card for the life of the screen: a running job keeps it when the theme changes
        mCard.whenLost(this::focusLost);
        mJobs = new Jobs(this, mMain, mWords, mCard, this::jobDone);
        build();
        mFade = ThemeFade.activity(this, this::restyle);
        final Context app = getApplicationContext();
        mIo.execute(() -> ServersMove.once(app));
        Intent in = getIntent();
        findDrives(() -> start(in));
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        findDrives(() -> start(i));
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver(mMedia, Volumes.changes(), Context.RECEIVER_EXPORTED);
        mFade.start();
    }

    /** Back from a film or another app: nobody has told of a drive that came or went meanwhile. */
    @Override
    protected void onRestart() {
        super.onRestart();
        final List<String> before = mBrowser.roots();
        findDrives(() -> {
            if (!mBrowser.roots().equals(before)) drivesChanged();
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        try {
            unregisterReceiver(mMedia);
        } catch (IllegalArgumentException e) {
            // not registered: the start of the page ended early
        }
        mFade.stop();
        mNetwork.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mBrowser.close();
        mNetwork.close();
        mCounts.drop();
        mJobs.close();
        mMain.removeCallbacksAndMessages(null);
        mIo.shutdownNow();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == ApkInstall.REQUEST) Log.i(TAG, "installer result " + res);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        return mKeys.key(e) || super.dispatchKeyEvent(e);
    }

    /** At the kind or the folder that the caller names, else at the first drive. */
    private void start(Intent in) {
        String kind = in == null ? null : in.getStringExtra(EXTRA_CATEGORY);
        String path = in == null ? null : in.getStringExtra(EXTRA_PATH);
        for (Category c : Category.values()) {
            if (c.name().equals(kind)) {
                openKind(c);
                return;
            }
        }
        Volumes.Volume v = path == null ? null : mBrowser.volumeOf(path);
        if (v != null) openDrive(v, new File(path).getAbsolutePath());
        else openFirstDrive();
    }

    // ------------------------------------------------------------------ views

    private void build() {
        Palette p = Ui.P;
        mRoot = new FrameLayout(this);
        mRoot.setClipChildren(false);
        mRows = new FileRows(this, mWords);
        mStrip = new PlacesStrip(this, mWords, new Places());
        mPath = new PathLine(this);
        mList = new FileList(this);
        mBottom = new BottomLine(this, mWords, new Picked());
        mSheet = new Sheet(this);
        mSheet.lost = this::focusLost;
        mChanges = new FileChanges(this, mMain, mIo, mWords, mBrowser, mCard, mJobs);
        mOpen = new OpenFile(this, mSheet, mJobs, mChanges::unpack);
        mRowMenu = new RowMenu(this, mCounts, mWords, mBrowser, mSheet, mCard, mOpen, mChanges, new RowActs());
        mNetworkPage = new NetworkPage(this, mWords, mNetwork, mRows, mSheet, mCard, new Servers());
        mKeys = new FilesKeys(this, mSheet, mCard, mStrip, mList, new KeyActs());

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(Ui.px(Ui.MARGIN), Ui.px(Theme.Space.PAGE_PAD_V_FILES_COL_TOP), Ui.px(Ui.MARGIN), Ui.px(Theme.Space.PAGE_PAD_V_FILES_COL));
        col.addView(head(), new LinearLayout.LayoutParams(-1, -2));
        int pad = -Ui.px(Theme.Space.LIST_PAD);     // the strip and the list reach past the column, for their rings
        col.addView(mStrip.view, below(-1, Ui.px(PlacesStrip.HEIGHT), 0, Theme.Space.SECTION_GAP_FILES_A, pad));
        col.addView(mPath.view, below(-1, Ui.px(48), 0, Theme.Space.ROW_GAP_FILES, 0));
        col.addView(mList.view, below(-1, 0, 1f, 0, pad));
        col.addView(mBottom.view, below(-1, Ui.px(64), 0, Theme.Space.SECTION_GAP, 0));

        mRoot.addView(col, new FrameLayout.LayoutParams(-1, -1));
        mRoot.addView(mSheet, new FrameLayout.LayoutParams(-1, -1));
        mCard.palette(p);
        mRoot.addView(mCard, new FrameLayout.LayoutParams(-1, -1));
        mRoot.setBackgroundColor(p.bg);
        setContentView(mRoot);
    }

    private static LinearLayout.LayoutParams below(int w, int h, float weight, int gap, int side) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h, weight);
        l.topMargin = Ui.px(gap);
        l.leftMargin = side;
        l.rightMargin = side;
        return l;
    }

    /** The title and the three pills. */
    private View head() {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        int height = Ui.px(64);                  // the page title (56) takes its full line, the row grows
        head.setMinimumHeight(height);
        head.addView(Ui.line(this, getString(R.string.files_title), Theme.Text.HEADLINE, Ui.P.text1), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout pills = new LinearLayout(this);
        pills.setClipChildren(false);
        head.addView(pills);
        Pills.top(pills, R.drawable.lumen_ic_search, getString(R.string.files_search), this::askSearch);
        mSortPill = Pills.top(pills, R.drawable.lumen_ic_sort, mWords.sort(mBrowser.sort), this::nextSort);
        Pills.top(pills, R.drawable.lumen_ic_new_folder, getString(R.string.files_new_folder), () -> mChanges.newFolder());
        return head;
    }

    /** The theme changed while Files is on screen: same place, same focus, new colours. */
    private void restyle(Palette p) {
        Ui.apply(p);
        String focus = focusedRow();
        mRoot.removeAllViews();
        build();
        mStrip.show(mBrowser, mList);
        show(focus);
    }

    /** Draws the place as {@link #mBrowser} has it now; the focus goes to the row {@code focus}. */
    private void show(String focus) {
        mPath.show(mBrowser);
        if (mBrowser.nav.top() == null) return;
        List<View> rows = rows();
        boolean orphan = mBottom.show(mBrowser, mList);
        mList.show(rows, focus == null && orphan ? mList.last() : focus, mBrowser.loading, mSheet.shown() || mCard.shown(), mStrip);
    }

    private List<View> rows() {
        if (mBrowser.at(LocKind.NETWORK)) return mNetworkPage.rows();
        List<View> out = new ArrayList<>();
        if (mBrowser.loading) {
            out.add(mRows.says(R.drawable.lumen_ic_refresh, getString(R.string.files_loading)));
            return out;
        }
        boolean folder = mBrowser.at(LocKind.FOLDER);
        for (Entry e : mBrowser.rows) {
            out.add(mRows.entry(e, !folder, mBrowser.picked.has(e), () -> {
                if (mBrowser.picked.empty()) open(e);
                else pick(e);
            }));
        }
        if (mBrowser.note != null) out.add(mRows.says(R.drawable.lumen_ic_info, mBrowser.note));
        else if (out.isEmpty()) out.add(mRows.says(R.drawable.lumen_ic_folder, getString(folder ? R.string.files_empty : R.string.files_search_none)));
        if (mBrowser.cut > 0) out.add(mRows.says(R.drawable.lumen_ic_info, getString(R.string.files_more, mBrowser.cut)));
        return out;
    }

    /** The name of the row with the focus, null when something else has it. */
    private String focusedRow() {
        View f = getCurrentFocus();
        Object n = f == null ? null : f.getTag(R.id.files_name);
        return n instanceof String ? (String) n : null;
    }

    /** A panel or window closed and its row is gone (deleted, moved): the list keeps the focus for its next rows. */
    private void focusLost() {
        mList.hold();
        mList.later(() -> {
            if (!mList.holds() || mBrowser.loading || mSheet.shown() || mCard.shown()) return;
            mKeys.focusRows();
            mList.release();
        });
    }

    // ------------------------------------------------------------------ places

    private void findDrives(Runnable then) {
        mBrowser.findVolumes(() -> {
            mStrip.show(mBrowser, mList);
            then.run();
        });
    }

    private void drivesChanged() {
        Nav.Loc t = mBrowser.nav.top();
        if (t == null) return;
        if (mBrowser.clip != null && mBrowser.gone(mBrowser.clip.from)) mBrowser.clip = null;
        if (mBrowser.gone(t.fs)) {
            TvFocus.toast(this, R.string.files_drive_removed, true);
            openFirstDrive();
        } else if (t.kind == LocKind.FOLDER || t.kind == LocKind.CATEGORY) {
            mBrowser.load(focusedRow());
        }
    }

    /** What the strip leads to. */
    private final class Places implements PlacesStrip.Go {
        @Override
        public void drive(Volumes.Volume v) {
            openDrive(v, v.place.root);
        }

        @Override
        public void network() {
            openPlace(new Nav.Loc(LocKind.NETWORK, null, "", getString(R.string.files_network)));
            mNetwork.find();
        }

        @Override
        public void kind(Category c) {
            openKind(c);
        }
    }

    /** A new start; its rows take the focus once they are read. */
    private void openPlace(Nav.Loc l) {
        mBrowser.nav.root(l);
        arrive();
    }

    private void arrive() {
        mList.take();
        mStrip.show(mBrowser, mList);
        mBrowser.load(null);
    }

    private void openFirstDrive() {
        if (mBrowser.volumes.isEmpty()) return;
        Volumes.Volume v = mBrowser.volumes.get(0);
        openDrive(v, v.place.root);
    }

    /** A folder of a drive, with the steps from its root, so BACK goes up through them. */
    private void openDrive(Volumes.Volume v, String path) {
        String at = v.place.root;
        mBrowser.nav.root(new Nav.Loc(LocKind.FOLDER, v.fs, at, v.place.label));
        for (String step : path.length() > at.length() ? path.substring(at.length()).split("/") : new String[0]) {
            if (step.isEmpty()) continue;
            at = v.fs.child(at, step);
            mBrowser.nav.open(new Nav.Loc(LocKind.FOLDER, v.fs, at, step), step);
        }
        arrive();
    }

    private void openKind(Category c) {
        Nav.Loc l = new Nav.Loc(LocKind.CATEGORY, null, "", mWords.category(c));
        l.category = c;
        openPlace(l);
    }

    private void openFolder(Fs fs, String path, String label, String row) {
        mBrowser.nav.open(new Nav.Loc(LocKind.FOLDER, fs, path, label), row);
        mBrowser.load(null);
    }

    /** What the rows of the network lead to. */
    private final class Servers implements NetworkPage.Go {
        @Override
        public void into(Fs fs, String path, String label, String row) {
            openFolder(fs, path, label, row);
        }

        @Override
        public void show(String focus) {
            FilesActivity.this.show(focus);
        }
    }

    private void serversChanged() {
        if (mBrowser.at(LocKind.NETWORK)) show(focusedRow());
    }

    // ------------------------------------------------------------------ search and order

    /** Below the folder on screen, from anywhere else on all drives. */
    private void askSearch() {
        Nav.Loc t = mBrowser.nav.top();
        mCard.form(getString(R.string.files_search), null, new Ask.Field[] { new Ask.Field(getString(R.string.files_search_hint), "", "") },
                getString(R.string.files_search), getString(R.string.files_cancel), v -> {
                    String q = v[0].trim();
                    if (Search.norm(q).isEmpty()) return getString(R.string.files_name_empty);
                    mCard.hide();
                    boolean below = t != null && t.kind == LocKind.FOLDER && t.fs instanceof LocalFs;
                    Nav.Loc s = new Nav.Loc(LocKind.SEARCH, below ? t.fs : null, below ? t.path : "", t == null ? q : t.label);
                    s.query = q;
                    if (t == null) mBrowser.nav.root(s);
                    else mBrowser.nav.open(s, focusedRow());
                    mList.take();
                    mBrowser.load(null);
                    return null;
                });
    }

    private void nextSort() {
        mBrowser.sort = Sorter.next(mBrowser.sort);
        Pills.label(mSortPill).setText(mWords.sort(mBrowser.sort));
        if (mBrowser.nav.top() != null && !mBrowser.at(LocKind.NETWORK)) mBrowser.load(focusedRow());
    }

    // ------------------------------------------------------------------ rows

    private void open(Entry e) {
        Fs fs = mBrowser.fsOf(e);
        if (fs == null) return;
        if (e.dir()) openFolder(fs, e.path, e.name, focusedRow());
        else mOpen.open(fs, e, mBrowser.rows);
    }

    private void pick(Entry e) {
        mBrowser.picked.toggle(e);
        show(e.name);
    }

    /** These rows wait for "paste here". */
    private void clip(TransferOp op, Fs fs, List<Entry> items) {
        if (fs == null || items.isEmpty()) return;
        mBrowser.clip = new Clip(op, fs, items);
        mBrowser.picked.clear();
        show(focusedRow());
    }

    /** What the panel of a row leaves to the screen. */
    private final class RowActs implements RowMenu.Acts {
        @Override
        public void open(Entry e) {
            FilesActivity.this.open(e);
        }

        @Override
        public void pick(Entry e) {
            FilesActivity.this.pick(e);
        }

        @Override
        public void clip(TransferOp op, Fs fs, List<Entry> items) {
            FilesActivity.this.clip(op, fs, items);
        }
    }

    /** The buttons of the bottom line. */
    private final class Picked implements BottomLine.Acts {
        @Override
        public void clip(TransferOp op) {
            FilesActivity.this.clip(op, mBrowser.pickedFs(), mBrowser.picked.items());
        }

        @Override
        public void delete() {
            mChanges.delete(mBrowser.pickedFs(), mBrowser.picked.items());
        }

        @Override
        public void pickAll() {
            mBrowser.picked.all(mBrowser.rows);
            show(focusedRow());
        }

        @Override
        public void pickNone() {
            mBrowser.picked.clear();
            show(focusedRow());
        }

        @Override
        public void paste() {
            mChanges.paste();
        }

        @Override
        public void dropClip() {
            FilesActivity.this.dropClip();
        }
    }

    private void dropClip() {
        mBrowser.clip = null;
        showBottom();
    }

    private void showBottom() {
        if (mBottom.show(mBrowser, mList)) mKeys.focusLastRow();
    }

    /** A job is over: it is said how, and the place is read anew. */
    private void jobDone(Jobs.End end) {
        if (end.outcome != Outcome.DONE) TvFocus.toast(this, mWords.failure(end.outcome), true);
        else if (!end.said.isEmpty()) TvFocus.toast(this, end.said, true);
        mBrowser.picked.clear();
        mBrowser.source = null;
        findDrives(() -> { });
        if (mBrowser.nav.top() != null && !mBrowser.at(LocKind.NETWORK)) mBrowser.load(end.focus);
        else showBottom();
    }

    // ------------------------------------------------------------------ keys

    private final class KeyActs implements FilesKeys.Acts {
        @Override
        public void menu(Object row) {
            if (row instanceof Entry) mRowMenu.show((Entry) row);
            else if (row instanceof NetServers.Server) mNetworkPage.menu((NetServers.Server) row);
        }

        /** Takes back what waits, then what is picked, then the last step; at the start Files ends. */
        @Override
        public void back() {
            if (mBrowser.clip != null) {
                dropClip();
            } else if (!mBrowser.picked.empty()) {
                mBrowser.picked.clear();
                show(focusedRow());
            } else if (mBrowser.nav.canUp()) {
                Nav.Loc l = mBrowser.nav.up();
                mStrip.show(mBrowser, mList);
                mBrowser.load(l.focus);
            } else {
                finish();
            }
        }
    }
}
