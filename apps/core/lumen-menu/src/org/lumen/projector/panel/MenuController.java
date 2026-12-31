// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.menu.GearKeyChoice;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.menu.Trait;
import org.lumen.menu.sound.OutputRefresh;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.GuestRows.Placed;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.system.SettingsPage;
import org.lumen.system.SystemPages;
import org.lumen.ui.theme.Theme;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The menu of every projector, built ONLY from the device profile (MenuSpec). It shows the values of the
 * {@link FeatureStore} and hands it every change; it keeps none of them, never calls a HAL and never asks which projector it
 * runs on. A feature the profile does not name gets nothing; a row whose value the device did not read shows no value (never
 * invented).
 *
 * <p>This is its face for the app and the modules. Its parts: what the user's changes, questions and refusals go through
 * ({@link MenuChanges}), the pages ({@link MenuPages}, {@link OwnPages}), their rows and what they show ({@link RowBinder}), the card with the user's
 * tiles ({@link QuickCard}) and the window with its keys and its ways in ({@link MenuWindow}).
 *
 * <p>Windows: through a {@link PanelHost}: the overlay host by default, or the
 * activity host of a device app that adds no overlay windows. The views and every rule are the same in both.
 * An adapter that also implements {@link ProjectorFeatures.Live} is told the section on screen and may push live
 * values for it (the level angles).
 */
public final class MenuController {
    static final String TAG = "LumenMenu";
    /** Where the recipe puts the device profile: file devices/&lt;c&gt;/menu.json assets/lumen_menu/menu.json. */
    public static final String PROFILE_ASSET = "lumen_menu/menu.json";
    /** Preferences of the menu (the name is older than this class: users have their last tile there). */
    public static final String PREFS = "lumen_panel";

    static final long CHOICE_COMMIT_MS = 500;
    /** A closed panel's exit animation and a frame more: then the action behind it runs. */
    static final long AFTER_CLOSE_MS = Theme.Motion.STOCK_PANEL_EXIT + 60;

    /** Device pages shown inside the panel (null: none, the menu then asks ProjectorFeatures.open). */
    public interface Pages {
        Page page(FeatureId id, MenuController menu);
    }

    /** Rows another module adds to a page: the Store modules' (lumen-core ModuleMenu). */
    public interface Extension {
        /** Once per built menu (again after a locale change): add rows with {@code page.add(...)}. */
        void addRows(Context app, Page page);

        /** Each time the page shows: load the values of your rows. */
        default void onPageShown() {}

        /** The menu that has your rows is gone: let them go. Another one asks for new rows. */
        default void onMenuGone() {}
    }

    /** An owner that is short of memory lets the menu go when nothing of it is left. Main thread. */
    public interface Owner {
        /** A window of this menu opens, also of one that was let go (BACK of a screen that it opened). */
        void opens(MenuController m);

        /** No window of it is left and none is about to open: {@link #dispose} may come now. */
        void idle(MenuController m);
    }

    private static final Map<String, List<Placed>> EXTENSIONS = new LinkedHashMap<>();

    /**
     * Registers rows for {@code section} (a MenuSpec section id) in every menu built from now on and in {@code built}
     * (lumen-core ModuleMenu: a Store module's places): right after the first row of {@code beside} (menu row keys,
     * {@link FeatureId#ofKey}) this menu shows, on that row's page (a page of the profile, a section); none shown: at the end of
     * {@code section}.
     */
    public static void addExtension(String section, List<String> beside, Extension x, MenuController built) {
        if (section == null || x == null) return;
        Placed p = new Placed(x, beside == null ? Collections.emptyList() : new ArrayList<>(beside));
        EXTENSIONS.computeIfAbsent(section, k -> new ArrayList<>()).add(p);
        if (built != null) built.pages.add(section, p);
    }

    /** Reads the profile from the app's assets; problems are logged and give an empty menu (fail closed). */
    public static MenuProfile profile(Context c) {
        String json = "";
        try (InputStream in = c.getAssets().open(PROFILE_ASSET)) {
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.e(TAG, "no menu profile " + PROFILE_ASSET + ": " + e);
        }
        MenuProfile p = MenuProfile.parse(json);
        for (String s : p.problems()) Log.e(TAG, "menu profile: " + s);
        return p;
    }

    final Context app;
    /** The values and every change of them. The menu only shows them. */
    final FeatureStore store;
    final MenuProfile profile;
    final MenuSpec spec;
    final ProjectorFeatures dev;
    final ValueText text;
    final Pages devicePages;
    final PanelHost host;
    final RowBinder rows;
    final MenuPages pages;
    final OwnPages own;
    final QuickCard quick;
    final MenuWindow window;
    final MenuChanges changes;
    private final SignalWatch signal;
    /** the sound rows read again on audio device changes while the menu is open (OutputRefresh) */
    final OutputWatch outputWatch;
    private Owner owner;
    /** Requests that wait for values and actions that wait for the menu to be gone. */
    private int pending;
    /** This menu asked for the values, or it missed some while it was closed. */
    private boolean asked, behind;
    private boolean attached;
    /** The way back to this menu that a screen got last. While it waits under that screen ({@link ScreenReturnActivity#leadsTo}) the menu stays whole, with the rows of the modules, and is not idle. */
    private Runnable wayBack;
    private ProKeys proKeys;

    /** The menu in {@code host} (null: the overlay host). {@link #dispose} ends it. */
    public MenuController(Context c, FeatureStore store, Pages devicePages, PanelHost host) {
        this.app = c.getApplicationContext();
        this.store = store;
        this.dev = store.device();
        this.profile = store.profile();
        this.text = new ValueText(app, profile);
        this.devicePages = devicePages;
        this.host = host != null ? host : OverlayPanelHost.get(app);
        this.spec = MenuSpec.of(profile);
        for (FeatureId f : profile.features()) {
            if (!f.own() && !dev.implemented().contains(f)) Log.e(TAG, "adapter lacks " + f + ": its rows are not shown");
        }
        changes = new MenuChanges(this);
        rows = new RowBinder(this);
        pages = new MenuPages(this);
        own = new OwnPages(this);
        quick = new QuickCard(this);
        window = new MenuWindow(this);
        signal = new SignalWatch(store, window::ours);
        outputWatch = new OutputWatch(app, window::ours, this::refresh);
        pages.build();
        quick.build();
        window.restoreTile();
        pages.finish(EXTENSIONS);
        attach();
    }

    /** The values and the pairing requests reach this menu, from the start and again when one that was disposed of opens (BACK of a screen). */
    private void attach() {
        if (attached) return;
        attached = true;
        behind = now() != null;
        store.listen(values);
        BtPairing.answer(app, host, pairing);                  // a pairing request never opens behind the menu
    }

    /** The owner drops this menu (a new language, no memory to spare): nothing holds it any more. */
    public void dispose() {
        close();
        attached = false;
        store.unlisten(values);
        pages.guests.gone();
        BtPairing.gone(pairing);
        outputWatch.stop();
        stopHotspotWatch();
        quick.live(false);
        window.live(null);
    }

    public void setOwner(Owner o) { owner = o; }

    void checkIdle() { if (window.gone() && pending == 0 && !ScreenReturnActivity.leadsTo(wayBack) && owner != null) safe("idle", () -> owner.idle(this)); }

    // ================================================================== small words for the parts

    MenuState now() { return store.now(); }

    String value(FeatureId f) { return now() == null ? null : now().get(f); }

    boolean has(FeatureId f) { return store.offers(f, Origin.MENU); }

    String s(int res) { return res == 0 ? "" : app.getString(res); }

    /** A string of the app or the module by resource name ("" when it does not exist). */
    String named(String name) { return ValueText.named(app, name); }

    Locale locale() { return app.getResources().getConfiguration().getLocales().get(0); }

    static void safe(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.e(TAG, what + " failed", t);
        }
    }

    // ================================================================== values

    /** The values changed, by whoever. A closed menu only takes those it asked for itself: the next opening shows the others. */
    private final FeatureStore.Listener values = new FeatureStore.Listener() {
        @Override public void changed(MenuState st) {
            if (asked || shows()) apply(st);
            else behind = true;
        }

        @Override public boolean shows() { return window.ours() || proKeys != null && proKeys.bar() != null; }
    };

    /** Shows the values of the store on every row and tile. */
    private void apply(MenuState st) {
        asked = behind = false;
        pages.follow(st);
        rows.show(st);
        own.show(st);
        changes.rememberEye(st);
        quick.show(st);
        window.valuesShown();
        pages.valuesShown();                                  // a remote key waiting for a page's values (ProKeys)
    }

    /** The same with the values of now: a change that was not taken leaves the row at once. */
    void showNow() { apply(now()); }

    /** The values that come next are for this menu, also when it is closed by then. */
    void asks() { asked = true; }

    /** Re-reads every value, the rows follow. */
    public void refresh() {
        if (window.quiet()) return;        // the shown hook of a repaint: the values are fresh
        asked = true;
        store.refresh();
    }

    /** A row of a Store module has another value now: its tile says so. */
    public void moduleRowsChanged() { quick.changed(); }

    /** Other rows of Store modules are there than before (one came, went, or was switched off or on): the quick menu has their tiles, and no others. */
    public void moduleRowsReplaced() { quick.replaced(); }

    /** Runs {@code then} once the values are not older than {@code maxAgeMs}. */
    void fresh(long maxAgeMs, Runnable then) {
        asked = true;
        pending++;
        store.fresh(maxAgeMs, () -> {
            pending--;
            safe("request", then);
            checkIdle();
        });
    }

    /** A window of the menu opens: it takes part again, and shows what changed while it was closed. */
    void opening() {
        attach();
        if (owner != null) owner.opens(this);
        if (behind) apply(now());
    }

    void closed() { outputWatch.stop(); }

    /** The sound rows follow the audio devices while the menu is open (OutputWatch, OutputRefresh). */
    void watchOutputs() {
        if (OutputRefresh.watch(rows.row(FeatureId.SOUND_OUTPUT) != null, rows.row(FeatureId.SOUND_EARC) != null)) outputWatch.start();
    }

    /** The picture page names the format live, and options with a stock support list follow the content (SignalWatch). */
    void watchSignal() {
        boolean follows = pages.page(MenuSpec.PICTURE) != null;
        for (FeatureId f : profile.features()) follows |= profile.hasSupport(f);
        if (follows) signal.start();
    }

    private BroadcastReceiver hotspotWatch;

    /**
     * While the Network popup can be on screen, Android's hotspot state and a saved name or password read the rows
     * again (the switch follows a start that ends late or fails, the new name shows after the text screen). The
     * watch ends at the first change after the menu closed.
     */
    void watchHotspot() {
        if (hotspotWatch != null) return;
        hotspotWatch = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (window.showing()) refresh();
                else stopHotspotWatch();
            }
        };
        app.registerReceiver(hotspotWatch, org.lumen.system.Hotspot.changes(), Context.RECEIVER_NOT_EXPORTED);
    }

    private void stopHotspotWatch() {
        if (hotspotWatch == null) return;
        try {
            app.unregisterReceiver(hotspotWatch);
        } catch (RuntimeException e) {
            Log.w(TAG, "hotspot watch: " + e);
        }
        hotspotWatch = null;
    }

    // ================================================================== what a row opens

    /** OK on a row that opens something: a page of the menu, the device's, or a screen of the projector or another app. */
    void screen(FeatureId f) {
        switch (f) {
            case SOURCE_LIST -> own.openSources();
            case SETTINGS_HDMI -> own.openHdmi();
            case SETTINGS_LICENCES -> push(LicencesPage.build(app));
            case MIRROR_DIAG -> push(MirrorDiagPage.build(app));
            case SETTINGS_PARENTAL -> own.openParental();
            case BLUETOOTH_ADD -> own.bluetooth().openSearch();
            case SETTINGS_SLEEP_TIMER -> pushFirst(pages.devicePage(f));
            default -> {
                boolean may = (!f.is(Trait.SETUP_GATED) || setupDone(f.id)) && !changes.refused(f);
                if (may && f.is(Trait.OWN_SCREEN)) ownScreen(f);
                else if (may) deviceScreen(f);
            }
        }
    }

    /** A screen of the menu's app or of another one. BACK on it leads to this page and row again, as stock. */
    private void ownScreen(FeatureId f) {
        if (f.is(Trait.OVER_MENU)) open(f, null);             // the menu steps aside (KeyTools)
        else leave(window.backTo(f), back -> store.open(f, back));
    }

    /**
     * A screen of a Store module, from its row or its tile. BACK on it leads to this page and row again, as from the menu's own rows; from a
     * key of the remote, with no menu on the screen, it leads to what was there.
     */
    public void openScreen(Intent screen) {
        Runnable back = window.restorer();
        Predicate<Runnable> open = way -> ScreenReturnActivity.open(app, List.of(screen), way);
        if (back != null) leave(back, open);
        else if (!open.test(null)) host.toast(R.string.lumen_m_toast_failed);
    }

    /** {@code back} was taken before: the menu closes, and then {@code open} shows the screen over what was under it. */
    private void leave(Runnable back, Predicate<Runnable> open) {
        closeThen(() -> {
            if (!opens(back, open)) host.toast(R.string.lumen_m_toast_failed);
        });
    }

    /** {@code open} shows a screen with {@code back} as the way out of it. False when none could open. */
    private boolean opens(Runnable back, Predicate<Runnable> open) {
        boolean opened = open.test(back);
        if (ScreenReturnActivity.leadsTo(back)) wayBack = back;    // a screen without such a way leaves the one that waits
        return opened;
    }

    /**
     * What the device has behind the row: a page, or a screen. Under the screen of a row on a page inside a section (the dynamic black
     * page's subtitle masks) the panel waits (KeyTools) and is back on that page and row by itself: BACK opens nothing, the card only when
     * the panel is gone by then.
     */
    private void deviceScreen(FeatureId f) {
        Page p = pages.devicePage(f);
        if (p != null) { pushFirst(p); return; }
        Runnable row = window.backTo(f), back = row != null ? row : () -> { if (!window.ours()) show(null); };
        Runnable go = () -> { if (!opens(back, way -> store.open(f, way))) Log.w(TAG, "screen " + f + " cannot open now"); };
        if (f.is(Trait.CLOSE_FIRST)) closeThen(go);
        else go.run();                                        // it replaces the menu
    }

    /** {@code p} on its first row, wherever it was left. */
    void pushFirst(Page p) {
        if (p == null) return;
        p.setInitialFocus(-1);
        push(p);
    }

    private void open(FeatureId f, Runnable back) { if (!store.open(f, back)) host.toast(R.string.lumen_m_toast_failed); }

    /** The tile's Android settings screen through the shared lumen-system module (its chain of ways), else a note. */
    void openAndroid(SettingsPage page) {
        Ui.wakeFromDream(app);
        if (!SystemPages.open(app, page)) host.toast(R.string.lumen_m_toast_failed);
    }

    /** False (and the "finish the setup first" note) while the first-run setup runs. */
    public boolean setupDone(String what) {
        if (store.setupDone()) return true;
        Log.i(TAG, "setup not complete: " + what + " ignored");
        host.toast(R.string.lumen_m_toast_setup_running);
        return false;
    }

    // ================================================================== the face: opening, closing, pages of the device

    public void toggle() { window.toggle(); }

    /** Opens the card (null), a section, a row or a page by its address ({@link org.lumen.menu.MenuRequest}). */
    public void show(String place) { window.show(place); }

    /** The HDMI options, on the shown menu or on one that opens with them. */
    public void showHdmiPage() { own.openHdmi(); }

    /** Opens the menu on the page of the row {@code f} for a caller without a screen; false when no page of the menu is behind it. */
    public boolean openPageOf(FeatureId f) { return window.openPageOf(f); }

    /**
     * Gear key, short press: what the user picked in General, Short press of the settings button (GearKeyPrefs; the
     * profile's keys.gear_short until then): the card, or All settings on its Picture page. A second press closes
     * either.
     */
    public void onGearShort() {
        if (GearKeyPrefs.choice(app) == GearKeyChoice.PICTURE) window.togglePicture();
        else window.toggle();
    }

    /** Gear key, long press (profile keys.gear_long): the game menu, the corner reset or nothing. */
    public void onGearLong(Runnable fallback) {
        String what = profile.gearLong();
        GameMenuEntry game = GameMenuEntry.get();
        if ("game_menu".equals(what) && game != null) game.onGearLong(app, fallback);
        else if ("keystone_reset".equals(what) && has(FeatureId.KEYSTONE_RESTORE)) {
            store.run(FeatureId.KEYSTONE_RESTORE, Origin.KEY, a -> {      // the held key is the yes: no menu shows a question
                if (a.kind == ResultKind.ASK) store.yes(a, changes::answered);
                else changes.answered(a);
            });
        }
        else if (fallback != null) fallback.run();
    }

    /** Pushes a device page onto the shown menu (no-op when it is closed). */
    public void push(Page p) { window.push(p); }

    /** A stock question inside the menu (focus starts on Cancel); {@code onOk} runs on yes. */
    public void confirm(CharSequence title, CharSequence msg, CharSequence ok, Runnable onOk) { window.ask(title, msg, ok, false, onOk); }

    /** Repaints {@code page} when it is the page shown (null: whichever is). */
    public void refreshPage(Page page) { window.repaint(page, -1); }

    /** The same with the focus on row {@code focus} (-1: where it is). */
    void refreshPage(Page page, int focus) { window.repaint(page, focus); }

    /** Closes the menu and runs {@code r} when its exit animation ended. */
    public void closeThen(Runnable r) {
        pending++;
        dismiss();
        Ui.main().postDelayed(() -> {
            pending--;
            safe("after close", r);
            checkIdle();
        }, AFTER_CLOSE_MS);
    }

    /** True while this menu is the panel on screen. */
    public boolean isShowing() { return window.ours(); }

    /** Closes the menu if it is shown. */
    public void dismiss() { window.dismiss(); }

    /** Locale change: closes the menu if it is shown; the owner builds a new one with the new texts. */
    public void close() { if (window.ours()) window.dismiss(); }

    /** What reopens the menu where it is now (after the autofocus card, or a screen that covered it), null when the menu is not the panel shown. */
    public Runnable restorer() { return window.restorer(); }

    /** The host the menu's windows live in. */
    public PanelHost host() { return host; }

    /** The profile this menu shows (tests, device glue). */
    public MenuProfile profile() { return profile; }

    /** Bluetooth pairing requests come to the menu's own page while it shows its pages (BtPairing, org.lumen.menu.BtPairStep). */
    private final BtPairing.Menu pairing = new BtPairing.Menu() {
        @Override public boolean shown() { return window.full(); }
        @Override public void push(Page p) { window.push(p); }
        @Override public void back(Page p) { window.back(p); }
    };

    /** The remote keys given a row of the professional settings page (ProKeys), made on first use. */
    ProKeys proKeys() {
        if (proKeys == null) proKeys = new ProKeys(new ProKeys.Menu() {
            @Override public Page proPage() { return pages.proPage(); }

            @Override public Row row(FeatureId f) { return rows.row(f); }

            @Override public void read() { refresh(); }

            @Override public void fresh(Runnable then) { MenuController.this.fresh(MenuWindow.FRESH_MS, then); }

            @Override public boolean refused() {              // the page as a whole, by its section or by itself
                FeatureId f = pages.proRow();
                return f != null && (changes.refusedPage(pages.home(f)) || changes.refused(f));
            }

            @Override public boolean locked(Row row) {
                FeatureId f = rows.of(row);
                return f != null && changes.refused(f);
            }

            @Override public void openOn(Row row) { window.openPro(pages.proPage(), row); }

            @Override public PanelHost host() { return host; }

        });
        return proKeys;
    }
}
