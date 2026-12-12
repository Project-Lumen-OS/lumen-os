// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.View;

import java.util.List;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.page.PaneProgress;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.TwoPane;

/**
 * Lumen Store's screen, the Lumen settings look (lumen-ui TwoPane, the problem report's shape): on the left what the
 * Store is and the last check, on the right the modules (installed, then available) or one module's page with its
 * actions; what each shows is StoreView. BACK on a module's page returns to the list.
 */
public final class StoreActivity extends Activity implements Engine.Listener {
    /** A module this unit's Lumen OS is too old for: its row greyed (the line says which version it needs). */
    private static final float GREYED = 0.5f;

    private Engine engine;
    private Palette pal;
    private ThemeFade theme;
    /** The package whose page is open, or null for the list. */
    private String open;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        engine = Engine.get(this);
        pal = LumenTheme.palette(this);
        theme = ThemeFade.activity(this, p -> {
            pal = p;
            render();
        });
        UpdateJob.schedule(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        engine.addListener(this);
        theme.start();
        render();
        engine.refresh();
    }

    @Override
    protected void onStop() {
        engine.removeListener(this);
        theme.stop();
        super.onStop();
    }

    @Override public void onStoreChanged() {
        if (!isFinishing() && !isDestroyed()) render();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (open != null) {
            open = null;
            render();
            return;
        }
        super.onBackPressed();
    }

    private Drawable icon(int res) { return getDrawable(res); }

    private void render() {
        StoreView v = engine.view();
        StoreView.Item it = open == null ? null : find(v, open);
        if (it == null) open = null;
        TwoPane page = new TwoPane(this, pal);
        page.footer(icon(R.drawable.lumen_ic_check_circle), getString(R.string.store_footer));
        if (it == null) list(page, v);
        else module(page, it);
        setContentView(page);
    }

    private static StoreView.Item find(StoreView v, String pkg) {
        for (StoreView.Item i : v.installed) if (i.offer.module.pkg.equals(pkg)) return i;
        for (StoreView.Item i : v.available) if (i.offer.module.pkg.equals(pkg)) return i;
        return null;
    }

    private String lang() { return getResources().getConfiguration().getLocales().get(0).getLanguage(); }

    private void list(TwoPane page, StoreView v) {
        CharSequence note;
        switch (engine.phase()) {
            case LOADING: note = getString(R.string.store_checking); break;
            case OFFLINE: note = getString(v.empty() ? R.string.store_offline_none : R.string.store_offline); break;
            case BAD: note = getString(R.string.store_bad); break;
            default: note = getString(R.string.store_about);
        }
        page.guide(getString(R.string.store_crumb), getString(R.string.store_title), note);
        long last = engine.lastCheck();
        page.meta(getString(R.string.store_last_check), last <= 0 ? getString(R.string.store_never)
                : DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
        page.clear(true);
        View first = StoreView.fill(v, new StoreView.Page<View>() {
            @Override public void section(boolean installed) {
                page.section(getString(installed ? R.string.store_section_installed : R.string.store_section_available));
            }

            @Override public View item(StoreView.Item i) { return StoreActivity.this.item(page, i); }
        });
        if (v.empty()) page.item(icon(R.drawable.lumen_ic_info), getString(R.string.store_empty), true);
        page.space(18);
        PaneRow check = page.row(icon(R.drawable.lumen_ic_refresh), getString(R.string.store_action_check), null);
        check.setOnClickListener(x -> engine.refresh());
        View f = first != null ? first : check;
        f.post(f::requestFocus);
    }

    private PaneRow item(TwoPane page, StoreView.Item i) {
        PaneRow r = page.row(icon(i.offer.module.kind == Catalog.Kind.APP ? R.drawable.lumen_ic_apps : R.drawable.lumen_ic_tiles),
                i.offer.module.name(lang()), line(i));
        r.setOnClickListener(x -> {
            open = i.offer.module.pkg;
            render();
        });
        if (i.line == StoreView.Line.NEEDS_OS) r.setAlpha(GREYED);          // the unit's Lumen OS is too old for it
        return r;
    }

    private String line(StoreView.Item i) {
        switch (i.line) {
            case UPDATE: return getString(R.string.store_state_update, i.version);
            case AVAILABLE: return getString(R.string.store_state_available, i.version);
            case REFUSED: return getString(R.string.store_state_refused);
            case NEEDS_OS: return getString(R.string.store_state_needs_os, i.version);
            case DOWNLOADING: return getString(R.string.store_state_downloading, i.percent);
            case INSTALLING: return getString(R.string.store_state_installing);
            case REMOVING: return getString(R.string.store_state_removing);
            case FAILED: return getString(R.string.store_failed);
            default: return getString(R.string.store_state_installed, i.version);
        }
    }

    private void module(TwoPane page, StoreView.Item i) {
        Catalog.Module m = i.offer.module;
        String about = m.summary(lang());
        page.guide(getString(R.string.store_title), m.name(lang()), about.isEmpty() ? null : about);
        String level = m.preinstalled ? getString(R.string.store_built_in)
                : m.level == Catalog.Level.REQUIRED ? getString(R.string.store_required) : null;
        page.meta(getString(R.string.store_by, m.developer), level != null ? level : line(i));
        if (i.line == StoreView.Line.DOWNLOADING || i.line == StoreView.Line.INSTALLING) {
            PaneProgress p = page.progress();
            p.set(line(i), "", i.line == StoreView.Line.DOWNLOADING ? i.percent / 100f : 1f);
        }
        List<StoreView.Action> actions = StoreView.actions(i);
        View first = null;
        for (StoreView.Action a : actions) {
            if (a == StoreView.Action.KEPT) {                     // why there is no Remove: a line, not a button
                page.item(icon(R.drawable.lumen_ic_info), getString(i.offer.kept == Access.Kept.REQUIRED
                        ? R.string.store_keep_required : R.string.store_keep_built_in), true);
                continue;
            }
            PaneRow r = action(page, i, a);
            if (first == null) first = r;
        }
        View f = first;
        if (f != null) f.post(f::requestFocus);
    }

    private PaneRow action(TwoPane page, StoreView.Item i, StoreView.Action a) {
        PaneRow r;
        switch (a) {
            case INSTALL:
                r = page.row(icon(R.drawable.lumen_ic_install), getString(R.string.store_action_install), line(i));
                r.setOnClickListener(x -> engine.install(i.offer));
                return r;
            case UPDATE:
                r = page.row(icon(R.drawable.lumen_ic_refresh), getString(R.string.store_action_update), line(i));
                r.setOnClickListener(x -> engine.install(i.offer));
                return r;
            case REMOVE:
                r = page.row(icon(R.drawable.lumen_ic_delete), getString(R.string.store_action_remove), null);
                r.setOnClickListener(x -> engine.remove(i.offer));
                return r;
            default:
                r = page.row(icon(R.drawable.lumen_ic_arrow_back), getString(R.string.lumen_back), null);
                r.setOnClickListener(x -> {
                    open = null;
                    render();
                });
                return r;
        }
    }
}
