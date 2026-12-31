// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.lumen.core.ModuleMenuPlan;
import org.lumen.core.ModuleRowValues;
import org.lumen.menu.quick.ItemKind;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.projector.panel.AddOnRows;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;

/**
 * The menu rows Store modules declare (ModuleRows), on every family: each installed module's rows on
 * their page through the menu's own extension API (lumen-menu MenuController.addExtension), titles, summaries and option
 * labels from the module's own resources (its translations), values kept by Core (ModuleRowValues in the module's
 * settings store), the rows a module allows on the quick menu and the favourite keys (lumen-menu AddOnRows). A module replaced shows its new rows; a module removed hides its rows and
 * loses its values, its quick menu places and its keys (also when it went while the app was not running: the known
 * modules are kept). A module that is switched off gives back what it held and keeps the rest (ModuleMenuPlan). A module with a {@code run} row on runs (ModuleRuns). Package changes rescan. Main thread for the
 * menu, one worker for scans.
 */
final class ModuleMenu {
    private static final String TAG = "LumenCore";
    private static final String PREFS = "lumen_core_modules", KNOWN = "known";

    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lumen-core-modules");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static ModuleMenuPlan sPlan = new ModuleMenuPlan(null);
    private static ModuleRowValues sValues;
    private static ModuleRuns sRuns;
    private static volatile boolean sAwake = true;
    /** Whose packages are modules, from the first scan on; the worker's. */
    private static Set<String> sCerts;
    private static boolean sStarted;
    /** The first scan is through. It reads the signer of every installed app, a second of work in the middle of the start, so the worker does it. */
    private static final CountDownLatch FIRST = new CountDownLatch(1);
    /** A module that asks for its rows before that waits so long at most. */
    private static final long FIRST_MS = 5_000;
    /** A scan that Android did not answer is made again after this long. */
    private static final long SCAN_AGAIN_MS = 30_000;
    /** The groups of rows that stand in a menu now: a value that changes is read again there. */
    private static final List<Rows> SHOWN = new java.util.concurrent.CopyOnWriteArrayList<>();

    private ModuleMenu() {}

    static synchronized void start(Context app, ModuleRowValues values, ModuleRuns runs) {
        if (sStarted) return;
        sStarted = true;
        sValues = values;
        sRuns = runs;
        sPlan = new ModuleMenuPlan(prefs(app).getStringSet(KNOWN, null));
        AddOnRows.install(new Source(app));
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                // the kill switch: a module removed (not replaced) or switched off gives back what it held at once
                if (i.getData() != null && (Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction()) && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                        || Intent.ACTION_PACKAGE_CHANGED.equals(i.getAction()) && switchedOff(c, i.getData().getSchemeSpecificPart()))) {
                    int uid = i.getIntExtra(Intent.EXTRA_UID, -1);
                    if (uid >= 0) CoreHolder.calls().clientGone(
                            org.lumen.core.CoreCalls.Caller.of(uid, i.getData().getSchemeSpecificPart()));
                }
                refresh(app);
            }
        }, f, Context.RECEIVER_NOT_EXPORTED);
        refresh(app);
    }

    /** {@code pkg} is installed and Android has it switched off. */
    static boolean switchedOff(Context c, String pkg) {
        try {
            return !c.getPackageManager().getApplicationInfo(pkg, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The rows of the installed module of {@code pkg}, null when none (the capability "rows"). A call from outside waits for the first scan. */
    static ModuleRows rowsOf(String pkg) {
        if (FIRST.getCount() != 0 && Looper.myLooper() != Looper.getMainLooper()) {
            try {
                FIRST.await(FIRST_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        ModuleMenuPlan.Entry e = sPlan.entry(pkg);
        return e == null ? null : e.rows;
    }

    /** Scans on the worker, registers the new builds' rows on the main thread. */
    static void refresh(Context app) {
        WORK.execute(() -> {
            try {
                if (sCerts == null) sCerts = CoreGuard.moduleCerts(app);
                scan(app);
            } finally {
                FIRST.countDown();
            }
        });
    }

    /** Android asleep or awake: the runs follow (ModuleRuns: the light parked and given back). */
    static void screen(Context app, boolean on) {
        sAwake = on;
        ModuleRuns r = sRuns;
        if (r == null) return;
        if (!on) r.sleep();
        else r.wake();
        applyRuns();
    }

    /** A row's value changed (menu, quick menu, a key, the network API): the runs follow, the row and its tile read again. */
    static void changed(String key) {
        applyRuns();
        readAgain(key);
        readAgain(key + NOTE_READ);
        MAIN.post(() -> {
            MenuController m = LumenCore.builtMenu();
            if (m != null) m.moduleRowsChanged();
        });
    }

    private static void readAgain(String what) {
        for (Rows r : SHOWN) {
            Runnable read = r.reads.get(what);
            if (read != null) WORK.execute(read);
        }
    }

    /** The key suffix of the read of a row's live line (CoreProtocol.noteKey). */
    private static final String NOTE_READ = "#note";

    /** A running module wrote or removed the live line under one of its rows (settings key note.ID): it reads again. */
    static void noteChanged(String pkg, String settingsKey) {
        if (pkg == null || settingsKey == null || !settingsKey.startsWith(CoreProtocol.NOTE_KEY_PREFIX)) return;
        String id = settingsKey.substring(CoreProtocol.NOTE_KEY_PREFIX.length());
        readAgain(ModuleRows.Row.key(pkg, id) + NOTE_READ);
    }

    private static void applyRuns() {
        ModuleRuns r = sRuns;
        ModuleRowValues v = sValues;
        if (r == null || v == null) return;
        Set<String> want = ModuleMenuPlan.runs(sPlan.entries(), v::get, sAwake);
        MAIN.post(() -> r.apply(want));
    }

    private static SharedPreferences prefs(Context app) {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void scan(Context app) {
        List<ModuleMenuPlan.Entry> found;
        try {
            found = ModuleScan.scan(app, sCerts);
        } catch (RuntimeException e) {
            Log.w(TAG, "module scan: " + e);                     // nothing decided on a failed scan, or no module would run until the next package comes or goes
            MAIN.postDelayed(() -> refresh(app), SCAN_AGAIN_MS);
            return;
        }
        ModuleMenuPlan.Result r = sPlan.update(found);
        FIRST.countDown();
        prefs(app).edit().putStringSet(KNOWN, new TreeSet<>(sPlan.known())).apply();
        for (String pkg : r.removed) {                              // removed: its values, quick menu places and keys go
            if (sValues != null) sValues.forget(pkg);
            MAIN.post(() -> AddOnRows.forget(app, pkg));
            Log.i(TAG, "module removed: " + pkg + ", its rows, places and settings gone");
        }
        applyRuns();
        if (!r.changed) return;
        MAIN.post(() -> {
            MenuController built = LumenCore.builtMenu();
            for (ModuleMenuPlan.Entry e : r.added) {
                // each group of rows beside the stock rows it names (ModuleRows places), else at its section's end
                for (Map.Entry<ModuleMenuPlan.Place, List<ModuleRows.Row>> s : ModuleMenuPlan.byPlace(e).entrySet()) {
                    MenuController.addExtension(s.getKey().section(), s.getKey().beside(), new Rows(e, s.getValue()), built);
                }
                Log.i(TAG, "module rows of " + e.build);
            }
            for (Rows rows : SHOWN) rows.onPageShown();                // a page that is open now: the rows of a module that went off go at once
            if (built != null) built.moduleRowsReplaced();
        });
    }

    /** What the quick menu and the favourite keys ask about module rows (lumen-menu AddOnRows). */
    private static final class Source implements AddOnRows.Source {
        private final Context app;

        Source(Context app) { this.app = app; }

        @Override public List<AddOnRows.Item> items() {
            List<AddOnRows.Item> out = new ArrayList<>();
            for (ModuleMenuPlan.Entry e : sPlan.entries()) {
                for (ModuleRows.Row r : e.rows.rows()) {
                    boolean quick = r.pinnable(ModuleRows.Pin.QUICK), keys = r.pinnable(ModuleRows.Pin.KEYS);
                    if (quick || keys) out.add(new AddOnRows.Item(r.key(e.pkg), kind(r), r.section, quick, keys, r.beside()));
                }
            }
            return out;
        }

        @Override public CharSequence title(String key) {
            ModuleRows.Row r = sPlan.row(key);
            return r == null ? null : text(app, ModuleRows.Row.pkgOf(key), r.title);
        }

        /** The drawable {@code row_ID} of the module, for the row ID. */
        @Override public Drawable icon(String key) {
            ModuleRows.Row r = sPlan.row(key);
            if (r == null) return null;
            String pkg = ModuleRows.Row.pkgOf(key);
            try {
                Resources res = app.getPackageManager().getResourcesForApplication(pkg);
                int id = res.getIdentifier("row_" + r.id, "drawable", pkg);
                return id == 0 ? null : res.getDrawable(id, null);
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException e) {
                return null;
            }
        }

        @Override public AddOnRows.Value value(Context c, String key) {
            ModuleRows.Row r = sPlan.row(key);
            String pkg = ModuleRows.Row.pkgOf(key);
            if (r == null || sValues == null) return null;
            switch (r.kind) {
                case SCREEN: return new AddOnRows.Value(null, null);
                case TOGGLE: return new AddOnRows.Value(ModuleRows.ON.equals(sValues.get(pkg, r)), null);
                case CHOICE: return new AddOnRows.Value(null, text(app, pkg, r.options.get(sValues.get(pkg, r))));
                default: return new AddOnRows.Value(null, sValues.get(pkg, r));
            }
        }

        @Override public boolean press(Context c, String key) {
            ModuleRows.Row r = sPlan.row(key);
            String pkg = ModuleRows.Row.pkgOf(key);
            if (r == null || sValues == null) return false;
            if (r.kind == ModuleRows.Kind.SCREEN) return open(app, pkg, r);
            if (sValues.step(pkg, r) == null) return false;
            changed(key);
            return true;
        }
    }

    private static ItemKind kind(ModuleRows.Row r) {
        switch (r.kind) {
            case TOGGLE: return ItemKind.TOGGLE;
            case SCREEN: return ItemKind.ACTION;
            default: return ItemKind.CHOICE;                        // a choice, or a slider stepped from its tile
        }
    }

    /** The menu that shows the row takes the user back to it; without one (a favourite key) BACK leads to what was on the screen. */
    private static boolean open(Context app, String pkg, ModuleRows.Row r) {
        String activity = r.activity(pkg);
        if (activity == null) return false;
        Intent screen = new Intent().setClassName(pkg, activity);
        if (app.getPackageManager().resolveActivity(screen, 0) == null) {
            Log.w(TAG, "open " + pkg + "/" + activity + ": not there");
            return false;
        }
        MenuController menu = LumenCore.builtMenu();
        if (menu == null) return ScreenReturnActivity.open(app, List.of(screen), null);
        menu.openScreen(screen);
        return true;
    }

    private static CharSequence text(Context app, String pkg, String name) {
        if (name == null) return null;
        try {
            Resources res = app.getPackageManager().getResourcesForApplication(pkg);
            int id = res.getIdentifier(name, "string", pkg);
            return id == 0 ? name : res.getText(id);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** The rows of one module build in one section. */
    static final class Rows implements MenuController.Extension {
        private final ModuleMenuPlan.Entry module;
        private final List<ModuleRows.Row> rows;
        /** What stands in the menu of now, and what reads each of them again. */
        private final List<View> views = new ArrayList<>();
        private final Map<String, Runnable> reads = new java.util.concurrent.ConcurrentHashMap<>();
        private Context app;

        Rows(ModuleMenuPlan.Entry module, List<ModuleRows.Row> rows) {
            this.module = module;
            this.rows = rows;
        }

        @Override public void addRows(Context c, Page page) {
            app = c.getApplicationContext();
            views.clear();                                         // the rows of the menu that was built before this one
            reads.clear();
            for (ModuleRows.Row r : rows) {
                CharSequence title = text(app, module.pkg, r.title);
                if (title == null) return;                         // gone before the menu was built
                View v = row(page, title, r);
                if (v == null) continue;
                // its name outside the menu, as a stock row's: the anchor rule and the professional page's remote keys
                // (lumen-menu Beside, ProKeys) know a module's row by it, a favourite key keeps do:mod:PACKAGE/ID
                if (v instanceof Row) ((Row) v).setKey(r.key(module.pkg));
                views.add(v);
                CharSequence summary = r.summary() == null ? null : text(app, module.pkg, r.summary());
                if (summary != null) {
                    TextRow line = page.add(new TextRow(app, summary));
                    views.add(line);
                    // a module that runs may put a live line there while its row is on (the network API's code)
                    if (r.runs()) reads.put(r.key(module.pkg) + NOTE_READ, () -> {
                        String n = sValues == null ? null : sValues.note(module.pkg, r);
                        MAIN.post(() -> line.setText(n != null ? n : summary));
                    });
                }
            }
            if (!SHOWN.contains(this)) SHOWN.add(this);
            onPageShown();
        }

        @Override public void onPageShown() {
            boolean on = sPlan.live(module.build);
            for (View v : views) v.setVisibility(on ? View.VISIBLE : View.GONE);
            if (on) for (Runnable r : reads.values()) WORK.execute(r);
        }

        @Override public void onMenuGone() {
            SHOWN.remove(this);
            views.clear();
            reads.clear();
        }

        private View row(Page page, CharSequence title, ModuleRows.Row r) {
            String key = r.key(module.pkg);
            switch (r.kind) {
                case TOGGLE: {
                    ToggleRow t = page.add(new ToggleRow(app, title, (row, wanted) -> {
                        row.setPending(true);
                        write(r, wanted ? ModuleRows.ON : ModuleRows.OFF);
                    }));
                    reads.put(key, () -> {
                        String v = sValues.get(module.pkg, r);
                        MAIN.post(() -> t.setPending(false).setChecked(ModuleRows.ON.equals(v)));
                    });
                    return t;
                }
                case CHOICE: {
                    List<String> tokens = r.tokens();
                    CharSequence[] labels = new CharSequence[tokens.size()];
                    for (int i = 0; i < labels.length; i++) {
                        CharSequence l = text(app, module.pkg, r.options.get(tokens.get(i)));
                        labels[i] = l == null ? tokens.get(i) : l;
                    }
                    ChoiceRow ch = page.add(new ChoiceRow(app, title, labels, (row, index) -> write(r, tokens.get(index))));
                    reads.put(key, () -> {
                        int i = tokens.indexOf(sValues.get(module.pkg, r));
                        MAIN.post(() -> ch.setSelected(i));
                    });
                    return ch;
                }
                case SLIDER: {
                    SliderRow s = page.add(new SliderRow(app, title, r.min, r.max, (row, value) -> write(r, String.valueOf(value))));
                    s.setStep(r.step);
                    reads.put(key, () -> {
                        int v = Integer.parseInt(sValues.get(module.pkg, r));
                        MAIN.post(() -> s.setValue(v));
                    });
                    return s;
                }
                case SCREEN:
                    return r.activity(module.pkg) == null ? null : page.add(new NavRow(app, title, () -> open(app, module.pkg, r)));
                default:
                    return null;
            }
        }

        private void write(ModuleRows.Row r, String value) {
            WORK.execute(() -> {
                if (!sPlan.live(module.build)) return;            // pressed while the module went off: what the user had set stays
                if (sValues == null || !sValues.set(module.pkg, r, value)) Log.w(TAG, r.key(module.pkg) + " refused " + value);
                changed(r.key(module.pkg));
            });
        }
    }
}
