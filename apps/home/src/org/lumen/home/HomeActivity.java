// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import android.app.Activity;
import android.app.SearchManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Trace;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.lumen.home.data.BackupPlaces;
import org.lumen.home.data.Card;
import org.lumen.home.data.MemoryCleaner;
import org.lumen.home.data.HomeData;
import org.lumen.home.data.HomeLoader;
import org.lumen.home.data.TvpSource;
import org.lumen.home.img.ArtUrl;
import org.lumen.home.img.HeroArtPreload;
import org.lumen.home.img.ImageLoader;
import org.lumen.home.model.ArtRule;
import org.lumen.home.model.BootGate;
import org.lumen.home.model.ContinueText;
import org.lumen.home.model.FocusMap;
import org.lumen.home.model.Greeting;
import org.lumen.home.model.HeroBind;
import org.lumen.home.model.HeroRotation;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.LayoutPlan;
import org.lumen.home.model.Looks;
import org.lumen.home.model.NetIcon;
import org.lumen.home.model.HomeSnapshot;
import org.lumen.home.model.KeyPress;
import org.lumen.home.model.Lanes;
import org.lumen.home.model.RowKind;
import org.lumen.home.model.Vitrina;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.home.search.SearchActivity;
import org.lumen.home.sky.DreamDefault;
import org.lumen.home.tmdb.Trending;
import org.lumen.home.ui.BackdropView;
import org.lumen.home.ui.CalmView;
import org.lumen.home.ui.ContextPanel;
import org.lumen.home.ui.DetailsView;
import org.lumen.home.ui.FolderFace;
import org.lumen.home.watch.WatchLaunch;
import org.lumen.home.ui.ListPanel;
import org.lumen.home.ui.RowView;
import org.lumen.home.ui.ShelfView;
import org.lumen.home.ui.SourceMenu;
import org.lumen.home.ui.StatusView;
import org.lumen.home.model.UpdateOffer;
import org.lumen.home.ui.Theme;
import org.lumen.home.ui.TileView;
import org.lumen.home.weather.Weather;
import org.lumen.home.weather.WeatherDue;
import org.lumen.home.weather.Wmo;
import org.lumen.ui.Grid;
import org.lumen.ui.KeySound;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeMode;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.theme.Theme.Focus;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Stroke;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.lumen.ui.theme.Theme.Text;

/**
 * Lumen Home, variant A "Витрина" (approved 2026-11-18, mock home-v3 A_vitrina): the art of what to watch fills
 * the screen ({@link BackdropView}, {@link ArtRule}), the shelf bottom left ({@link ShelfView}: the title once, the
 * season line, the progress, Продолжить / Подробнее), one dock of app tiles, the input chips and the round buttons All
 * apps and Settings on the bottom line; everything on one screen. 1 or 2 Continue items are hero pages, 3 or more a
 * row of cards in the shelf. The All apps page shows every app in a grid over the veiled art. The D-pad is driven by
 * {@link FocusMap} (pure, host tested); views only show the state. Light theme by default, dark and Авто through the
 * shared switch of org.lumen.ui.
 */
public class HomeActivity extends Activity {
    private static final long LONG_PRESS_MS = 600;
    private static final int GRID_COLS = 6;
    /** The next hero page waits for its art this often (0.5 s each), then comes anyway. */
    private static final int HERO_WAITS = 6, HERO_WAIT_MS = 500;
    /** The calm screen's block (greeting, clock, day) stands where the shelf is. */
    /** onCreate waits this long at most for the snapshot, so the first frame already shows the last screen. */
    private static final long SNAPSHOT_WAIT_MS = 120;

    private App mApp;
    private Handler mMain;
    private boolean mSafeMode, mStarted;
    /** BootGate.FULL, or SAVED / STAND_IN while Home runs before the user is unlocked (direct boot). */
    private int mBoot = BootGate.FULL;
    private BootGate.Ticket mUnlockWait;
    /** The screen was bound before the unlock (no art, no weather): the first fresh data is bound even when equal. */
    private boolean mLimited;
    private FrameLayout mRoot, mContent, mApps, mAppsGrid;
    private BackdropView mBackdrop;
    private ShelfView mShelf;
    private StatusView mStatus;
    private TextView mAppsTitle;
    private CalmView mCalm;
    private SourceMenu mSource;
    private DetailsView mDetails;
    private ContextPanel mPanel;
    private final FocusMap mMap = new FocusMap();
    private HomeData mData;
    /** One entry per plan row: the strip (null for the bottom line), its kind, its cards (bottom: chip cards). */
    private final ArrayList<RowView> mRows = new ArrayList<>();
    private final ArrayList<RowKind> mKinds = new ArrayList<>();
    private final ArrayList<List<Card>> mCards = new ArrayList<>();
    /** The bottom line: input chips (a null card is the "all sources" chip), then the round buttons. */
    private final ArrayList<TileView> mBottom = new ArrayList<>();
    private int mChips;
    private final ArrayList<TileView> mGrid = new ArrayList<>();
    private final ArrayList<ImageLoader.Request> mReqs = new ArrayList<>();
    private int mGridIndex, mHeroPage, mPage = FocusMap.H_HOME, mLoadSeq, mArtSeq;
    private boolean mOkDown, mOkLong, mNetworkPending, mHomePending;
    private final KeyPress mPress = new KeyPress();
    /** OK presses that went down in Home's window (dump: a press that went down elsewhere is not counted). */
    private int mOkDowns;
    private int mMoving = -1;
    /** Continue cards deleted in this process: a reload read before the provider took the change leaves them out. */
    private final java.util.HashSet<String> mGone = new java.util.HashSet<>();
    /** The screen changed in place since the snapshot was written (a deleted Continue card). */
    private boolean mUnsaved;
    /** Screens built so far (dump: one change of the layout should build the screen once). */
    private int mBinds;
    /** Where the layout puts the parts now (model/LayoutPlan) and the first dock item of each row (0 for other rows). */
    private LayoutPlan mPlan;
    private final ArrayList<Integer> mRowStart = new ArrayList<>();
    /** The Apps page shows this folder (null: the whole top level); opened from the dock, BACK goes back there. */
    private String mFolder;
    private boolean mFolderFromHome;
    /** What the Apps page shows: the top level (apps and folders) or the open folder's apps. */
    private final ArrayList<Card> mGridCards = new ArrayList<>();
    /** The next bind fades the rows and the shelf in (a new look or row count). */
    private boolean mFadeIn;
    /** A relayout waits for its fade out and its data (relayout()); the layout the screen shows or is going to. */
    private boolean mRelayout, mRelayoutOut;
    private HomeData mRelayoutData;
    private int mRelayoutSeq;
    private HomeLayout mLayoutShown;
    /** The layout the screen was last built with (dump: it must be the stored one). */
    private HomeLayout mBuiltWith;
    private static final long RELAYOUT_WAIT_MS = 1200;
    private TextView mAppsHint;
    private long mLastMove;
    private List<Card> mPages = new ArrayList<>();
    private ThemeFade mTheme;
    private Weather.Now mWx;
    private String mHeroArtFor = "";
    private boolean mOnArt;
    private ContinueText.Words mWords;
    /** What the first frame shows: the last screen's data and weather reading, read on the data lane. */
    private FutureTask<BootGate.Start<HomeData, Weather.Now>> mStart;
    private boolean mShownOnce, mFreshOnce;

    private final Runnable mLongPress = () -> {
        if (mOkDown && !mOkLong) {
            mOkLong = true;
            if (!cardHoldsOk()) menuForFocus();
        }
    };

    /**
     * Settings.Secure of lumen-remote KeyHook.OK_HOLD: 1 while a developer card (signal, sensors) is on screen. Then a
     * held OK belongs to the card (it opens its full panel), never to Home's tile menu.
     */
    static final String CARD_OK_HOLD = "lumen_card_ok_hold";

    private boolean cardHoldsOk() {
        try {
            return Settings.Secure.getInt(getContentResolver(), CARD_OK_HOLD, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }
    private final Runnable mHeroTick = this::heroTick;
    private final Runnable mDwell = this::loadHeroArt;
    private final HeroBind<Bitmap> mHeroBind = new HeroBind<>(heroTarget());
    private final HeroRotation mRotation = new HeroRotation(Motion.HERO_PAGE);
    private final HeroRotation.State mRot = new HeroRotation.State();
    private HeroArtPreload mPreload;
    private int mHeroWaits;
    private final Runnable mReload = () -> load(mNetworkPending);
    /** The HDMI port states while Home is started: a cable in or out, a device asleep, reloads the chips. */
    private org.lumen.hdmiports.HdmiPorts.Watch mPorts;
    private final Runnable mClockTick = this::tickClock;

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
        readStart();
        Trace.beginSection("home:build");
        Theme.init(this);
        mWords = HomeLoader.words(getResources());
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.BG));
        build();
        Trace.endSection();
        showStart();
        mTheme = ThemeFade.activity(this, this::restyle);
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
        mLimited = true;
        Log.i(App.TAG, "boot: unlocked, full load");
        if (!mStarted) return; // onStart loads
        observeTvp();
        load(true);
        refreshWeather(false);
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

    /**
     * {@code adb shell dumpsys activity org.lumen.home/.HomeActivity}: what Home shows (the stored layout, where the
     * parts went, the focus, the side panel and its items). test/ui reads it to check key walks on an emulator.
     */
    @Override
    public void dump(String prefix, java.io.FileDescriptor fd, java.io.PrintWriter w, String[] args) {
        super.dump(prefix, fd, w, args);
        if (plain() || mPanel == null) return;
        HomeLayout lay = mApp.layout().current();
        Looks.Look look = Looks.matching(mApp.layout().looks(), lay);
        StringBuilder folders = new StringBuilder();
        for (HomeLayout.Folder f : lay.folders) folders.append(folders.length() == 0 ? "" : ",").append(f.id).append('=').append(f.name);
        w.println("lumen.home ready=" + (mData != null) + " page=" + (mPage == FocusMap.H_APPS ? "apps" : "home")
                + " folder=" + (mFolder == null ? "-" : mFolder) + " moving=" + mMoving + " binds=" + mBinds
                + " focus=" + focusLabel() + " alpha=" + mContent.getAlpha());
        w.println("lumen.keys okdowns=" + mOkDowns);
        w.println("lumen.cont " + contIds());
        w.println("lumen.layout look=" + (look == null ? "custom" : look.id) + " hero=" + lay.hero + " clock=" + lay.clock
                + " cont=" + lay.cont + " showcase=" + lay.showcase + " weather=" + lay.weather + " rows=" + lay.rows
                + " hidden=" + String.join(",", lay.hidden) + " folders=" + folders);
        w.println("lumen.plan " + (mPlan == null ? "-" : "stored=" + (mBuiltWith == lay) + " hero=" + mPlan.hero + " rows=" + mPlan.dockY.length
                + " clock=" + mPlan.calmClock + " cont=" + (mData != null && mData.plan.continueRow())));
        w.println("lumen.theme mode=" + LumenTheme.mode(this) + " dark=" + Theme.dark());
        w.println("lumen.dock " + dockTokens());
        w.println("lumen.chips " + chipTokens());
        w.println("lumen.status " + mStatus.state());
        w.println("lumen.overlay source=" + mSource.isOpen() + " details=" + mDetails.isOpen());
        mPanel.dump(w);
    }

    /** Dump: the cards of the Continue watching row as shown, in order (test/ui names a card by its id). */
    private String contIds() {
        int r = mKinds.indexOf(RowKind.CONTINUE);
        StringBuilder b = new StringBuilder();
        if (r >= 0) for (Card k : mCards.get(r)) b.append(b.length() == 0 ? "" : ",").append(k == null ? "-" : k.id);
        return "ids=" + b;
    }

    /** Dump: the input chips as shown, "title|line|on" or "...|off" (greyed), "more" for the source menu chip. */
    private String chipTokens() {
        int r = mKinds.indexOf(RowKind.INPUTS);
        StringBuilder b = new StringBuilder();
        if (r >= 0) {
            for (Card k : mCards.get(r)) {
                b.append(b.length() == 0 ? "" : ";");
                if (k == null) b.append("more");
                else b.append(k.title).append('|').append(k.meta).append('|')
                        .append(k.kind == Card.INPUT && org.lumen.home.data.PortChip.off(k.state) ? "off" : "on");
            }
        }
        return "n=" + (r < 0 ? 0 : mCards.get(r).size()) + " " + b;
    }

    private static final String[] ROUND_NAMES = { "apps", "layout", "settings" };

    /** The focused element as test/ui names it: round:apps|layout|settings, app:PKG, folder:ID, chip:N, hero:N, grid:... */
    private String focusLabel() {
        if (mPage == FocusMap.H_APPS) return "grid:" + (mGridIndex < mGridCards.size() ? cardLabel(mGridCards.get(mGridIndex)) : "-");
        if (mMap.zone == FocusMap.HERO) return "hero:" + mMap.heroBtn;
        if (mMap.zone == FocusMap.HEADER) return "update:" + mOffer;
        int r = mMap.row, i = mMap.item(r);
        if (r < 0 || r >= mKinds.size()) return "-";
        RowKind k = mKinds.get(r);
        if (k == RowKind.INPUTS) return i < mChips ? "chip:" + i : "round:" + (i - mChips < ROUND_NAMES.length ? ROUND_NAMES[i - mChips] : "?");
        if (k == RowKind.APPS) return i < mCards.get(r).size() ? cardLabel(mCards.get(r).get(i)) : "app:-";
        return k.name().toLowerCase(Locale.ROOT) + ":" + i;
    }

    private static String cardLabel(Card k) {
        return k.kind == Card.FOLDER ? k.id : "app:" + k.pkg;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!plain()) handleIntent(i);
    }

    /** Opens Customize Home (the projector menu's row "Backup of the menus and Home" asks for its backup page). */
    public static final String ACTION_CUSTOMIZE = "org.lumen.home.action.CUSTOMIZE";

    private void handleIntent(Intent i) {
        closeOverlays();
        endMove(false);
        mFolder = null;
        buildGrid();
        if (i != null && ACTION_CUSTOMIZE.equals(i.getAction())) {
            setPage(FocusMap.H_HOME, false);
            applyFocus(false);
            mMain.post(() -> {
                homeMenu();
                if ("backup".equals(i.getStringExtra("page"))) backupMenu();
            });
            return;
        }
        if (i != null && Intent.ACTION_ALL_APPS.equals(i.getAction())) {
            setPage(FocusMap.H_APPS, false);
        } else {
            setPage(FocusMap.H_HOME, false);
            enterHome();
        }
        applyFocus(false);
    }

    /**
     * Every way into Home (HOME, back from an app, the screen saver or standby, boot) starts on the first app of the
     * apps row, never on the hero. A Continue row deleted down to the hero's share is laid out anew here, not while
     * the user is on it.
     */
    private void enterHome() {
        if (mData != null && mMoving < 0 && !mData.planned()) bind(mData.replanned());
        mMap.home(mKinds.indexOf(RowKind.APPS));
        mHomePending = mData == null;
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (plain()) return;
        // back from another app: the way in as with HOME. The Apps page, a move, an open panel, the film card or the
        // source list are where the user left Home (onNewIntent of a HOME press comes after this and closes them)
        if (mPage == FocusMap.H_HOME && mMoving < 0 && layer() == KeyPress.HOME) enterHome();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (plain()) return;
        mStarted = true;
        mTheme.start();
        register();
        mApp.setHomeListener(() -> loadSoon(false));
        if (mPorts == null) mPorts = org.lumen.hdmiports.HdmiPorts.watch(this, mMain, () -> loadSoon(false));
        load(true);
        refreshWeather(false);
        tickClock();
        mRotation.input(SystemClock.uptimeMillis());
        scheduleHero();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (InstallGuard.active()) InstallGuard.handBack(this);
        org.lumen.home.photos.GalleryJob.keep(this);       // the Gallery screensaver's daily photos while it is chosen
        if (plain()) return;
        org.lumen.parental.Parental.onHomeResume(this);   // child lock: power on password, child mode, time watch
        WindowInsetsHide.apply(this);
        // back from another app or the system: every element repainted from the map, none keeps an old look
        applyFocus(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (plain()) return;
        mStarted = false;
        mTheme.stop();
        mApp.setHomeListener(null);
        if (mPorts != null) mPorts.close();
        mPorts = null;
        unregister();
        mMain.removeCallbacks(mHeroTick);
        mMain.removeCallbacks(mClockTick);
        endOkPress();
        endMove(true);
    }

    // ------------------------------------------------------------------ build

    private void build() {
        mRoot = new FrameLayout(this);
        mRoot.setClipChildren(false);
        mBackdrop = new BackdropView(this);
        mRoot.addView(mBackdrop, match());
        mCalm = new CalmView(this);
        mCalm.setVisibility(View.GONE);
        mRoot.addView(mCalm, at(-2, -2, Grid.MARGIN, LayoutPlan.CALM_TOP));
        mShelf = new ShelfView(this, this::onClickView);
        FrameLayout.LayoutParams shp = new FrameLayout.LayoutParams(Theme.px(ShelfView.designWidth()), -2,
                android.view.Gravity.BOTTOM | android.view.Gravity.START);
        shp.setMarginStart(Theme.px(Grid.MARGIN));
        shp.bottomMargin = Theme.px(Grid.H - Grid.SHELF_BOTTOM);
        mRoot.addView(mShelf, shp);
        mContent = new FrameLayout(this);
        mContent.setClipChildren(false);
        mContent.setClipToPadding(false);
        mRoot.addView(mContent, match());
        mApps = new FrameLayout(this);
        mApps.setClipChildren(false);
        mApps.setVisibility(View.GONE);
        mAppsGrid = new FrameLayout(this);
        mAppsGrid.setClipChildren(false);
        mAppsGrid.setClipToPadding(false);
        mApps.addView(mAppsGrid, match());
        // the title and its hint stand on the grid: the column ends a text gap above the first row and grows upward
        // (a long folder name, a larger system text size), never into the tiles
        LinearLayout appsHead = new LinearLayout(this);
        appsHead.setOrientation(LinearLayout.VERTICAL);
        appsHead.setGravity(android.view.Gravity.BOTTOM | android.view.Gravity.START);
        mAppsTitle = new TextView(this);
        mAppsTitle.setText(R.string.tab_apps);
        appsHead.addView(mAppsTitle);
        // the held OK is taught on the page itself, every time it shows (a hidden gesture is never only remembered)
        mAppsHint = new TextView(this);
        mAppsHint.setText(R.string.apps_hint);
        appsHead.addView(mAppsHint);
        // it stands on the first line as that line looks focused: lifted, grown and ringed (Vitrina.liftRoom)
        int liftRoom = Vitrina.liftRoom(Grid.DOCK_H, Focus.LIFT, Space.OFFSET_HOME, Stroke.FOCUS_RING_GAP, Stroke.FOCUS_RING);
        mAppsGrid.addView(appsHead, at(-2, Theme.px(Grid.APPS_GRID_Y - Space.TEXT_GAP - liftRoom), Grid.MARGIN, 0));
        mRoot.addView(mApps, match());
        mStatus = new StatusView(this);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, Theme.px(Grid.STATUS_H), android.view.Gravity.END);
        sl.setMarginEnd(Theme.px(Grid.MARGIN));
        sl.topMargin = Theme.px(Grid.STATUS_Y);
        mRoot.addView(mStatus, sl);
        mStatus.update().setOnClickListener(v -> {        // a mouse click on the update chip
            if (mApp.gate().unlocked()) ProjectorBridge.openUpdater(this);
        });
        mSource = new SourceMenu(this);
        mRoot.addView(mSource, match());
        mDetails = new DetailsView(this);
        mRoot.addView(mDetails, match());
        mPanel = new ContextPanel(this);
        mRoot.addView(mPanel, match());
        styleAppsTitle();
        setContentView(mRoot);
        WindowInsetsHide.apply(this);
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(-1, -1);
    }

    /** Layout params at design x, y (sizes: real px or -1 / -2). */
    private static FrameLayout.LayoutParams at(int w, int h, int x, int y) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.setMarginStart(Theme.px(x));
        lp.topMargin = Theme.px(y);
        return lp;
    }

    private void styleAppsTitle() {
        Theme.text(mAppsTitle, Text.HEADLINE, Theme.TEXT1);
        Theme.text(mAppsHint, Text.CAPTION, Theme.TEXT2);
    }

    // ------------------------------------------------------------------ data

    /** Starts reading the snapshot and the cached weather on the data lane while the views are built. */
    private void readStart() {
        final Context c = getApplicationContext();
        mStart = new FutureTask<>(() -> {
            Trace.beginSection("home:snapshot");
            try {
                mApp.images(); // the image cache (its folders) is opened here, not on the main thread
                // before the unlock only the saved screen (device protected), no stored weather (credential protected)
                return BootGate.start(mApp.gate().unlocked(), () -> mApp.snapshot().read(), () -> Weather.current(c),
                        (step, t) -> Log.w(App.TAG, "start, " + step + ": " + t));
            } finally {
                Trace.endSection();
            }
        });
        mApp.lanes().post(Lanes.LOAD, mStart);
        View decor = getWindow().getDecorView();
        decor.getViewTreeObserver().registerFrameCommitCallback(() -> mark("first frame", ""));
    }

    /** The first frame shows the last screen when the snapshot is ready in time, else it comes as soon as it is. */
    private void showStart() {
        BootGate.Start<HomeData, Weather.Now> s = null;
        try {
            s = mStart.get(SNAPSHOT_WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
            // not ready yet (or unreadable): shown when it is, below
        }
        if (s != null) {
            applyStart(s, true);
            return;
        }
        mApp.lanes().post(Lanes.LOAD, () -> {
            BootGate.Start<HomeData, Weather.Now> late;
            try {
                late = mStart.get();
            } catch (Throwable t) {
                return;
            }
            mMain.post(() -> {
                if (!isDestroyed()) applyStart(late, false);
            });
        });
    }

    private void applyStart(BootGate.Start<HomeData, Weather.Now> s, boolean beforeFrame) {
        if (s.weather != null && mWx == null) mWx = s.weather;
        if (s.saved != null && mData == null) {
            Trace.beginSection("home:bind snapshot");
            bind(s.saved);
            Trace.endSection();
            shown();
            mark("snapshot shown", beforeFrame ? "before the first frame" : "after the first frame");
        } else {
            bindWeather();
        }
    }

    /** The screen shows real content for the first time in this process: the system's "fully drawn" mark. */
    private void shown() {
        if (mShownOnce) return;
        mShownOnce = true;
        try {
            reportFullyDrawn();
        } catch (Throwable ignored) {
        }
    }

    /** Startup marks in the log: ms since this process started (live_measure.sh reads them). */
    private static void mark(String what, String more) {
        long ms = SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis();
        Log.i(App.TAG, "startup " + what + " +" + ms + "ms" + (more.isEmpty() ? "" : " " + more));
    }

    private void loadSoon(boolean network) {
        mNetworkPending |= network;
        mMain.removeCallbacks(mReload);
        mMain.postDelayed(mReload, 400);
    }

    /**
     * Fresh data from the data lane (local reads only); {@code network} also asks the network lane for a new showcase,
     * which reloads Home when it brings one. Data equal to what is shown changes nothing on screen.
     */
    private void load(boolean network) {
        if (!mApp.gate().unlocked()) return; // apps, prefs and caches come with the unlock, which loads (unlocked())
        mNetworkPending = false;
        final int seq = ++mLoadSeq;
        final Context c = getApplicationContext();
        final long t0 = SystemClock.uptimeMillis();
        mApp.lanes().post(Lanes.LOAD, () -> {
            HomeData d;
            Trace.beginSection("home:load");
            try {
                d = HomeLoader.load(c, mApp);
            } catch (Throwable t) {
                Log.e(App.TAG, "home load", t);
                return;
            } finally {
                Trace.endSection();
            }
            mMain.post(() -> {
                if (seq == mLoadSeq && !isDestroyed()) fresh(d, SystemClock.uptimeMillis() - t0);
            });
        });
        if (network) refreshShowcase();
    }

    private void fresh(HomeData d, long ms) {
        d = withoutGone(d);
        boolean same = !mLimited && HomeSnapshot.same(mData, d);
        mLimited = false;
        if (mRelayout) {
            mRelayoutData = d;           // a new layout: built once the old screen faded out (relayoutIn), even when same
            relayoutIn();
        } else if (!same) {
            Trace.beginSection("home:bind");
            bind(d);
            Trace.endSection();
        }
        // what is shown goes into the snapshot of the next start: new data, or the same data after a delete in place
        if (!same && (mData == d || mRelayoutData == d) || mUnsaved && same) {
            mUnsaved = false;
            final HomeData w = d;
            mApp.lanes().post(Lanes.LOAD, () -> mApp.snapshot().write(w));
        }
        shown();
        if (!mFreshOnce) {
            mFreshOnce = true;
            mark("fresh data", "load=" + ms + "ms " + (same ? "same as shown" : "bound"));
        }
    }

    /** A reload without the Continue cards deleted here; a card the provider no longer has is forgotten. */
    private HomeData withoutGone(HomeData d) {
        for (java.util.Iterator<String> it = mGone.iterator(); it.hasNext(); ) {
            String id = it.next();
            if (d.hasContinue(id)) d = d.withoutContinue(id);
            else it.remove();
        }
        return d;
    }

    /** A new TMDB showcase when the cached one is old, on the network lane; Home reloads when one arrived. */
    private void refreshShowcase() {
        final Context c = getApplicationContext();
        if (!mApp.layout().current().showcase) return;       // the layout shows no recommendations: nothing fetched
        mApp.lanes().once(Lanes.NET, "trending", () -> {
            if (HomeLoader.online(c) && Trending.refresh(c)) mApp.homeChanged();
        });
    }

    private void bind(HomeData d) {
        if (mMoving >= 0) return; // the order being moved stays until it is dropped
        mBinds++;
        String keepId = focusedId();
        RowKind keepKind = mMap.zone == FocusMap.ROWS && mMap.row < mKinds.size() ? mKinds.get(mMap.row) : null;
        int keepItem = mMap.item(mMap.row);
        mData = d;
        for (ImageLoader.Request r : mReqs) r.cancel();
        mReqs.clear();
        mContent.removeAllViews();
        mRows.clear();
        mKinds.clear();
        mCards.clear();
        mBottom.clear();
        mRowStart.clear();
        HomeLayout lay = mApp.layout().current();
        mLayoutShown = lay;
        mBuiltWith = lay;
        List<Card> pages = heroPages(d);
        mPlan = LayoutPlan.of(lay.hero, !pages.isEmpty(), d.plan.calm, lay.clock, d.plan.continueRow(), lay.rows, d.dock.size());
        ArrayList<FocusMap.Row> geo = new ArrayList<>();
        for (RowKind k : d.plan.rows) {
            switch (k) {
                case CONTINUE:
                    geo.add(strip(k, d.cont, mPlan.upnextY, 0));
                    break;
                case APPS:
                    // one strip per row of the layout; a copy of each part, so a move in the dock never breaks the shown rows
                    for (int r = 0; r < mPlan.dockY.length; r++) {
                        int st = mPlan.rowStart[r];
                        geo.add(strip(k, new ArrayList<>(d.dock.subList(st, st + mPlan.rowCount[r])), mPlan.dockY[r], st));
                    }
                    break;
                default:
                    geo.add(bottomLine(d));
            }
        }
        mMap.setLayout(heroShown() && d.plan.heroButtons() ? 2 : 0, geo.toArray(new FocusMap.Row[0]));
        if (mHomePending) {
            mHomePending = false;
            mMap.home(mKinds.indexOf(RowKind.APPS));
        } else if (keepKind != null) restoreFocus(keepKind, keepId, keepItem);
        mPages = heroShown() ? pages : new ArrayList<>();
        if (mHeroPage >= Math.max(1, mPages.size())) mHeroPage = 0;
        if (!d.plan.calm && !d.plan.continueRow() && heroShown()) preload().pages(mPages, mHeroPage);
        FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) mShelf.getLayoutParams();
        sp.bottomMargin = Theme.px(Grid.H - mPlan.shelfBottom);
        mShelf.setLayoutParams(sp);
        mShelf.setSmall(mPlan.hero == Looks.SMALL);
        FrameLayout.LayoutParams cp = (FrameLayout.LayoutParams) mCalm.getLayoutParams();
        cp.topMargin = Theme.px(mPlan.calmTop);
        mCalm.setLayoutParams(cp);
        mBackdrop.setStillY(mPlan.stillY(d.plan.continueRow()));
        showHomeParts(mPage == FocusMap.H_HOME);
        buildGrid();
        mHeroArtFor = "";
        if (d.plan.calm || !heroShown()) setArt(ArtRule.NONE, null, null, null, 0, 0, -1);
        applyFocus(false);
        tickClock();
        bindWeather();
        fadeIn();
    }

    /** The hero has its place in this layout (not a look without it, not rows of apps that took its room). */
    private boolean heroShown() {
        return mPlan == null || mPlan.hero != Looks.NONE;
    }

    /**
     * A new layout (a look, a switch, rows, a restored backup): the rows, the shelf and the clock fade out, data for the
     * new layout loads meanwhile, the screen is built ONCE with it and fades in. Without fresh data in
     * {@link #RELAYOUT_WAIT_MS} the shown data is laid out anew.
     */
    private void relayout() {
        final int seq = ++mRelayoutSeq;
        mLayoutShown = mApp.layout().current();
        mRelayoutData = null;
        mRelayoutOut = false;
        if (Theme.animations() && mStarted) {
            long out = Motion.THEME / 2;
            for (View v : new View[]{ mContent, mShelf, mCalm }) {
                v.animate().alpha(0f).setDuration(out).setInterpolator(Theme.EMPHASIZED).start();
            }
            mMain.postDelayed(() -> {
                if (seq != mRelayoutSeq) return;
                mRelayoutOut = true;
                relayoutIn();
            }, out);
        } else {
            mRelayoutOut = true;
        }
        mRelayout = true;
        mMain.postDelayed(() -> {
            if (seq != mRelayoutSeq || !mRelayout || mRelayoutData != null || mData == null) return;
            mRelayoutData = mData;
            relayoutIn();
        }, RELAYOUT_WAIT_MS);
        load(false);
    }

    /** Builds the screen of a relayout once it faded out and its data is there. */
    private void relayoutIn() {
        if (!mRelayout || !mRelayoutOut || mRelayoutData == null) return;
        HomeData d = mRelayoutData;
        mRelayout = false;
        mRelayoutData = null;
        mFadeIn = Theme.animations() && mStarted;
        if (mMoving >= 0) {
            fadeIn();
            return;
        }
        bind(d);
    }

    private void fadeIn() {
        boolean fade = mFadeIn && Theme.animations();
        mFadeIn = false;
        for (View v : new View[]{ mContent, mShelf, mCalm }) {
            v.animate().cancel();
            if (fade) v.animate().alpha(1f).setDuration(Motion.THEME).setInterpolator(Theme.EMPHASIZED).start();
            else v.setAlpha(1f);
        }
    }

    /** A sliding row of the Витрина (Continue cards or the app dock) at design y. */
    private FocusMap.Row strip(RowKind kind, List<Card> cards, int y, int start) {
        final int row = mRows.size();
        mRowStart.add(start);
        RowView rv = new RowView(this);
        rv.setTitle(null, null);
        rv.setHideBefore(true);
        ArrayList<TileView> tiles = new ArrayList<>();
        for (int i = 0; i < cards.size(); i++) {
            TileView t = tile(kind, cards.get(i));
            listen(t, row, i);
            tiles.add(t);
        }
        rv.setTiles(tiles);
        mContent.addView(rv, at(-1, -2, Grid.MARGIN, y));
        mRows.add(rv);
        mKinds.add(kind);
        mCards.add(cards);
        return rv.geometry();
    }

    /** A click (touch, mouse) and a long click on tile {@code idx} of row {@code row}. */
    private void listen(TileView t, int row, int idx) {
        t.setOnClickListener(v -> onClickTile(row, idx));
        t.setOnLongClickListener(v -> {
            mMap.focusItem(row, idx);
            applyFocus(true);
            menuForFocus();
            return true;
        });
    }

    /**
     * The bottom line: up to 3 input chips, 4 with three HDMI ports (with more inputs the last one opens the source menu), then the round
     * buttons All apps and Settings on the right margin.
     */
    /** HDMI ports among the inputs (the TV input list's ports come first in HomeData.inputs). */
    private static int ports(HomeData d) {
        int n = 0;
        for (Card k : d.inputs) if (k.kind == Card.INPUT) n++;
        return n;
    }

    private FocusMap.Row bottomLine(HomeData d) {
        final int row = mRows.size();
        int n = d.inputs.size(), ports = ports(d);
        mChips = Vitrina.chips(n, ports);
        ArrayList<Card> chipCards = new ArrayList<>();
        for (int i = 0; i < mChips; i++) {
            boolean more = Vitrina.moreChip(n, ports) && i == mChips - 1;
            Card k = more ? null : d.inputs.get(i);
            TileView t = new TileView(this, TileView.CHIP, Vitrina.chipW(mChips));
            if (k == null) {
                t.setTitle(getString(R.string.source_title), null);
                t.setIcon(getDrawable(org.lumen.icons.R.drawable.lumen_ic_input).mutate());
            } else {
                // the lines and the grey of the one port state (HomeLoader: PortChip.lines)
                boolean off = org.lumen.home.data.PortChip.off(k.state);
                t.setTitle(k.title, k.meta);
                int icon = Vitrina.console(k.meta) ? org.lumen.icons.R.drawable.lumen_ic_gamepad
                        : k.icon == 0 || k.icon == R.drawable.ic_hdmi ? org.lumen.icons.R.drawable.lumen_ic_hdmi : k.icon;
                t.setIcon(getDrawable(icon).mutate());
                t.setOff(off && k.kind == Card.INPUT);
            }
            chipCards.add(k);
            mContent.addView(t, at(Theme.px(Vitrina.chipW(mChips)), Theme.px(Grid.CHIP_H), Vitrina.chipX(i, mChips), Grid.CHIPS_Y));
            mBottom.add(t);
        }
        int[] icons = { org.lumen.icons.R.drawable.lumen_ic_apps, org.lumen.icons.R.drawable.lumen_ic_layout,
                org.lumen.icons.R.drawable.lumen_ic_settings };
        int[] names = { R.string.tab_apps, R.string.customize_home, R.string.settings_button };
        for (int i = 0; i < Vitrina.ROUNDS; i++) {
            TileView t = new TileView(this, TileView.ROUND);
            t.setTitle(getString(names[i]), null);
            t.setIcon(getDrawable(icons[i]).mutate());
            mContent.addView(t, at(Theme.px(Grid.ROUND), Theme.px(Grid.ROUND), Vitrina.roundX(i), Grid.CHIPS_Y));
            mBottom.add(t);
        }
        for (int i = 0; i < mBottom.size(); i++) {
            final int idx = i;
            mBottom.get(i).setOnClickListener(v -> onClickTile(row, idx));
        }
        mRows.add(null);
        mRowStart.add(0);
        mKinds.add(RowKind.INPUTS);
        mCards.add(chipCards);
        return new FocusMap.Row(Vitrina.bottomCenters(n, ports));
    }

    private String focusedId() {
        if (mMap.zone != FocusMap.ROWS || mMap.row >= mCards.size()) return null;
        List<Card> l = mCards.get(mMap.row);
        int i = mMap.item(mMap.row);
        return i < l.size() && l.get(i) != null ? l.get(i).id : null;
    }

    /** The focus back on the card {@code id} in whichever row of {@code kind} holds it now (rows of apps can be several). */
    private void restoreFocus(RowKind kind, String id, int item) {
        int first = mKinds.indexOf(kind);
        if (first < 0) return;
        for (int r = first; id != null && r < mKinds.size(); r++) {
            if (mKinds.get(r) != kind) continue;
            List<Card> l = mCards.get(r);
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i) != null && id.equals(l.get(i).id)) {
                    mMap.focusItem(r, i);
                    return;
                }
            }
        }
        mMap.focusItem(first, kind == RowKind.INPUTS ? item : 0);
    }

    private TileView tile(RowKind kind, Card k) {
        TileView t;
        if (kind == RowKind.CONTINUE) {
            t = new TileView(this, TileView.UPNEXT);
            t.setTitle(k.title, null);
            t.setPlaceholder(k.color);
            t.setProgress(k.progress);
            t.setTag(ContinueText.tag(k.wnType, mWords));
            image(t, k.image == null ? null : ArtUrl.card(k.image), ImageLoader.KIND_POSTER, k.pkg, k.title);
        } else {
            t = new TileView(this, TileView.DOCK);
            t.setTitle(k.title, null);
            if (k.kind == Card.FOLDER) FolderFace.bind(t, members(k), mApp.images(), mReqs);
            else image(t, k.image, ImageLoader.KIND_BANNER, k.pkg, k.title);
        }
        return t;
    }

    private void image(TileView t, String uri, int kind, String pkg, String label) {
        if (uri == null || uri.isEmpty()) return;
        // already in memory (a reload of the same art): set now, the tile never shows its placeholder in between
        Bitmap hit = mApp.images().peek(uri, Theme.px(t.designW()), Theme.px(t.designH()));
        if (hit != null) {
            t.setBitmap(hit);
            return;
        }
        ImageLoader.Request r = mApp.images().load(uri, Theme.px(t.designW()), Theme.px(t.designH()), kind, pkg, label,
                (b, col) -> {
                    if (b != null) t.setBitmap(b);
                });
        if (r != null) mReqs.add(r);
    }

    /** The All apps page: the top level (apps and folders) or the open folder's apps, as dock tiles, 6 per line. */
    private void buildGrid() {
        for (TileView t : mGrid) mAppsGrid.removeView(t);
        mGrid.clear();
        mGridCards.clear();
        if (mData == null) return;
        Card open = mFolder == null ? null : folderCard(mFolder);
        if (open == null) mFolder = null;                     // the folder went (its last app hidden or removed)
        mGridCards.addAll(open != null ? members(open) : mData.dock);
        mAppsTitle.setText(open != null ? open.title : getString(R.string.tab_apps));
        for (int i = 0; i < mGridCards.size(); i++) {
            Card k = mGridCards.get(i);
            TileView t = new TileView(this, TileView.DOCK);
            t.setTitle(k.title, null);
            if (k.kind == Card.FOLDER) FolderFace.bind(t, members(k), mApp.images(), mReqs);
            else image(t, k.image, ImageLoader.KIND_BANNER, k.pkg, k.title);
            final int idx = i;
            t.setOnClickListener(v -> {
                mGridIndex = idx;
                applyFocus(true);
                openGrid(idx);
            });
            mAppsGrid.addView(t, at(Theme.px(Grid.DOCK_W), Theme.px(Grid.DOCK_H), Vitrina.gridX(i, GRID_COLS),
                    Vitrina.gridY(i, GRID_COLS)));
            mGrid.add(t);
        }
        mGridIndex = Math.max(0, Math.min(mGridIndex, mGrid.size() - 1));
    }

    // ------------------------------------------------------------------ focus

    /** Paints every focusable element from {@link FocusMap}: exactly one shows the focus, whatever came before. */
    private void applyFocus(boolean animate) {
        mMap.page = mPage;
        for (int i = 0; i < mGrid.size(); i++) mGrid.get(i).setFocusedState(mMap.gridFocused(i, mGridIndex), animate);
        mShelf.setButtonFocus(mMap.heroFocus(), animate);
        mStatus.update().setFocusedState(mMap.headerFocused(), animate);
        for (int r = 0; r < mKinds.size(); r++) {
            RowView rv = mRows.get(r);
            List<TileView> tiles = rv == null ? mBottom : rv.tiles();
            for (int i = 0; i < tiles.size(); i++) tiles.get(i).setFocusedState(mMap.itemFocused(r, i), animate);
            if (rv != null && mPage == FocusMap.H_HOME) rv.scrollTo(mMap.first(r), animate);
        }
        if (mPage == FocusMap.H_APPS) {
            float y = -Theme.pxf(Vitrina.gridOffset(mGridIndex, mGrid.size(), GRID_COLS));
            mAppsGrid.animate().translationY(y).setDuration(animate && Theme.animations() ? Theme.PAGE_SCROLL_MS : 0)
                    .setInterpolator(Theme.EMPHASIZED).start();
            scheduleHero();
            return;
        }
        heroContent(animate);
        scheduleHero();
    }

    /**
     * What the shelf shows: its pages (1 or 2 Continue items, then TMDB; without TMDB the first Continue item), or the
     * focused (else the last focused) card of the Continue row.
     */
    private void heroContent(boolean animate) {
        if (mData == null || mData.plan.calm || !heroShown()) return;
        if (mData.plan.continueRow()) {
            Card k = mData.cont.get(Math.min(mMap.item(0), mData.cont.size() - 1));
            mShelf.setPages(0, 1);
            if (mHeroBind.item(k, false, 0, 1) || mHeroArtFor.isEmpty()) {
                mMain.removeCallbacks(mDwell);
                mMain.postDelayed(mDwell, animate ? Theme.BACKDROP_DWELL_MS : 0);
            }
            return;
        }
        if (mPages.isEmpty()) return;
        mShelf.setPages(mHeroPage % mPages.size(), mPages.size());
        if (!mShelf.swapping()) bindHeroPage();
        mMain.removeCallbacks(mDwell);
        loadHeroArt();
    }

    /** The shelf's texts for the hero page current now ({@link HeroBind} skips the same card). */
    private void bindHeroPage() {
        int n = mPages.size();
        if (n == 0) return;
        int page = mHeroPage % n;
        Card k = mPages.get(page);
        if (k.kind == Card.FEATURE) mHeroBind.feature(k, page, n);
        else mHeroBind.item(k, true, page, n);
    }

    /** The shelf behind {@link HeroBind}: texts per card, the badge slot, icons loaded once per app. */
    private HeroBind.Target<Bitmap> heroTarget() {
        return new HeroBind.Target<Bitmap>() {
            @Override
            public void item(Card k, boolean buttons, int page, int pages) {
                mShelf.showItem(k.appLabel, getString(R.string.row_continue), k.title, k.meta, k.left, k.progress,
                        buttons, k.progress >= 0);
            }

            @Override
            public void feature(Card k, int page, int pages) {
                mShelf.showFeature(getString(R.string.now_popular), k.title, k.meta, k.watchLabel);
            }

            @Override
            public void badge(Bitmap b, boolean slot) {
                mShelf.setBadge(b, slot);
            }

            @Override
            public void loadBadge(String pkg) {
                mApp.images().load("icon:" + pkg, Theme.px(32), Theme.px(32), ImageLoader.KIND_ICON, pkg, null,
                        (b, c) -> mHeroBind.badgeLoaded(pkg, b));
            }
        };
    }

    /** The card the shelf stands for right now (null: none). */
    private Card heroCard() {
        if (mData == null || mData.plan.calm || !heroShown()) return null;
        if (mData.plan.continueRow()) return mData.cont.get(Math.min(mMap.item(0), mData.cont.size() - 1));
        if (mPages.isEmpty()) return null;
        return mPages.get(mHeroPage % mPages.size());
    }

    /** The hero's pages: the Continue items the plan gives it, then TMDB; without both the first Continue item. */
    private static List<Card> heroPages(HomeData d) {
        ArrayList<Card> p = new ArrayList<>();
        for (int i = 0; i < d.plan.heroContinue && i < d.cont.size(); i++) p.add(d.cont.get(i));
        p.addAll(d.hero);
        if (p.isEmpty() && !d.cont.isEmpty()) p.add(d.cont.get(0));
        return p;
    }

    /**
     * The art for the shelf's card by {@link ArtRule}: the real sizes of its art (published art first, then its other
     * art) decide between the full screen (sharp, 1280 wide or more) and the frame (blurred field, sharp frame at or
     * below its own size); no art leaves the plain field.
     */
    private void loadHeroArt() {
        Card k = heroCard();
        if (k == null) return;
        String[] uris = HeroArtPreload.uris(k, Theme.px(Grid.W));
        String key = uris[0] + "|" + (uris.length > 1 ? uris[1] : "");
        if (key.equals(mHeroArtFor)) {
            mBackdrop.setProgress(k.progress);
            return;
        }
        mHeroArtFor = key;
        final int seq = ++mArtSeq;
        HeroArtPreload.Art ready = preload().now(k);
        if (ready != null) {
            // preloaded: the page changes in this frame, together with its text
            setArt(ready.mode, ready.uri, ready.sharp, ready.blur, ready.w, ready.h, ready.mode == ArtRule.NONE ? -1 : k.progress);
            return;
        }
        final int[] sizes = new int[uris.length * 2];
        final int[] left = { 0 };
        for (String u : uris) if (u != null && !u.isEmpty()) left[0]++;
        if (left[0] == 0) {
            setArt(ArtRule.NONE, null, null, null, 0, 0, -1);
            return;
        }
        if (!mOnArt) ink(true);
        for (int i = 0; i < uris.length; i++) {
            if (uris[i] == null || uris[i].isEmpty()) continue;
            final int at = i;
            mApp.images().probe(uris[i], k.pkg, (w, h) -> {
                sizes[2 * at] = w;
                sizes[2 * at + 1] = h;
                if (--left[0] == 0) showArt(seq, k, uris, sizes);
            });
        }
    }

    private void showArt(int seq, Card k, String[] uris, int[] sizes) {
        if (seq != mArtSeq) return;
        int boxW = Theme.px(Grid.span(Grid.STILL_COLS)), boxH = Math.round(boxW * 9f / 16f);
        ArtRule.Pick p = ArtRule.pick(sizes, boxW, boxH);
        Log.i(App.TAG, "hero art " + p + " " + k.id);
        if (p.mode == ArtRule.NONE) {
            setArt(ArtRule.NONE, null, null, null, 0, 0, -1);
            return;
        }
        String uri = uris[p.index];
        boolean full = p.mode == ArtRule.FULL;
        int w = full ? Theme.px(Grid.W) : p.w, h = full ? Theme.px(Grid.H) : p.h;
        mApp.images().loadHero(uri, w, h, k.pkg, (b, c) -> {
            if (seq == mArtSeq) setArt(p.mode, uri, b, mApp.images().peekBlur(uri), p.w, p.h, k.progress);
        });
        mApp.images().loadBlur(uri, k.pkg, (b, c) -> {
            if (seq == mArtSeq) mBackdrop.setBlur(mShownSharp, b);
        });
    }

    private Bitmap mShownSharp;

    private void setArt(int mode, String uri, Bitmap sharp, Bitmap blur, int w, int h, int progress) {
        boolean animate = mStarted && mBackdrop.isLaidOut();
        mShownSharp = sharp;
        mShelf.setTitleColumns(mode == ArtRule.FRAME ? Grid.STILL_COL - 2 : Grid.SHELF_COLS);
        mBackdrop.set(mode, sharp, blur, w, h, progress, animate);
        ink(mode != ArtRule.NONE);
    }

    /** White ink over art, the theme's on the bare field (the Apps page is always bare). */
    private void ink(boolean onArt) {
        mOnArt = onArt;
        mShelf.setInk(onArt);
        mStatus.setInk(onArt && mPage == FocusMap.H_HOME);
    }

    /** The next or previous hero page: dots at once, the text swaps on its own, the art changes ({@link BackdropView}). */
    private void pageHero(int delta) {
        if (mData == null || mPages.size() < 2) return;
        int n = mPages.size();
        mHeroPage = (mHeroPage + delta + n) % n;
        mShelf.setPages(mHeroPage, n);
        mShelf.swapText(this::bindHeroPage);
        loadHeroArt();
        preload().moved(mHeroPage);
        mRotation.shown(SystemClock.uptimeMillis() + Motion.HERO_FADE);
        scheduleHero();
    }

    /** The hero turns to its next page by itself ({@link HeroRotation}: 8 s, paused on the buttons and after keys). */
    private void heroTick() {
        rotationState();
        long d = mRotation.delay(SystemClock.uptimeMillis(), mRot);
        if (d < 0) return; // stopped: a key, the focus or Home coming back plans again
        if (d > 0) {
            mMain.postDelayed(mHeroTick, d);
            return;
        }
        int next = (mHeroPage + 1) % mPages.size();
        if (!preload().ready(next) && mHeroWaits++ < HERO_WAITS) {
            preload().moved(mHeroPage);
            mMain.postDelayed(mHeroTick, HERO_WAIT_MS);
            return;
        }
        mHeroWaits = 0;
        pageHero(1);
    }

    /** Made on first use, after the data lane opened the image cache (never on the main thread at start). */
    private HeroArtPreload preload() {
        if (mPreload == null) {
            int boxW = Theme.px(Grid.span(Grid.STILL_COLS));
            mPreload = new HeroArtPreload(mApp.images(), Theme.px(Grid.W), Theme.px(Grid.H), boxW,
                    Math.round(boxW * 9f / 16f));
        }
        return mPreload;
    }

    private void scheduleHero() {
        mMain.removeCallbacks(mHeroTick);
        rotationState();
        long d = mRotation.delay(SystemClock.uptimeMillis(), mRot);
        if (d >= 0) mMain.postDelayed(mHeroTick, d);
    }

    private void rotationState() {
        mRot.started = mStarted;
        mRot.home = mPage == FocusMap.H_HOME;
        mRot.panel = layer() != KeyPress.HOME;
        mRot.followsRow = mData == null || mData.plan.calm || mData.plan.continueRow();
        mRot.heroFocus = mMap.zone == FocusMap.HERO;
        mRot.animations = Theme.animations();
        AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        mRot.touchExploration = am != null && am.isTouchExplorationEnabled();
        mRot.pages = mPages.size();
    }

    // ------------------------------------------------------------------ pages

    private void showHomeParts(boolean home) {
        boolean calm = mData != null && mData.plan.calm;
        boolean clock = mPlan != null && mPlan.calmClock;  // the big clock only where the layout keeps it
        mContent.setVisibility(home ? View.VISIBLE : View.GONE);
        mShelf.setVisibility(home && !calm && heroShown() ? View.VISIBLE : View.GONE);
        mCalm.setVisibility(home && clock ? View.VISIBLE : View.GONE);
        mStatus.setTimeShown(!(home && clock));             // the network mark stays in the corner
    }

    private void setPage(int page, boolean animate) {
        mPage = page;
        mMap.page = page;
        boolean apps = page == FocusMap.H_APPS;
        mApps.setVisibility(apps ? View.VISIBLE : View.GONE);
        showHomeParts(!apps);
        mBackdrop.setVeil(apps ? 1f : 0f, animate);
        mStatus.setInk(!apps && mOnArt);
        if (apps) {
            mGridIndex = 0;
            if (animate && Theme.animations()) {
                mApps.setAlpha(0f);
                mApps.animate().alpha(1f).setDuration(Theme.PAGE_SCROLL_MS).start();
            }
        }
    }

    // ------------------------------------------------------------------ keys

    private static boolean isOk(int k) {
        return k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
                || k == KeyEvent.KEYCODE_BUTTON_A;
    }

    /** The FocusMap direction of a key; FocusMap moves in reading order, so LEFT and RIGHT swap in a right-to-left layout. */
    private static int dir(int k, boolean rtl) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return FocusMap.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return FocusMap.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return rtl ? FocusMap.RIGHT : FocusMap.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return rtl ? FocusMap.LEFT : FocusMap.RIGHT;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                return FocusMap.BACK;
            default:
                return -1;
        }
    }

    /** Keys Home or an overlay acts on when they come up: their release needs a press this window saw (model/KeyPress). */
    private static boolean actsOnRelease(int k) {
        return isOk(k) || k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE || k == KeyEvent.KEYCODE_MENU
                || k == KeyEvent.KEYCODE_TV_INPUT;
    }

    /** What takes keys now: the side panel, the film card, the source list, else Home (the order keys go in). */
    private int layer() {
        if (mPanel.isOpen()) return KeyPress.PANEL;
        if (mDetails.isOpen()) return KeyPress.DETAILS;
        if (mSource.isOpen()) return KeyPress.SOURCE;
        return KeyPress.HOME;
    }

    /** Home's OK press is over: no held OK and no tile menu still to come. */
    private void endOkPress() {
        mMain.removeCallbacks(mLongPress);
        mOkDown = false;
        mOkLong = false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // Lumen OS installer, final install: Home takes no key, the installer's screen comes back (InstallGuard)
        if (InstallGuard.active()) {
            InstallGuard.handBack(this);
            return true;
        }
        if (plain()) return super.dispatchKeyEvent(e);
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (down) {
            mRotation.input(SystemClock.uptimeMillis());
            scheduleHero();
        }
        // a release acts only on the layer that saw its press go down: not after a panel row that closed the panel (a
        // confirm, a folder name, Move), nor in a Home built anew, nor after another window took the press and closed
        if (actsOnRelease(code)) {
            if (down && e.getRepeatCount() == 0) {
                mPress.down(code, e.getDownTime(), layer());
                if (isOk(code)) mOkDowns++;
            }
            else if (down && !mPress.held(code, e.getDownTime())) return true;   // held since another window
            else if (!down && !mPress.upActs(code, e.getDownTime(), layer())) {
                if (isOk(code)) endOkPress();
                return true;
            }
        }
        if (mPanel.isOpen()) {
            // the panel's own text field (a folder name) takes OK and typing itself, everything else is the panel's
            if (mPanel.onKey(code, e)) return true;
            return super.dispatchKeyEvent(e);
        }
        int d = dir(code, Theme.rtl(getWindow().getDecorView()));
        if (mDetails.isOpen()) {
            if (down && (d == FocusMap.LEFT || d == FocusMap.RIGHT)) mDetails.key(d == FocusMap.RIGHT);
            else if (!down && isOk(code)) {
                KeySound.click(getWindow().getDecorView());
                mDetails.act();
            }
            else if (!down && d == FocusMap.BACK) mDetails.close();
            return true;
        }
        if (mSource.isOpen()) {
            if (down && (d == FocusMap.UP || d == FocusMap.DOWN)) mSource.key(d == FocusMap.UP ? 0 : 1);
            else if (!down && isOk(code)) {
                KeySound.click(getWindow().getDecorView());
                mSource.pick();
            }
            else if (!down && (d == FocusMap.BACK || d == FocusMap.LEFT)) mSource.close();
            return true;
        }
        if (code == KeyEvent.KEYCODE_TV_INPUT) {
            if (!down) openSource();
            return true;
        }
        if (isOk(code)) {
            if (down && e.getRepeatCount() == 0) {
                mOkDown = true;
                mOkLong = false;
                mMain.postDelayed(mLongPress, LONG_PRESS_MS);
            } else if (!down) {
                boolean wasLong = mOkLong;
                endOkPress();
                if (!wasLong && !e.isCanceled()) {             // cancelled: a window above took the press
                    KeySound.click(getWindow().getDecorView());
                    activate();
                }
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            if (!down) menuForFocus();
            return true;
        }
        if (d < 0) return super.dispatchKeyEvent(e);
        if (d == FocusMap.BACK ? down : !down) return true; // BACK acts on release, arrows on press
        long now = SystemClock.uptimeMillis();
        if (e.getRepeatCount() > 0 && now - mLastMove < Motion.KEY_REPEAT) return true;
        mLastMove = now;
        if (mMoving >= 0) {
            moveKey(d);
            return true;
        }
        if (mPage == FocusMap.H_APPS) {
            if (appsKey(d)) KeySound.move(getWindow().getDecorView(), code);
            return true;
        }
        int r = mMap.move(d);
        if (r == FocusMap.HERO_PREV) pageHero(-1);
        else if (r == FocusMap.HERO_NEXT) pageHero(1);
        else if (r == FocusMap.MOVED) applyFocus(true);
        if (r == FocusMap.HERO_PREV || r == FocusMap.HERO_NEXT || r == FocusMap.MOVED) KeySound.move(getWindow().getDecorView(), code);
        return true;
    }

    /** One key on the Apps page; true when the focus moved to another tile (its key sound). */
    private boolean appsKey(int d) {
        if (d == FocusMap.BACK) {
            backFromApps();
            return false;
        }
        if (mGrid.isEmpty()) return false;
        int n = FocusMap.grid(mGridIndex, mGrid.size(), GRID_COLS, d);
        if (n < 0 || n == mGridIndex) return false;
        mGridIndex = n;
        applyFocus(true);
        return true;
    }

    /**
     * BACK on the Apps page: from a folder opened on the Apps page back to the whole page on that folder, from a folder
     * opened on the dock back to Home on it, else Home with the focus on the All apps button.
     */
    private void backFromApps() {
        if (mFolder != null) {
            String token = HomeLayout.FOLDER + mFolder;
            boolean home = mFolderFromHome;
            mFolder = null;
            buildGrid();
            if (!home) {
                for (int i = 0; i < mGridCards.size(); i++) if (token.equals(mGridCards.get(i).id)) mGridIndex = i;
                applyFocus(true);
                return;
            }
            setPage(FocusMap.H_HOME, true);
            restoreFocus(RowKind.APPS, token, 0);
            applyFocus(true);
            return;
        }
        setPage(FocusMap.H_HOME, true);
        int r = mKinds.indexOf(RowKind.INPUTS);
        if (r >= 0) mMap.focusItem(r, mChips + Vitrina.ROUND_APPS);
        applyFocus(true);
    }

    private void onClickView(View v) {
        Object tag = v.getTag();
        if (!(tag instanceof Integer)) return;
        mMap.zone = FocusMap.HERO;
        mMap.heroBtn = (Integer) tag - 10;
        applyFocus(true);
        activate();
    }

    private void onClickTile(int row, int idx) {
        mMap.focusItem(row, idx);
        applyFocus(true);
        activate();
    }

    private void activate() {
        if (!mApp.gate().unlocked()) return; // before the unlock no other app starts and Home's prefs are closed
        if (mMoving >= 0) {
            endMove(true);
            return;
        }
        if (mPage == FocusMap.H_APPS) {
            if (mData != null && mGridIndex < mGridCards.size()) openGrid(mGridIndex);
            return;
        }
        if (mMap.zone == FocusMap.HEADER) {
            ProjectorBridge.openUpdater(this);
            return;
        }
        if (mMap.zone == FocusMap.HERO) {
            Card k = heroCard();
            if (k == null) return;
            if (mMap.heroBtn == 0) watch(k);
            else details(k);
            return;
        }
        openRowItem(mMap.row, mMap.item(mMap.row));
    }

    private void openRowItem(int row, int i) {
        if (row >= mKinds.size()) return;
        if (mKinds.get(row) != RowKind.INPUTS) {
            if (i >= mCards.get(row).size()) return;
            Card k = mCards.get(row).get(i);
            if (k.kind == Card.FOLDER) openFolder(k, true);
            else Launch.open(this, k);
            return;
        }
        if (i < mChips) {
            Card k = mCards.get(row).get(i);
            if (k == null) openSource();
            else openInput(k);
        } else if (i - mChips == Vitrina.ROUND_APPS) {
            mFolder = null;
            buildGrid();
            setPage(FocusMap.H_APPS, true);
            applyFocus(false);
        } else if (i - mChips == Vitrina.ROUND_LAYOUT) {
            homeMenu();
        } else {
            ProjectorBridge.showPanel(this, null);
        }
    }

    /** OK on a tile of the Apps page: a folder opens, an app starts. */
    private void openGrid(int i) {
        if (i >= mGridCards.size()) return;
        Card k = mGridCards.get(i);
        if (k.kind == Card.FOLDER) openFolder(k, false);
        else Launch.open(this, k);
    }

    /** The folder's apps on the Apps page ({@code fromHome}: BACK returns to the dock). */
    private void openFolder(Card folder, boolean fromHome) {
        mFolder = HomeLayout.folderId(folder.id);
        mFolderFromHome = fromHome;
        buildGrid();
        if (mPage != FocusMap.H_APPS) setPage(FocusMap.H_APPS, true);
        mGridIndex = 0;
        applyFocus(false);
    }

    /** The apps of a folder card, in the folder's order (only visible ones are in its members). */
    private List<Card> members(Card folder) {
        ArrayList<Card> out = new ArrayList<>();
        if (mData == null || folder.members == null || folder.members.isEmpty()) return out;
        HashMap<String, Card> by = new HashMap<>();
        for (Card a : mData.apps) by.put(a.pkg, a);
        for (String pkg : folder.members.split("\n")) {
            Card a = by.get(pkg);
            if (a != null) out.add(a);
        }
        return out;
    }

    private Card folderCard(String id) {
        if (mData == null) return null;
        for (Card k : mData.dock) if (k.kind == Card.FOLDER && k.id.equals(HomeLayout.FOLDER + id)) return k;
        return null;
    }

    /** The top level as the user sees it now: packages and folder tokens. */
    private List<String> dockTokens() {
        ArrayList<String> t = new ArrayList<>();
        if (mData != null) for (Card k : mData.dock) t.add(k.kind == Card.FOLDER ? k.id : k.pkg);
        return t;
    }

    /** Stores a changed dock (folders, hidden apps) and shows it: the reload builds the screen once with it. */
    private void store(HomeLayout l) {
        if (!mApp.layout().put(l)) {
            Log.w(App.TAG, "layout not stored");
            return;
        }
        mLayoutShown = mApp.layout().current();
        load(false);
    }

    private void watch(Card k) {
        if (k.kind == Card.FEATURE) WatchLaunch.open(this, k);
        else Launch.open(this, k);
    }

    private void details(Card k) {
        String body = k.desc == null || k.desc.isEmpty() ? k.meta : k.desc;
        if (k.kind != Card.FEATURE) {
            mDetails.open(k.title, k.meta + (k.left.isEmpty() ? "" : "  " + k.left), body, "", "", null, () -> watch(k));
            return;
        }
        String rating = k.rating.isEmpty() ? "" : getString(R.string.details_rating, k.rating);
        String where = k.where.isEmpty() ? "" : getString(R.string.details_where, k.where);
        mDetails.open(k.title, k.meta, body, rating, where, k.watchLabel, () -> watch(k));
    }

    private void openInput(Card k) {
        if (k.kind == Card.TILE) ProjectorBridge.showPanel(this, k.intent);
        else Launch.open(this, k);
    }

    // ------------------------------------------------------------------ source menu

    private void openSource() {
        if (mData == null || !mApp.gate().unlocked()) return;
        ArrayList<SourceMenu.Entry> l = new ArrayList<>();
        boolean any = false;
        for (Card k : mData.inputs) any |= k.showing;
        l.add(new SourceMenu.Entry(R.drawable.ic_input, "Lumen OS", getString(R.string.source_home_sub), !any, false, null));
        int focus = 0;
        for (Card k : mData.inputs) {
            if (k.showing) focus = l.size();
            l.add(new SourceMenu.Entry(k.icon != 0 ? k.icon : R.drawable.ic_hdmi, k.title, k.meta, k.showing, false,
                    () -> openInput(k)));
        }
        if (focus == 0 && l.size() > 1) focus = 1;
        // sources only (tester report 2026-12-09): the projector settings are the remote's menu key and Home's
        // round Settings button, never a row of this list
        mSource.open(l, focus);
    }

    // ------------------------------------------------------------------ menus

    private void menuForFocus() {
        if (mData == null || !mApp.gate().unlocked()) return;
        if (mPage == FocusMap.H_APPS) {
            if (mGridIndex < mGridCards.size()) appMenu(mGridCards.get(mGridIndex), mGridIndex, true);
            else homeMenu();
            return;
        }
        if (mMap.zone == FocusMap.HEADER && mOffer.shown()) {
            updateMenu();
            return;
        }
        if (mMap.zone == FocusMap.ROWS && mMap.row < mKinds.size()) {
            RowKind k = mKinds.get(mMap.row);
            int i = mMap.item(mMap.row);
            if (k == RowKind.APPS && i < mCards.get(mMap.row).size()) {
                appMenu(mCards.get(mMap.row).get(i), mRowStart.get(mMap.row) + i, false);
                return;
            }
            if (k == RowKind.CONTINUE && i < mData.cont.size()) {
                continueMenu(mData.cont.get(i));
                return;
            }
            if (k == RowKind.INPUTS && i < mChips) {
                openSource();
                return;
            }
        }
        homeMenu();
    }

    private ListPanel.Item item(int icon, int text, Runnable r) {
        return ListPanel.Item.action(icon, getString(text), r);
    }

    private void appMenu(Card k, int index, boolean grid) {
        if (k.kind == Card.FOLDER) {
            folderMenu(k, index, grid);
            return;
        }
        boolean inFolder = grid && mFolder != null;
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(R.drawable.ic_open, R.string.menu_open, () -> {
            mPanel.close();
            Launch.open(this, k);
        }).tag("app:open"));
        it.add(item(R.drawable.ic_move, R.string.menu_move, () -> {
            mPanel.close();
            startMove(index, grid);
        }).tag("app:move"));
        if (inFolder) {
            it.add(item(org.lumen.icons.R.drawable.lumen_ic_move_to, R.string.menu_out_of_folder, () -> {
                mPanel.close();
                HomeLayout l = mApp.layout().get();
                if (l.removeFromFolder(k.pkg, dockTokens())) store(l);
            }).tag("app:out"));
        } else {
            it.add(item(org.lumen.icons.R.drawable.lumen_ic_move_to, R.string.menu_to_folder, () -> folderPicker(k)).tag("app:folder"));
        }
        it.add(item(R.drawable.ic_eye_off, R.string.menu_hide_app, () -> {
            mPanel.close();
            HomeLayout l = mApp.layout().get();
            l.hidden.add(k.pkg);
            l.shown.remove(k.pkg);
            store(l);
        }).tag("app:hide"));
        it.add(item(R.drawable.ic_info, R.string.menu_app_info, () -> {
            mPanel.close();
            Launch.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + k.pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "app info");
        }));
        if (!k.system) {
            it.add(item(R.drawable.ic_trash, R.string.menu_uninstall, () -> {
                mPanel.close();
                Launch.start(this, new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + k.pkg))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "uninstall");
            }));
        }
        mPanel.open(k.title, null, it);
    }

    /** A folder's menu: open it, move it, rename it, delete it (its apps come back where it stood). */
    private void folderMenu(Card k, int index, boolean grid) {
        final String id = HomeLayout.folderId(k.id);
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_folder, R.string.menu_open, () -> {
            mPanel.close();
            openFolder(k, !grid);
        }).tag("folder:open"));
        it.add(item(R.drawable.ic_move, R.string.menu_move, () -> {
            mPanel.close();
            startMove(index, grid);
        }).tag("folder:move"));
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_edit, R.string.menu_rename, () -> folderNames(k.title, name -> {
            HomeLayout l = mApp.layout().get();
            if (l.rename(id, name)) store(l);
        })).tag("folder:rename"));
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_delete, R.string.menu_delete_folder, () -> {
            mPanel.close();
            HomeLayout l = mApp.layout().get();
            if (l.deleteFolder(id, dockTokens())) store(l);
        }).tag("folder:delete"));
        mPanel.open(k.title, null, it);
    }

    /** Into which folder: the folders there are, then a new one. */
    private void folderPicker(Card app) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        HomeLayout now = mApp.layout().current();
        for (HomeLayout.Folder f : now.folders) {
            final String id = f.id;
            it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_folder, f.name, () -> {
                mPanel.close();
                HomeLayout l = mApp.layout().get();
                if (l.moveToFolder(app.pkg, id)) store(l);
            }).tag("pick:" + id));
        }
        if (now.folders.size() < HomeLayout.MAX_FOLDERS) {
            it.add(item(org.lumen.icons.R.drawable.lumen_ic_new_folder, R.string.folder_new, () -> folderNames(null, name -> {
                HomeLayout l = mApp.layout().get();
                if (l.newFolder(name, app.pkg, dockTokens()) != null) store(l);
            })).tag("pick:new"));
        }
        mPanel.push(getString(R.string.menu_to_folder), app.title, it);
    }

    private interface Named {
        void name(String name);
    }

    private static final int[] FOLDER_NAMES = { R.string.folder_video, R.string.folder_music, R.string.folder_games,
            R.string.folder_tools, R.string.folder_other };

    /** A folder name: one of the usual ones with one press, or typed with the keyboard. */
    private void folderNames(String current, Named done) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        for (int i = 0; i < FOLDER_NAMES.length; i++) {
            final String name = getString(FOLDER_NAMES[i]);
            it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_folder, name, () -> {
                mPanel.close();
                done.name(name);
            }).kind(ListPanel.CHECK).on(name.equals(current)).tag("name:" + i));
        }
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_keyboard, R.string.folder_own_name, () -> typeName(current, done)).tag("name:own"));
        mPanel.push(getString(current == null ? R.string.folder_new : R.string.menu_rename), null, it);
    }

    private void typeName(String current, Named done) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setText(current == null ? "" : current);
        field.setSelectAllOnFocus(true);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        Runnable save = () -> {
            String n = field.getText().toString().trim();
            if (n.isEmpty()) return;
            mPanel.close();
            done.name(n);
        };
        field.setOnEditorActionListener((v, action, ev) -> {
            save.run();
            return true;
        });
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_check, R.string.folder_save, save));
        mPanel.pushEditor(getString(current == null ? R.string.folder_new : R.string.menu_rename), null, field, it);
    }

    /** Held OK on the update chip: open the update screen, or hide the chip until the next version. */
    private void updateMenu() {
        final UpdateOffer o = mOffer;
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(R.drawable.ic_update, R.string.menu_open, () -> {
            mPanel.close();
            ProjectorBridge.openUpdater(this);
        }).tag("update:open"));
        it.add(item(R.drawable.ic_eye_off, R.string.update_hide, () -> {
            mPanel.close();
            mApp.prefs().putStr(Prefs.K_UPDATE_HIDDEN, o.version);
            showUpdate(UpdateOffer.HIDDEN);
        }).tag("update:hide"));
        mPanel.open(updateLabel(o), getString(R.string.update_chip_sub), it);
    }

    /**
     * Reads the updater's state on the io lane and shows the chip (Home started, the updater's nudge). Before the
     * unlock Home's prefs are closed: nothing until then.
     */
    private void refreshUpdate() {
        if (!mApp.gate().unlocked()) return;
        final Context c = getApplicationContext();
        mApp.io().post(() -> {
            String[] st = ProjectorBridge.updateState(c);
            String hidden = mApp.prefs().str(Prefs.K_UPDATE_HIDDEN, "");
            UpdateOffer o = UpdateOffer.of(st == null ? null : st[0], st == null ? null : st[1], hidden);
            mMain.post(() -> showUpdate(o));
        });
    }

    private void showUpdate(UpdateOffer o) {
        if (o.same(mOffer)) return;
        mOffer = o;
        mStatus.update().show(o, updateLabel(o));
        boolean had = mMap.headerFocused();
        mMap.setHeader(o.shown());
        if (had && !mMap.headerFocused()) applyFocus(true);
    }

    private String updateLabel(UpdateOffer o) {
        switch (o.kind) {
            case UpdateOffer.OFFER: return getString(R.string.update_chip, o.version);
            case UpdateOffer.BUSY: return getString(R.string.update_chip_busy, o.version);
            case UpdateOffer.RESTART: return getString(R.string.update_chip_restart);
            default: return "";
        }
    }

    private void continueMenu(Card k) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(R.drawable.ic_play, R.string.menu_open, () -> {
            mPanel.close();
            Launch.open(this, k);
        }).tag("cont:open"));
        it.add(item(R.drawable.ic_close, R.string.menu_remove_continue, () -> {
            mPanel.close();
            final Context c = getApplicationContext();
            mApp.io().post(() -> TvpSource.hideProgram(c, k));
            removeContinue(k);
        }).tag("cont:remove"));
        it.add(item(R.drawable.ic_info, R.string.menu_app_info, () -> {
            mPanel.close();
            Launch.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + k.pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "app info");
        }));
        mPanel.open(k.title, k.appLabel, it);
    }

    /**
     * Delete in a Continue card's menu: the card leaves the row where it stands and the focus goes to its neighbour
     * (the next card, after the last one the previous card). Nothing else is built anew, so Home does not look
     * restarted; the provider's change then brings the same cards and changes nothing (mGone covers a reload read
     * before it). A row deleted down to the hero's share keeps its place until Home is entered again (enterHome).
     */
    private void removeContinue(Card k) {
        mGone.add(k.id);
        int r = mKinds.indexOf(RowKind.CONTINUE);
        int i = -1;
        if (r >= 0) for (int j = 0; j < mCards.get(r).size(); j++) if (k.id.equals(mCards.get(r).get(j).id)) i = j;
        if (mData == null || mMoving >= 0 || i < 0 || mCards.get(r).size() < 2) {
            loadSoon(false);
            return;
        }
        HomeData d = mData.withoutContinue(k.id);
        mData = d;
        mCards.set(r, d.cont);
        RowView rv = mRows.get(r);
        ArrayList<TileView> tiles = new ArrayList<>(rv.tiles());
        tiles.remove(i);
        rv.setTiles(tiles);
        for (int j = 0; j < tiles.size(); j++) listen(tiles.get(j), r, j);
        mMap.removeItem(r, i, rv.geometry());
        applyFocus(true);
        mUnsaved = true;   // the reload the provider's change brings writes the snapshot (fresh)
    }

    /**
     * Customize Home (the round button, MENU, a held OK off the apps): the look (data, assets/home/looks.tsv), the
     * theme, the big clock, Continue watching, recommendations, weather, rows of apps, hidden apps, free up memory,
     * the backup of the menus and Home.
     */
    private void homeMenu() {
        mPanel.open(getString(R.string.customize_home), null, customizeItems(), PAGE_CUSTOMIZE);
    }

    private static final String PAGE_CUSTOMIZE = "customize", PAGE_BACKUP = "backup";

    /** Customize Home shown: its rows take the stored values again, the focus stays on its row. */
    private void refreshCustomize() {
        if (mPanel.showing(PAGE_CUSTOMIZE)) mPanel.update(customizeItems());
    }

    /** The rows of Customize Home, every mark and switch read from what is stored now. */
    private ArrayList<ListPanel.Item> customizeItems() {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        HomeLayout lay = mApp.layout().current();
        it.add(header(R.string.look_title));
        Looks.Look now = Looks.matching(mApp.layout().looks(), lay);
        for (Looks.Look k : mApp.layout().looks()) {
            int name = getResources().getIdentifier("home_look_" + k.id, "string", getPackageName());
            if (name == 0) continue;                          // a look without its name in this build is not offered
            it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_layout, getString(name), () -> change(l -> l.apply(k), true))
                    .kind(ListPanel.CHECK).on(now == k).tag("look:" + k.id));
        }
        if (now == null) it.add(ListPanel.Item.info(org.lumen.icons.R.drawable.lumen_ic_layout, getString(R.string.look_custom)));
        it.add(toggle(R.drawable.ic_timer, R.string.hs_clock, lay.clock, l -> l.clock = !l.clock, true).tag("clock"));
        it.add(toggle(R.drawable.ic_history, R.string.cz_continue, lay.cont, l -> l.cont = !l.cont, true).tag("cont"));
        it.add(toggle(org.lumen.icons.R.drawable.lumen_ic_movie, R.string.hs_showcase, lay.showcase, l -> l.showcase = !l.showcase, true).tag("showcase"));
        it.add(toggle(R.drawable.ic_cloud, R.string.weather_show, lay.weather, l -> l.weather = !l.weather, false).tag("weather"));
        it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_tiles, getString(R.string.hs_rows),
                () -> change(HomeLayout::cycleRows, true)).value(Integer.toString(lay.rows)).tag("rows"));
        int hidden = mData == null ? 0 : mData.hidden.size();
        it.add(ListPanel.Item.action(R.drawable.ic_eye_off, getString(R.string.cz_hidden_apps), this::hiddenApps)
                .value(Integer.toString(hidden)).tag("hidden"));
        it.add(header(R.string.theme_title));
        ThemeMode cur = LumenTheme.mode(this);
        ThemeMode[] modes = { ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.AUTO };
        int[] names = { R.string.theme_light, R.string.theme_dark, R.string.theme_auto };
        int[] icons = { R.drawable.wx_clear_day, R.drawable.wx_clear_night, R.drawable.ic_timer };
        for (int i = 0; i < modes.length; i++) {
            final ThemeMode m = modes[i];
            ListPanel.Item x = ListPanel.Item.action(icons[i], getString(names[i]), () -> {
                if (!LumenTheme.setMode(this, m)) Log.w(App.TAG, "theme not stored");
                mTheme.apply(LumenTheme.palette(this));
                refreshCustomize();
            }).kind(ListPanel.CHECK).on(m == cur).tag("theme:" + m.name().toLowerCase(Locale.ROOT));
            if (m == ThemeMode.AUTO) x.value(getString(R.string.theme_auto_sub));
            it.add(x);
        }
        it.add(header(R.string.hs_system));
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_memory, R.string.free_memory, this::freeMemory).tag("memory"));
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_restore, R.string.hs_backup, this::backupMenu).tag("backup"));
        return it;
    }

    private ListPanel.Item header(int text) {
        ListPanel.Item h = new ListPanel.Item();
        h.kind = ListPanel.HEADER;
        h.text = getString(text);
        return h;
    }

    private interface Change {
        void apply(HomeLayout l);
    }

    /** A switch of the layout: stored at once, the panel shows the stored value on the same row. */
    private ListPanel.Item toggle(int icon, int text, boolean on, Change change, boolean layout) {
        return ListPanel.Item.action(icon, getString(text), () -> {
            change(change, layout);
            refreshWeather(false);
        }).kind(ListPanel.TOGGLE).on(on);
    }

    /**
     * A change from Customize Home: stored at once, the panel stays open on its row and shows the stored values, Home
     * lays itself out anew behind it ({@code layout}; the weather switch only changes the corner).
     */
    private void change(Change c, boolean layout) {
        HomeLayout l = mApp.layout().get();
        c.apply(l);
        if (!mApp.layout().put(l)) Log.w(App.TAG, "layout not stored");
        else if (layout) relayout();
        else mLayoutShown = mBuiltWith = mApp.layout().current();   // only the corner changes (refreshWeather)
        refreshCustomize();
    }

    private void hiddenApps() {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        if (mData == null || mData.hidden.isEmpty()) {
            it.add(ListPanel.Item.info(R.drawable.ic_eye, getString(R.string.hidden_none)));
        } else {
            for (Card k : mData.hidden) {
                it.add(ListPanel.Item.action(R.drawable.ic_eye, k.title, () -> {
                    HomeLayout l = mApp.layout().get();
                    l.hidden.remove(k.pkg);
                    l.shown.add(k.pkg);
                    mPanel.close();
                    store(l);
                }).value(getString(R.string.menu_show_app)).tag("show:" + k.pkg));
            }
        }
        mPanel.push(getString(R.string.cz_hidden_apps), null, it);
    }

    /**
     * Free up memory: the background processes of installed apps close the way Android closes them itself
     * (data/MemoryCleaner), on the io thread; the note says how much came back, the panel stays on its row.
     */
    private void freeMemory() {
        final Context c = getApplicationContext();
        mApp.io().post(() -> {
            MemoryCleaner.Result r = MemoryCleaner.run(c);
            mMain.post(() -> {
                String msg = r.closed == 0 ? getString(R.string.free_memory_none)
                        : getString(R.string.free_memory_done, Long.toString(r.freedMb), Integer.toString(r.closed));
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            });
        });
    }

    /** The backup of the quick menu, All settings and Home's layout (data/BackupPlaces), read on the io thread. */
    private void backupMenu() {
        backupPage(false);
    }

    /** The backup page: pushed, or (again) its rows refreshed in place after a save. */
    private void backupPage(boolean again) {
        final Context c = getApplicationContext();
        mApp.io().post(() -> {
            List<BackupPlaces.Place> places = BackupPlaces.places(c);
            List<BackupPlaces.Found> found = BackupPlaces.found(c);
            mMain.post(() -> {
                if (!mPanel.isOpen() || again && !mPanel.showing(PAGE_BACKUP)) return;
                ArrayList<ListPanel.Item> it = new ArrayList<>();
                it.add(ListPanel.Item.info(R.drawable.ic_info, getString(R.string.bk_note)));
                for (BackupPlaces.Place pl : places) {
                    it.add(ListPanel.Item.action(pl.usb ? org.lumen.icons.R.drawable.lumen_ic_usb : org.lumen.icons.R.drawable.lumen_ic_storage,
                            getString(R.string.bk_save, pl.label), () -> saveBackup(pl)).tag("bk:save:" + (pl.usb ? "usb" : "local")));
                }
                if (found.isEmpty()) it.add(ListPanel.Item.info(org.lumen.icons.R.drawable.lumen_ic_restore, getString(R.string.bk_none)));
                for (BackupPlaces.Found f : found) {
                    String what = getString(R.string.bk_restore, f.place.label);
                    String when = DateFormat.getMediumDateFormat(this).format(new Date(f.modified)) + " "
                            + DateFormat.getTimeFormat(this).format(new Date(f.modified));
                    it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_restore, what,
                            () -> confirm(what, R.string.bk_restore_go, () -> restoreBackup(f))).value(when).tag("bk:restore"));
                }
                String reset = getString(R.string.bk_reset);
                it.add(ListPanel.Item.action(org.lumen.icons.R.drawable.lumen_ic_delete, reset,
                        () -> confirm(reset, R.string.bk_reset_go, this::resetAll)).tag("bk:reset"));
                if (again) mPanel.update(it);
                else mPanel.push(getString(R.string.hs_backup), null, it, PAGE_BACKUP);
            });
        });
    }

    /** A step that overwrites the user's menus: the panel starts on Cancel. */
    private void confirm(String title, int go, Runnable r) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(item(R.drawable.ic_close, R.string.cancel, () -> mPanel.pop()).tag("confirm:cancel"));
        it.add(item(org.lumen.icons.R.drawable.lumen_ic_check, go, () -> {
            mPanel.close();
            r.run();
        }).tag("confirm:go"));
        mPanel.push(title, null, it);
    }

    /** Saves the backup; the page stays and offers the new file for a restore. */
    private void saveBackup(BackupPlaces.Place pl) {
        final Context c = getApplicationContext();
        mApp.io().post(() -> {
            boolean ok = BackupPlaces.save(c, pl);
            mMain.post(() -> {
                Toast.makeText(this, ok ? getString(R.string.bk_saved, pl.label) : getString(R.string.bk_failed),
                        Toast.LENGTH_LONG).show();
                backupPage(true);
            });
        });
    }

    private void restoreBackup(BackupPlaces.Found f) {
        final Context c = getApplicationContext();
        mApp.io().post(() -> {
            BackupPlaces.restore(c, f.backup);
            mMain.post(() -> {
                Toast.makeText(this, R.string.bk_restored, Toast.LENGTH_LONG).show();
                relayout();
            });
        });
    }

    private void resetAll() {
        final Context c = getApplicationContext();
        mApp.io().post(() -> {
            BackupPlaces.reset(c);
            mMain.post(() -> {
                Toast.makeText(this, R.string.bk_reset_done, Toast.LENGTH_LONG).show();
                relayout();
            });
        });
    }

    // ------------------------------------------------------------------ moving an app

    private void startMove(int index, boolean grid) {
        mMoving = index;
        TileView t = grid ? (index < mGrid.size() ? mGrid.get(index) : null) : dockTile(index);
        if (t != null) t.setMoving(true);
        Toast.makeText(this, R.string.move_hint, Toast.LENGTH_SHORT).show();
    }

    /** The dock row that holds top level item {@code i} (rows of apps can be several). */
    private int dockRow(int i) {
        int first = mKinds.indexOf(RowKind.APPS);
        return first < 0 || mPlan == null ? -1 : first + mPlan.rowOf(i);
    }

    private TileView dockTile(int i) {
        int r = dockRow(i);
        RowView rv = r < 0 || r >= mRows.size() ? null : mRows.get(r);
        return rv == null ? null : rv.tile(i - mRowStart.get(r));
    }

    /**
     * An arrow while an item is moved: on the Apps page through the grid, on the dock one place sideways or one row up
     * or down. The top level keeps its new order (folders too); in a folder the folder keeps its order.
     */
    private void moveKey(int d) {
        boolean grid = mPage == FocusMap.H_APPS;
        if (d == FocusMap.BACK) {
            endMove(true);
            return;
        }
        List<Card> list = grid ? mGridCards : mData.dock;
        int n = list.size(), to;
        if (grid) to = FocusMap.grid(mMoving, n, GRID_COLS, d);
        else if (d == FocusMap.LEFT || d == FocusMap.RIGHT) to = mMoving + (d == FocusMap.RIGHT ? 1 : -1);
        else to = mPlan != null && mPlan.dockY.length > 1 ? mMoving + (d == FocusMap.DOWN ? 1 : -1) * LayoutPlan.PER_LINE : mMoving;
        if (to < 0 || to >= n || to == mMoving) return;
        Card c = list.remove(mMoving);
        list.add(to, c);
        mMoving = to;
        HomeLayout l = mApp.layout().get();
        if (grid && mFolder != null) {
            HomeLayout.Folder f = l.folder(mFolder);
            Card fc = folderCard(mFolder);
            if (f != null && fc != null) {
                ArrayList<String> order = new ArrayList<>();
                for (Card k : list) order.add(k.pkg);
                for (String pkg : f.apps) if (!order.contains(pkg)) order.add(pkg);
                f.apps.clear();
                f.apps.addAll(order);
                fc.members = String.join("\n", membersOf(list));
            }
        } else {
            if (grid) {
                mData.dock.clear();
                mData.dock.addAll(list);
            }
            l.keepOrder(dockTokens());
        }
        if (!mApp.layout().put(l)) Log.w(App.TAG, "order not stored");
        int keep = mMoving;
        mMoving = -1;
        bind(mData);
        mMoving = keep;
        if (grid) {
            mGridIndex = keep;
            if (keep < mGrid.size()) mGrid.get(keep).setMoving(true);
        } else {
            int r = dockRow(keep);
            if (r >= 0) mMap.focusItem(r, keep - mRowStart.get(r));
            TileView t = dockTile(keep);
            if (t != null) t.setMoving(true);
        }
        applyFocus(true);
    }

    private static List<String> membersOf(List<Card> l) {
        ArrayList<String> out = new ArrayList<>();
        for (Card k : l) out.add(k.pkg);
        return out;
    }

    private void endMove(boolean reload) {
        if (mMoving < 0) return;
        mMoving = -1;
        for (TileView t : mGrid) t.setMoving(false);
        for (RowView rv : mRows) if (rv != null) for (TileView t : rv.tiles()) t.setMoving(false);
        if (reload) loadSoon(false);
    }

    private void closeOverlays() {
        if (mPanel.isOpen()) mPanel.close();
        if (mDetails.isOpen()) mDetails.close();
        if (mSource.isOpen()) mSource.close();
    }

    // ------------------------------------------------------------------ theme

    /** The theme changed (lumen-ui ThemeFade: under the cross fade while shown, at once while hidden): re-style in place. */
    private void restyle(Palette p) {
        if (p == Theme.P || mRoot == null) return;
        Theme.apply(p);
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.BG));
        mBackdrop.restyle();
        mShelf.restyle();
        mStatus.restyle();
        mCalm.restyle();
        styleAppsTitle();
        for (RowView r : mRows) if (r != null) r.restyle();
        for (TileView t : mBottom) t.restyle();
        for (TileView t : mGrid) t.restyle();
        mPanel.restyle();
        applyFocus(false);
    }

    // ------------------------------------------------------------------ clock and weather

    private void tickClock() {
        mMain.removeCallbacks(mClockTick);
        Date now = new Date();
        String clock = DateFormat.format(DateFormat.is24HourFormat(this) ? "H:mm" : "h:mm", now).toString();
        mStatus.setClock(clock);
        Calendar cal = Calendar.getInstance();
        int g = Greeting.of(cal.get(Calendar.HOUR_OF_DAY));
        int gr = g == Greeting.MORNING ? R.string.greet_morning : g == Greeting.DAY ? R.string.greet_day
                : g == Greeting.EVENING ? R.string.greet_evening : R.string.greet_night;
        Locale loc = Locale.getDefault();
        String day = DateFormat.format(DateFormat.getBestDateTimePattern(loc, "EEEEdMMMM"), now).toString();
        if (!day.isEmpty()) day = day.substring(0, 1).toUpperCase(loc) + day.substring(1);
        mCalm.set(getString(gr), clock, day);
        long ms = 60_000 - System.currentTimeMillis() % 60_000 + 50;
        if (mStarted) mMain.postDelayed(mClockTick, ms);
        // the reading follows the clock while Home is shown: a sleep and a wake with Home on screen bring no start
        if (mStarted && mApp.gate().unlocked() && mApp.prefs().weatherOn()
                && WeatherDue.tick(Weather.forecastTime(this), System.currentTimeMillis())) {
            refreshWeather(false);
        }
    }

    private void refreshWeather(boolean force) {
        if (!mApp.gate().unlocked()) return; // the stored weather and its prefs come with the unlock
        final Context c = getApplicationContext();
        if (!mApp.prefs().weatherOn()) {
            mWx = null;
            bindWeather();
            return;
        }
        // the stored reading at once (data lane), then a new one from the network lane when it is due; a request still
        // waiting for a blocked server is not stacked again
        mApp.lanes().post(Lanes.LOAD, () -> postWeather(Weather.current(c)));
        mApp.lanes().once(Lanes.NET, "weather", () -> {
            try {
                if (!Weather.refresh(c, false, force)) return;
            } catch (Throwable t) {
                Log.w(App.TAG, "weather: " + t);
                return;
            }
            postWeather(Weather.current(c));
        });
    }

    /** Shows a reading unless a newer one is already shown (the two lanes may answer in either order). */
    private void postWeather(Weather.Now n) {
        mMain.post(() -> {
            if (n != null && mWx != null && n.time < mWx.time) return;
            mWx = n;
            bindWeather();
        });
    }

    private void bindWeather() {
        Weather.Now n = mApp.gate().unlocked() && mApp.prefs().weatherOn() ? mWx : null;
        if (n == null || n.temp == null) {
            mStatus.setWeather(0, null);
            mCalm.setWeather(0, null);
            return;
        }
        int icon = Wmo.icon(n.code, n.day);
        mStatus.setWeather(icon, n.temp);
        String cond = getString(Wmo.label(n.code));
        Locale loc = Locale.getDefault();
        if (!cond.isEmpty()) cond = cond.substring(0, 1).toUpperCase(loc) + cond.substring(1);
        mCalm.setWeather(icon, cond + ", " + n.temp);
    }

    // ------------------------------------------------------------------ system events

    private BroadcastReceiver mTimeRx, mPkgRx, mMediaRx, mUpdateRx;
    /** What the update chip of the corner shows (UpdateOffer: once per version, gone after the install). */
    private UpdateOffer mOffer = UpdateOffer.HIDDEN;
    private ContentObserver mTvpObs;
    private ConnectivityManager.NetworkCallback mNet;

    /**
     * A package of the where-to-watch table was added, removed or changed: it may switch the TMDB showcase on or off
     * ({@link org.lumen.home.watch.WatchPick#canPlay}), so the reload also asks the network lane for the titles.
     */
    private boolean watchApp(Intent i) {
        Uri u = i.getData();
        String pkg = u == null ? null : u.getSchemeSpecificPart();
        return pkg != null && WatchLaunch.table(this).of(pkg) != null;
    }

    private void register() {
        mTimeRx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) Weather.clearPause();   // a wake: ask again at once
                tickClock();
            }
        };
        IntentFilter tf = new IntentFilter(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        tf.addAction(Intent.ACTION_LOCALE_CHANGED);
        tf.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(mTimeRx, tf, Context.RECEIVER_EXPORTED);
        mPkgRx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                loadSoon(watchApp(i));
            }
        };
        IntentFilter pf = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(mPkgRx, pf, Context.RECEIVER_EXPORTED);
        mMediaRx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                loadSoon(false);
            }
        };
        IntentFilter mf = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        mf.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        mf.addAction(Intent.ACTION_MEDIA_REMOVED);
        mf.addDataScheme("file");
        registerReceiver(mMediaRx, mf, Context.RECEIVER_EXPORTED);
        // the updater's nudge (only holders of its OTA_STATE permission receive it): read its state again
        mUpdateRx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                refreshUpdate();
            }
        };
        registerReceiver(mUpdateRx, new IntentFilter(ProjectorBridge.ACTION_UPDATE_STATE), Context.RECEIVER_EXPORTED);
        refreshUpdate();
        observeTvp();
        mNet = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network n) {
                mMain.post(() -> {
                    loadSoon(true);
                    Weather.clearPause();
                    refreshWeather(false);
                    updateNet();
                });
            }

            @Override
            public void onCapabilitiesChanged(Network n, NetworkCapabilities nc) {
                mMain.post(HomeActivity.this::updateNet);
            }

            @Override
            public void onLost(Network n) {
                mMain.post(HomeActivity.this::updateNet);
            }
        };
        observeLayout();
        updateNet();
        try {
            getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(mNet);
        } catch (Throwable t) {
            mNet = null;
        }
    }

    private ContentObserver mLayoutObs;

    /**
     * The layout in Settings.Secure (the settings provider is direct boot aware, unlike TvProvider): a restore or a reset
     * by the settings backup is shown at once and the dock reloads.
     */
    private void observeLayout() {
        if (mLayoutObs != null) return;
        mLayoutObs = new ContentObserver(mMain) {
            @Override
            public void onChange(boolean self) {
                // Home's own writes are on screen already (or on the way): only another writer's layout is laid out
                if (mApp.layout().current() == mLayoutShown) return;
                relayout();
                refreshCustomize();
                refreshWeather(false);
            }
        };
        try {
            getContentResolver().registerContentObserver(Settings.Secure.getUriFor(HomeLayout.KEY), false, mLayoutObs);
        } catch (Throwable t) {
            mLayoutObs = null;
        }
    }

    /**
     * The corner's network mark (model/NetIcon): the default network's transports, its validation and the Wi-Fi
     * strength; a VPN network carries its underlying transports, so Wi-Fi under a VPN shows the bars and the key.
     */
    private void updateNet() {
        boolean connected = false, wifi = false, eth = false, vpn = false, ok = false;
        int level = -1;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc != null) {
                connected = true;
                wifi = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                eth = nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                vpn = nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
                ok = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                if (vpn && !wifi && !eth) {
                    for (Network u : cm.getAllNetworks()) {
                        NetworkCapabilities uc = cm.getNetworkCapabilities(u);
                        if (uc == null || uc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                        wifi |= uc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                        eth |= uc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                    }
                }
            }
            if (wifi && !eth) {
                WifiManager wm = getSystemService(WifiManager.class);
                @SuppressWarnings("deprecation") int rssi = wm.getConnectionInfo().getRssi();
                int max = Math.max(1, wm.getMaxSignalLevel());
                level = Math.round(wm.calculateSignalLevel(rssi) * 4f / max);
            }
        } catch (Throwable t) {
            Log.w(App.TAG, "network mark: " + t);
        }
        mStatus.setNet(NetIcon.of(connected, wifi, eth, ok, level), NetIcon.vpn(connected, vpn));
    }

    /** TvProvider is not direct boot aware: its observers wait for the unlock (unlocked()). */
    private void observeTvp() {
        if (mTvpObs != null || !mApp.gate().unlocked()) return;
        mTvpObs = new ContentObserver(mMain) {
            @Override
            public void onChange(boolean self) {
                loadSoon(false);
            }
        };
        try {
            getContentResolver().registerContentObserver(TvContract.WatchNextPrograms.CONTENT_URI, true, mTvpObs);
            getContentResolver().registerContentObserver(TvContract.PreviewPrograms.CONTENT_URI, true, mTvpObs);
        } catch (Throwable t) {
            Log.w(App.TAG, "tvp observer: " + t);
        }
    }

    private void unregister() {
        try {
            if (mTimeRx != null) unregisterReceiver(mTimeRx);
            if (mPkgRx != null) unregisterReceiver(mPkgRx);
            if (mMediaRx != null) unregisterReceiver(mMediaRx);
            if (mUpdateRx != null) unregisterReceiver(mUpdateRx);
            if (mTvpObs != null) getContentResolver().unregisterContentObserver(mTvpObs);
            if (mNet != null) getSystemService(ConnectivityManager.class).unregisterNetworkCallback(mNet);
            if (mLayoutObs != null) getContentResolver().unregisterContentObserver(mLayoutObs);
        } catch (Throwable ignored) {
        }
        mTimeRx = mPkgRx = mMediaRx = mUpdateRx = null;
        mTvpObs = null;
        mNet = null;
        mLayoutObs = null;
    }

    /** Full screen: no system bars over Home. */
    private static final class WindowInsetsHide {
        static void apply(Activity a) {
            try {
                a.getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
            } catch (Throwable ignored) {
            }
        }
    }
}
