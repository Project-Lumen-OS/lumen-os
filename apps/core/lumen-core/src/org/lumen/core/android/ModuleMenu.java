// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.lumen.core.ModuleMenuPlan;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.ToggleRow;

/**
 * The menu extension point for Store modules: the rows each installed module declares (ModuleRows, its asset) shown
 * through the menu's own extension API (lumen-menu MenuController.addExtension, the one the screensaver and game rows
 * use), so the menu is never edited for a module. Titles and option labels come from the module's own resources (its
 * translations); values go through its row provider (ModuleRowValues) on a worker thread; a module removed or
 * replaced hides its rows. Package changes rescan. Features a module serves (ModuleRows.serves) are answered by
 * {@link #served}. Main thread for the menu, one worker for scans and provider calls.
 */
final class ModuleMenu {
    private static final String TAG = "LumenCore";

    private static final ModuleMenuPlan PLAN = new ModuleMenuPlan();
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lumen-core-modules");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Map<String, String> sServed = Collections.emptyMap();
    private static Set<String> sCerts = Collections.emptySet();
    private static boolean sStarted;
    private static final List<Runnable> SERVED_WATCHERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private ModuleMenu() {}

    static synchronized void start(Context app) {
        if (sStarted) return;
        sStarted = true;
        sCerts = CoreGuard.moduleCerts(app);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                // the kill switch: a module removed (not replaced) gives back what it held at once
                if (Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction()) && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                        && i.getData() != null) {
                    int uid = i.getIntExtra(Intent.EXTRA_UID, -1);
                    if (uid >= 0) CoreHolder.calls().clientGone(
                            org.lumen.core.CoreCalls.Caller.of(uid, i.getData().getSchemeSpecificPart()));
                }
                refresh(app);
            }
        }, f, Context.RECEIVER_NOT_EXPORTED);
        scan(app);              // the first scan right away: a row a module serves is known before the menu is built
    }

    /** {@code w} runs on the main thread now and after every scan that changed the served features. */
    static void watchServed(Runnable w) {
        SERVED_WATCHERS.add(w);
        MAIN.post(w);
    }

    static String served(String featureId) {
        return featureId == null ? null : sServed.get(featureId);
    }

    /** Scans on the worker, registers the new builds' rows on the main thread. */
    static void refresh(Context app) {
        WORK.execute(() -> scan(app));
    }

    private static void scan(Context app) {
        List<ModuleMenuPlan.Entry> entries = new ArrayList<>();
        for (ModuleScan.Module m : ModuleScan.scan(app, sCerts)) entries.add(new ModuleMenuPlan.Entry(m.pkg, m.versionCode, m.rows));
        ModuleMenuPlan.Result r = PLAN.update(entries);
        boolean changed = !r.served.equals(sServed);
        sServed = r.served;
        for (String c : r.conflicts) Log.w(TAG, "served twice: " + c);
        if (changed) for (Runnable w : SERVED_WATCHERS) MAIN.post(w);
        if (r.added.isEmpty()) return;
        MAIN.post(() -> {
            MenuController built = LumenCore.builtMenu();
            for (ModuleMenuPlan.Entry e : r.added) {
                for (Map.Entry<String, List<ModuleRows.Row>> s : ModuleMenuPlan.bySection(e).entrySet()) {
                    MenuController.addExtension(s.getKey(), new Rows(e, s.getValue()), built);
                }
                Log.i(TAG, "module rows of " + e.build);
            }
        });
    }

    /** The rows of one module build in one section. */
    static final class Rows implements MenuController.Extension {
        private final ModuleMenuPlan.Entry module;
        private final List<ModuleRows.Row> rows;
        private final List<View> views = new ArrayList<>();
        private final List<Runnable> reads = new ArrayList<>();
        private Context app;

        Rows(ModuleMenuPlan.Entry module, List<ModuleRows.Row> rows) {
            this.module = module;
            this.rows = rows;
        }

        @Override public void addRows(Context c, Page page) {
            app = c.getApplicationContext();
            Resources res;
            try {
                res = app.getPackageManager().getResourcesForApplication(module.pkg);
            } catch (PackageManager.NameNotFoundException e) {
                return;                                           // gone before the menu was built
            }
            for (ModuleRows.Row r : rows) {
                View v = row(page, res, r);
                if (v != null) views.add(v);
            }
            onPageShown();
        }

        @Override public void onPageShown() {
            boolean on = PLAN.live(module.build);
            for (View v : views) v.setVisibility(on ? View.VISIBLE : View.GONE);
            if (on) for (Runnable r : reads) WORK.execute(r);
        }

        private View row(Page page, Resources res, ModuleRows.Row r) {
            CharSequence title = text(res, r.title);
            switch (r.kind) {
                case TOGGLE: {
                    ToggleRow t = page.add(new ToggleRow(app, title, (row, wanted) -> {
                        row.setPending(true);
                        write(r, wanted ? "on" : "off", () -> readToggle(row, r));
                    }));
                    reads.add(() -> readToggle(t, r));
                    return t;
                }
                case CHOICE: {
                    List<String> tokens = r.tokens();
                    CharSequence[] labels = new CharSequence[tokens.size()];
                    for (int i = 0; i < labels.length; i++) labels[i] = text(res, r.options.get(tokens.get(i)));
                    ChoiceRow ch = page.add(new ChoiceRow(app, title, labels, (row, index) ->
                            write(r, tokens.get(index), () -> readChoice(row, r, tokens))));
                    reads.add(() -> readChoice(ch, r, tokens));
                    return ch;
                }
                case SCREEN: {
                    String activity = r.activity(module.pkg);
                    if (activity == null) return null;
                    return page.add(new NavRow(app, title, () -> {
                        try {
                            app.startActivity(new Intent().setClassName(module.pkg, activity)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (RuntimeException e) {
                            Log.w(TAG, "open " + module.pkg + "/" + activity + ": " + e);
                        }
                    }));
                }
                default:
                    return null;
            }
        }

        private void write(ModuleRows.Row r, String value, Runnable readBack) {
            WORK.execute(() -> {
                if (!ModuleRowValues.set(app, module.pkg, r.id, value)) Log.w(TAG, r.key(module.pkg) + " refused " + value);
                readBack.run();
            });
        }

        private void readToggle(ToggleRow row, ModuleRows.Row r) {
            String v = ModuleRowValues.get(app, module.pkg, r.id);
            Boolean b = "on".equals(v) ? Boolean.TRUE : "off".equals(v) ? Boolean.FALSE : null;
            MAIN.post(() -> row.setChecked(b));
        }

        private void readChoice(ChoiceRow row, ModuleRows.Row r, List<String> tokens) {
            int i = tokens.indexOf(ModuleRowValues.get(app, module.pkg, r.id));
            MAIN.post(() -> row.setSelected(i));
        }

        private CharSequence text(Resources res, String name) {
            int id = res.getIdentifier(name, "string", module.pkg);
            return id == 0 ? name : res.getText(id);
        }
    }
}
