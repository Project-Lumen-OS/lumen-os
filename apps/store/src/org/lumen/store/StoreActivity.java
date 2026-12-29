// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.view.View;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.TvFocus;

/**
 * Lumen Store's screen: the showcase (ShowcaseView: tabs, the card grid,
 * the passport of the focused card) and a module's page (DetailView: its buttons or its install steps, what it does,
 * its menu row, what is new). What each shows is Shelf, Actions and Steps over the Engine's offers; BACK on a page
 * returns to the showcase on the same card.
 */
public final class StoreActivity extends Activity implements Engine.Listener {
    private Engine engine;
    private Palette pal;
    private ThemeFade theme;
    private ShowcaseView showcase;
    /** The page that is open, null while the showcase is. */
    private DetailView detail;
    /** The package whose page is open, or null for the showcase. */
    private String open;
    /** How long the button for the restart is there before it works: it comes by itself in the place of Update, under a thumb that may still press. */
    private static final long RESTART_REST_MS = 1500;
    /** Since when the open page offers the restart, 0 if it does not; and whether it was pressed. */
    private long restartSince;
    private boolean restarting;
    /** A stick that is put in while the Store is open. */
    private final StorageManager.StorageVolumeCallback sticks = new StorageManager.StorageVolumeCallback() {
        @Override public void onStateChanged(StorageVolume v) {
            if (v.isRemovable() && Environment.MEDIA_MOUNTED.equals(v.getState())) engine.refresh();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        engine = Engine.get(this);
        pal = LumenTheme.palette(this);
        theme = ThemeFade.activity(this, p -> {
            pal = p;
            showcase = null;
            detail = null;
            render();
        });
        UpdateJob.schedule(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        engine.addListener(this);
        getSystemService(StorageManager.class).registerStorageVolumeCallback(getMainExecutor(), sticks);
        theme.start();
        render();
        engine.refresh();
    }

    @Override
    protected void onStop() {
        engine.removeListener(this);
        getSystemService(StorageManager.class).unregisterStorageVolumeCallback(sticks);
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

    private String lang() { return getResources().getConfiguration().getLocales().get(0).getLanguage(); }

    private void render() {
        Shelf s = engine.shelf();
        Card card = open == null ? null : s.card(open);
        if (card == null) open = null;
        if (card == null || card.state != Card.State.RESTART) restartSince = 0;
        else if (restartSince == 0) restartSince = SystemClock.elapsedRealtime();
        if (card != null) {
            if (detail != null && detail.goesOn(card)) return;
            page(detail = new DetailView(this, pal, lang(), card, ModulePackage.of(this, card), engine, this::act));
            return;
        }
        detail = null;
        if (showcase == null) showcase = new ShowcaseView(this, pal, lang(), engine, c -> {
            open = c.pkg();
            render();
        });
        showcase.device(engine.deviceName(), engine.osVersion());
        showcase.source(switch (engine.stick()) {
            case NONE -> "";
            case LIST -> getString(R.string.store_stick);
            case REFUSED -> getString(R.string.store_stick_bad);
        });
        showcase.show(s, empty(s));
        if (showcase.getParent() == null) page(showcase);
    }

    private void page(View v) {
        setContentView(v);
        TvFocus.unclip(v);
    }

    /** What the grid says when its tab holds no card: the check runs, no connection, a refused list, nothing yet. */
    private CharSequence empty(Shelf s) {
        switch (engine.phase()) {
            case LOADING: case IDLE: return getString(R.string.store_checking);
            case OFFLINE: return getString(s.cards.isEmpty() ? R.string.store_offline_none : R.string.store_offline);
            case BAD: return getString(R.string.store_bad);
            default: return getString(R.string.store_empty);
        }
    }

    private void say(int text) { TvFocus.toast(this, text, true); }

    /** A button of a page (DetailView): INSTALL and UPDATE install the build that page shows, nothing else installs. */
    private void act(Actions.Action a, Card card) {
        Access.Offer o = card.offer;
        switch (a) {
            case INSTALL: case UPDATE:
                engine.install(o);
                return;
            case UPDATE_CORE: {                               // the module needs a newer Lumen Core: the Core's own page,
                Access.Offer core = engine.confirmPage(o);    // where the user confirms the Core update with its version,
                if (core != null) {                           // notes and sha256 in front of him
                    open = core.module.pkg;
                    render();
                }
                return;
            }
            case RESTART:                                     // a restart, or one more start of Lumen OS Live (Restart)
                if (restarting || restartSince == 0 || SystemClock.elapsedRealtime() - restartSince < RESTART_REST_MS) return;
                restarting = true;
                say(R.string.store_restarting);
                new Thread(() -> {
                    if (!Restart.now(getApplicationContext())) runOnUiThread(() -> {
                        restarting = false;
                        say(R.string.store_failed);
                    });
                }, "store-restart").start();
                return;
            case ENABLE: case DISABLE:
                engine.turn(o, a == Actions.Action.ENABLE);
                return;
            case REMOVE:
                engine.remove(o);
                return;
            case CANCEL:
                engine.cancel(o);
                return;
            case BACK:
                open = null;
                render();
                return;
            default:
                Opener.run(this, a, ModulePackage.of(this, card.pkg(), true, null));
        }
    }
}
