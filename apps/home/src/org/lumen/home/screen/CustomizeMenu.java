// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.R;
import org.lumen.home.data.Card;
import org.lumen.home.data.MemoryCleaner;
import org.lumen.home.data.TvpSource;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.Looks;
import org.lumen.home.ui.ContextPanel;
import org.lumen.home.ui.ListPanel;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.ThemeMode;
import org.lumen.ui.TvFocus;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Customize Home in the side panel (the round button, MENU, a held OK off the apps): the look (data, assets/home/looks.tsv),
 * the big clock, Continue watching, recommendations, weather, rows of apps, hidden apps, the theme, free up memory, the
 * backup of the menus and Home ({@link BackupMenu}). A change is stored at once, the panel stays open on its row and shows
 * the stored values, Home lays itself out anew behind it.
 */
public final class CustomizeMenu {
    private static final String PAGE = "customize", RECOMMEND = "recommend";
    private static final ThemeMode[] MODES = { ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.AUTO };
    private static final int[] MODE_NAMES = { R.string.theme_light, R.string.theme_dark, R.string.theme_auto };
    private static final int[] MODE_ICONS = { R.drawable.wx_clear_day, R.drawable.wx_clear_night, R.drawable.ic_timer };

    private final Activity mActivity;
    private final App mApp;
    private final Handler mMain;
    private final ContextPanel mPanel;
    private final HomeContent mContent;
    private final ClockAndWeather mClock;
    private final ThemeFade mTheme;
    private final BackupMenu mBackup;

    public CustomizeMenu(Activity a, App app, Handler main, ContextPanel panel, HomeContent content, ClockAndWeather clock, ThemeFade theme) {
        mActivity = a;
        mApp = app;
        mMain = main;
        mPanel = panel;
        mContent = content;
        mClock = clock;
        mTheme = theme;
        mBackup = new BackupMenu(a, app, main, panel, content);
    }

    public void open() {
        mPanel.open(mActivity.getString(R.string.customize_home), null, rows(), PAGE);
    }

    /** Its page Backup, over it. */
    public void openBackup() {
        mBackup.open();
    }

    /** The rows take the stored values again when they are shown, the focus stays on its row. */
    public void refresh() {
        if (mPanel.showing(PAGE)) mPanel.update(rows());
    }

    /** Every mark and switch read from what is stored now. */
    private ArrayList<ListPanel.Item> rows() {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        HomeLayout lay = mApp.layout().current();
        it.add(header(R.string.look_title));
        looks(it, lay);
        it.add(toggle(R.drawable.ic_timer, R.string.hs_clock, lay.clock, l -> l.clock = !l.clock, true).tag("clock"));
        it.add(toggle(R.drawable.ic_history, R.string.cz_continue, lay.cont, l -> l.cont = !l.cont, true).tag("cont"));
        it.add(toggle(org.lumen.icons.R.drawable.lumen_ic_movie, R.string.hs_showcase, lay.showcase, l -> l.showcase = !l.showcase, true).tag("showcase"));
        if (lay.showcase) it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_apps, R.string.cz_recommend_from, this::openRecommend)
                .value(Integer.toString(lay.recommend.size())).tag("recommend"));
        it.add(toggle(R.drawable.ic_cloud, R.string.weather_show, lay.weather, l -> l.weather = !l.weather, false).tag("weather"));
        it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_tiles, R.string.hs_rows,
                () -> change(HomeLayout::cycleRows, true)).value(Integer.toString(lay.rows)).tag("rows"));
        int hidden = mContent.data() == null ? 0 : mContent.data().hidden.size();
        it.add(ListPanel.Item.action(mActivity, R.drawable.ic_eye_off, R.string.cz_hidden_apps, this::openHidden)
                .value(Integer.toString(hidden)).tag("hidden"));
        it.add(header(R.string.theme_title));
        themes(it);
        it.add(header(R.string.hs_system));
        it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_memory, R.string.free_memory, this::freeMemory).tag("memory"));
        it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_restore, R.string.hs_backup, this::openBackup).tag("backup"));
        return it;
    }

    private ListPanel.Item header(int text) {
        return ListPanel.Item.header(mActivity.getString(text));
    }

    private void looks(ArrayList<ListPanel.Item> it, HomeLayout lay) {
        Looks.Look now = Looks.matching(mApp.layout().looks(), lay);
        for (Looks.Look k : mApp.layout().looks()) {
            int name = mActivity.getResources().getIdentifier("home_look_" + k.id, "string", mActivity.getPackageName());
            if (name == 0) continue;                          // a look without its name in this build is not offered
            it.add(ListPanel.Item.action(mActivity, org.lumen.icons.R.drawable.lumen_ic_layout, name, () -> change(l -> l.apply(k), true))
                    .kind(ListPanel.CHECK).on(now == k).tag("look:" + k.id));
        }
        if (now == null) it.add(ListPanel.Item.info(org.lumen.icons.R.drawable.lumen_ic_layout, mActivity.getString(R.string.look_custom)));
    }

    private void themes(ArrayList<ListPanel.Item> it) {
        ThemeMode now = LumenTheme.mode(mActivity);
        for (int i = 0; i < MODES.length; i++) {
            final ThemeMode m = MODES[i];
            ListPanel.Item x = ListPanel.Item.action(mActivity, MODE_ICONS[i], MODE_NAMES[i], () -> {
                if (!LumenTheme.setMode(mActivity, m)) Log.w(App.TAG, "theme not stored");
                mTheme.apply(LumenTheme.palette(mActivity));
                refresh();
            }).kind(ListPanel.CHECK).on(m == now).tag("theme:" + m.name().toLowerCase(Locale.ROOT));
            if (m == ThemeMode.AUTO) x.value(mActivity.getString(R.string.theme_auto_sub));
            it.add(x);
        }
    }

    private ListPanel.Item toggle(int icon, int text, boolean on, Consumer<HomeLayout> change, boolean places) {
        return ListPanel.Item.action(mActivity, icon, text, () -> {
            change(change, places);
            mClock.refresh();
        }).kind(ListPanel.TOGGLE).on(on);
    }

    /** {@code places}: the parts of Home stand elsewhere afterwards (the weather switch only changes the corner). */
    private void change(Consumer<HomeLayout> change, boolean places) {
        mContent.edit(l -> {
            change.accept(l);
            return true;
        }, places ? HomeContent.After.RELAYOUT : HomeContent.After.NOTHING);
        refresh();
    }

    /** Whose recommendations Home shows: the popular films, and each visible app that recommends something. Asked anew each time, for an app may have begun with it today. */
    private void openRecommend() {
        mApp.io().post(() -> {
            Set<String> now = TvpSource.recommending(mActivity.getApplicationContext());
            mMain.post(() -> {
                if (mPanel.showing(PAGE)) mPanel.push(mActivity.getString(R.string.cz_recommend_from), null, recommend(now), RECOMMEND);
            });
        });
    }

    private ArrayList<ListPanel.Item> recommend(Set<String> now) {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        it.add(from(org.lumen.icons.R.drawable.lumen_ic_movie, mActivity.getString(R.string.now_popular), HomeLayout.POPULAR, now));
        if (mContent.data() != null) for (Card k : mContent.data().apps) if (now.contains(k.pkg)) it.add(from(org.lumen.icons.R.drawable.lumen_ic_apps, k.title, k.pkg, now));
        if (it.size() == 1) it.add(ListPanel.Item.info(org.lumen.icons.R.drawable.lumen_ic_apps, mActivity.getString(R.string.cz_recommend_none)));
        return it;
    }

    private ListPanel.Item from(int icon, CharSequence name, String source, Set<String> now) {
        return ListPanel.Item.action(icon, name, () -> {
            mContent.edit(l -> l.recommend.remove(source) || l.recommend.add(source), HomeContent.After.RELOAD);
            if (mPanel.showing(RECOMMEND)) mPanel.update(recommend(now));
            mPanel.updateUnder(PAGE, rows());                                       // it says how many are chosen
        }).kind(ListPanel.TOGGLE).on(mApp.layout().current().recommend.contains(source)).tag("from:" + source);
    }

    private void openHidden() {
        ArrayList<ListPanel.Item> it = new ArrayList<>();
        if (mContent.data() == null || mContent.data().hidden.isEmpty()) {
            it.add(ListPanel.Item.info(R.drawable.ic_eye, mActivity.getString(R.string.hidden_none)));
        } else {
            for (Card k : mContent.data().hidden) {
                it.add(ListPanel.Item.action(R.drawable.ic_eye, k.title, () -> {
                    mPanel.close();
                    mContent.edit(l -> {
                        l.hidden.remove(k.pkg);
                        l.shown.add(k.pkg);
                        return true;
                    }, HomeContent.After.RELOAD);
                }).value(mActivity.getString(R.string.menu_show_app)).tag("show:" + k.pkg));
            }
        }
        mPanel.push(mActivity.getString(R.string.cz_hidden_apps), null, it);
    }

    /**
     * Free up memory: the background processes of installed apps close the way Android closes them itself
     * ({@link MemoryCleaner}), on the io thread; the note says how much came back, the panel stays on its row.
     */
    private void freeMemory() {
        final Context c = mActivity.getApplicationContext();
        mApp.io().post(() -> {
            MemoryCleaner.Result r = MemoryCleaner.run(c);
            mMain.post(() -> TvFocus.toast(mActivity, r.closed == 0 ? mActivity.getString(R.string.free_memory_none)
                    : mActivity.getString(R.string.free_memory_done, Long.toString(r.freedMb), Integer.toString(r.closed)), true));
        });
    }
}
