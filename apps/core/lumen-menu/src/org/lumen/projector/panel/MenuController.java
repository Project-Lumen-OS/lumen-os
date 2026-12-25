// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.menu.GearKeyChoice;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ResultKind;
import org.lumen.menu.Trait;
import org.lumen.menu.sound.OutputRefresh;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.MenuPages.Placed;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.system.SettingsPage;
import org.lumen.system.SystemPages;
import org.lumen.ui.theme.Theme;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The shared quick panel D of every projector, built ONLY from the device profile (MenuSpec). It shows the values of the
 * {@link FeatureStore} and hands it every change; it keeps none of them, never calls a HAL and never asks which projector it
 * runs on. A feature the profile does not name gets nothing; a row whose value the device did not read shows no value (never
 * invented).
 *
 * <p>This is its face for the app and the modules, and what the user's changes, questions and refusals go through. Its parts:
 * the pages ({@link MenuPages}, {@link OwnPages}), their rows and what they show ({@link RowBinder}), the card with the user's
 * tiles ({@link QuickCard}) and the window with its keys and its ways in ({@link MenuWindow}).
 *
 * <p>Windows: through a {@link PanelHost}: the overlay host by default (Z9X, HB), or the
 * activity host of a device app that adds no overlay windows (X50). The views and every rule are the same in both.
 * An adapter that also implements {@link ProjectorFeatures.Live} is told the section on screen and may push live
 * values for it (the X50 level angles).
 */
public final class MenuController {
    static final String TAG = "LumenMenu";
    /** Where the recipe puts the device profile: file devices/&lt;c&gt;/menu.json assets/lumen_menu/menu.json. */
    public static final String PROFILE_ASSET = "lumen_menu/menu.json";
    /** Preferences of the menu (the Z9X panel's file, so the last tile survives the switch to the shared menu). */
    public static final String PREFS = "lumen_panel";
    /** The eye protection mode used last (a model with modes): the tile's OK turns it back on. */
    private static final String KEY_EYE_ON = "eye_on";

    static final long CHOICE_COMMIT_MS = 500;
    /** A closed panel's exit animation and a frame more: then the action behind it runs. */
    static final long AFTER_CLOSE_MS = Theme.Motion.XGIMI_PANEL_EXIT + 60;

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

    /** An owner that is short of memory (Play 6) lets the menu go when nothing of it is left. Main thread. */
    public interface Owner {
        /** A window of this menu opens, also of one that was let go (BACK of a screen that it opened). */
        void opens(MenuController m);

        /** No window of it is left and none is about to open: {@link #dispose} may come now. */
        void idle(MenuController m);
    }

    private static final Map<String, List<Placed>> EXTENSIONS = new LinkedHashMap<>();

    /** Registers rows for {@code section} (a MenuSpec section id) in every menu built from now on and in the shown one. */
    public static void addExtension(String section, Extension x, MenuController built) {
        addExtension(section, Collections.emptyList(), x, built);
    }

    /**
     * The same for rows that stand beside other rows (lumen-core ModuleMenu: a Store module's places, 2026-12-15):
     * right after the first row of {@code beside} (menu row keys, {@link org.lumen.menu.Beside#matches}) this menu shows, on
     * that row's page (a page of the profile, a family's own professional page, a section); none shown: at the end of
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
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            json = new String(b.toByteArray(), StandardCharsets.UTF_8);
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
    private final SharedPreferences prefs;
    private final SignalWatch signal;
    /** the sound rows read again on audio device changes while the menu is open (OutputRefresh) */
    private final OutputWatch outputWatch;
    private Owner owner;
    /** Requests that wait for values and actions that wait for the menu to be gone. */
    private int pending;
    /** This menu asked for the values, or it missed some while it was closed. */
    private boolean asked, behind;
    private boolean attached;
    private ProKeys proKeys;

    /** The menu in {@code host} (null: the overlay host); the X50 gives its ActivityPanelHost. {@link #dispose} ends it. */
    public MenuController(Context c, FeatureStore store, Pages devicePages, PanelHost host) {
        this.app = c.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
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
        pages.gone();
        BtPairing.gone(pairing);
        outputWatch.stop();
        stopHotspotWatch();
        window.live(null);
    }

    public void setOwner(Owner o) { owner = o; }

    void checkIdle() { if (window.gone() && pending == 0 && owner != null) safe("idle", () -> owner.idle(this)); }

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
    private final FeatureStore.Listener values = this::changed;

    private void changed(MenuState st) {
        if (asked || window.ours() || proKeys != null && proKeys.bar() != null) apply(st);
        else behind = true;
    }

    /** Shows the values of the store on every row and tile. */
    private void apply(MenuState st) {
        asked = behind = false;
        pages.follow(st);
        rows.show(st);
        own.show(st);
        quick.show(st);
        window.valuesShown();
        pages.valuesShown();                                  // a remote key waiting for a page's values (ProKeys)
    }

    /** Re-reads every value, the rows follow. */
    public void refresh() {
        if (window.quiet()) return;        // the shown hook of a repaint: the values are fresh
        asked = true;
        store.refresh();
    }

    /** Re-reads the values only while the menu is on screen (game profile, voice). */
    public void refreshIfShowing() { if (window.ours()) refresh(); }

    /** A row of a Store module has another value now: its tile says so. */
    public void moduleRowsChanged() { quick.items(now()); }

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

    // ================================================================== the user's changes

    /** The user's change of a value, from any row, tile or list. */
    void change(FeatureId f, String value) {
        send(f, store.check(f, value, Origin.MENU), () -> store.set(f, value, Origin.MENU, this::answered));
    }

    void action(FeatureId f) {
        if (FeatureId.PICTURE_CUSTOM_NEW == f) newPictureMode();
        else send(f, store.check(f, null, Origin.MENU), () -> store.run(f, Origin.MENU, this::answered));
    }

    /** {@code go} now, or when the menu is gone for a feature that acts without it; {@code no}: what stands in between. */
    private void send(FeatureId f, Answer no, Runnable go) {
        asked = true;
        if (no != null) {
            answered(no);
            if (!no.same && no.kind != ResultKind.ASK) refresh();      // it may come from values that are old by now
        } else if (f.is(Trait.CLOSE_FIRST)) closeThen(go);
        else go.run();
    }

    /** What became of the user's change or action: the rows show the device's values already. */
    private void answered(Answer a) {
        FeatureId f = a.feature;
        if (a.same) return;
        outputWatch.after(f);                                         // eARC or output: the link comes up later
        if (!a.done()) {                                              // not taken: the row leaves the user's step at once
            rows.forget(f);
            apply(now());
        }
        switch (a.kind) {
            case ASK: ask(a); return;                                 // on top of the values, which would take the focus
            case FAILED: host.toast(R.string.lumen_m_toast_failed); break;
            case NOT_READY: host.toast(R.string.lumen_m_toast_not_ready); break;
            default: note(a.note, f); break;
        }
        if (!a.done()) return;
        if (f == FeatureId.PICTURE_CUSTOM_DELETE) window.pop();       // stock: BACK
        if (f == FeatureId.SETTINGS_MENU_SIDE || f == FeatureId.SETTINGS_MENU_DENSITY) {   // open again at once in the new look
            closeThen(() -> window.openAll(MenuSpec.GENERAL, rows.row(f)));
        }
    }

    /** The stock question inside the menu; Cancel leaves everything as it is. */
    private void ask(Answer question) {
        ProjectorFeatures.Confirm c = question.confirm;
        String msg = c.message == null ? null : c.args.length == 0 ? named(c.message) : String.format(locale(), named(c.message), c.args);
        window.ask(named(c.title), msg, named(c.ok), c.okFirst,
                () -> send(question.feature, null, () -> store.yes(question, this::answered)));
    }

    /** The "Custom" entry: a name first, then the mode is made from the one in use and its picture settings open. */
    private void newPictureMode() {
        CustomPictures.askName(app, name -> safe("new picture mode", () -> store.set(FeatureId.PICTURE_CUSTOM_NEW, name, Origin.MENU, a -> {
            answered(a);
            Page settings = pages.sub(FeatureId.PICTURE_SETTINGS);
            if (!a.done() || !window.showing()) return;
            if (settings != null) pages.open(FeatureId.PICTURE_SETTINGS, settings);
            else push(pages.page(MenuSpec.PICTURE));
        })));
    }

    /** Eye protection: OK switches it, the mode used last comes back on a model with modes. */
    void toggleEye() {
        String to = QpdLayout.eyeToggle(value(FeatureId.EYE), profile.options(FeatureId.EYE),
                prefs.getString(KEY_EYE_ON, null), profile.stockOption(FeatureId.EYE));
        if (to != null) change(FeatureId.EYE, to);
        else if (readyOrNote()) refresh();                    // not read yet: never a guessed value
    }

    /** The mode of now is the one that a switch gives back later. */
    void rememberEye(String mode) {
        if (!mode.equals(prefs.getString(KEY_EYE_ON, null))) prefs.edit().putString(KEY_EYE_ON, mode).apply();
    }

    /** OK on a row that opens something: a page of the menu, the device's, or a screen of the projector or another app. */
    void screen(FeatureId f) {
        switch (f) {
            case SOURCE_LIST: own.openSources(); return;
            case SETTINGS_HDMI: own.openHdmi(); return;
            case SETTINGS_LICENCES: push(LicencesPage.build(app)); return;
            case MIRROR_DIAG: push(MirrorDiagPage.build(app)); return;
            case SETTINGS_PARENTAL: own.openParental(); return;
            case BLUETOOTH_ADD: own.bluetooth().openSearch(); return;
            case SETTINGS_SLEEP_TIMER: pushFirst(pages.devicePage(f)); return;
            default: break;
        }
        if (f.is(Trait.SETUP_GATED) && !setupDone(f.id) || refused(f)) return;
        if (f.is(Trait.OWN_SCREEN)) {
            if (ModuleScreens.overMenu(f)) { open(f, null); return; }         // the menu steps aside (KeyTools)
            final Runnable back = window.backTo(f);           // BACK on another app's screen: this page and row again, as stock
            closeThen(() -> open(f, back));
            return;
        }
        Page p = pages.devicePage(f);
        if (p != null) { pushFirst(p); return; }
        // a screen row of a page inside a section (the X50 dynamic black page's subtitle masks): the panel waits under
        // the screen (KeyTools) and is back on that page and row by itself, BACK opens nothing, the card only when the
        // panel is gone by then
        final Runnable row = window.backTo(f), back = row != null ? row : () -> { if (!window.ours()) show(null); };
        final Runnable go = () -> { if (!store.open(f, back)) Log.w(TAG, "screen " + f + " cannot open now"); };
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

    // ================================================================== refusals and notes

    boolean readyOrNote() {
        if (dev.ready()) return true;
        host.toast(R.string.lumen_m_toast_not_ready);
        refresh();
        return false;
    }

    /** False (and the "finish the setup first" note) while the first-run setup runs. */
    public boolean setupDone(String what) {
        if (dev.setupDone()) return true;
        Log.i(TAG, "setup not complete: " + what + " ignored");
        host.toast(R.string.lumen_m_toast_setup_running);
        return false;
    }

    /** True, and its stock note is shown, when {@code f} is closed now. */
    boolean refused(FeatureId f) {
        Note n = store.refusal(f, null);
        note(n, f);
        return n != null;
    }

    /** The stock refusal of a whole section page (the game page off HDMI, with Dolby Vision, in 3D), null for none. */
    Note refusal(String section) {
        return section == null || !spec.hasSection(section) ? null : dev.blockedPage(section, now());
    }

    boolean refusedPage(String section) {
        Note n = refusal(section);
        notePage(n, section);
        return n != null;
    }

    void notePage(Note n, String section) { note(n, s(MenuLabels.section(section))); }

    /** Shows a device note (R8: formatted, titled); {@code f} names the row for a row title. */
    void note(Note n, FeatureId f) {
        note(n, f == null ? null : s(f.parent == FeatureId.PICTURE_PQ ? MenuLabels.pq(f.item) : MenuLabels.title(f)));
    }

    private void note(Note n, CharSequence row) {
        if (n == null || n.res == null && n.text == null) return;   // a silent refusal: the rows only re-read
        int id = n.res == null ? 0 : app.getResources().getIdentifier(n.res, "string", app.getPackageName());
        if (n.toast) {
            if (id != 0) host.toast(id);
            return;
        }
        CharSequence text = n.text;
        if (text == null) {
            if (id == 0) { Log.w(TAG, "note without a text: " + n); return; }
            Object[] args = n.args.clone();
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof String && ((String) args[i]).startsWith("@")) args[i] = named(((String) args[i]).substring(1));
            }
            text = args.length == 0 ? app.getString(id) : app.getString(id, args);
        }
        CharSequence title = null;
        if (Note.ROW_TITLE.equals(n.title)) title = row;
        else if (n.title != null && n.title.startsWith("@")) title = named(n.title.substring(1));
        else if (n.title != null && n.title.startsWith("=")) title = n.title.substring(1);
        if (title == null || title.length() == 0) host.note(text);
        else host.note(title, text);
    }

    // ================================================================== the face: opening, closing, pages of the device

    public void toggle() { window.toggle(); }

    /** Opens the card (null), a section, a row or a page by its address ({@link org.lumen.menu.MenuRequest}). */
    public void show(String place) { window.show(place); }

    /** The full page of a section, above its popup: what a remote key for a section's expert settings opens. */
    public void showPage(String section) { window.showPage(section); }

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
                if (a.kind == ResultKind.ASK) store.yes(a, this::answered);
                else answered(a);
            });
        }
        else if (fallback != null) fallback.run();
    }

    /** Pushes a device page onto the shown menu (no-op when it is closed). */
    public void push(Page p) { window.push(p); }

    /** A stock question inside the menu (focus starts on Cancel); {@code onOk} runs on yes. */
    public void confirm(CharSequence title, CharSequence msg, CharSequence ok, Runnable onOk) { window.ask(title, msg, ok, false, onOk); }

    /** {@link #confirm} with string resource ids. */
    public void confirm(int titleRes, CharSequence msg, int okRes, Runnable onOk) { confirm(s(titleRes), msg, s(okRes), onOk); }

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

    /** Locale change (R7): closes the menu if it is shown; the owner builds a new one with the new texts. */
    public void close() { if (window.ours()) window.dismiss(); }

    /** What reopens the menu where it is now (after the autofocus card), null when the menu is not the panel shown. */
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

            @Override public void read(Page page) {
                refresh();                                    // the menu's state first (the page's own lock)
                if (page == pages.familyPro()) PageAccess.shown(page);   // a device page reads its own rows
            }

            @Override public void fresh(Runnable then) { MenuController.this.fresh(MenuWindow.FRESH_MS, then); }

            @Override public boolean refused() {              // the page as a whole, by its section or by itself
                FeatureId f = pages.proRow();
                return f != null && (refusedPage(pages.home(f)) || MenuController.this.refused(f));
            }

            @Override public boolean locked(Row row) {
                FeatureId f = rows.of(row);
                return f != null && MenuController.this.refused(f);
            }

            @Override public void openOn(Row row) { window.openPro(pages.proPage(), row); }

            @Override public PanelHost host() { return host; }

            @Override public Context app() { return app; }
        });
        return proKeys;
    }
}
