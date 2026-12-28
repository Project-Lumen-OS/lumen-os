// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;

import org.lumen.home.App;
import org.lumen.home.R;
import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;
import org.lumen.home.img.HeroArtPreload;
import org.lumen.home.img.ImageLoader;
import org.lumen.home.model.ArtRule;
import org.lumen.home.model.HeroBind;
import org.lumen.home.model.HeroRotation;
import org.lumen.home.model.LayoutPlan;
import org.lumen.home.model.Looks;
import org.lumen.home.ui.BackdropView;
import org.lumen.home.ui.ShelfView;
import org.lumen.home.ui.Theme;
import org.lumen.ui.Grid;
import org.lumen.ui.theme.Theme.Motion;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The hero: what to watch, its texts on the shelf ({@link ShelfView}) over its art ({@link BackdropView}). It has the pages
 * (one or two begun series, then films), or follows the focus along the Continue row when there is one, and it turns to
 * the next page by itself ({@link HeroRotation}).
 */
public final class Hero {
    /** The next page waits for its art this often (0.5 s each), then comes anyway. */
    private static final int WAITS = 6, WAIT_MS = 500;

    private final App mApp;
    private final Handler mMain;
    private final ShelfView mShelf;
    private final BackdropView mBackdrop;
    private final Consumer<HeroRotation.State> mScreen;
    private final Runnable mInkChanged;

    private HomeData mData;
    private LayoutPlan mPlan;
    private List<Card> mPages = new ArrayList<>();
    private int mPage;
    /** The card of the Continue row that the shelf stands for. */
    private int mFollowed;
    private boolean mStarted;

    private final HeroBind<Bitmap> mTexts;
    private HeroArtPreload mPreload;
    /** The art that was asked for last, and which answer belongs to it. */
    private String mArtFor = "";
    private int mArtSeq;
    private Bitmap mSharp;
    private boolean mOnArt;

    private final HeroRotation mRotation = new HeroRotation(Motion.HERO_PAGE);
    private final HeroRotation.State mNow = new HeroRotation.State();
    private int mWaited;
    private final Runnable mTurn = this::turn;
    private final Runnable mLoadArt = this::loadArt;

    /**
     * {@code screen} fills in what the hero does not know when it wants to turn (is Home's page shown, a panel over it, the focus on the
     * buttons); {@code inkChanged} runs when art came under the texts of the screen or went.
     */
    public Hero(App app, Handler main, ShelfView shelf, BackdropView backdrop, Consumer<HeroRotation.State> screen, Runnable inkChanged) {
        mApp = app;
        mMain = main;
        mShelf = shelf;
        mBackdrop = backdrop;
        mScreen = screen;
        mInkChanged = inkChanged;
        mTexts = new HeroBind<>(new Shelf());
    }

    // ------------------------------------------------------------------ what it shows

    /** New data in the layout {@code plan}; the page stays where there is still one. */
    public void show(HomeData d, LayoutPlan plan) {
        mData = d;
        mPlan = plan;
        mPages = shown() ? d.heroPages() : new ArrayList<>();
        if (mPage >= Math.max(1, mPages.size())) mPage = 0;
        if (turns()) preload().pages(mPages, mPage);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mShelf.getLayoutParams();
        lp.bottomMargin = Theme.px(Grid.H - plan.shelfBottom);
        mShelf.setLayoutParams(lp);
        mShelf.setSmall(plan.hero == Looks.SMALL);
        mBackdrop.setStillY(plan.stillY(d.plan.continueRow()));
        mArtFor = "";
        if (d.plan.calm || !shown()) {
            mArtSeq++;                                       // art that is still on its way belongs to the screen before
            setArt(HeroArtPreload.NO_ART, -1);
        }
    }

    /** It has its place in this layout (not a look without it, not rows of apps that took its room). */
    public boolean shown() {
        return mPlan == null || mPlan.hero != Looks.NONE;
    }

    /** It has something to show: neither the calm screen nor a layout without it. */
    private boolean filled() {
        return mData != null && !mData.plan.calm && shown();
    }

    /** It has pages of its own, and does not follow a row. */
    private boolean turns() {
        return filled() && !mData.plan.continueRow();
    }

    /** Its two buttons take the focus. */
    public boolean buttons() {
        return shown() && mData != null && mData.plan.heroButtons();
    }

    public void visible(boolean page) {
        mShelf.setVisibility(page && shown() && (mData == null || !mData.plan.calm) ? View.VISIBLE : View.GONE);
    }

    /** The All apps page lies over the art. */
    public void veil(boolean on, boolean animate) {
        mBackdrop.setVeil(on ? 1f : 0f, animate);
    }

    /** The button with the focus, -1 for none. */
    public void focusButton(int i, boolean animate) {
        mShelf.setButtonFocus(i, animate);
    }

    /** The card it stands for right now, null for none. */
    public Card card() {
        if (!filled()) return null;
        if (mData.plan.continueRow()) return mData.cont.get(Math.min(mFollowed, mData.cont.size() - 1));
        return mPages.isEmpty() ? null : mPages.get(mPage % mPages.size());
    }

    /** The focus has moved: {@code begun} is the focused (else the last focused) card of the Continue row. {@code d} is what the screen shows. */
    public void follow(HomeData d, int begun, boolean animate) {
        mData = d;
        mFollowed = begun;
        if (!filled()) return;
        if (d.plan.continueRow()) {
            mShelf.setPages(0, 1);
            if (mTexts.item(card(), false, 0, 1) || mArtFor.isEmpty()) {
                mMain.removeCallbacks(mLoadArt);
                mMain.postDelayed(mLoadArt, animate ? Theme.BACKDROP_DWELL_MS : 0);
            }
            return;
        }
        if (mPages.isEmpty()) return;
        mShelf.setPages(mPage % mPages.size(), mPages.size());
        if (!mShelf.swapping()) bindTexts();
        mMain.removeCallbacks(mLoadArt);
        loadArt();
    }

    /** The shelf's texts for the page current now ({@link HeroBind} skips the same card). */
    private void bindTexts() {
        int n = mPages.size();
        if (n == 0) return;
        int page = mPage % n;
        Card k = mPages.get(page);
        if (k.kind == Card.FEATURE) mTexts.feature(k, page, n);
        else mTexts.item(k, true, page, n);
    }

    /** The shelf behind {@link HeroBind}: texts per card, the badge slot, icons loaded once per app. */
    private final class Shelf implements HeroBind.Target<Bitmap> {
        private final Context mContext = mShelf.getContext();

        @Override
        public void item(Card k, boolean buttons, int page, int pages) {
            mShelf.showItem(k.appLabel, mContext.getString(k.table == Card.T_PREVIEW ? R.string.hs_showcase : R.string.row_continue), k.title, k.meta, k.left, k.progress, buttons, k.progress >= 0);
        }

        @Override
        public void feature(Card k, int page, int pages) {
            mShelf.showFeature(mContext.getString(R.string.now_popular), k.title, k.meta, k.watchLabel);
        }

        @Override
        public void badge(Bitmap b, boolean slot) {
            mShelf.setBadge(b, slot);
        }

        @Override
        public void loadBadge(String pkg) {
            mApp.images().load("icon:" + pkg, Theme.px(32), Theme.px(32), ImageLoader.KIND_ICON, pkg, null, b -> mTexts.badgeLoaded(pkg, b));
        }
    }

    // ------------------------------------------------------------------ its art

    /** The art of its card, chosen by {@link ArtRule}: over the whole screen, in a frame, or the plain field. */
    private void loadArt() {
        Card k = card();
        if (k == null) return;
        String[] uris = HeroArtPreload.uris(k, Theme.px(Grid.W));
        String key = uris[0] + "|" + (uris.length > 1 ? uris[1] : "");
        if (key.equals(mArtFor)) {
            mBackdrop.setProgress(k.progress);
            return;
        }
        mArtFor = key;
        final int seq = ++mArtSeq;
        HeroArtPreload.Art ready = preload().now(k);
        if (ready != null) {
            // preloaded: the page changes in this frame, together with its text
            setArt(ready, k.progress);
            return;
        }
        if (!HeroArtPreload.has(uris)) {
            setArt(HeroArtPreload.NO_ART, -1);
            return;
        }
        if (!mOnArt) ink(true);
        preload().load(k, art -> {
            if (seq == mArtSeq) setArt(art, k.progress);
        }, blur -> {
            if (seq == mArtSeq) mBackdrop.setBlur(mSharp, blur);
        });
    }

    private void setArt(HeroArtPreload.Art a, int progress) {
        mSharp = a.sharp;
        mShelf.setTitleColumns(a.mode == ArtRule.FRAME ? Grid.STILL_COL - 2 : Grid.SHELF_COLS);
        mBackdrop.set(a.mode, a.sharp, a.blur, a.w, a.h, a.mode == ArtRule.NONE ? -1 : progress, mStarted && mBackdrop.isLaidOut());
        ink(a.mode != ArtRule.NONE);
    }

    private void ink(boolean onArt) {
        mOnArt = onArt;
        mShelf.setInk(onArt);
        mInkChanged.run();
    }

    /** Art is under the texts of Home's page: they are white. */
    public boolean onArt() {
        return mOnArt;
    }

    /** Made on first use, after the data lane opened the image cache (never on the main thread at start). */
    private HeroArtPreload preload() {
        if (mPreload == null) {
            int boxW = Theme.px(Grid.span(Grid.STILL_COLS));
            mPreload = new HeroArtPreload(mApp.images(), Theme.px(Grid.W), Theme.px(Grid.H), boxW, Math.round(boxW * 9f / 16f));
        }
        return mPreload;
    }

    // ------------------------------------------------------------------ turning

    /** Home is on screen. */
    public void start() {
        mStarted = true;
        input();
    }

    public void stop() {
        mStarted = false;
        mMain.removeCallbacks(mTurn);
    }

    /** A key went down: the page stays its full time from now on. */
    public void input() {
        mRotation.input(SystemClock.uptimeMillis());
        schedule();
    }

    /** Something that lets it turn or holds it may have changed. */
    public void schedule() {
        mMain.removeCallbacks(mTurn);
        long d = due();
        if (d >= 0) mMain.postDelayed(mTurn, d);
    }

    private long due() {
        mScreen.accept(mNow);
        mNow.started = mStarted;
        mNow.followsRow = mData == null || mData.plan.calm || mData.plan.continueRow();
        mNow.animations = Theme.animations();
        AccessibilityManager am = mApp.getSystemService(AccessibilityManager.class);
        mNow.touchExploration = am != null && am.isTouchExplorationEnabled();
        mNow.pages = mPages.size();
        return mRotation.delay(SystemClock.uptimeMillis(), mNow);
    }

    /** To the next page by itself ({@link HeroRotation}: 8 s, paused on the buttons and after keys). */
    private void turn() {
        long d = due();
        if (d < 0) return; // stopped: a key, the focus or Home coming back plans again
        if (d > 0) {
            mMain.postDelayed(mTurn, d);
            return;
        }
        if (!preload().ready((mPage + 1) % mPages.size()) && mWaited++ < WAITS) {
            preload().moved(mPage);
            mMain.postDelayed(mTurn, WAIT_MS);
            return;
        }
        mWaited = 0;
        page(1);
    }

    /** The next or previous page: dots at once, the text swaps on its own, the art changes ({@link BackdropView}). */
    public void page(int delta) {
        int n = mPages.size();
        if (mData == null || n < 2) return;
        mPage = (mPage + delta + n) % n;
        mShelf.setPages(mPage, n);
        mShelf.swapText(this::bindTexts);
        loadArt();
        preload().moved(mPage);
        mRotation.shown(SystemClock.uptimeMillis() + Motion.HERO_FADE);
        schedule();
    }

    public void restyle() {
        mBackdrop.restyle();
        mShelf.restyle();
    }
}
