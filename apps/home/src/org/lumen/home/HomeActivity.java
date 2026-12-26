// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Trace;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;
import org.lumen.home.model.BootGate;
import org.lumen.home.model.FocusMap;
import org.lumen.home.model.HeroRotation;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.KeyPress;
import org.lumen.home.model.LayoutPlan;
import org.lumen.home.model.Looks;
import org.lumen.home.model.RowKind;
import org.lumen.home.model.Vitrina;
import org.lumen.home.photos.GalleryJob;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.home.screen.AppMove;
import org.lumen.home.screen.AppsPage;
import org.lumen.home.screen.ClockAndWeather;
import org.lumen.home.screen.CustomizeMenu;
import org.lumen.home.screen.Events;
import org.lumen.home.screen.FirstFrame;
import org.lumen.home.screen.Hero;
import org.lumen.home.screen.HomeContent;
import org.lumen.home.screen.HomeKeys;
import org.lumen.home.screen.Rows;
import org.lumen.home.screen.TileMenus;
import org.lumen.home.screen.Tiles;
import org.lumen.home.screen.UpdateNotice;
import org.lumen.home.sky.DreamDefault;
import org.lumen.home.ui.BackdropView;
import org.lumen.home.ui.CalmView;
import org.lumen.home.ui.ContextPanel;
import org.lumen.home.ui.DetailsView;
import org.lumen.home.ui.ShelfView;
import org.lumen.home.ui.SourceMenu;
import org.lumen.home.ui.StatusView;
import org.lumen.home.ui.Theme;
import org.lumen.home.watch.WatchLaunch;
import org.lumen.home.weather.Weather;
import org.lumen.parental.Parental;
import org.lumen.ui.Grid;
import org.lumen.ui.KeySound;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Lumen Home, variant A "Витрина" (approved 2026-11-18, mock home-v3 A_vitrina): the art of what to watch fills the
 * screen, the shelf bottom left with its title and buttons ({@link Hero}), one to three rows of apps, the input chips and
 * the round buttons on the bottom line ({@link Rows}); everything on one screen. The All apps page shows every app in a
 * grid over the veiled art ({@link AppsPage}).
 *
 * <p>The activity has the life cycle, puts the parts of {@code org.lumen.home.screen} together, and leads from one page or
 * window to the other. {@link HomeContent} owns what is shown, {@link FocusMap} where the focus is; views only show it.
 */
public class HomeActivity extends Activity {
    /** Opens Customize Home (the projector menu's row "Backup of the menus and Home" asks for its backup page). */
    public static final String ACTION_CUSTOMIZE = "org.lumen.home.action.CUSTOMIZE";

    private App mApp;
    private Handler mMain;
    private boolean mSafeMode, mStarted;
    /** BootGate.FULL, or SAVED / STAND_IN while Home runs before the user is unlocked (direct boot). */
    private int mBoot = BootGate.FULL;
    private BootGate.Ticket mUnlockWait;

    private final FocusMap mMap = new FocusMap();
    /** Home was entered before its first data came: the focus goes to the first app with it. */
    private boolean mHomePending;
    /** Where the layout puts the parts now. */
    private LayoutPlan mPlan;
    /** Screens built so far (dump: one change of the layout should build the screen once). */
    private int mBinds;

    private FrameLayout mPage;
    private StatusView mCorner;
    private CalmView mBigClock;
    private SourceMenu mSources;
    private DetailsView mDetails;
    private ContextPanel mPanel;

    private Tiles mTiles;
    private Rows mRows;
    private AppsPage mApps;
    private Hero mHero;
    private HomeContent mContent;
    private AppMove mMove;
    private ClockAndWeather mClock;
    private UpdateNotice mUpdate;
    private Events mEvents;
    private TileMenus mMenus;
    private CustomizeMenu mCustomize;
    private HomeKeys mKeys;
    private ThemeFade mTheme;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        mApp = App.get();
        mMain = new Handler(Looper.getMainLooper());
        if (mApp.isCrashLooping()) {
            mSafeMode = true;
            Log.w(App.TAG, "safe-mode");
            setContentView(new SafeModeView(this, () -> {
                mApp.clearCrashes();
                recreate();
            }));
            return;
        }
        BootGate gate = mApp.gate();
        mBoot = BootGate.mode(gate.unlocked(), gate.unlocked() || homeIsUs(true));
        if (mBoot == BootGate.STAND_IN) {
            standIn();
            return;
        }
        FirstFrame start = new FirstFrame(this, mApp, mMain);
        start.read();
        Trace.beginSection("home:build");
        Theme.init(this);
        build(start);
        Trace.endSection();
        start.show(s -> showSaved(start, s));
        handleIntent(getIntent());
        mMain.postDelayed(mApp::clearCrashes, 60_000);
        final Context app = getApplicationContext();
        gate.whenUnlocked("dream default", () -> mApp.io().post(() -> DreamDefault.applyOnce(app)));
        if (mBoot == BootGate.SAVED) {
            Log.i(App.TAG, "boot: before the unlock, the saved screen only");
            mUnlockWait = gate.whenUnlocked("home", this::unlocked);
        }
    }

    @Override
    protected void onDestroy() {
        if (mUnlockWait != null) mUnlockWait.cancel();
        if (mContent != null) mContent.close();
        super.onDestroy();
    }

    /** Safe mode or standing in for another HOME: none of Home's own screen. */
    private boolean plain() {
        return mSafeMode || mBoot == BootGate.STAND_IN;
    }

    /**
     * True when HOME resolves to Lumen Home. {@code afterUnlock}: as it will once the user is unlocked (before it
     * PackageManager hides every HOME that is not direct boot aware, Lumen Setup and other launchers too); a chooser
     * (ResolverActivity) is not us.
     */
    private boolean homeIsUs(boolean afterUnlock) {
        int flags = PackageManager.MATCH_DEFAULT_ONLY;
        if (afterUnlock) flags |= PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), flags);
            return ri == null || ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName);
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * Started before the unlock while HOME belongs to another app after it (Lumen Setup during the wizard, a launcher
     * the user picked): a plain field like the system's FallbackHome, handed over at the unlock.
     */
    private void standIn() {
        Log.i(App.TAG, "boot: HOME after the unlock is another app, Home stands in until then");
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.BLACK));
        setContentView(new View(this));
        mUnlockWait = mApp.gate().whenUnlocked("hand over", this::handOver);
    }

    /** The user was unlocked while Home showed the saved screen: hand over, or the full start. */
    private void unlocked() {
        mUnlockWait = null;
        if (isDestroyed()) return;
        if (BootGate.handOver(mBoot, homeIsUs(false))) {
            handOver();
            return;
        }
        mBoot = BootGate.FULL;
        mContent.unlocked();
        Log.i(App.TAG, "boot: unlocked, full load");
        if (!mStarted) return; // onStart loads
        mEvents.unlocked();
        mContent.load(true);
        mClock.refresh();
    }

    /** As FallbackHome does: finishing lets the system start the HOME the unlocked user has. */
    private void handOver() {
        mUnlockWait = null;
        Log.i(App.TAG, "boot: unlocked, HOME is another app, Home hands over");
        finish();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (!plain()) recreate();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!plain()) handleIntent(i);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (plain()) return;
        // back from another app: the way in as with HOME. The Apps page, a move, an open panel, the film card or the
        // source list are where the user left Home (onNewIntent of a HOME press comes after this and closes them)
        if (mMap.page == FocusMap.H_HOME && !mMove.on() && mKeys.layer() == KeyPress.HOME) enterHome();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (plain()) return;
        mStarted = true;
        mHero.start();
        mTheme.start();
        mEvents.start();
        mContent.load(true);
        mClock.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (InstallGuard.active()) InstallGuard.handBack(this);
        GalleryJob.keep(this);           // the Gallery screensaver's daily photos while it is chosen
        if (plain()) return;
        Parental.onHomeResume(this);     // child lock: power on password, child mode, time watch
        hideSystemBars();
        // back from another app or the system: every element repainted from the map, none keeps an old look
        paint(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (plain()) return;
        mStarted = false;
        mTheme.stop();
        mEvents.stop();
        mHero.stop();
        mClock.stop();
        mKeys.release();
        mMove.end(true);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // Lumen OS installer, final install: Home takes no key, the installer's screen comes back (InstallGuard)
        if (InstallGuard.active()) {
            InstallGuard.handBack(this);
            return true;
        }
        if (plain()) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) mHero.input();
        boolean taken = mKeys.key(e) || super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_UP) mHero.schedule();     // the key may have closed what held the hero still
        return taken;
    }

    // ------------------------------------------------------------------ putting it together

    private void build(FirstFrame start) {
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.BG));
        mPage = layer();
        mCorner = new StatusView(this);
        mBigClock = new CalmView(this);
        mSources = new SourceMenu(this);
        mDetails = new DetailsView(this);
        mPanel = new ContextPanel(this);
        BackdropView backdrop = new BackdropView(this);
        ShelfView shelf = new ShelfView(this, this::heroButton);

        mTiles = new Tiles(this, mApp);
        mRows = new Rows(this, mTiles, mPage, this::touched);
        mApps = new AppsPage(this, mTiles, () -> {
            paint(true);
            open(mApps.card(), false);
        });
        mHero = new Hero(mApp, mMain, shelf, backdrop, this::heroMayTurn, this::ink);
        mContent = new HomeContent(this, mApp, mMain, start, new View[] { mPage, shelf, mBigClock }, () -> mStarted, () -> mMove.on(), this::bind);
        mMove = new AppMove(mApp, mContent, mMap, mRows, mApps);
        mClock = new ClockAndWeather(this, mApp, mMain, mCorner, mBigClock);
        mUpdate = new UpdateNotice(this, mApp, mMain, mCorner.update(), this::updateShown);
        mTheme = ThemeFade.activity(this, this::restyle);
        mMenus = new TileMenus(this, mApp, mPanel, mContent, mMove, mUpdate, this::openFolder, this::removeBegun);
        mCustomize = new CustomizeMenu(this, mApp, mMain, mPanel, mContent, mClock, mTheme);
        mEvents = new Events(this, mApp, mMain, mContent, mClock, mUpdate, mCorner, () -> {
            mContent.relayout();
            mCustomize.refresh();
            mClock.refresh();
        });
        mKeys = new HomeKeys(getWindow().getDecorView(), mMain, mPanel, mDetails, mSources, new PageKeys());

        FrameLayout root = layer();
        root.addView(backdrop, all());
        mBigClock.setVisibility(View.GONE);
        root.addView(mBigClock, at(Gravity.TOP | Gravity.START, -2, Grid.MARGIN, LayoutPlan.CALM_TOP, 0));
        root.addView(shelf, at(Gravity.BOTTOM | Gravity.START, Theme.px(ShelfView.designWidth()), Grid.MARGIN, 0, Grid.H - Grid.SHELF_BOTTOM));
        root.addView(mPage, all());
        root.addView(mApps.view(), all());
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, Theme.px(Grid.STATUS_H), Gravity.END);
        corner.setMarginEnd(Theme.px(Grid.MARGIN));
        corner.topMargin = Theme.px(Grid.STATUS_Y);
        root.addView(mCorner, corner);
        mCorner.update().setOnClickListener(v -> {        // a mouse click on the update chip
            if (mApp.gate().unlocked()) ProjectorBridge.openUpdater(this);
        });
        root.addView(mSources, all());
        root.addView(mDetails, all());
        root.addView(mPanel, all());
        setContentView(root);
        hideSystemBars();
    }

    /** A layer as large as the screen, whose tiles grow and cast shadows past their boxes. */
    private FrameLayout layer() {
        FrameLayout f = new FrameLayout(this);
        f.setClipChildren(false);
        f.setClipToPadding(false);
        return f;
    }

    private static FrameLayout.LayoutParams all() {
        return new FrameLayout.LayoutParams(-1, -1);
    }

    private static FrameLayout.LayoutParams at(int gravity, int w, int start, int top, int bottom) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, -2, gravity);
        lp.setMarginStart(Theme.px(start));
        lp.topMargin = Theme.px(top);
        lp.bottomMargin = Theme.px(bottom);
        return lp;
    }

    /** Full screen: no system bars over Home. */
    private void hideSystemBars() {
        try {
            getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ showing data

    private void showSaved(FirstFrame start, BootGate.Start<HomeData, Weather.Now> s) {
        mClock.first(s.weather);
        if (s.saved == null || mContent.data() != null) return;
        Trace.beginSection("home:bind snapshot");
        mContent.show(s.saved);
        Trace.endSection();
        start.drawn();
    }

    /** Builds the screen of {@code d} with the stored layout ({@link HomeContent} calls it). */
    private void bind(HomeData d) {
        mBinds++;
        RowKind kind = mMap.zone == FocusMap.ROWS ? mRows.kind(mMap.row) : null;
        int item = mMap.item(mMap.row);
        Card focused = kind == null ? null : mRows.card(mMap.row, item);
        HomeLayout lay = mApp.layout().current();
        mPlan = LayoutPlan.of(lay.hero, !d.heroPages().isEmpty(), d.plan.calm, lay.clock, d.plan.continueRow(), lay.rows, d.dock.size());
        mTiles.forget();
        FocusMap.Row[] rows = mRows.build(d, mPlan);
        mHero.show(d, mPlan);
        mMap.setLayout(mHero.buttons() ? 2 : 0, rows);
        if (mHomePending) {
            mHomePending = false;
            focusFirstApp();
        } else if (kind != null) {
            mRows.focus(mMap, kind, focused == null ? null : focused.id, item);
        }
        FrameLayout.LayoutParams clock = (FrameLayout.LayoutParams) mBigClock.getLayoutParams();
        clock.topMargin = Theme.px(mPlan.calmTop);
        mBigClock.setLayoutParams(clock);
        showHomeParts(mMap.page == FocusMap.H_HOME);
        mApps.bind(d);
        paint(false);
        mClock.tick();
        mClock.show();
        mContent.fadeIn();
    }

    /** Paints every focusable element from {@link FocusMap}: exactly one shows the focus, whatever came before. */
    private void paint(boolean animate) {
        mApps.paint(mMap, animate);
        mHero.focusButton(mMap.heroFocus(), animate);
        mCorner.update().setFocusedState(mMap.headerFocused(), animate);
        mRows.paint(mMap, animate);
        if (mMap.page == FocusMap.H_HOME && mContent.data() != null) mHero.follow(mContent.data(), mMap.item(0), animate);
        mHero.schedule();
    }

    /** The theme changed (lumen-ui ThemeFade: under the cross fade while shown, at once while hidden): re-style in place. */
    private void restyle(Palette p) {
        if (p == Theme.P) return;
        Theme.apply(p);
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.BG));
        mHero.restyle();
        mCorner.restyle();
        mBigClock.restyle();
        mTiles.restyle();
        mRows.restyle();
        mApps.restyle();
        mPanel.restyle();
        paint(false);
    }

    /** White over art, the theme's ink on the bare field; the Apps page is always bare. */
    private void ink() {
        mCorner.setInk(mHero.onArt() && mMap.page == FocusMap.H_HOME);
    }

    private void updateShown(boolean shown) {
        boolean had = mMap.headerFocused();
        mMap.setHeader(shown);
        if (had && !mMap.headerFocused()) paint(true);
    }

    private void heroMayTurn(HeroRotation.State s) {
        s.home = mMap.page == FocusMap.H_HOME;
        s.panel = mKeys.layer() != KeyPress.HOME;
        s.heroFocus = mMap.zone == FocusMap.HERO;
    }

    // ------------------------------------------------------------------ the two pages

    private void showHomeParts(boolean home) {
        boolean clock = mPlan != null && mPlan.calmClock;  // the big clock only where the layout keeps it
        mPage.setVisibility(home ? View.VISIBLE : View.GONE);
        mHero.visible(home);
        mBigClock.setVisibility(home && clock ? View.VISIBLE : View.GONE);
        mCorner.setTimeShown(!(home && clock));             // the network mark stays in the corner
    }

    private void showPage(int page, boolean animate) {
        mMap.page = page;
        boolean apps = page == FocusMap.H_APPS;
        showHomeParts(!apps);
        mHero.veil(apps, animate);
        ink();
        mApps.show(apps, animate);
    }

    private void handleIntent(Intent i) {
        closeOverlays();
        mMove.end(false);
        mApps.leave();
        mApps.bind(mContent.data());
        String action = i == null ? null : i.getAction();
        showPage(Intent.ACTION_ALL_APPS.equals(action) ? FocusMap.H_APPS : FocusMap.H_HOME, false);
        if (ACTION_CUSTOMIZE.equals(action)) {
            mMain.post(() -> {
                mCustomize.open();
                if ("backup".equals(i.getStringExtra("page"))) mCustomize.openBackup();
            });
        } else if (mMap.page == FocusMap.H_HOME) {
            enterHome();
        }
        paint(false);
    }

    /**
     * Every way into Home (HOME, back from an app, the screen saver or standby, boot) starts on the first app of the
     * apps row, never on the hero.
     */
    private void enterHome() {
        mContent.replan();
        focusFirstApp();
        mHomePending = mContent.data() == null;
    }

    private void focusFirstApp() {
        int page = mMap.page;
        mMap.home(mRows.first(RowKind.APPS));
        mMap.page = page;
    }

    private void closeOverlays() {
        if (mPanel.isOpen()) mPanel.close();
        if (mDetails.isOpen()) mDetails.close();
        if (mSources.isOpen()) mSources.close();
    }

    /** All apps, or the apps of a folder ({@code fromHome}: BACK returns to the dock). */
    private void openFolder(Card folder, boolean fromHome) {
        if (folder == null) mApps.leave();
        else mApps.enter(HomeLayout.folderId(folder.id), fromHome);
        mApps.bind(mContent.data());
        if (mMap.page != FocusMap.H_APPS) showPage(FocusMap.H_APPS, true);
        mApps.focus(0);
        paint(false);
    }

    /**
     * BACK on the Apps page: from a folder opened on the Apps page back to the whole page on that folder, from a folder
     * opened on the dock back to Home on it, else Home with the focus on the All apps button.
     */
    private void leaveApps() {
        if (mApps.folder() == null) {
            showPage(FocusMap.H_HOME, true);
            int bottom = mRows.first(RowKind.INPUTS);
            if (bottom >= 0) mMap.focusItem(bottom, mRows.chips() + Vitrina.ROUND_APPS);
        } else {
            String token = HomeLayout.FOLDER + mApps.folder();
            boolean toDock = mApps.leave();
            mApps.bind(mContent.data());
            if (toDock) {
                showPage(FocusMap.H_HOME, true);
                mRows.focus(mMap, RowKind.APPS, token, 0);
            } else {
                mApps.focus(token);
            }
        }
        paint(true);
    }

    // ------------------------------------------------------------------ what the keys and the mouse do

    private final class PageKeys implements HomeKeys.Page {
        @Override
        public void open() {
            openFocused();
        }

        @Override
        public void menu() {
            openMenu();
        }

        @Override
        public void sources() {
            openSources();
        }

        @Override
        public void go(int dir, int key) {
            if (mMove.on()) {
                if (dir == FocusMap.BACK) mMove.end(true);
                else if (mMove.step(dir)) paint(true);
                return;
            }
            if (mMap.page == FocusMap.H_APPS) {
                if (dir == FocusMap.BACK) leaveApps();
                else if (mApps.move(dir)) moved(key);
                return;
            }
            int r = mMap.move(dir);
            if (r == FocusMap.HERO_PREV || r == FocusMap.HERO_NEXT) {
                mHero.page(r == FocusMap.HERO_NEXT ? 1 : -1);
                KeySound.move(getWindow().getDecorView(), key);
            } else if (r == FocusMap.MOVED) {
                moved(key);
            }
        }

        private void moved(int key) {
            paint(true);
            KeySound.move(getWindow().getDecorView(), key);
        }
    }

    /** A mouse on a tile under the hero. */
    private void touched(int row, int item, boolean held) {
        mMap.focusItem(row, item);
        paint(true);
        if (held) openMenu();
        else openFocused();
    }

    /** A mouse on a button of the hero. */
    private void heroButton(View v) {
        if (!(v.getTag() instanceof Integer)) return;
        mMap.zone = FocusMap.HERO;
        mMap.heroBtn = (Integer) v.getTag() - ShelfView.BUTTON_TAG;
        paint(true);
        openFocused();
    }

    /** OK on what has the focus. */
    private void openFocused() {
        if (!mApp.gate().unlocked()) return; // before the unlock no other app starts and Home's prefs are closed
        if (mMove.on()) {
            mMove.end(true);
        } else if (mMap.page == FocusMap.H_APPS) {
            open(mApps.card(), false);
        } else if (mMap.zone == FocusMap.HEADER) {
            ProjectorBridge.openUpdater(this);
        } else if (mMap.zone == FocusMap.HERO) {
            Card k = mHero.card();
            if (k == null) return;
            if (mMap.heroBtn == 0) watch(k);
            else openDetails(k);
        } else if (mRows.kind(mMap.row) == RowKind.INPUTS) {
            openBottom(mMap.item(mMap.row));
        } else {
            open(mRows.card(mMap.row, mMap.item(mMap.row)), true);
        }
    }

    /** An item of the bottom line: an input, the list of all, or a round button. */
    private void openBottom(int item) {
        Card input = mRows.card(mMap.row, item);
        int round = item - mRows.chips();
        if (round == Vitrina.ROUND_APPS) openFolder(null, true);
        else if (round == Vitrina.ROUND_LAYOUT) mCustomize.open();
        else if (round >= 0) ProjectorBridge.showPanel(this, null);
        else if (input == null) openSources();
        else openInput(input);
    }

    /** An app or a begun series starts, a folder opens. */
    private void open(Card k, boolean onDock) {
        if (k == null) return;
        if (k.kind == Card.FOLDER) openFolder(k, onDock);
        else Launch.open(this, k);
    }

    private void openInput(Card k) {
        if (k.kind == Card.TILE) ProjectorBridge.showPanel(this, k.intent);
        else Launch.open(this, k);
    }

    private void watch(Card k) {
        if (k.kind == Card.FEATURE) WatchLaunch.open(this, k);
        else Launch.open(this, k);
    }

    private void openDetails(Card k) {
        String body = k.desc == null || k.desc.isEmpty() ? k.meta : k.desc;
        if (k.kind != Card.FEATURE) {
            mDetails.open(k.title, k.meta + (k.left.isEmpty() ? "" : "  " + k.left), body, "", "", null, () -> watch(k));
            return;
        }
        String rating = k.rating.isEmpty() ? "" : getString(R.string.details_rating, k.rating);
        String where = k.where.isEmpty() ? "" : getString(R.string.details_where, k.where);
        mDetails.open(k.title, k.meta, body, rating, where, k.watchLabel, () -> watch(k));
    }

    /** The list of sources. */
    private void openSources() {
        if (mContent.data() == null || !mApp.gate().unlocked()) return;
        List<Card> inputs = mContent.data().inputs;
        ArrayList<SourceMenu.Entry> l = new ArrayList<>();
        boolean any = false;
        for (Card k : inputs) any |= k.showing;
        l.add(new SourceMenu.Entry(R.drawable.ic_input, "Lumen OS", getString(R.string.source_home_sub), !any, false, null));
        int focus = 0;
        for (Card k : inputs) {
            if (k.showing) focus = l.size();
            l.add(new SourceMenu.Entry(k.kind == Card.INPUT || k.icon == 0 ? R.drawable.ic_hdmi : k.icon, k.title, k.meta, k.showing, false, () -> openInput(k)));
        }
        if (focus == 0 && l.size() > 1) focus = 1;
        // sources only (tester report 2026-12-09): the projector settings are the remote's menu key and Home's
        // round Settings button, never a row of this list
        mSources.open(l, focus);
    }

    /** The menu of what has the focus; Customize Home where nothing has one of its own. */
    private void openMenu() {
        if (mContent.data() == null || !mApp.gate().unlocked()) return;
        if (mMap.page == FocusMap.H_APPS) {
            if (mApps.card() != null) mMenus.app(mApps.card(), mApps.index(), mApps.folder(), false);
            else mCustomize.open();
            return;
        }
        if (mMap.zone == FocusMap.HEADER && mUpdate.offer().shown()) {
            mMenus.update();
            return;
        }
        int item = mMap.item(mMap.row);
        RowKind kind = mMap.zone == FocusMap.ROWS ? mRows.kind(mMap.row) : null;
        Card k = kind == null ? null : mRows.card(mMap.row, item);
        if (kind == RowKind.APPS && k != null) mMenus.app(k, mRows.dockIndex(mMap.row, item), null, true);
        else if (kind == RowKind.CONTINUE && k != null) mMenus.begun(k);
        else if (kind == RowKind.INPUTS && item < mRows.chips()) openSources();
        else mCustomize.open();
    }

    /** Delete in the menu of a begun series: the focus goes to its neighbour. */
    private void removeBegun(Card k) {
        mContent.remove(k, d -> {
            if (!mRows.remove(k.id, d.cont, mMap)) return false;
            paint(true);
            return true;
        });
    }

    // ------------------------------------------------------------------ what test/ui reads

    /**
     * {@code adb shell dumpsys activity org.lumen.home/.HomeActivity}: what Home shows (the stored layout, where the
     * parts went, the focus, the side panel and its items). test/ui reads it to check key walks on an emulator, and
     * HomeWalkTest without one.
     */
    @Override
    public void dump(String prefix, FileDescriptor fd, PrintWriter w, String[] args) {
        super.dump(prefix, fd, w, args);
        if (plain() || mPanel == null) return;
        HomeData d = mContent.data();
        HomeLayout lay = mApp.layout().current();
        Looks.Look look = Looks.matching(mApp.layout().looks(), lay);
        ArrayList<String> folders = new ArrayList<>();
        for (HomeLayout.Folder f : lay.folders) folders.add(f.id + "=" + f.name);
        w.println("lumen.home ready=" + (d != null) + " page=" + (mMap.page == FocusMap.H_APPS ? "apps" : "home")
                + " folder=" + (mApps.folder() == null ? "-" : mApps.folder()) + " moving=" + mMove.at() + " binds=" + mBinds
                + " focus=" + focusName() + " alpha=" + mPage.getAlpha());
        w.println("lumen.keys okdowns=" + mKeys.oks());
        w.println("lumen.cont " + mRows.begun());
        w.println("lumen.layout look=" + (look == null ? "custom" : look.id) + " hero=" + lay.hero + " clock=" + lay.clock
                + " cont=" + lay.cont + " showcase=" + lay.showcase + " weather=" + lay.weather + " rows=" + lay.rows
                + " hidden=" + String.join(",", lay.hidden) + " folders=" + String.join(",", folders));
        w.println("lumen.plan " + (mPlan == null ? "-" : "stored=" + mContent.builtAsStored() + " hero=" + mPlan.hero + " rows=" + mPlan.dockY.length
                + " clock=" + mPlan.calmClock + " cont=" + (d != null && d.plan.continueRow())));
        w.println("lumen.theme mode=" + LumenTheme.mode(this) + " dark=" + Theme.dark());
        w.println("lumen.dock " + (d == null ? "[]" : d.dockTokens()));
        w.println("lumen.chips " + mRows.inputs());
        w.println("lumen.status " + mCorner.state());
        w.println("lumen.overlay source=" + mSources.isOpen() + " details=" + mDetails.isOpen());
        mPanel.dump(w);
    }

    /** The focused element: grid:..., hero:N, update:..., or an item of {@link Rows#name}. */
    private String focusName() {
        if (mMap.page == FocusMap.H_APPS) return "grid:" + (mApps.card() == null ? "-" : AppsPage.name(mApps.card()));
        if (mMap.zone == FocusMap.HERO) return "hero:" + mMap.heroBtn;
        if (mMap.zone == FocusMap.HEADER) return "update:" + mUpdate.offer();
        return mRows.name(mMap.row, mMap.item(mMap.row));
    }
}
