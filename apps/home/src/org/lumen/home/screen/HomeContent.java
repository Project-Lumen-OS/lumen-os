// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Log;
import android.view.View;

import org.lumen.home.App;
import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;
import org.lumen.home.data.HomeLoader;
import org.lumen.home.data.TvpSource;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.HomeSnapshot;
import org.lumen.home.model.Lanes;
import org.lumen.home.tmdb.Trending;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * What the start page shows, the only owner of it: it loads fresh data, builds the screen anew when that differs from what
 * is shown, stores a changed layout, and keeps the last screen for the next start. Main thread.
 */
public final class HomeContent {
    /** Changes that come together (a package that is replaced, a drive with its files) are loaded once. */
    private static final long SOON_MS = 400;

    private final Context mContext;
    private final App mApp;
    private final Handler mMain;
    private final FirstFrame mStart;
    private final Relayout mRelayout;
    private final BooleanSupplier mMoving;
    private final Consumer<HomeData> mBuild;

    private HomeData mData;
    /** The layout that is shown or on its way to the screen. Another one in the settings was written by somebody else. */
    private HomeLayout mLayout;
    /** The layout that the screen was last built with. */
    private HomeLayout mBuilt;
    private int mSeq;
    private boolean mClosed;
    private boolean mNetwork;
    /** The screen was built before the unlock (no art, no weather): the first fresh data is shown even when it is equal. */
    private boolean mLimited;
    /** Continue cards deleted in this process: a reload read before the provider took the change leaves them out. */
    private final Set<String> mGone = new HashSet<>();
    /** The screen changed in place since it was saved (a deleted Continue card). */
    private boolean mUnsaved;
    private final Runnable mSoon = () -> load(mNetwork);

    /**
     * {@code build} makes the screen of {@link #data}, not while an app is {@code moving}. {@code parts} fade when the layout changes while
     * Home is {@code shown}.
     */
    public HomeContent(Context c, App app, Handler main, FirstFrame start, View[] parts, BooleanSupplier shown, BooleanSupplier moving,
                       Consumer<HomeData> build) {
        mContext = c.getApplicationContext();
        mApp = app;
        mMain = main;
        mStart = start;
        mMoving = moving;
        mBuild = build;
        mRelayout = new Relayout(main, parts, shown, d -> {
            if (mMoving.getAsBoolean()) fadeIn();
            else show(d);
        });
    }

    /** What is on screen, null before the first data. */
    public HomeData data() {
        return mData;
    }

    /** Builds the screen with {@code d}; the order of an app that is being moved stays until it is dropped. */
    public void show(HomeData d) {
        if (!mMoving.getAsBoolean()) build(d);
    }

    /** Builds the screen again after its cards took other places. */
    void rebuild() {
        build(mData);
    }

    private void build(HomeData d) {
        mData = d;
        mLayout = mBuilt = mApp.layout().current();
        mBuild.accept(d);
    }

    /** The screen was built: its parts fade in. */
    public void fadeIn() {
        mRelayout.in();
    }

    // ------------------------------------------------------------------ loading

    public void unlocked() {
        mLimited = true;
    }

    public void loadSoon(boolean network) {
        mNetwork |= network;
        mMain.removeCallbacks(mSoon);
        mMain.postDelayed(mSoon, SOON_MS);
    }

    /**
     * Fresh data from the data lane (local reads only); {@code network} also asks the network lane for a new showcase,
     * which reloads Home when it brings one. Data equal to what is shown changes nothing on screen.
     */
    public void load(boolean network) {
        if (!mApp.gate().unlocked()) return; // apps, prefs and caches come with the unlock, which loads
        mNetwork = false;
        final int seq = ++mSeq;
        final long t0 = SystemClock.uptimeMillis();
        mApp.lanes().post(Lanes.LOAD, () -> {
            HomeData d;
            Trace.beginSection("home:load");
            try {
                d = HomeLoader.load(mContext, mApp);
            } catch (Throwable t) {
                Log.e(App.TAG, "home load", t);
                return;
            } finally {
                Trace.endSection();
            }
            mMain.post(() -> {
                if (seq == mSeq && !mClosed) fresh(d, SystemClock.uptimeMillis() - t0);
            });
        });
        if (network) refreshShowcase();
    }

    /** The screen is gone for good: what is still being loaded is for nobody. */
    public void close() {
        mClosed = true;
    }

    private void fresh(HomeData loaded, long ms) {
        final HomeData d = withoutGone(loaded);
        boolean same = !mLimited && HomeSnapshot.same(mData, d);
        mLimited = false;
        if (!mRelayout.take(d) && !same) {
            Trace.beginSection("home:bind");
            show(d);
            Trace.endSection();
        }
        // what is shown goes into the snapshot of the next start: new data, or the same data after a delete in place
        if (!same && (mData == d || mRelayout.holds(d)) || mUnsaved && same) {
            mUnsaved = false;
            mApp.lanes().post(Lanes.LOAD, () -> mApp.snapshot().write(d));
        }
        mStart.fresh(ms, same);
    }

    /** A new TMDB showcase when the cached one is old, on the network lane; Home reloads when one arrived. */
    private void refreshShowcase() {
        if (!mApp.layout().current().showcase) return;       // the layout shows no recommendations: nothing fetched
        mApp.lanes().once(Lanes.NET, "trending", () -> {
            if (HomeLoader.online(mContext) && Trending.refresh(mContext)) mApp.homeChanged();
        });
    }

    // ------------------------------------------------------------------ a deleted Continue card

    /**
     * Delete in a Continue card's menu: {@code shown} takes the card out of its row where it stands, so Home does not look
     * restarted. The provider's change then brings the same cards and changes nothing (a reload read before it is covered
     * by {@link #withoutGone}). A row deleted down to the hero's share keeps its place until Home is entered again
     * ({@link #replan}). False from {@code shown}: there is no such row, everything is loaded anew.
     */
    public void remove(Card k, Predicate<HomeData> shown) {
        mApp.io().post(() -> TvpSource.hideProgram(mContext, k));
        mGone.add(k.id);
        HomeData was = mData;
        if (was != null && !mMoving.getAsBoolean()) {
            mData = was.withoutContinue(k.id);
            if (shown.test(mData)) {
                mUnsaved = true;   // the reload the provider's change brings writes the snapshot (fresh)
                return;
            }
            mData = was;
        }
        loadSoon(false);
    }

    /** A reload without the Continue cards deleted here; a card the provider no longer has is forgotten. */
    private HomeData withoutGone(HomeData d) {
        for (Iterator<String> it = mGone.iterator(); it.hasNext(); ) {
            String id = it.next();
            if (d.hasContinue(id)) d = d.withoutContinue(id);
            else it.remove();
        }
        return d;
    }

    /** Home is entered: a Continue row deleted down to the hero's share is laid out anew here, not while the user is on it. */
    public void replan() {
        if (mData != null && !mMoving.getAsBoolean() && !mData.planned()) show(mData.replanned());
    }

    // ------------------------------------------------------------------ the layout

    /** What an edit does to the layout. */
    public enum After {
        /** Other cards on the same places (folders, hidden apps): the reload builds the screen once with them. */
        RELOAD,
        /** Other places (a look, a switch, rows): the screen fades to the new one. */
        RELAYOUT,
        /** Only the corner changes. */
        NOTHING
    }

    /** Changes the stored layout with {@code edit} and shows it; an edit that answers false changes nothing. */
    public void edit(Predicate<HomeLayout> edit, After after) {
        HomeLayout l = mApp.layout().get();
        if (!edit.test(l)) return;
        if (!mApp.layout().put(l)) {
            Log.w(App.TAG, "layout not stored");
            return;
        }
        mLayout = mApp.layout().current();
        if (after == After.RELOAD) load(false);
        else if (after == After.RELAYOUT) relayout();
        else mBuilt = mLayout;
    }

    /** Lays the screen out anew: old parts fade out, data is loaded, the new screen is built once. */
    public void relayout() {
        mLayout = mApp.layout().current();
        mRelayout.start(() -> mData);
        load(false);
    }

    /** The screen is built with the stored layout. */
    public boolean builtAsStored() {
        return mBuilt == mApp.layout().current();
    }

    /** The stored layout is one that this screen has not written: a restore or a reset by the settings backup. */
    public boolean layoutOfOthers() {
        return mApp.layout().current() != mLayout;
    }
}
