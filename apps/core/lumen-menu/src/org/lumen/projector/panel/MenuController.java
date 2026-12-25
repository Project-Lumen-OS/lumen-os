// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.icons.IconText;
import org.lumen.menu.Beside;
import org.lumen.menu.ChoiceStep;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.GearKeyChoice;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.IrisRule;
import org.lumen.menu.LockedRow;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.PressAgain;
import org.lumen.menu.ProjectionSetup;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ResultKind;
import org.lumen.menu.SignalRule;
import org.lumen.menu.SliderOff;
import org.lumen.menu.ThreeDMode;
import org.lumen.menu.TileGate;
import org.lumen.menu.UnlistedValue;
import org.lumen.menu.quick.Density;
import org.lumen.menu.quick.EditResult;
import org.lumen.menu.quick.FullLayout;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.Placement;
import org.lumen.menu.quick.Presentation;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickDefaults;
import org.lumen.menu.quick.QuickItem;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickLayoutJson;
import org.lumen.menu.quick.QuickPacker;
import org.lumen.menu.quick.QuickPin;
import org.lumen.menu.quick.QuickStore;
import org.lumen.menu.sound.OutputRefresh;
import org.lumen.menu.utils.Texts;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.EqBandsRow;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;
import org.lumen.system.SettingsPage;
import org.lumen.system.SystemPages;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeMode;
import org.lumen.ui.theme.Theme;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.EnumSet;
import java.util.Set;

/**
 * The shared quick panel D of every projector: the card, the popups, the All
 * settings pages and the light slider, built ONLY from the device profile (MenuSpec) and driven ONLY through the
 * device adapter (ProjectorFeatures). It never calls a HAL and never asks which projector it runs on. A feature the
 * profile does not name gets nothing; a row whose value the device did not read shows no value (never invented).
 *
 * <p>v3 carries every behaviour of the Z9X 1.0.10 quick panel, now for every device: the
 * stock questions ({@link ProjectorFeatures#confirm}) and refusals ({@link ProjectorFeatures#blocked}, one note per
 * press, the slider does not move), the runtime rows (hidden, option subsets, runtime labels, placeholders, tile
 * values, notes: {@link MenuState}), Boost with two presses beyond the top level and two to leave it, the light-off
 * with two presses below the lowest level ({@link SliderOff}), the slim
 * brightness bar, the game popup (mode radios and the rest of the game page), the remembered tile across opens,
 * BACK from a screen to the row that opened it, the restore point after the autofocus card, the rows other modules
 * add ({@link Extension}) and the pages API for device pages ({@link #push}, {@link #confirm}, {@link #closeThen}).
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
    static final String KEY_LAST_TILE = "last_tile";
    /** The eye protection mode used last (a model with modes): the tile's OK turns it back on. */
    static final String KEY_EYE_ON = "eye_on";

    static final long CHOICE_COMMIT_MS = 500, SLIDER_GUARD_MS = 800, ANSWER_MS = 300;
    static final long BOOST_PRESS_WINDOW_MS = 3_000, CONFIRM_RECHECK_MS = 300;

    /**
     * Choices shown as radio rows on their page, not as a stepping row: the stock projection page, the TITAN rainbow
     * reduction page (picture_anti_rbe_entrance: the switch, then the standard and enhanced cells, enhanced greyed in
     * Boost: a greyed radio stays listed, a stepping row would drop it).
     */
    static final Set<FeatureId> INLINE_RADIOS = set(FeatureId.PROJECTION_MODE, FeatureId.PICTURE_ANTI_RBE_MODE);
    /** Choosing the value shown already does nothing (stock: picture mode, home screen, projection, rainbow mode). */
    static final Set<FeatureId> SKIP_SAME = set(FeatureId.PICTURE_MODE, FeatureId.SETTINGS_LAUNCHER, FeatureId.PROJECTION_MODE,
            FeatureId.PICTURE_3D, FeatureId.PICTURE_ANTI_RBE_MODE);
    /** These close the menu first and act when it is gone (they show their own overlay or leave the menu). */
    static final Set<FeatureId> CLOSE_FIRST = set(FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_FIT_NOW, FeatureId.FOCUS_AF_NOW,
            FeatureId.FOCUS_MANUAL, FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_UI_RESOLUTION,
            FeatureId.SETTINGS_RECENTS, FeatureId.SETTINGS_LAUNCHER, FeatureId.SETTINGS_SLEEP_TIMER, FeatureId.SETTINGS_REMOTE,
            FeatureId.VOICE_KEY, FeatureId.SETTINGS_DIAGNOSTICS, FeatureId.SETTINGS_REMOTE_KEYS,
            FeatureId.SETTINGS_LANGUAGE, FeatureId.SETTINGS_DATE_TIME, FeatureId.SETTINGS_STORAGE, FeatureId.SETTINGS_UPDATE,
            FeatureId.SETTINGS_ABOUT, FeatureId.DEV_SYSTEM_INFO, FeatureId.DEV_ANDROID,
            FeatureId.LAMP_OFF);
    /** A closed panel's exit animation and a frame more: then the action behind it runs. */
    static final long AFTER_CLOSE_MS = Theme.Motion.XGIMI_PANEL_EXIT + 60;
    /** These leave the menu for another app or screen: refused while the first-run setup runs. */
    static final Set<FeatureId> SETUP_GATED = set(FeatureId.INPUT, FeatureId.BLUETOOTH, FeatureId.NETWORK,
            FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_UI_RESOLUTION, FeatureId.SETTINGS_CEC, FeatureId.SETTINGS_HDMI,
            FeatureId.SETTINGS_RECENTS, FeatureId.SETTINGS_LAUNCHER, FeatureId.VOICE_KEY, FeatureId.SETTINGS_REMOTE_KEYS,
            FeatureId.SETTINGS_LANGUAGE, FeatureId.SETTINGS_DATE_TIME, FeatureId.SETTINGS_STORAGE, FeatureId.SETTINGS_UPDATE,
            FeatureId.SETTINGS_ABOUT, FeatureId.DEV_SYSTEM_INFO, FeatureId.DEV_ANDROID);

    /** Device pages shown inside the panel (null: none, the menu then asks ProjectorFeatures.open). */
    public interface Pages {
        Page page(FeatureId id, MenuController menu);
    }

    /** Rows another module adds to a section page (QuickPanel.addExtension): UI resolution, screensaver, the consoles. */
    public interface Extension {
        /** Once per built menu (again after a locale change): add rows with {@code page.add(...)}. */
        void addRows(Context app, Page page);

        /** Each time the page shows: load the values of your rows. */
        default void onPageShown() {}
    }

    private static final Map<String, List<Placed>> EXTENSIONS = new LinkedHashMap<>();

    /** Rows another module adds and the menu rows they stand beside (a Store module's places, empty: none). */
    private static final class Placed {
        final Extension x;
        final List<String> beside;

        Placed(Extension x, List<String> beside) {
            this.x = x;
            this.beside = beside;
        }
    }

    /** Registers rows for {@code section} (a MenuSpec section id) in every menu built from now on and in the shown one. */
    public static void addExtension(String section, Extension x, MenuController built) {
        addExtension(section, Collections.emptyList(), x, built);
    }

    /**
     * The same for rows that stand beside other rows (lumen-core ModuleMenu: a Store module's places, 2026-12-15):
     * right after the first row of {@code beside} (menu row keys, {@link Beside#matches}) this menu shows, on that row's
     * page (a page of the profile, a family's own professional page, a section); none shown: at the end of
     * {@code section}.
     */
    public static void addExtension(String section, List<String> beside, Extension x, MenuController built) {
        if (section == null || x == null) return;
        Placed p = new Placed(x, beside == null ? Collections.emptyList() : new ArrayList<>(beside));
        EXTENSIONS.computeIfAbsent(section, k -> new ArrayList<>()).add(p);
        if (built != null) built.extensionAdded(section, p);
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final MenuProfile profile;
    private final MenuSpec spec;
    private final ProjectorFeatures dev;
    private final Pages devicePages;
    private final PanelHost host;
    private final Map<String, Page> pages = new LinkedHashMap<>();       // section -> full page
    private final Map<FeatureId, Page> subPages = new HashMap<>();       // PAGE row -> its page
    private final CustomPictures custom;
    /** The picture values of every input (InputPictures, an option, off = stock). */
    private final InputPictures inputs;
    private final Map<String, Page> popups = new HashMap<>();            // wide tile -> radio popup, section tile -> popup
    private final Set<String> tilePopups = new HashSet<>();               // popups of tilePopup
    private final Map<FeatureId, View> rows = new LinkedHashMap<>();        // feature (picture.pq.<item>) -> row
    private final Map<View, FeatureId> featureOf = new HashMap<>();
    /**
     * The same feature's row built on a second page (the focus rows on the Image correction page and in the Focus
     * popup, MenuSpec.MOVABLE): shown with every state read like the first one.
     */
    private final Map<FeatureId, List<View>> twins = new HashMap<>();
    /** The "Custom" entry of each picture mode list page (the card's radio popup, the mode list), by page. */
    private final Map<Page, View> customEntries = new java.util.WeakHashMap<>();
    private final Map<FeatureId, List<CheckRow>> radios = new HashMap<>();  // choice feature -> its popup radios
    private final Map<FeatureId, List<CheckRow>> inline = new HashMap<>();  // inline radio choice -> its rows
    /** A switch with modes (stock more_eye_state): its mode rows under the switch, shown while it is on. */
    private final Map<FeatureId, List<CheckRow>> modes = new HashMap<>();
    /** The page that holds those mode rows (it alone is laid out again when they show or hide). */
    private final Map<FeatureId, Page> modePages = new HashMap<>();
    private final Map<String, TextRow> notes = new HashMap<>();          // feature or section -> its note line
    private final Map<HeaderRow, List<FeatureId>> headers = new LinkedHashMap<>();
    private final Map<HeaderRow, List<FeatureId>> lineAbove = new HashMap<>();   // a line header -> the page's rows above it
    /** Headers that name the signal format on their right (stock image_title_v4 and image_mode_two_title). */
    private final List<HeaderRow> signalHeads = new ArrayList<>();
    /** The same on top of the picture mode list shown now (built again on each open), or null. */
    private HeaderRow modeListHead;
    /** The picture page's "Picture" header (stock image_title_v4), null until built or where the page has none. */
    private HeaderRow pictureHead;
    /** The professional settings page of each model (Z9X / HB / Play 6 picture.pro, X50 family picture.settings). */
    private static final Set<FeatureId> PRO_PAGES = EnumSet.of(FeatureId.PICTURE_PRO, FeatureId.PICTURE_SETTINGS);
    private final Map<View, View> tips = new HashMap<>();                // row -> hint picture
    private final Map<Page, View> pageTips = new HashMap<>();
    private final List<QpdTip> setupTips = new ArrayList<>();               // projection pictures: redrawn by apply
    private final Map<FeatureId, List<String>> shownOptions = new HashMap<>();   // choice -> the tokens its row shows
    private final Map<FeatureId, Long> steppedAt = new HashMap<>();
    private List<CheckRow> gameRadios = new ArrayList<>();
    private Page root;
    private QpdCard card;
    private QpdSliderRow lamp;
    /** The card's choice slider tiles (the iris under the brightness slider), by feature. */
    private final Map<FeatureId, QpdSliderRow> choiceSliders = new LinkedHashMap<>();
    /** The light level rows of section pages (the stock image page shows it on top): the card slider's twins. */
    private final List<SliderRow> pageLamps = new ArrayList<>();
    private QpdMirror mirror;
    private QpdPanel panel;
    /** The stock picture adjustment: the menu hides, a three row strip adjusts (null until first used). */
    private AdjustMode adjust;
    /** The window the picture strip shows in (AdjustMode), null without a strip. */
    private QpdPanel stripPanel;
    private OutputPages outputs;
    private MenuState state;
    private String lastAllCat;
    private int refreshGen;
    private boolean eyeOffShown;
    /** The theme the theme button shows. */
    private ThemeMode shownTheme;
    /** The 3D mode the tile shows (its motion plays again when a read-back changes it). */
    private ThreeDMode shown3d;
    private Boolean lastBoost;
    private final PressAgain boostAsk = new PressAgain(BOOST_PRESS_WINDOW_MS);
    /** LEFT at the lowest brightness asks while its hint is on screen (the note's slide in and hold). */
    private final SliderOff sliderOff = new SliderOff(Theme.Motion.XGIMI_NOTIFY_SLIDE + Theme.Motion.XGIMI_NOTIFY_HOLD);
    /** A repaint of the open page (apply(), refreshPage): its shown hook must not read again (RepaintGate). */
    private final RepaintGate repaint = new RepaintGate();
    /** A popup opened on its checked row and no key since: a read-back moves the focus to the checked row. */
    private boolean popupUntouched;
    /** The section last told to a ProjectorFeatures.Live adapter, and the generation of its live callback. */
    private String liveSection;
    private int liveGen;
    private final SignalWatch signal;
    /** the sound rows read again on audio device changes while the menu is open (OutputRefresh) */
    private final OutputWatch outputWatch;
    // the user's quick menu (pencil editor, 2026-11-18): catalogue, layout D as the default, the stored one
    private final QuickStore quickStore;
    private QuickCatalog quickCatalog;
    private QuickLayout quickDefaults, quickStored, quickShown;
    private QuickEditMode edit;
    /**
     * The menu window the pencil editor lives in (its sheet beside that window's card). The editor ends with that
     * window: when it closes, and before another window replaces it (user report 2026-12-01: the brightness key, then
     * the settings key put a new card on screen while the editor's window was still on its way out; its close never
     * reached the editor, every tile's OK went to an editor that was not there and only the arrows worked).
     */
    private QpdPanel editPanel;
    /** Tiles by id and look ("id|kind"), so a look change in the editor keeps each look's view. */
    private final Map<String, QpdTile> tileViews = new HashMap<>();
    /** Number sliders the user put on the card (the volume, a picture slider), by feature. */
    private final Map<FeatureId, QpdSliderRow> numberSliders = new LinkedHashMap<>();
    /** The panel of an item the user put on the card in a tile look (its row in a page of its own), by feature. */
    private final Map<FeatureId, Page> quickPages = new HashMap<>();
    /**
     * All settings as the user arranged it (a tester 2026-11-22, FullLayout in Settings.Secure lumen_full_menu): the stock
     * rows of each section page, the layout shown and its stored text (read again whenever All settings opens: Lumen
     * Home's settings backup may have restored it), the editor's row at the end of the General page and the editor.
     */
    private final Map<String, FullPageRows> fullRows = new HashMap<>();
    private final QuickStore fullStore;
    private FullLayout full = FullLayout.EMPTY;
    private String fullRaw;
    private NavRow fullEditRow;
    private FullEditPages fullEdit;
    private QpdTile themeTile, eyeTile;
    private String quickJson;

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

    /** The menu in the overlay host (Z9X, HB). */
    public MenuController(Context c, ProjectorFeatures dev, Pages devicePages) {
        this(c, dev, devicePages, null);
    }

    /** The menu in {@code host} (null: the overlay host); the X50 gives its ActivityPanelHost. */
    public MenuController(Context c, ProjectorFeatures dev, Pages devicePages, PanelHost host) {
        this.app = c.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.dev = dev;
        this.signal = new SignalWatch(dev, this::ours, () -> state, this::refresh);
        this.outputWatch = new OutputWatch(app, this::ours, this::refresh);
        this.quickStore = new SecureQuickStore(app);
        this.fullStore = new SecureQuickStore(app, FullLayout.KEY);
        this.devicePages = devicePages;
        this.custom = new CustomPictures(c.getApplicationContext() != null ? c.getApplicationContext() : c, customHost());
        this.host = host != null ? host : OverlayPanelHost.get(app);
        this.profile = profile(app);
        this.spec = MenuSpec.of(profile);
        this.inputs = new InputPictures(app, dev, profile, inputsHost());
        for (FeatureId missing : missingInAdapter()) Log.e(TAG, "adapter lacks " + missing + ": its rows are not shown");
        for (String sec : spec.sections.keySet()) pages.put(sec, buildSection(sec));
        buildPopups();
        root = buildRoot();
        lastAllCat = null;                                     // All settings opens on its first category, General
        String last = prefs.getString(KEY_LAST_TILE, null);
        if ("manual_keystone".equals(last)) last = MenuSpec.KEYSTONE;           // the v6.3 tile is the Keystone tile now
        if (last != null) card.remember(last);
        for (Map.Entry<String, List<Placed>> e : EXTENSIONS.entrySet()) {
            for (Placed x : e.getValue()) place(e.getKey(), x);
        }
        for (String sec : spec.popups.keySet()) tilePopup(sec);
        new BtPairing(app, pairingHost()).listen();            // a pairing request never opens behind the menu
        fullEditRow = fullEditRow();
        loadFull(true);
    }

    private static Set<FeatureId> set(FeatureId... s) { return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(s))); }

    private static List<Placed> extensions(String section) {
        List<Placed> l = EXTENSIONS.get(section);
        return l == null ? Collections.emptyList() : l;
    }

    /** Features of the profile the adapter does not implement (shown nowhere). */
    private List<FeatureId> missingInAdapter() {
        List<FeatureId> out = new ArrayList<>();
        for (FeatureId f : profile.features()) {
            if (!MenuSpec.module(f) && !dev.implemented().contains(f)) out.add(f);
        }
        return out;
    }

    private boolean has(FeatureId f) {
        if (MenuSpec.EVERY_MODEL.contains(f)) return ModuleScreens.available(app, f);
        if (MenuSpec.module(f)) return profile.has(f) && ModuleScreens.available(app, profile, f);
        if (!profile.has(f) || !dev.implemented().contains(f)) return false;
        try {
            return dev.available(f);
        } catch (RuntimeException e) {
            Log.w(TAG, "available " + f + ": " + e);
            return false;
        }
    }

    private String s(int res) { return res == 0 ? "" : app.getString(res); }

    /** A string of the app or the module by resource name ("" when it does not exist). */
    private String named(String name) {
        int id = name == null ? 0 : app.getResources().getIdentifier(name, "string", app.getPackageName());
        if (id == 0 && name != null) Log.w(TAG, "no string " + name);
        return id == 0 ? "" : app.getString(id);
    }

    // ================================================================== building

    private Page buildSection(String sec) {
        Page p = new Page(s(MenuLabels.page(sec)));
        TextRow top = new TextRow(app, "");                                   // the section's note line (state.note(sec))
        top.setVisibility(View.GONE);
        p.add(top);
        notes.put(sec, top);
        FullPageRows rec = new FullPageRows();
        rec.head(top);
        fullRows.put(sec, rec);
        List<FeatureId> above = new ArrayList<>();
        for (MenuSpec.Group g : spec.sections.get(sec)) {
            List<FeatureId> present = new ArrayList<>();
            for (FeatureId f : g.rows) if (has(f)) present.add(f);
            if (present.isEmpty()) continue;
            HeaderRow hr = null;
            if (g.header != null) {
                hr = p.add(new HeaderRow(app, headerText(g.header)));
                headers.put(hr, present);
                if (MenuSpec.PICTURE_HEADER.equals(g.header) && MenuSpec.PICTURE.equals(sec)) pictureHead = hr;
                if (MenuSpec.LINE.equals(g.header)) lineAbove.put(hr, new ArrayList<>(above));
            }
            FullPageRows.Block block = rec.block(hr, MenuSpec.DISPLAY_MENU.equals(g.header));
            for (FeatureId f : present) {
                int before = p.rows().size();
                String home = MenuSpec.sectionOf(f);
                if (home != null && !home.equals(sec) && switchWithModes(f) && pages.containsKey(home)) {
                    addEntry(p, f, pages.get(home));          // stock more_eye_state: an entry with its state
                } else if (FeatureId.LAMP != f) addRow(p, f);
                else {
                    addLampRow(p);                            // the light slider (the lamp page: its tile look opens it)
                    if (MenuSpec.LAMP.equals(sec)) addRow(p, f);   // then its key hints
                }
                rec.rows(block, f, new ArrayList<>(p.rows().subList(before, p.rows().size())));
            }
            above.addAll(present);
        }
        String foot = dev.footer(sec);
        if (foot != null) p.add(new TextRow(app, named(foot)));
        if (MenuSpec.PICTURE.equals(sec)) {
            HeaderRow h = pictureHead != null ? pictureHead : firstTitle(p);
            if (h == null) rec.head(h = titleHead(p));                   // a new one stays on top in the user's order
            signalHeads.add(h);
        }
        p.setOnShown(() -> onPageShown(sec));
        return p;
    }

    /** Entries to a section's page from another page (Eye protection in General), each with its feature's state. */
    private final Map<NavRow, FeatureId> entries = new HashMap<>();

    private void addEntry(Page p, FeatureId f, Page target) {
        NavRow e = p.add(new NavRow(app, s(MenuLabels.title(f)), () -> safe("entry " + f, () -> openPage(f, target))));
        entries.put(e, f);
        featureOf.put(e, f);
    }

    /** The page's first group title when the page starts with one (no row above it), else null. */
    private static HeaderRow firstTitle(Page p) {
        for (View v : p.rows()) {
            if (v instanceof HeaderRow && PageAccess.headerText((HeaderRow) v).length() > 0) return (HeaderRow) v;
            if (v instanceof Row) break;                                   // a row before any header
        }
        return null;
    }

    /**
     * The header that names the signal format on its right as the stock picture title does (image_title_v4,
     * SubTitleWithStateCellView): the page's first title, else the stock "Picture" header added under the note line.
     */
    private HeaderRow titleHead(Page p) {
        HeaderRow h = firstTitle(p);
        if (h != null) return h;
        h = new HeaderRow(app, headerText(MenuSpec.PICTURE_HEADER));
        p.rows().add(Math.min(1, p.rows().size()), h);
        return h;
    }

    /** A header with the signal format alone (stock image_mode_two_title on the professional page and the mode list). */
    private HeaderRow formatHead(Page p) {
        HeaderRow h = new HeaderRow(app, "");
        h.setState(formatText(state));
        p.rows().add(0, h);
        return h;
    }

    /** The format's label, "" while the device has not read it. */
    private CharSequence formatText(MenuState st) {
        return st == null || st.format() == null ? "" : named(st.format().label);
    }

    private void onPageShown(String sec) {
        if (MenuSpec.BLUETOOTH.equals(sec) && pages.get(sec) != null) bt().fill(pages.get(sec));
        if (MenuSpec.PICTURE.equals(sec)) checkInputs();             // this input takes its copies (none: no read)
        refresh();
        live(sec);
        watchSignal();
        watchOutputs();
        extensionsShown(pages.get(sec), sec);
    }

    /**
     * A page of the menu's own rows (MenuSpec.pages, {@link FeatureKind#PAGE}): built like a section page from the
     * profile (a row of it may be a page again), its values read again each time it shows; the device adapter sets
     * and refuses its rows as any other row.
     */
    private Page buildPage(FeatureId page) {
        Page p = new Page(s(MenuLabels.title(page)));
        for (MenuSpec.Group g : spec.pages.get(page)) {
            List<FeatureId> present = new ArrayList<>();
            for (FeatureId f : g.rows) if (has(f)) present.add(f);
            if (present.isEmpty()) continue;
            if (g.header != null) headers.put(p.add(new HeaderRow(app, headerText(g.header))), present);
            for (FeatureId f : present) addRow(p, f);
        }
        if (PRO_PAGES.contains(page) && !p.rows().isEmpty()) {   // stock image_mode_two_title: the first title, format right
            HeaderRow h = firstTitle(p);
            signalHeads.add(h != null ? h : formatHead(p));
        }
        p.setOnShown(() -> { refresh(); watchSignal(); extensionsShown(p, page.id); });
        return p;
    }

    /** A group header's text: its label, nothing for a line (the row frame draws the line), else the id. */
    private String headerText(String id) {
        if (MenuSpec.LINE.equals(id)) return "";
        int h = MenuLabels.header(id);
        return h != 0 ? s(h) : id.toUpperCase();
    }

    /** OK on a page row: the stock refusal of the page (a note, nothing opens), else the page above this one. */
    private void openPage(FeatureId f, Page page) {
        Note n = dev.blocked(f, null, state);
        if (n != null) { note(n, f); return; }
        page.setInitialFocus(-1);
        push(page);
    }

    private void addRows(String sec, Page p, Extension x) {
        try {
            x.addRows(app, p);
        } catch (Throwable t) {
            Log.e(TAG, "extension addRows " + sec, t);
        }
    }

    // ================================================================== rows other modules add, beside their anchors

    /** The rows each extension placed on a page (each page shown tells them: values read, a removed module's rows hide). */
    private final Map<Page, List<Extension>> placedOn = new java.util.IdentityHashMap<>();
    /** The page each row of the profile was built on (addRow): where an anchor's page is. */
    private final Map<View, Page> rowPages = new HashMap<>();
    /** Per anchor row: the keys of the module rows standing beside it (their order, Beside.insertAt). */
    private final Map<View, Set<String>> besides = new java.util.IdentityHashMap<>();
    /** Device pages whose shown hook tells the rows placed on them (devicePage). */
    private final Set<Page> hooked = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** An anchor this menu shows: its row, its page and its feature (null on a family's own page). */
    private static final class Anchor {
        final FeatureId feature;
        final View row;
        final Page page;

        Anchor(FeatureId feature, View row, Page page) {
            this.feature = feature;
            this.row = row;
            this.page = page;
        }
    }

    /**
     * Adds {@code px}'s rows where they stand: right after the first of its anchors this menu shows (Beside), else at
     * the end of {@code sec} (as every extension before places existed). The page they went on, null for none.
     */
    private Page place(String sec, Placed px) {
        Anchor a = anchor(px.beside);
        if (a == null) {
            Page p = pages.get(sec);
            if (p == null) {
                Log.w(TAG, "extension for " + sec + " not shown: this profile has no such section");
                return null;
            }
            addRows(sec, p, px.x);
            placedOn.computeIfAbsent(p, k -> new ArrayList<>()).add(px.x);
            return p;
        }
        Page scratch = new Page("");
        addRows(sec, scratch, px.x);
        List<View> views = new ArrayList<>(scratch.rows());
        placedOn.computeIfAbsent(a.page, k -> new ArrayList<>()).add(px.x);
        if (views.isEmpty()) return a.page;
        String key = firstKey(views);
        Set<String> beside = besides.computeIfAbsent(a.row, k -> new HashSet<>());
        String home = sectionPageOf(a.page);
        FullPageRows rec = home == null ? null : fullRows.get(home);
        List<View> list = rec != null && a.feature != null ? rec.viewsOf(a.feature) : null;
        if (list != null) {                               // a section page: they ride with the anchor (the user's order)
            int at = Beside.insertAt(owners(list), list.indexOf(a.row), beside, key);
            rec.ride(a.feature, at < 0 ? list.size() : at, views);
        } else {
            List<View> rows = a.page.rows();
            int at = Beside.insertAt(owners(rows), rows.indexOf(a.row), beside, key);
            rows.addAll(at < 0 ? rows.size() : at, views);
        }
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) beside.add(((Row) v).key());
        Log.i(TAG, key + " beside " + keyOf(a.row));
        return a.page;
    }

    /** The first of {@code beside} this menu shows a row for (Beside.pick), null for none. */
    private Anchor anchor(List<String> beside) {
        if (beside.isEmpty()) return null;
        String k = Beside.pick(beside, b -> findAnchor(b) != null);
        return k == null ? null : findAnchor(k);
    }

    /**
     * The row of {@code key}: a row of the profile (its feature, on the page it was built on), else a row of a family's
     * own professional page (built here when no profile row matched: the remote keys build it the same way).
     */
    private Anchor findAnchor(String key) {
        FeatureId f = FeatureId.known(key);
        View v = f == null ? null : rows.get(f);
        Page p = v == null ? null : rowPages.get(v);
        if (p != null) return new Anchor(f, v, p);
        for (FeatureId pf : PRO_PAGES) {
            if (rows.get(pf) == null || subPages.containsKey(pf)) continue;
            Page dp = devicePage(pf);
            if (dp == null) continue;
            for (View r : dp.rows()) if (r instanceof Row && Beside.matches(((Row) r).key(), key)) return new Anchor(null, r, dp);
        }
        return null;
    }

    /** What each view of a page belongs to (Beside.insertAt): its feature or row key, a header, a row of its own, or the row above. */
    private List<String> owners(List<View> views) {
        List<String> out = new ArrayList<>();
        for (View v : views) {
            FeatureId f = featureOf.get(v);
            if (f != null) out.add(f.id);
            else if (v instanceof HeaderRow) out.add(Beside.HEADER);
            else if (v instanceof Row) out.add(((Row) v).key() != null ? ((Row) v).key() : Beside.ROW);
            else out.add(v instanceof TextRow ? null : Beside.ROW);
        }
        return out;
    }

    private String keyOf(View v) {
        FeatureId f = featureOf.get(v);
        return f != null ? f.id : v instanceof Row ? ((Row) v).key() : null;
    }

    private static String firstKey(List<View> views) {
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) return ((Row) v).key();
        return "";
    }

    /** The section whose full page {@code p} is, else null (a page of the profile or a family's own page). */
    private String sectionPageOf(Page p) {
        for (Map.Entry<String, Page> e : pages.entrySet()) if (e.getValue() == p) return e.getKey();
        return null;
    }

    /** {@code p} shows: the rows other modules placed on it read their values (and hide when their module went). */
    private void extensionsShown(Page p, String what) {
        List<Extension> l = p == null ? null : placedOn.get(p);
        if (l == null) return;
        for (Extension x : new ArrayList<>(l)) {
            try {
                x.onPageShown();
            } catch (Throwable t) {
                Log.e(TAG, "extension onPageShown " + what, t);
            }
        }
    }

    private void extensionAdded(String sec, Placed px) {
        Page p = place(sec, px);
        if (p == null) return;
        String home = sectionPageOf(p);
        if (home != null) arrange(home);                     // the user's order, the editor's row stays last
        Page shown = panel != null && panel.isShowing() ? panel.currentPage() : null;
        if (shown != null && (shown == p || (home != null && shown == popups.get(home)))) panel.refreshPage();
    }

    /** A CHOICE whose options are exactly off, on (Z9X eye protection) is one switch, as stock. */
    private boolean switchChoice(FeatureId f) {
        return f.kind == FeatureKind.CHOICE && profile.options(f).equals(Arrays.asList("off", "on"));
    }

    /**
     * Eye protection with modes (X50 family, stock more_eye_state): one switch row and, while it is on, the stock
     * modes under it as a radio list (stock: the switch, then the follow and be at ease pictures), never one stepping
     * row that repeats the page title. The model data decides it: options off plus at least two modes.
     */
    private boolean switchWithModes(FeatureId f) {
        return FeatureId.EYE == f && QpdLayout.eyeHasPopup(profile.options(f));
    }

    /** The modes of a switch with modes: its options without off, in the profile's (stock) order. */
    private List<String> modeOptions(FeatureId f) {
        List<String> out = new ArrayList<>(profile.options(f));
        out.remove(QpdLayout.OFF);
        return out;
    }

    private void addModes(Page p, FeatureId f) {
        List<CheckRow> list = new ArrayList<>();
        for (String o : modeOptions(f)) {
            CheckRow cr = p.add(new CheckRow(app, listLabel(f, o), false, () -> safe("mode " + f, () -> choose(f, o))));
            cr.setVisibility(View.GONE);                      // until a read says the switch is on
            list.add(cr);
            featureOf.put(cr, f);
        }
        modes.put(f, list);
        modePages.put(f, p);
    }

    /** The switch of a switch with modes: as the tile's OK (QpdLayout.eyeToggle), the row shows the device value. */
    private void onModeSwitch(FeatureId f, ToggleRow row) {
        String now = state == null ? null : state.get(f);
        row.setChecked(now == null ? null : !QpdLayout.OFF.equals(now));
        if (FeatureId.EYE == f) toggleEye();
    }

    private void addRow(Page p, FeatureId f) {
        if (MenuSpec.onOutputPage(f, profile)) return;     // drawn at the bottom of the sound output page
        if (FeatureId.PICTURE_CUSTOM_NEW == f) return;     // an entry of the picture mode lists (customEntry)
        if (FeatureId.BOOST == f) {                        // Boost is the slider's top step; here only its hint
            p.add(new TextRow(app, s(MenuLabels.boostSummary(profile.boostSummary()))));
            return;
        }
        CharSequence title = s(MenuLabels.title(f));
        View row = null;
        switch (f.kind) {
            case TOGGLE:
                row = p.add(new ToggleRow(app, title, (r, wanted) -> safe("toggle " + f, () -> onToggle(f, r, wanted))));
                break;
            case CHOICE: {
                if (FeatureId.SOUND_OUTPUT == f) {                 // its own page (variant C, OutputPages)
                    if (outputs == null) outputs = outputPages();
                    row = p.add(new NavRow(app, title, () -> safe("output page", () -> outputs.open(state))));
                    break;
                }
                if (switchChoice(f)) {
                    row = p.add(new ToggleRow(app, title, (r, wanted) -> safe("switch " + f, () -> onToggle(f, r, wanted))));
                    break;
                }
                if (switchWithModes(f)) {
                    row = p.add(new ToggleRow(app, title, (r, wanted) -> safe("switch " + f, () -> onModeSwitch(f, r))));
                    break;
                }
                List<String> opts = profile.options(f);
                shownOptions.put(f, opts);
                if (INLINE_RADIOS.contains(f)) {
                    List<CheckRow> list = new ArrayList<>();
                    for (String o : opts) {
                        CheckRow cr = p.add(new CheckRow(app, listLabel(f, o), false, () -> safe("radio " + f, () -> choose(f, o))));
                        list.add(cr);
                        featureOf.put(cr, f);
                    }
                    inline.put(f, list);
                    return;
                }
                ChoiceRow cr = new ChoiceRow(app, title, labels(f, opts), (r, i) -> safe("choice " + f, () -> {
                    List<String> shown = shownOptions.get(f);
                    if (shown != null && i >= 0 && i < shown.size()) choose(f, shown.get(i));
                    else refresh();
                }));
                cr.setCommitDelay(ChoiceStep.commitMs(f, CHOICE_COMMIT_MS));   // the iris: one move per sweep
                cr.setWraps(profile.wraps(f));                     // named modes go round, levels stop (menu.json "ordered")
                if (FeatureId.PICTURE_MODE == f) cr.setOnOpen(() -> safe("picture mode list", this::openModeList));
                row = p.add(cr);
                TextRow note = p.add(new TextRow(app, ""));
                note.setVisibility(View.GONE);
                notes.put(f.id, note);
                featureOf.put(note, f);
                break;
            }
            case SLIDER:
                if (FeatureId.PICTURE_PQ == f) {
                    int mn = profile.number(f, "min", 0), mx = profile.number(f, "max", 100);
                    for (String item : profile.items(f)) {
                        FeatureId id = FeatureId.pq(item);
                        SliderRow sr = p.add(new SliderRow(app, s(MenuLabels.pq(item)), mn, mx, slide(id)));
                        sr.setKey(id.id);
                        rows.put(id, sr);
                        rowPages.put(sr, p);
                        featureOf.put(sr, id);
                    }
                    return;
                }
                if (FeatureId.LAMP == f) {                 // the bottom slider of the card; here only its hints
                    p.add(new TextRow(app, IconText.keys(app, s(MenuLabels.summary(f)))));
                    return;
                }
                int lo = profile.number(f, "min", 0);
                SliderRow sr = new SliderRow(app, title, lo, profile.number(f, "max", 100), slide(f));
                if (lo < 0) sr.setFormatter(v -> v > 0 ? "+" + v : Integer.toString(v));   // a two-way slider, 0 in the middle
                row = p.add(sr);
                break;
            case ACTION:
                row = p.add(new NavRow(app, title, () -> safe("action " + f, () -> action(f))).setChevron(false));
                break;
            case SCREEN:
                row = p.add(new NavRow(app, title, () -> safe("screen " + f, () -> screen(f))));
                break;
            case PAGE: {
                Page sub = buildPage(f);
                if (sub.rows().isEmpty()) return;                // no row of it the adapter implements: no row
                subPages.put(f, sub);
                row = p.add(new NavRow(app, title, () -> safe("page " + f, () -> openPage(f, sub))));
                break;
            }
            case INFO:
                row = p.add(new NavRow(app, title).setChevron(false));
                break;
            default:
                return;
        }
        if (rows.containsKey(f)) twins.computeIfAbsent(f, k -> new ArrayList<>()).add(row);   // a moved row's second page
        else rows.put(f, row);
        rowPages.putIfAbsent(row, p);                     // an anchor of rows other modules add (place)
        featureOf.put(row, f);
        if (row instanceof Row) ((Row) row).setKey(f.id);   // its name outside the menu (a remote key, ProKeys)
        int sum = MenuLabels.summary(f);
        if (sum != 0) featureOf.put(p.add(new TextRow(app, s(sum))), f);
        if (switchWithModes(f) && !modes.containsKey(f)) addModes(p, f);   // the stock modes under the switch
        View tip = tip(f);
        if (tip != null) {
            tips.put(row, tip);
            HintPicture kind = HintPicture.of(profile.hint(f));
            if (kind != null && kind.headsPage()) pageTips.put(p, tip);   // a row's own picture: beside its row only
        }
    }

    /** The sound output page and its format page: the menu's choose path, refresh, pages and labels. */
    private OutputPages outputPages() {
        return new OutputPages(app, profile, s(MenuLabels.section(MenuSpec.SOUND)), new OutputPages.Host() {
            @Override public void choose(FeatureId f, String token) { safe("output " + token, () -> MenuController.this.choose(f, token)); }
            @Override public void refresh() { MenuController.this.refresh(); }
            @Override public void push(Page p) { MenuController.this.push(p); }
            @Override public void back(Page from) { if (panel != null && panel.currentPage() == from) panel.pop(); }
            @Override public boolean onTop(Page p) { return panel != null && panel.isShowing() && panel.currentPage() == p; }
            @Override public boolean formatShown(MenuState st) {
                return has(FeatureId.SOUND_FORMAT) && st != null && st.get(FeatureId.SOUND_FORMAT) != null
                        && !st.hidden(FeatureId.SOUND_FORMAT);
            }
            @Override public CharSequence label(FeatureId f, String token) { return optionLabel(f, token); }
            @Override public void failed() { host.toast(R.string.lumen_m_toast_failed); }
        });
    }

    private SliderRow.OnSlide slide(FeatureId f) {
        return new SliderRow.OnSlide() {
            @Override public void onChanging(SliderRow row, int value) { touch(row); }
            @Override public void onCommit(SliderRow row, int value) {
                safe("slider " + f, () -> {
                    Note n = dev.blocked(f, Integer.toString(value), state);
                    if (n != null) { row.setTag(null); note(n, f); refresh(); return; }   // the device value back at once
                    set(f, Integer.toString(value));
                });
            }
        };
    }

    private static void touch(SliderRow r) { r.setTag(SystemClock.uptimeMillis()); }

    /**
     * A slider step the device did not take (ChoiceStep.forget: refused, failed, not ready): every slider of {@code f}
     * shows the device's value with the read-back at once, never the value the user stepped to (a refused sharpness
     * stayed at 13 under the finger and fell back to 50 only when another row was changed).
     */
    private void forgetSlide(FeatureId f) {
        for (Map.Entry<View, FeatureId> e : featureOf.entrySet()) {
            if (e.getValue() == f && e.getKey() instanceof SliderRow) e.getKey().setTag(null);
        }
        if (f == FeatureId.LAMP && lamp != null) lamp.setTag(null);
    }

    /** Do not move a slider under the user's finger (a read-back of an older commit), nor before its own commit went. */
    private static boolean sliderBusy(SliderRow r) {
        Object t = r.getTag();
        return r.isFocused() && t instanceof Long
                && SystemClock.uptimeMillis() - (Long) t < Math.max(SLIDER_GUARD_MS, r.commitDelay() + ANSWER_MS);
    }

    /** The hint picture of a row: only where the profile names one and the module can draw it. */
    private View tip(FeatureId f) {
        String h = profile.hint(f);
        if (h == null) return null;
        HintPicture kind = HintPicture.of(h);
        if (kind == null) {
            Log.w(TAG, "hint picture " + h + " of " + f + " is not drawable yet: no picture");
            return null;
        }
        if (kind != HintPicture.PROJECTION) {                 // a picture alone where its text would only explain the row
            int text = MenuLabels.tipText(h);
            return new QpdTip(app, kind, text == 0 ? null : s(text));
        }
        QpdTip t = new QpdTip(app, kind, null);
        showSetup(t, state);
        setupTips.add(t);
        return t;
    }

    /** The projection picture of the setup read back now: how the projector is placed, then the viewer's side. */
    private void showSetup(QpdTip t, MenuState st) {
        ProjectionSetup s = ProjectionSetup.of(st);
        t.show(s, s == null ? null : Texts.sentences(s(MenuLabels.tipMount(s.mount)), s(MenuLabels.tipSide(s.side()))));
    }

    private CharSequence optionLabel(FeatureId f, String token) {
        String rt = state == null ? null : state.label(f, token);
        if (rt != null) return rt;
        String as = state == null ? null : state.shownAs(f, token);
        int r = as == null ? 0 : MenuLabels.option(f, as);
        if (r == 0) r = MenuLabels.option(f, token);
        int fmt = r == 0 && token.matches("[0-9]{1,6}") ? MenuLabels.optionFormat(f.id) : 0;
        if (fmt != 0) return app.getString(fmt, Integer.parseInt(token));
        if (r == 0 && MenuLabels.ownLabels(f.id)) return token.toUpperCase(java.util.Locale.ROOT);
        if (r == 0) Log.w(TAG, "no label for " + f + " option " + token);
        return r == 0 ? token : s(r);
    }

    /**
     * The label of an option in a list the user picks from: the profile's factory option (MenuProfile.stockOption, a
     * value the projector's own system keeps with no row of its own) says so, the way back to it.
     */
    private CharSequence listLabel(FeatureId f, String token) {
        CharSequence l = optionLabel(f, token);
        return token.equals(profile.stockOption(f)) ? app.getString(R.string.lumen_m_option_factory, l) : l;
    }

    private CharSequence[] labels(FeatureId f, List<String> opts) {
        CharSequence[] out = new CharSequence[opts.size()];
        for (int i = 0; i < out.length; i++) out[i] = optionLabel(f, opts.get(i));
        return out;
    }

    /** The wide tiles of picture, sound and game open a radio list (layout D); mirroring has its receiver popup. */
    private void buildPopups() {
        radioPopup(MenuSpec.PICTURE, FeatureId.PICTURE_MODE, R.string.lumen_m_panel_picture_mode, R.string.lumen_qpd_picture_more);
        radioPopup(MenuSpec.SOUND, FeatureId.SOUND_MODE, R.string.lumen_m_panel_sound_mode, R.string.lumen_qpd_sound_more);
        if (pages.containsKey(MenuSpec.GAME)) {
            Page g = new Page(s(MenuLabels.section(MenuSpec.GAME)));
            g.setOnShown(() -> onPageShown(MenuSpec.GAME));
            popups.put(MenuSpec.GAME, g);
            if (has(FeatureId.GAME_MODE) && !switchChoice(FeatureId.GAME_MODE)) {
                for (String o : profile.options(FeatureId.GAME_MODE)) {
                    gameRadios.add(new CheckRow(app, optionLabel(FeatureId.GAME_MODE, o), false,
                            () -> safe("game mode item", () -> choose(FeatureId.GAME_MODE, o))));
                }
            }
            refreshGamePopup();
        }
        if (has(FeatureId.PICTURE_3D)) threeDPopup();
        if (has(FeatureId.MIRRORING) && QpdMirror.installed(app)) {
            mirror = new QpdMirror(app, s(R.string.lumen_qpd_mirroring), new QpdMirror.Host() {
                @Override public void closeThen(Runnable r) { MenuController.this.closeThen(r); }
                @Override public boolean setupDone(String what) { return MenuController.this.setupDone(what); }
            });
        }
    }

    /**
     * The 3D tile's popup: the model's stock 3D modes as radios, the one read back marked. A press marks it at once
     * (the vendor blacks the picture for a moment before the read-back), the read-back then decides.
     */
    private void threeDPopup() {
        FeatureId f = FeatureId.PICTURE_3D;
        Page p = new Page(s(MenuLabels.title(f)));
        p.setOnShown(this::refresh);
        List<CheckRow> list = new ArrayList<>();
        for (String o : profile.options(f)) {
            CheckRow r = p.add(new CheckRow(app, optionLabel(f, o), false, null));
            r.setOnClick(() -> safe("3d " + o, () -> {
                if (state != null && o.equals(state.get(f))) return;
                for (CheckRow x : list) x.setChecked(x == r);
                choose(f, o);
            }));
            list.add(r);
        }
        radios.put(f, list);
        popups.put(f.id, p);
    }

    private void radioPopup(String sec, FeatureId f, int titleRes, int moreRes) {
        if (!has(f) || !pages.containsKey(sec)) return;
        Page p = new Page(s(titleRes));
        p.setOnShown(() -> { refresh(); live(sec); watchSignal(); });
        popups.put(sec, p);
        rebuildRadios(sec, f, moreRes, profile.options(f));
    }

    private void rebuildRadios(String sec, FeatureId f, int moreRes, List<String> opts) {
        Page p = popups.get(sec);
        if (p == null) return;
        p.clear();
        List<CheckRow> list = new ArrayList<>();
        String cur = state == null ? null : state.get(f);
        for (String o : opts) {
            list.add(p.add(new CheckRow(app, listLabel(f, o), o.equals(cur), () -> safe("radio " + f, () -> choose(f, o)))));
        }
        if (FeatureId.PICTURE_MODE == f) customEntry(p, false);
        p.add(new NavRow(app, s(moreRes), () -> safe("more " + sec, () -> push(pages.get(sec)))));
        View tip = tip(f);
        if (tip != null) pageTips.put(p, tip);
        radios.put(f, list);
    }

    /** Game popup: the mode radios, then every other row of the game page (speed, auto switch, console rows). */
    private void refreshGamePopup() {
        Page g = popups.get(MenuSpec.GAME), full = pages.get(MenuSpec.GAME);
        if (g == null || full == null) return;
        int f = PageAccess.focusIndex(g);
        g.clear();
        View mode = rows.get(FeatureId.GAME_MODE);
        for (View v : full.rows()) {
            if (v == mode && !gameRadios.isEmpty()) {
                for (CheckRow r : gameRadios) g.add(r);
            } else if (v != notes.get(FeatureId.GAME_MODE.id) || gameRadios.isEmpty()) {
                g.add(v);
            }
        }
        g.setInitialFocus(f);
    }

    // ================================================================== All settings as the user arranged it

    /** Reads the stored layout of All settings and lays every section page out for it ({@code force}: also unchanged). */
    private void loadFull(boolean force) {
        String raw = fullStore.load();
        if (!force && (raw == null ? fullRaw == null : raw.equals(fullRaw))) return;
        fullRaw = raw;
        FullLayout l = FullLayout.parse(raw);
        full = l != null ? l : FullLayout.EMPTY;
        for (String sec : fullRows.keySet()) arrange(sec);
    }

    /** One section page in the user's order without his hidden rows; its tile popup and the game popup follow. */
    private void arrange(String sec) {
        Page p = pages.get(sec);
        FullPageRows r = fullRows.get(sec);
        if (p == null || r == null) return;
        r.apply(p, sec, full, MenuSpec.GENERAL.equals(sec) ? fullEditRow : null);
        if (MenuSpec.GAME.equals(sec)) refreshGamePopup();
        tilePopup(sec);
    }

    /** The editor's row at the end of the General page (null without one): not a feature row, so never hidden. */
    private NavRow fullEditRow() {
        if (pages.get(MenuSpec.GENERAL) == null) return null;
        fullEdit = new FullEditPages(app, fullHost);
        return new NavRow(app, s(R.string.lumen_fe_edit), () -> safe("all settings editor", () -> push(fullEdit.top())));
    }

    private final FullEditPages.Host fullHost = new FullEditPages.Host() {
        @Override public List<String> categories() {
            List<String> out = new ArrayList<>();
            for (String c : spec.allSettings) if (pages.containsKey(c) && fullRows.containsKey(c)) out.add(c);
            return out;
        }

        @Override public CharSequence category(String sec) { return s(MenuLabels.category(sec)); }

        @Override public List<List<FeatureId>> groups(String sec) {
            FullPageRows r = fullRows.get(sec);
            return r == null ? Collections.emptyList() : r.groups();
        }

        @Override public CharSequence title(String sec, FeatureId f) {
            FullPageRows r = fullRows.get(sec);
            CharSequence t = r == null ? null : r.title(f);
            return t != null ? t : s(MenuLabels.title(f));
        }

        @Override public FullLayout layout() { return full; }

        @Override public void save(FullLayout l, String sec) {
            full = l;
            fullRaw = l.isEmpty() ? null : l.write();
            if (!(fullRaw == null ? fullStore.clear() : fullStore.save(fullRaw))) Log.w(TAG, "all settings layout not stored");
            arrange(sec);
        }

        @Override public void push(Page p) { MenuController.this.push(p); }

        @Override public void refresh(int index) {
            if (panel != null && panel.isShowing()) panel.refreshPage(index);
        }

        @Override public void openBackup() {
            closeThen(() -> {
                Intent i = new Intent(HOME_CUSTOMIZE).putExtra("page", "backup").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    app.startActivity(i);
                } catch (RuntimeException e) {
                    Log.w(TAG, "home backup: " + e);
                    host.toast(R.string.lumen_m_toast_failed);
                }
            });
        }
    };

    /** Lumen Home's Customize Home (its backup page holds the file of the quick menu, All settings and Home). */
    static final String HOME_CUSTOMIZE = "org.lumen.home.action.CUSTOMIZE";

    /**
     * The popup of a section tile whose section has rows with a card tile of their own (MenuSpec.popups: keystone
     * without Auto keystone now and zoom): the full page's rows minus those, the same views. All settings keeps them.
     * A section of All settings only (General with its eye protection row) never opens as a popup (popupPage).
     */
    private void tilePopup(String sec) {
        Page full = pages.get(sec), p = popups.get(sec);
        List<FeatureId> keep = spec.popupRowsOf(sec);
        if (full == null || MenuSpec.allSettingsOnly(sec) || keep.isEmpty() || keep.equals(spec.rowsOf(sec))
                || (p != null && !tilePopups.contains(sec))) return;
        if (p == null) {
            p = new Page(full.getTitle());
            p.setOnShown(() -> onPageShown(sec));
            popups.put(sec, p);
            tilePopups.add(sec);
        }
        p.clear();
        boolean rowAbove = false;
        for (View v : full.rows()) {
            FeatureId f = featureOf.get(v);
            if (f != null && !keep.contains(f.row())) continue;
            if (v instanceof HeaderRow && !keepsTitle((HeaderRow) v, keep)) continue;
            if (lineAbove.containsKey(v) && !rowAbove) continue;                // a line never opens the popup
            if (f != null) rowAbove = true;
            p.add(v);
        }
    }

    /** A group title stays while a row of its group stays; a module's own title (Extension rows) stays with its rows. */
    private boolean keepsTitle(HeaderRow h, List<FeatureId> keep) {
        List<FeatureId> group = headers.get(h);
        return group == null || !Collections.disjoint(group, keep);
    }

    private Page buildRoot() {
        Page p = new Page(s(R.string.lumen_m_panel_title));
        card = new QpdCard(app);
        for (MenuSpec.Tile t : spec.sliders) {                 // the brightness slider, the iris under it
            if (!has(t.feature)) continue;
            if (FeatureId.LAMP == t.feature) {
                lamp = new QpdSliderRow(app, s(MenuLabels.title(FeatureId.LAMP)), lampMin(), lampMax(), lampSlide(),
                        R.drawable.lumen_qpd_ic_sun);
                lamp.setBoostLevel(spec.boostLevel());
                wireLamp(lamp);
            } else {
                choiceSlider(t.feature);
            }
        }
        loadQuick();
        p.setOnShown(() -> { refresh(); live(null); });
        return p;
    }

    // ================================================================== the user's quick menu (pencil)

    /**
     * The quick menu to show: the stored one (Settings.Secure lumen_quick_menu of the current user) repaired for this
     * projector now, or layout D when nothing is stored (QuickDefaults: the card MenuSpec gives, the pencil beside
     * the gear). Read again at every open, so another user's or a reset menu shows at once.
     */
    private void loadQuick() {
        quickCatalog = QuickCatalog.of(spec, this::tilePresent, this::rowPresent, AddOnRows.quickItems());
        quickDefaults = QuickDefaults.of(spec, this::tilePresent);
        quickJson = quickStore.load();
        quickStored = QuickLayoutJson.parse(quickJson);
        quickShown = QuickLayoutJson.reconcile(quickStored, quickCatalog, quickDefaults);
        showQuick(quickShown);
    }

    /** Draws {@code l} on the card: one view per item in its look (a tile per look, each slider once). */
    private void showQuick(QuickLayout l) {
        Map<String, View> views = new HashMap<>();
        boolean list = l.density == Density.LIST, named = list;
        for (Placement pl : l.items) {                        // a slider the user added: every slider says its name
            if (pl.as == Presentation.SLIDER && spec.sliders.stream().noneMatch(t -> t.id.equals(pl.id))) named = true;
        }
        for (Placement pl : l.items) {
            View v = cellView(pl, list, named);
            if (v != null) views.put(pl.id, v);
        }
        card.setContent(QuickPacker.pack(l), views);
        if (state != null) {
            applyTiles(state);
            applyChoiceSliders(state);
            applyNumberSliders(state);
            applyLamp(state);
        }
        if (list) for (QpdTile t : card.tiles()) t.setChevron(t.kind == QpdTile.LIST && opensPanel(t.key));
        applyQuickValues(state);
        showTheme();
    }

    /** A list row that opens a panel (a chevron at its end): a section, a mode, All settings, not an action. */
    private boolean opensPanel(String key) {
        if (MenuSpec.GENERAL.equals(key)) return true;
        FeatureId f = FeatureId.of(key);
        if (f != null && f.kind == FeatureKind.ACTION) return false;
        return qpdHost.hasPopup(key);
    }

    private View cellView(Placement pl, boolean list, boolean named) {
        if (pl.as == Presentation.SLIDER) {
            QpdSliderRow r = sliderOf(pl.id);
            if (r != null) r.setNamed(named || !spec.hasTile(pl.id));     // layout D's own sliders show no name
            return r;
        }
        boolean pencil = QuickCatalog.EDIT.equals(pl.id);
        int kind = pl.as == Presentation.ROUND ? QpdTile.ROUND : pl.as == Presentation.FOOTER ? (pencil ? QpdTile.ROUND : QpdTile.LIST)
                : list ? QpdTile.LIST : pl.as == Presentation.WIDE ? QpdTile.WIDE : QpdTile.SMALL;
        String k = pl.id + "|" + kind;
        QpdTile t = tileViews.get(k);
        if (t == null) {
            t = tile(pl.id, kind);
            tileViews.put(k, t);
        }
        return t;
    }

    /** The slider view of {@code id}: the light level, a choice slider (the iris), else a number slider made once. */
    private QpdSliderRow sliderOf(String id) {
        FeatureId f = FeatureId.of(id);
        if (f == null) return null;
        if (f == FeatureId.LAMP) return lamp;
        QpdSliderRow r = choiceSliders.get(f);
        if (r != null) return r;
        if (MenuSpec.isSliderTile(id)) return has(f) ? choiceSlider(f) : null;
        r = numberSliders.get(f);
        if (r == null && f.kind == FeatureKind.SLIDER) {
            int[] range = quickRange(f);
            r = new QpdSliderRow(app, quickTitle(id), range[0], range[1], slide(f), quickIcon(id));
            numberSliders.put(f, r);
            featureOf.put(r, f);
        }
        return r;
    }

    /** The range of a number slider the user added: the volume's stream steps, a picture slider's profile range. */
    private int[] quickRange(FeatureId f) {
        if (MenuSpec.EVERY_MODEL.contains(f)) return new int[]{0, ModuleScreens.max(app, f)};
        FeatureId p = f.row();
        return new int[]{profile.number(p, "min", 0), profile.number(p, "max", 100)};
    }

    /** The name of a quick menu item (the pencil, a picture slider, a tile, a row, a section). */
    private CharSequence quickTitle(String id) {
        if (QuickCatalog.EDIT.equals(id)) return s(R.string.lumen_qe_edit);
        if (QuickCatalog.PICTURE_PAGE.equals(id)) return s(R.string.lumen_qpd_picture_more);
        if (AddOnRows.isKey(id)) return AddOnRows.title(id);                 // a Store module's row: its own text
        FeatureId f = FeatureId.of(id);
        if (f != null && f.parent == FeatureId.PICTURE_PQ) {             // mock: "Яркость картинки", not the light's "Яркость"
            return s("brightness".equals(f.item) ? R.string.lumen_qe_pq_brightness : MenuLabels.pq(f.item));
        }
        int r = MenuLabels.tile(id);
        if (r == 0) r = MenuLabels.title(id);
        if (r == 0) r = MenuLabels.section(id);
        if (r != 0) return s(r);
        View row = f == null ? null : rows.get(f);         // a row whose name the full menu gives itself
        return row instanceof Row ? ((Row) row).getTitle() : "";
    }

    /** The tree's icon of an item or of the page it is a row of, else the icon of its All settings category. */
    private int quickIcon(String id) {
        int r = MenuLabels.icon(id);
        for (String p = id; r == 0 && p.lastIndexOf('.') > 0; ) r = MenuLabels.icon(p = p.substring(0, p.lastIndexOf('.')));
        QuickItem it = r != 0 || quickCatalog == null ? null : quickCatalog.get(id);
        return it == null || it.section == null ? r : MenuLabels.icon(tileOf(it.section));
    }

    /** A row of All settings the full menu built for this projector (its page there): it can be a tile. */
    private boolean rowPresent(String id) {
        FeatureId f = FeatureId.of(id);
        return f != null && tilePresent(id) && (rows.get(f) instanceof Row || inline.containsKey(f));
    }

    /** The full menu's row of a quick menu item (the volume's own row once it is used), or null. */
    private View quickRow(FeatureId f) {
        return f == FeatureId.SOUND_VOLUME ? volumeRow() : rows.get(f);
    }

    /** The row can be used now: shown and not greyed (a signal rule, the picture mode, nothing read yet). */
    private static boolean rowOpen(View row) {
        return row.getVisibility() == View.VISIBLE && (!(row instanceof Row) || ((Row) row).isRowEnabled());
    }

    /** The rows a slider tile's strip walks: the page of the full menu that has the row, else the row alone. */
    private List<View> adjustWalk(View row) {
        for (Page p : pages.values()) if (p.rows().contains(row)) return p.rows();
        for (Page p : subPages.values()) if (p.rows().contains(row)) return p.rows();
        return Collections.singletonList(row);
    }

    /** The panel of an item the user put on the card as a tile (a slider, a mode, the output): its row on a page. */
    private Page quickPage(String key) {
        FeatureId f = FeatureId.of(key);
        if (f == null) return null;
        if (f == FeatureId.LAMP) return pages.get(MenuSpec.LAMP);
        Page p = quickPages.get(f);
        if (p != null) return p;
        View row = f == FeatureId.SOUND_VOLUME ? volumeRow() : rows.get(f);
        if (row == null) return null;
        p = new Page(quickTitle(key));
        p.add(row);
        p.setOnShown(this::refresh);
        quickPages.put(f, p);
        return p;
    }

    /** The volume row of its panel: the music stream's steps, the module writes it (ModuleScreens). */
    private View volumeRow() {
        FeatureId f = FeatureId.SOUND_VOLUME;
        View v = rows.get(f);
        if (v != null) return v;
        SliderRow r = new SliderRow(app, quickTitle(f.id), 0, ModuleScreens.max(app, f), slide(f));
        rows.put(f, r);
        featureOf.put(r, f);
        return r;
    }

    private String quickKeyOf(Page p) {
        for (Map.Entry<FeatureId, Page> e : quickPages.entrySet()) if (e.getValue() == p) return e.getKey().id;
        return null;
    }

    /** True for an item from the editor's catalogue that is no tile of layout D (or a slider tile in a tile look). */
    private boolean quickItem(String id) {
        if (AddOnRows.isKey(id)) return quickCatalog != null && quickCatalog.has(id);
        FeatureId f = FeatureId.of(id);
        return f != null && (!spec.hasTile(id) || card.tile(id) != null && spec.sliders.stream().anyMatch(t -> t.id.equals(id)));
    }

    /**
     * OK on such an item does what OK on its row of the full menu does, through that row (2026-11-24, any
     * setting as a tile): a switch flips, a choice steps to its next option (held OK: its chooser), a slider opens
     * the stock three row strip at the bottom, a page, screen or action opens or runs; a row greyed or hidden now
     * (signal, picture mode) only says so. Items without a row of their own open their panel right of the card. A
     * choice the card can draw as a slider (the iris) opens its row beside the card in every tile look, as the light
     * level opens its panel: a circle or a small tile shows no value, so a blind step would change it unseen.
     */
    private boolean openQuick(String id) {
        if (!quickItem(id)) return false;
        if (AddOnRows.isKey(id)) return openAddOn(id);
        FeatureId f = FeatureId.of(id);
        View row = quickRow(f);
        if (row instanceof Row) {
            if (!rowOpen(row)) { host.toast(R.string.lumen_qe_unavailable); return true; }
            if (row instanceof SliderRow) { adjust().startOn(row, adjustWalk(row)); return true; }
            if (row instanceof ChoiceRow && slides(id)) return openChooser(id);
            if (row instanceof ChoiceRow && !((ChoiceRow) row).opensOnCenter()) PageAccess.cycle((ChoiceRow) row);
            else PageAccess.activate((Row) row);
            applyQuickValues(state);
            return true;
        }
        if (inline.containsKey(f)) { openPopup(MenuSpec.sectionOf(f)); return true; }   // a radio list of its section
        if (f.kind == FeatureKind.ACTION) { action(f); return true; }
        return openChooser(id);
    }

    /**
     * OK on a Store module's row on the card (AddOnRows): through its row on the page as any row (a switch flips, a choice
     * steps, a slider opens the strip, a screen opens); before its page was built, through Core (one press).
     */
    private boolean openAddOn(String id) {
        View row = AddOnRows.row(id);
        if (row instanceof Row) {
            if (!rowOpen(row)) { host.toast(R.string.lumen_qe_unavailable); return true; }
            if (row instanceof SliderRow) { adjust().startOn(row, adjustWalk(row)); return true; }
            if (row instanceof ChoiceRow && !((ChoiceRow) row).opensOnCenter()) PageAccess.cycle((ChoiceRow) row);
            else PageAccess.activate((Row) row);
        } else {
            AddOnRows.Source s = AddOnRows.source();
            if (s == null || !s.press(app, id)) host.toast(R.string.lumen_qe_unavailable);
        }
        applyQuickValues(state);
        return true;
    }

    /** An item of the slider kind (the light level, the iris, a picture slider): the card can draw it as a slider. */
    private boolean slides(String id) {
        QuickItem it = quickCatalog == null ? null : quickCatalog.get(id);
        return it != null && it.kind == ItemKind.SLIDER;
    }

    /** The item's row alone in the panel right of the card (a choice tile's held OK, the light level's panel). */
    private boolean openChooser(String id) {
        FeatureId f = FeatureId.of(id);
        Page p = quickPage(id);
        if (p == null) return false;
        card.remember(id);
        while (panel.depth() > 1 && panel.pop()) { /* one panel at a time */ }
        card.settle();
        p.setInitialFocus(0);
        popupUntouched = false;
        panel.push(p);
        return true;
    }

    /** The value line of items the user put on the card in a tile or row look (a slider, a mode, eye protection). */
    private void applyQuickValues(MenuState st) {
        for (QpdTile t : card.tiles()) {
            if (AddOnRows.isKey(t.key)) {                   // a Store module's row: what its row shows now
                View row = AddOnRows.row(t.key);
                AddOnRows.Source s = AddOnRows.source();
                t.setValue(row instanceof Row ? rowValue(t, row) : s == null ? null : s.value(app, t.key));
                continue;
            }
            FeatureId f = FeatureId.of(t.key);
            if (f == null || TILE_VALUES.contains(t.key)) continue;
            String v = st == null ? null : st.get(f);
            CharSequence shown = null;
            View row = quickItem(t.key) ? rows.get(f) : null;
            if (f == FeatureId.LAMP) {                     // no level while the iris holds the light, as its rows
                boolean held = IrisRule.holdsLight(profile, st);
                t.setUsable(!held);
                shown = held ? null : boostOn() ? s(R.string.lumen_m_panel_boost) : v;
            }
            else if (row instanceof Row) shown = rowValue(t, row);   // what the full menu's row shows now
            else if (v != null && f.kind == FeatureKind.SLIDER) shown = v;
            else if (v != null && f.kind == FeatureKind.CHOICE) shown = optionLabel(f, v);
            t.setValue(shown);
        }
    }

    /** A row's value as its tile shows it, the tile dimmed with the row and lit while a switch is on. */
    private CharSequence rowValue(QpdTile t, View row) {
        t.setUsable(rowOpen(row));
        if (row instanceof ToggleRow) {
            Boolean on = ((ToggleRow) row).isChecked();
            t.setActive(Boolean.TRUE.equals(on));
            return on == null ? null : s(on ? R.string.lumen_on : R.string.lumen_off);
        }
        if (row instanceof ChoiceRow) return PageAccess.choiceLabel((ChoiceRow) row);
        if (row instanceof SliderRow) return PageAccess.sliderLabel((SliderRow) row);
        return row instanceof NavRow ? ((NavRow) row).getValue() : null;
    }

    /** Tiles whose value line applyTiles writes (or that have none). */
    private static final Set<String> TILE_VALUES = new HashSet<>(Arrays.asList(MenuSpec.PICTURE, MenuSpec.SOUND, MenuSpec.GAME,
            MenuSpec.PROJECTION, FeatureId.INPUT.id, FeatureId.KEYSTONE_AK_NOW.id, FeatureId.PICTURE_3D.id));

    /** The number sliders the user added: the value read (the volume from the module), greyed while unread. */
    private void applyNumberSliders(MenuState st) {
        for (Map.Entry<FeatureId, QpdSliderRow> e : numberSliders.entrySet()) {
            Integer n = st == null ? null : st.number(e.getKey());
            if (n == null && st != null) n = parseInt(st.get(e.getKey()));      // a module value (the volume) is text
            QpdSliderRow r = e.getValue();
            if (!sliderBusy(r)) r.setValue(n);
            r.setRowEnabled(n != null);
            r.invalidate();
        }
    }

    private static Integer parseInt(String v) {
        if (v == null) return null;
        try {
            return Integer.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The Lumen Store's "To the quick menu" (MenuRequest.PIN_QUICK): the module row joins the user's quick menu as the
     * pencil adds it (QuickPin, where the card has room), the menu is stored and the card shows it; a full card says so
     * (the pencil makes room), a row already there just shows the card. The store is read fresh, as every open does.
     */
    private void pinQuick(String key) {
        QuickCatalog cat = QuickCatalog.of(spec, this::tilePresent, this::rowPresent, AddOnRows.quickItems());
        QuickLayout defaults = QuickDefaults.of(spec, this::tilePresent);
        QuickPin.Out out = QuickPin.add(cat, defaults, QuickLayoutJson.parse(quickStore.load()), key);
        Log.i(TAG, "pin " + key + " to the quick menu: " + out.result);
        if (out.store != null && !quickStore.save(QuickLayoutJson.write(out.store))) Log.w(TAG, "pin " + key + ": not stored");
        show((String) null);
        if (out.result == EditResult.FULL) host.toast(R.string.lumen_qe_full);
    }

    /** The pencil: the editor beside the card (the card is its live preview). */
    private void openEditor() {
        if (panel == null || !panel.isShowing() || panel.isBar()) return;
        while (panel.depth() > 1 && panel.pop()) { /* the editor takes the panel's place */ }
        loadQuick();
        editPanel = panel;
        edit = new QuickEditMode(app, editHost, quickCatalog, quickDefaults, quickShown, quickStored);
        edit.start();
    }

    /** True while the pencil editor shows in the window on screen (its sheet beside the card): it takes OK itself. */
    private boolean editing() {
        return edit != null && panel != null && panel == editPanel && panel.hasSide();
    }

    /**
     * Ends the pencil editor as Готово does (a move is given back, the rest stored when changed), also when its close
     * fails: the editor never outlives its window.
     */
    private void endEditor() {
        QuickEditMode e = edit;
        if (e == null) return;
        try {
            e.close();
        } catch (Throwable t) {
            Log.w(TAG, "editor close: " + t);
        } finally {
            if (edit == e) {
                edit = null;
                editPanel = null;
                loadQuick();
            }
        }
    }

    /**
     * Another window replaces {@code old} (the brightness bar, a section opened by a remote key, All settings over the
     * bar): the editor and the picture strip of {@code old} end first, as when it closes.
     */
    private void leaving(QpdPanel old) {
        if (old == null) return;
        if (edit != null && editPanel == old) endEditor();
        if (adjust != null && adjust.active() && stripPanel == old) adjust.stop();
    }

    private final QuickEditMode.Host editHost = new QuickEditMode.Host() {
        @Override public void preview(QuickLayout l) { showQuick(l); }
        @Override public QpdCard card() { return card; }
        @Override public QpdPanel panel() { return editPanel != null ? editPanel : panel; }
        @Override public CharSequence title(String id) { return quickTitle(id); }
        @Override public int icon(String id) { return quickIcon(id); }
        @Override public CharSequence groupTitle(String g) {
            int r = MenuLabels.category(g);
            return s(r != 0 ? r : MenuLabels.section(g));
        }
        @Override public void toast(int res) { host.toast(res); }
        @Override public boolean search(String now, java.util.function.Consumer<String> then) {
            return QuickSearch.open(app, now, then);
        }
        @Override public void done(boolean store, QuickLayout value) {
            QpdPanel own = editPanel;
            edit = null;
            editPanel = null;
            if (store && !(value == null ? quickStore.clear() : quickStore.save(QuickLayoutJson.write(value)))) {
                host.toast(R.string.lumen_m_toast_failed);
            }
            loadQuick();
            card.remember(QuickCatalog.EDIT);
            if (panel != null && panel == own && panel.isShowing()) card.focusRemembered();   // Готово: back on the pencil
        }
    };

    /** A new menu window: the theme's colours, and the stored quick menu again when it changed (another user, a reset). */
    private void freshOpen() {
        followTheme();
        String now = quickStore.load();
        if (edit == null && !java.util.Objects.equals(now, quickJson)) loadQuick();
    }

    /** The menu's colours follow the theme button (the shared lumen-ui theme): light or dark. */
    private void followTheme() {
        restyle(LumenTheme.palette(app));
    }

    /** Card, popup and rows in {@code p}: at a fresh open, or live under the window's cross fade (ThemeFade). */
    private void restyle(Palette p) {
        if (QpdStyle.theme(!p.dark)) {
            card.retheme();
            if (panel != null) panel.retheme();
        }
    }

    /**
     * A feature tile exists when the feature is usable, screen mirroring only with its receiver installed, a section
     * tile when its section has rows; the theme button and the gear always.
     */
    private boolean tilePresent(String id) {
        if (MenuSpec.GENERAL.equals(id) || MenuSpec.THEME.equals(id) || QuickCatalog.EDIT.equals(id)) return true;
        if (FeatureId.MIRRORING.id.equals(id)) return mirror != null;
        FeatureId f = FeatureId.of(id);
        return f != null ? has(f.row()) : spec.hasSection(id);          // a picture slider: the picture.pq row
    }

    private QpdTile tile(String id, int kind) {
        QpdTile t = new QpdTile(app, id, kind, quickIcon(id), quickTitle(id), () -> safe("tile " + id, () -> onTile(id)));
        if (FeatureId.KEYSTONE_AK_NOW.id.equals(id)) t.setValue(s(R.string.lumen_qpd_autocorrect_value));
        if (FeatureId.EYE.id.equals(id) && eyeHasPopup()) t.setOnLongOk(() -> safe("eye popup", () -> openPopup(id)));
        View row = FeatureId.of(id) == null ? null : rows.get(FeatureId.of(id));
        if (row instanceof ChoiceRow && !((ChoiceRow) row).opensOnCenter() && quickItem(id)) {
            t.setOnLongOk(() -> safe("chooser " + id, () -> { card.remember(id); openChooser(id); }));
        }
        return t;
    }

    /** The theme button: the icon of the mode in force (sun, moon, half disc) and its name for the screen reader. */
    private void showTheme() {
        QpdTile t = card.tile(MenuSpec.THEME);
        if (t == null) return;
        ThemeMode m = LumenTheme.mode(app);
        if (m != shownTheme || t != themeTile) {
            shownTheme = m;
            themeTile = t;
            t.setIcon(MenuLabels.themeIcon(m));
        }
        t.setTitle(s(R.string.lumen_qpd_theme) + ". " + s(MenuLabels.themeLabel(m)));
    }

    /** One press: Светлая, Тёмная, Авто, Светлая through the shared switch; Home and Setup follow at once. */
    private void cycleTheme() {
        ThemeMode next = LumenTheme.mode(app).next();
        if (!LumenTheme.setMode(app, next)) {
            host.toast(R.string.lumen_m_toast_failed);
            return;
        }
        // the same cross fade as Home and Setup: the old look freezes, the new one is drawn under it and shows through
        if (panel != null && panel.fade() != null) panel.fade().apply(LumenTheme.palette(app));
        else followTheme();
        showTheme();
        QpdTile t = card.tile(MenuSpec.THEME);
        if (t != null) t.playIcon();
    }

    /**
     * A choice as a slider tile of the card (the iris): one step per option of the profile, in its stock order, the
     * option's name on the right. A step commits as a pick in the page row does (choose: the stock refusal before
     * anything is sent, the question, the read-back), and both show the one value read, so they never disagree.
     */
    private QpdSliderRow choiceSlider(FeatureId f) {
        int[] range = spec.sliderRange(f);
        List<String> opts = profile.options(f);
        QpdSliderRow r = new QpdSliderRow(app, s(MenuLabels.title(f)), range[0], range[1], new SliderRow.OnSlide() {
            @Override public void onChanging(SliderRow row, int value) { touch(row); }
            @Override public void onCommit(SliderRow row, int value) {
                safe(f.id, () -> {
                    String token = MenuSpec.sliderToken(opts, value);
                    if (token != null) choose(f, token);
                });
            }
        }, MenuLabels.icon(f.id));
        r.setLabels(v -> {
            String t = MenuSpec.sliderToken(opts, v);
            return t == null ? "" : optionLabel(f, t);
        });
        r.setCommitDelay(ChoiceStep.commitMs(f, r.commitDelay()));   // the iris: one move per sweep, as the page row
        choiceSliders.put(f, r);
        featureOf.put(r, f);
        return r;
    }

    private int lampMin() { return profile.number(FeatureId.LAMP, "min", 1); }

    private int lampMax() { return profile.number(FeatureId.LAMP, "max", 10); }

    /** The light level row of a section page: the card slider's steps, Boost edge and light-off edge, one behaviour. */
    private void addLampRow(Page p) {
        SliderRow r = p.add(new SliderRow(app, s(MenuLabels.title(FeatureId.LAMP)), lampMin(), lampMax(), lampSlide()));
        wireLamp(r);
        pageLamps.add(r);
        featureOf.put(r, FeatureId.LAMP);
    }

    /** A light level slider sends 1..max, never under Boost (the Boost step is its own two-press step). */
    private SliderRow.OnSlide lampSlide() {
        return new SliderRow.OnSlide() {
            @Override public void onChanging(SliderRow row, int value) { touch(row); }
            @Override public void onCommit(SliderRow row, int value) {
                safe("lamp", () -> {
                    if (boostOn() || value > IrisRule.lampTop(state, lampMin(), lampMax()) || value < lampMin()) return;
                    set(FeatureId.LAMP, Integer.toString(value));
                });
            }
        };
    }

    /** The Boost word past the top level, the light-off edge below the lowest, the Boost edge above the top. */
    private void wireLamp(SliderRow r) {
        final int bl = spec.boostLevel();
        r.setFormatter(v -> bl > 0 && v >= bl ? s(R.string.lumen_m_panel_boost) : Integer.toString(v));
        r.setEdgeListener((row, dir) -> {
            // LEFT at the lowest level asks like Boost, then goes the "Turn off screen" row's way (menu closes first)
            switch (sliderOff.edge(has(FeatureId.LAMP_OFF), row.isKnown() ? row.getValue() : null, row.getMin(), dir, 0,
                    SystemClock.uptimeMillis())) {
                case HINT: host.note(IconText.keys(app, s(R.string.lumen_m_lamp_off_press_again))); return true;
                case OFF: safe("lamp off", () -> action(FeatureId.LAMP_OFF)); return true;
                default: break;
            }
            // Boost only where this projector reads it: never a dead Boost step, never past a device top below the
            // profile's top (f/5.5 and f/7 under Allow lowering brightness: the end there is the stock light)
            if (dir > 0 && bl > 0 && has(FeatureId.BOOST) && !boostOn() && state != null && state.on(FeatureId.BOOST) != null
                    && IrisRule.boostPastEnd(state, lampMin(), lampMax())) {
                safe("boost", () -> boostPress(1));
            }
            return true;
        });
    }

    /** True for the card's light slider and its twins on section pages. */
    private boolean isLamp(View v) { return v != null && (v == lamp || pageLamps.contains(v)); }

    private boolean boostOn() { return state != null && Boolean.TRUE.equals(state.on(FeatureId.BOOST)) && spec.boostLevel() > 0; }

    // ================================================================== showing

    private boolean ours() { return panel != null && panel.isShowing() && host.current() == panel; }

    public void toggle() {
        if (ours() && !panel.isBar()) {
            host.dismiss(panel);
            return;
        }
        show(null);
    }

    /**
     * Opens the card, or the popup of a section ("general" = All settings, "lamp" = the light bar). A place a remote
     * key opened (MenuRequest.KEY) opens the same way, and BACK on its page closes the menu ({@link #showByKey}).
     */
    public void show(String section) {
        String pin = MenuRequest.pinQuick(section);
        if (pin != null) { pinQuick(pin); return; }
        pin = MenuRequest.pinKeys(section);
        if (pin != null) { org.lumen.remote.keys.KeyBindActivity.assign(app, AddOnRows.keyAction(pin)); return; }
        if (MenuRequest.byKey(section)) { showByKey(MenuRequest.unkey(section)); return; }
        if (section != null && section.startsWith(MenuRequest.PAGE)) { showPage(section.substring(MenuRequest.PAGE.length())); return; }
        if (MenuRequest.PRO_PAGE.equals(section)) { showProPage(); return; }
        if (section != null && section.startsWith(MenuRequest.ROW)) { showRow(section.substring(MenuRequest.ROW.length())); return; }
        if (section != null && section.startsWith(MenuRequest.ROW_PAGE)) { showRowPage(section.substring(MenuRequest.ROW_PAGE.length())); return; }
        if (MenuRequest.GAME_MENU_PLACE.equals(section)) {
            if (profile.gameMenu()) { GameMenu.onRequest(app); return; }
            section = MenuSpec.GAME;                          // a model without a game menu: its game page
        }
        if (FeatureId.SETTINGS_HDMI.id.equals(section)) { showHdmiPage(); return; }
        if (MenuRequest.XGIMI_SYSTEM.equals(section)) { showXgimiSystem(); return; }
        if (FeatureId.SETTINGS_PARENTAL.id.equals(section)) {   // the parental controls' old address
            openAll(MenuSpec.GENERAL, null);
            parental().open();
            return;
        }
        if (section != null && spec.hasSection(section) && refusedPage(section)) return;
        show(section, null);
    }

    /** Opens of a page stack in the menu window (openSection, openAll): {@link #keyOpened} names the key's page after one. */
    private int opens;

    /**
     * A place a remote key opened (MenuRequest.KEY: a key action of the stock custom keys, the picture keys, the keystone
     * key): as {@link #show(String)}, and BACK on the page it opened closes the menu at once; a page the user opens from
     * there goes back to it first (QpdPanel KeyEntry). Stock newsettings SettingTreeCell.pageBack closes the settings
     * window when its stack holds the one page an outside caller opened. TITAN Noir Max user, beta19: BACK went to the
     * card first, a second BACK closed.
     */
    private void showByKey(String place) {
        int before = opens;
        show(place);
        keyOpened(before);
    }

    /** After a key's open: the page now on top of the menu window is the key's, when that open showed a page stack. */
    private void keyOpened(int before) {
        if (opens != before && ours() && !panel.isBar()) panel.keyOpened();
    }

    /**
     * The full page of a section, above its popup (BACK goes to the popup): what a remote key for a section's expert
     * settings opens (the RS30 PRO_SETTING key, stock image mode_setting). A section without its own full page opens
     * as {@link #show(String)}.
     */
    public void showPage(String section) {
        if (section == null || !spec.hasSection(section) || refusedPage(section)) return;
        Page full = pages.get(section);
        Page popup = popupPage(section);
        if (full == null || popup == null || popup == full || full.rows().isEmpty()) { show(section, null); return; }
        show(section, full.rows().get(0));
    }

    /**
     * The picture's professional settings (stock image/mode_setting: the remote's Professional settings action, the
     * RS30 PRO_SETTING key): that page above the picture page on its row, so BACK goes there. Its stock refusal (the AI
     * picture mode) shows on that row instead. A model without the page gets the picture page.
     */
    private void showProPage() {
        for (FeatureId f : PRO_PAGES) {
            View row = rows.get(f);
            String sec = row == null ? null : lastSectionOf(f);
            if (sec == null) continue;
            if (refusedPage(sec)) return;
            Note n = dev.blocked(f, null, state);
            Page pro = n != null ? null : subPages.containsKey(f) ? subPages.get(f)
                    : devicePage(f);
            if (pro != null) pro.setInitialFocus(-1);
            openSection(sec, row, pro);
            if (n != null) note(n, f);
            return;
        }
        showPage(MenuSpec.PICTURE);
    }

    // ================================================================== remote keys given a professional setting

    private ProKeys proKeys;

    /** The remote keys given a row of the professional settings page (ProKeys), made on first use. */
    ProKeys proKeys() {
        if (proKeys == null) proKeys = new ProKeys(new ProKeys.Menu() {
            @Override public Page proPage() { return MenuController.this.proPage(); }

            @Override public void read(Page page) {
                refresh();                                    // the menu's state first (the page's own lock)
                if (!subPages.containsValue(page)) PageAccess.shown(page);   // a device page reads its own rows
            }

            @Override public boolean refused() { return proRefused(); }

            @Override public boolean locked(View row) {
                FeatureId f = featureOf.get(row);
                Note n = f == null ? null : dev.locked(f, state);
                if (n == null) return false;
                Note b = dev.blocked(f, null, state);         // the menu's answer to a press on a closed row
                note(b != null ? b : n, f);
                return true;
            }

            @Override public void openOn(View row) {
                int before = opens;
                Page pro = proPage();
                showProPage();
                if (pro != null && panel != null && panel.isShowing() && panel.currentPage() == pro) {
                    PageAccess.activate((Row) row);           // the row's own open: its page above
                }
                keyOpened(before);                            // a remote key's page: BACK on it closes the menu
            }

            @Override public PanelHost host() { return host; }

            @Override public Context app() { return app; }
        });
        return proKeys;
    }

    /** The model's professional settings page as {@link #showProPage} opens it, null when the model has none. */
    private Page proPage() {
        for (FeatureId f : PRO_PAGES) {
            if (rows.get(f) == null || lastSectionOf(f) == null) continue;
            Page p = subPages.containsKey(f) ? subPages.get(f) : devicePage(f);
            if (p != null) return p;
        }
        return null;
    }

    /** The professional page is closed as a whole now (its section's or its own stock refusal): the note, true. */
    private boolean proRefused() {
        for (FeatureId f : PRO_PAGES) {
            String sec = rows.get(f) == null ? null : lastSectionOf(f);
            if (sec == null) continue;
            if (refusedPage(sec)) return true;
            Note n = dev.blocked(f, null, state);
            if (n != null) note(n, f);
            return n != null;
        }
        return false;
    }

    /** One row of the menu focused where its section shows it (the remote's iris action), else the card. */
    private void showRow(String id) {
        FeatureId f = FeatureId.known(id);
        View row = f == null ? null : rows.get(f);
        String sec = row == null ? null : lastSectionOf(f);
        if (sec == null) { show(null, null); return; }
        if (refusedPage(sec)) return;
        show(sec, row);
    }

    /**
     * The page the row {@code id} opens, above the popup of its section on that row (BACK goes to the row), its stock
     * refusal shown on the row instead: what the screen tip's OK opens (stock VideoCurtainGuideHelper.navigateToSettings,
     * the screen page of the format). A model without the row gets the picture page.
     */
    private void showRowPage(String id) {
        FeatureId f = FeatureId.known(id);
        View row = f == null ? null : rows.get(f);
        String sec = row == null ? null : lastSectionOf(f);
        if (sec == null) { showPage(MenuSpec.PICTURE); return; }
        if (refusedPage(sec)) return;
        Note n = dev.blocked(f, null, state);
        Page above = n != null ? null : subPages.containsKey(f) ? subPages.get(f)
                : devicePage(f);
        if (above != null) above.setInitialFocus(-1);
        openSection(sec, row, above);
        if (n != null) note(n, f);
    }

    /** {@code section}'s popup with the focus on {@code focusRow} (a row of that page), or on its first row. */
    private void show(String section, View focusRow) {
        if (MenuSpec.allSettingsOnly(section)) { openAll(section, focusRow); return; }
        if (MenuSpec.LAMP.equals(section)) { showBar(); return; }
        if (FeatureId.MIRRORING.id.equals(section) && mirror == null) section = null;
        if (section != null && popupPage(section) == null) Log.i(TAG, "place " + section + ": not in this menu, the card opens");
        openSection(section, focusRow);
    }

    private Page popupPage(String key) {
        if (key == null) return null;
        if (QuickCatalog.PICTURE_PAGE.equals(key)) return pages.get(MenuSpec.PICTURE);
        if (FeatureId.INPUT.id.equals(key)) return sources().page;
        if (FeatureId.MIRRORING.id.equals(key)) return mirror == null ? null : mirror.page;
        if (MenuSpec.LAMP.equals(key) || MenuSpec.allSettingsOnly(key)) return null;
        if (MenuSpec.NETWORK.equals(key) && !rows.containsKey(FeatureId.NETWORK_HOTSPOT)) return null;   // Wi-Fi alone: no popup
        Page p = popups.get(key);
        return p != null ? p : pages.get(key);
    }

    private void openSection(String key, View focusRow) { openSection(key, focusRow, null); }

    /** As {@link #openSection(String, View)} with {@code above} (a page that row opens) on top, BACK leads to the row. */
    private void openSection(String key, View focusRow, Page above) {
        opens++;
        List<Page> open = new ArrayList<>();
        Page target = popupPage(key);
        popupUntouched = target != null && focusRow == null;
        if (target != null) {
            card.remember(key);
            Page full = pages.get(key);
            if (focusRow != null && full != null && full != target && !target.rows().contains(focusRow)
                    && full.rows().contains(focusRow)) {
                target.setInitialFocus(-1);
                open.add(target);
                full.setInitialFocus(full.rows().indexOf(focusRow));
                open.add(full);
            } else {
                target.setInitialFocus(focusRow == null ? checkedIndex(target) : target.rows().indexOf(focusRow));
                open.add(target);
            }
            if (target == popups.get(MenuSpec.GAME)) refreshGamePopup();
            if (above != null) open.add(above);
        }
        // the page under above keeps its row: a push stores the focus the page shows, none before it was ever shown
        Page under = above == null || open.size() < 2 ? null : open.get(open.size() - 2);
        int underRow = PageAccess.focusIndex(under);
        if (ours() && !panel.isBar()) {
            while (panel.pop()) { /* back to the card */ }
            for (Page p : open) panel.push(p);
            PageAccess.setFocusIndex(under, underRow);
            panel.resetAutoHide();
            return;
        }
        leaving(panel);
        freshOpen();
        QpdPanel v = new QpdPanel(root, card, qpdHost, false);   // fresh page stack each open; rows are reused
        for (Page p : open) v.push(p);                          // before the window exists: no slide
        PageAccess.setFocusIndex(under, underRow);
        card.settle();
        if (panel != null && panel.isShowing()) host.dismiss(panel);
        panel = v;
        if (!host.show(v)) Log.w(TAG, "menu window could not be added");
    }

    /** Remote brightness: the slider alone in a slim bar, closing a moment after the last key. */
    private void showBar() {
        if (lamp == null) { show(null, null); return; }
        if (ours() && panel.isBar()) {
            panel.resetAutoHide();
            return;
        }
        leaving(panel);
        freshOpen();
        QpdPanel v = new QpdPanel(root, card, qpdHost, true);
        if (panel != null && panel.isShowing()) host.dismiss(panel);
        panel = v;
        if (!host.show(v)) Log.w(TAG, "brightness bar window could not be added");
    }

    /**
     * Gear key, short press: what the user picked in General, Short press of the settings button (GearKeyPrefs; the
     * profile's keys.gear_short until then): the card, or All settings on its Picture page. A second press closes
     * either.
     */
    public void onGearShort() {
        if (GearKeyPrefs.choice(app) == GearKeyChoice.PICTURE) togglePicture();
        else toggle();
    }

    /**
     * All settings on Picture with the focus on its first row (the stock settings window opened on a section, TITAN
     * stock); closes the menu when it is open. A model without a Picture page, or a picture page the device refuses
     * now (its note), gets the card / the note as {@link #show(String)}. The page is the one the settings button
     * opened: ONE BACK closes the menu, as the stock window (KeyEntry); a page opened from it goes back to it first.
     * TITAN Noir Max user, beta19: BACK went to the quick menu instead of back to the picture of the input.
     */
    private void togglePicture() {
        if (ours() && !panel.isBar()) {
            host.dismiss(panel);
            return;
        }
        if (!spec.allSettings.contains(MenuSpec.PICTURE) || pages.get(MenuSpec.PICTURE) == null) {
            show(null);
            return;
        }
        if (refusedPage(MenuSpec.PICTURE)) return;
        loadFull(false);                                      // the user's own order: its first row
        List<View> rows = pages.get(MenuSpec.PICTURE).rows();
        int before = opens;
        openAll(MenuSpec.PICTURE, rows.isEmpty() ? null : rows.get(0));
        keyOpened(before);                                    // the settings button's page: BACK on it closes
    }

    /** Gear key, long press (profile keys.gear_long): the game menu, the corner reset or nothing. */
    public void onGearLong(Runnable fallback) {
        String what = profile.gearLong();
        if ("game_menu".equals(what) && profile.gameMenu()) GameMenu.onGearLong(app, fallback);
        else if ("keystone_reset".equals(what) && has(FeatureId.KEYSTONE_RESTORE)) run(FeatureId.KEYSTONE_RESTORE);
        else if (fallback != null) fallback.run();
    }

    private void openAll(String category, View focusRow) {
        popupUntouched = false;
        opens++;
        loadFull(false);
        List<QpdPanel.Cat> cats = new ArrayList<>();
        for (String c : spec.allSettings) {
            Page p = pages.get(c);
            if (p != null) cats.add(new QpdPanel.Cat(c, s(MenuLabels.category(c)), MenuLabels.icon(tileOf(c)), p));
        }
        if (cats.isEmpty()) return;
        String want = category != null ? category : lastAllCat;
        int idx = 0;
        for (int i = 0; i < cats.size(); i++) if (cats.get(i).key.equals(want)) idx = i;
        lastAllCat = cats.get(idx).key;
        card.remember(MenuSpec.GENERAL);                      // BACK from All settings lands on the gear
        if (ours() && !panel.isBar()) {
            panel.openAll(cats, idx, MenuSpec.GENERAL, focusRow);
            panel.resetAutoHide();
            return;
        }
        leaving(panel);
        freshOpen();
        QpdPanel v = new QpdPanel(root, card, qpdHost, false);
        v.openAll(cats, idx, MenuSpec.GENERAL, focusRow);     // before the window exists: no slide
        card.settle();
        if (panel != null && panel.isShowing()) host.dismiss(panel);
        panel = v;
        if (!host.show(v)) Log.w(TAG, "all settings window could not be added");
    }

    private static String tileOf(String section) {
        return MenuSpec.GENERAL.equals(section) ? "general" : section;
    }

    /** The tile rule now (TileGate): the menu's window, the window on screen holding the card, the pencil editor. */
    private TileGate.Act tileAct() {
        QpdPanel shown = cardWindow();
        return TileGate.of(panel != null && panel.isShowing(), shown != null && shown != panel, editing(),
                panel != null && panel.sideSeen());
    }

    /** The host's window on screen when it is one of this menu's windows and holds the card, else null. */
    private QpdPanel cardWindow() {
        Panel cur = host.current();
        if (!(cur instanceof QpdPanel) || !cur.isShowing()) return null;
        QpdPanel q = (QpdPanel) cur;
        return q.holdsCard() ? q : null;
    }

    private void onTile(String id) {
        TileGate.Act act = tileAct();
        if (act == TileGate.Act.ADOPT) {                      // the press came from the window on screen: it is ours
            QpdPanel shown = cardWindow();
            Log.w(TAG, "tile " + id + ": the menu's window was out of step, the window on screen taken");
            if (panel != null && panel != shown && editPanel == panel) endEditor();
            panel = shown;
            act = tileAct();
        }
        if (act == TileGate.Act.END_EDITOR) {
            Log.w(TAG, "tile " + id + ": the pencil editor's sheet is gone, the editor ends");
            endEditor();
            act = tileAct();
        }
        if (act == TileGate.Act.CLOSED) { Log.i(TAG, "tile " + id + ": the menu closed during the press"); return; }
        if (act != TileGate.Act.RUN) return;                  // the editor takes OK itself
        card.remember(id);
        if (MenuSpec.GENERAL.equals(id)) { openAll(null, null); return; }
        if (MenuSpec.THEME.equals(id)) { cycleTheme(); return; }
        if (QuickCatalog.EDIT.equals(id)) { openEditor(); return; }
        if (openQuick(id)) return;
        FeatureId f = FeatureId.known(id);
        if (f != null) {
            switch (f) {
                case KEYSTONE_AK_NOW: closeThen(() -> run(f)); return;
                case EYE: toggleEye(); return;
                case ZOOM:
                case ZOOM_DIGITAL:
                    if (!dev.open(f, () -> show(null, null))) Log.w(TAG, id + " cannot open now");   // BACK comes back here
                    return;
                case BLUETOOTH:                               // the menu's Bluetooth page, else Android's
                    if (!setupDone(id)) return;
                    if (popupPage(id) == null) {
                        closeThen(() -> openSystemPage(SettingsPage.BLUETOOTH));
                        return;
                    }
                    break;
                case NETWORK:                                 // the popup with the hotspot where it works, else Wi-Fi
                    if (!setupDone(id)) return;
                    if (popupPage(id) == null) {
                        closeThen(() -> openSystemPage(SettingsPage.NETWORK));
                        return;
                    }
                    watchHotspot();
                    break;
                case SIGNAL_PANEL:
                case SENSORS_PANEL:
                    screen(f);
                    return;
                case INPUT:                                   // the input picker (SourcePage), every model
                    if (!setupDone(id)) return;
                    break;
                default:
                    break;
            }
        }
        openPopup(id);
    }

    private android.content.BroadcastReceiver hotspotWatch;

    /** The tile's popup beside it (RIGHT on the last tile of a row, a tile's OK, eye protection's held OK). */
    private void openPopup(String id) {
        if (panel == null || !panel.isShowing()) return;
        String sec = QuickCatalog.PICTURE_PAGE.equals(id) ? MenuSpec.PICTURE : id;
        if (spec.hasSection(sec) && refusedPage(sec)) return;
        Page p = popupPage(id);
        if (p == null) return;
        card.remember(id);
        if (p == popups.get(MenuSpec.GAME)) refreshGamePopup();
        while (panel.depth() > 1 && panel.pop()) { /* one popup at a time */ }
        card.settle();
        p.setInitialFocus(checkedIndex(p));                   // radio lists open on the current choice, others on row 1
        popupUntouched = true;
        panel.push(p);
    }

    /** Eye protection tile: OK switches it, the mode used last comes back on a model with modes. */
    private void toggleEye() {
        String to = QpdLayout.eyeToggle(state == null ? null : state.get(FeatureId.EYE), profile.options(FeatureId.EYE),
                prefs.getString(KEY_EYE_ON, null), profile.stockOption(FeatureId.EYE));
        if (to == null) {                                     // not read yet: never a guessed value
            if (readyOrNote()) refresh();
            return;
        }
        choose(FeatureId.EYE, to);
    }

    private boolean eyeHasPopup() { return QpdLayout.eyeHasPopup(profile.options(FeatureId.EYE)); }

    /** The stock refusal of a whole section page (the game page off HDMI, with Dolby Vision, in 3D). */
    private boolean refusedPage(String section) {
        Note n = dev.blockedPage(section, state);
        if (n == null) return false;
        note(n, null, s(MenuLabels.section(section)));
        return true;
    }

    private static int checkedIndex(Page p) {
        List<View> r = p.rows();
        for (int i = 0; i < r.size(); i++) {
            View v = r.get(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v instanceof CheckRow && ((CheckRow) v).isChecked()) return i;
            if (v instanceof QpdRowFrame.Radio && ((QpdRowFrame.Radio) v).radioSelected()) return i;
        }
        return -1;
    }

    /** The stock "Custom" entry at the end of a picture mode list while a user mode can still be made. */
    private void customEntry(Page p, boolean popFirst) {
        if (!has(FeatureId.PICTURE_CUSTOM_NEW)) return;
        View r = p.add(new NavRow(app, s(MenuLabels.title(FeatureId.PICTURE_CUSTOM_NEW)), () -> safe("custom new", () -> {
            if (popFirst && panel != null) panel.pop();
            action(FeatureId.PICTURE_CUSTOM_NEW);
        })));
        customEntries.put(p, r);
        showCustomEntry(r, state);
    }

    /** The "Custom" entry follows the device's hidden flag live (the X50 family hides it while Dolby Vision plays). */
    private static void showCustomEntry(View r, MenuState st) {
        r.setVisibility(st != null && st.hidden(FeatureId.PICTURE_CUSTOM_NEW) ? View.GONE : View.VISIBLE);
    }

    private CustomPictures.Host customHost() {
        return new CustomPictures.Host() {
            @Override public boolean ready() { return dev.ready(); }
            @Override public void run(FeatureId f, java.util.function.Consumer<ProjectorFeatures.Result> cb) {
                dev.run(f, r -> safe("custom " + f, () -> cb.accept(r)));
            }
            @Override public void confirm(CharSequence title, CharSequence msg, CharSequence ok, Runnable onOk) {
                MenuController.this.confirm(title, msg, ok, onOk);
            }
            @Override public void toast(int res) { host.toast(res); }
            @Override public void openSettings() {
                if (panel == null || !panel.isShowing()) return;
                Page sp = subPages.get(FeatureId.PICTURE_SETTINGS);
                if (sp != null) openPage(FeatureId.PICTURE_SETTINGS, sp);
                else if (pages.get(MenuSpec.PICTURE) != null) push(pages.get(MenuSpec.PICTURE));
            }
            @Override public void back() { if (panel != null && panel.isShowing()) panel.pop(); }
            @Override public void refresh() { MenuController.this.refresh(); }
            @Override public MenuState state() { return state; }
        };
    }

    private InputPictures.Host inputsHost() {
        return new InputPictures.Host() {
            @Override public void confirm(CharSequence title, CharSequence msg, CharSequence ok, Runnable onOk) {
                MenuController.this.confirm(title, msg, ok, onOk);
            }
            @Override public void toast(int res) { host.toast(res); }
            @Override public void note(Note n, FeatureId f) { MenuController.this.note(n, f); }
            @Override public void refresh() { MenuController.this.refresh(); }
            @Override public MenuState state() { return state; }
            @Override public CharSequence modeLabel(String token) { return optionLabel(FeatureId.PICTURE_MODE, token); }
            @Override public CharSequence formatLabel(HdrFormat f) { return f == null ? "" : named(f.label); }
            @Override public CharSequence text(int res, Object... args) { return app.getString(res, args); }
        };
    }

    /** A copy or the switch of the picture values of every input is stored (cheap, no device: ProjectorMenu's events). */
    public static boolean inputsStored(Context c) { return InputPictures.stored(c); }

    /**
     * The vendor's input, signal or picture mode event (ProjectorMenu.onTvEvent, main thread) or the menu opened: the
     * input on screen takes the picture values it still has to take (InputPictures; nothing stored: no read).
     */
    public void checkInputs() {
        if (InputPictures.on(profile) && dev.ready()) inputs.check();
    }

    /**
     * The picture mode list (OK on the stepping row): the modes of this content, the current one marked. The device's
     * refusal first (stock SettingMutexManager refuses the list while the game mode runs): its note, nothing opens.
     */
    private void openModeList() {
        FeatureId f = FeatureId.PICTURE_MODE;
        String cur = state == null ? null : state.get(f);
        if (cur == null) { readyOrNote(); return; }
        Note refused = dev.blocked(f, null, state);
        if (refused != null) { note(refused, f); return; }
        Page p = new Page(s(MenuLabels.title(f)));
        int focus = -1;
        List<String> opts = listed(f, state);
        Set<String> greyed = SignalRule.greyed(profile, f, state);
        modeListHead = formatHead(p);
        for (int i = 0; i < opts.size(); i++) {
            final String o = opts.get(i);
            if (o.equals(cur)) focus = i + 1;                             // under the format header
            p.add(new CheckRow(app, optionLabel(f, o), o.equals(cur), () -> safe("mode list item", () -> {
                if (panel != null) panel.pop();
                choose(f, o);
            }))).setRowEnabled(!greyed.contains(o));
        }
        customEntry(p, true);
        p.setInitialFocus(focus);
        push(p);
    }

    // ================================================================== the pages API (device pages, R6)

    /** Pushes a device page onto the shown menu (no-op when it is closed). */
    public void push(Page p) {
        if (p != null && panel != null && panel.isShowing()) panel.push(p);
    }

    /** A stock question inside the menu (focus starts on Cancel); {@code onOk} runs on yes. */
    public void confirm(CharSequence title, CharSequence msg, CharSequence ok, Runnable onOk) {
        if (panel == null || !panel.isShowing()) return;
        panel.push(DialogPanel.confirmPage(app, panel, title, msg, ok, s(R.string.lumen_m_cancel),
                () -> safe("confirm", onOk)));
    }

    /** {@link #confirm} with string resource ids. */
    public void confirm(int titleRes, CharSequence msg, int okRes, Runnable onOk) { confirm(s(titleRes), msg, s(okRes), onOk); }

    /** Repaints {@code page} when it is the page shown. */
    public void refreshPage(Page page) {
        QpdPanel p = panel;
        if (p != null && p.isShowing() && (page == null || p.currentPage() == page)) repaint.repaint(() -> p.refreshPage());
    }

    /** Repaints {@code page} when it is the page shown, with the focus on row {@code focus} (-1: where it is). */
    void refreshPage(Page page, int focus) {
        QpdPanel p = panel;
        if (p != null && p.isShowing() && p.currentPage() == page) repaint.repaint(() -> p.refreshPage(focus));
    }

    /** Closes the menu and runs {@code r} when its exit animation ended. */
    public void closeThen(Runnable r) {
        closeThen(panel, r);
    }

    /** Closes {@code p} (the menu, or the power menu in the same host) and runs {@code r} when its exit animation ended. */
    void closeThen(Panel p, Runnable r) {
        if (p != null) host.dismiss(p);
        Ui.main().postDelayed(() -> safe("after close", r), AFTER_CLOSE_MS);
    }

    /** True while this menu is the panel on screen. */
    public boolean isShowing() { return ours(); }

    /** Closes the menu if it is shown. */
    public void dismiss() { if (panel != null && panel.isShowing()) host.dismiss(panel); }

    /** The host the menu's windows live in. */
    public PanelHost host() { return host; }

    // the power menu's ways into this menu (PowerMenu): what it offers, a row's own action or screen, a device page
    boolean offers(FeatureId f) { return has(f); }

    void act(FeatureId f) {
        if (f.kind == FeatureKind.ACTION) action(f);
        else screen(f);
    }

    /**
     * A family's own page of {@code f} (MenuController.Pages), null for none. The first time the menu sees it, rows
     * other modules placed on it (place) hear when it shows, as on the pages of the profile.
     */
    Page devicePage(FeatureId f) {
        Page p = devicePages == null ? null : devicePages.page(f, this);
        if (p != null && hooked.add(p)) p.alsoOnShown(() -> extensionsShown(p, f.id));
        return p;
    }

    /** False (and the "finish the setup first" note) while the first-run setup runs. */
    public boolean setupDone(String what) {
        if (dev.setupDone()) return true;
        Log.i(TAG, "setup not complete: " + what + " ignored");
        host.toast(R.string.lumen_m_toast_setup_running);
        return false;
    }

    /**
     * After the autofocus card (R7): reopens the menu where it is now, the section page with its focused row, All
     * settings on its category, or the card; null when the menu is not the panel shown.
     */
    public Runnable restorer() {
        if (!ours()) return null;
        Page top = panel.currentPage();
        if (panel.isAllMode()) {
            final String cat = panel.allCategory();
            final View r = focused(top);
            return () -> openAll(cat, r);
        }
        String section = top == root ? null : sectionOf(top);
        final View row = section == null ? null : focused(top);
        final String sec = section;
        Log.i(TAG, "restorer: " + (sec == null ? "card" : sec + (row == null ? "" : ", focused row")));
        if (FeatureId.INPUT.id.equals(sec) || FeatureId.MIRRORING.id.equals(sec)) return () -> openSection(sec, row);
        return () -> show(sec, row);
    }

    private Runnable onClosed;

    /**
     * Called on the main thread when the last menu window closed (the card, a page or All settings). A low-memory
     * owner (Play 6) drops the controller here and builds a new one on the next open.
     */
    public void setOnClosed(Runnable r) { onClosed = r; }

    /** Locale change (R7): closes the menu if it is shown; the owner builds a new one with the new texts. */
    public void close() {
        if (ours()) host.dismiss(panel);
    }

    /** Re-reads the values only while the menu is on screen (game profile, voice). */
    public void refreshIfShowing() {
        if (ours()) refresh();
    }

    private static View focused(Page p) {
        if (p == null) return null;
        for (View v : p.rows()) if (v.isFocused()) return v;
        return null;
    }

    private String sectionOf(Page p) {
        if (p == null) return null;
        for (Map.Entry<String, Page> e : popups.entrySet()) if (e.getValue() == p) return e.getKey();
        if (mirror != null && p == mirror.page) return FeatureId.MIRRORING.id;
        if (sourcePage != null && p == sourcePage.page) return FeatureId.INPUT.id;
        for (Map.Entry<String, Page> e : pages.entrySet()) if (e.getValue() == p) return e.getKey();
        return null;
    }

    /**
     * BACK of a screen opened by the focused row of {@code section} (a device screen, an Android settings page): that
     * page with the focus on that row. After a new system language (the System language page) this menu's texts are
     * old: the app's own menu request opens the section in a menu its owner builds anew.
     */
    private Runnable screenBack(String section) {
        if (section == null) return null;
        final Runnable row = backToRow(section);
        final java.util.Locale was = locale();
        return () -> {
            if (was.equals(locale())) { row.run(); return; }
            app.sendBroadcast(new android.content.Intent(MenuRequest.SHOW_PANEL).setPackage(app.getPackageName())
                    .putExtra("section", section));
        };
    }

    private java.util.Locale locale() { return app.getResources().getConfiguration().getLocales().get(0); }

    private java.util.function.UnaryOperator<Runnable> screenHold;

    /**
     * An owner that drops this controller once its last window closed (Play 6, low memory) keeps it while a screen the
     * menu opened is up: {@code hold} wraps the way back of that screen (runs on this controller again).
     */
    public void setScreenHold(java.util.function.UnaryOperator<Runnable> hold) { screenHold = hold; }

    private Runnable held(Runnable back) { return back == null || screenHold == null ? back : screenHold.apply(back); }

    /** {@code section}'s page with the focus on the row focused now (All settings when it is shown). */
    private Runnable backToRow(String section) {
        Page p = section == null ? null : pages.get(section);
        final View row = p == null ? null : focused(p);
        final boolean all = panel != null && panel.isShowing() && panel.isAllMode() && section != null;
        return () -> {
            if (all) openAll(section, row);
            else show(section, row);
        };
    }

    /**
     * All settings, Input source, Sources: the input picker the Input tile opens too (SourcePage, one for every model),
     * on the input shown now.
     */
    private void openSources() {
        if (!setupDone(FeatureId.INPUT.id)) return;
        SourcePage sp = sources();
        sp.page.setInitialFocus(sp.focusIndex());
        popupUntouched = true;
        push(sp.page);
    }

    private SourcePage sourcePage;

    /** The input picker, built once per menu: its reads place the focus on the input shown until the first key. */
    private SourcePage sources() {
        if (sourcePage == null) {
            sourcePage = new SourcePage(app, new SourcePage.Host() {
                @Override public void refreshPage(Page page, int focus) { MenuController.this.refreshPage(page, focus); }
                @Override public boolean untouched() { return popupUntouched; }
                @Override public void closeThen(Runnable r) { MenuController.this.closeThen(r); }
            });
        }
        return sourcePage;
    }

    private BtPage btPage;
    private HdmiPage hdmiPage;

    /**
     * The HDMI page (HdmiPage, one for every model) on the shown menu, or the menu opened on All settings, Input source
     * with the page on top (a request from outside: the HDMI app's old settings address, a remote key).
     */
    public void showHdmiPage() {
        if (!setupDone(FeatureId.SETTINGS_HDMI.id)) return;
        if (hdmiPage == null) hdmiPage = new HdmiPage(app, this::refreshPage);
        if (panel == null || !panel.isShowing()) openAll(MenuSpec.SOURCE, null);
        hdmiPage.page.setInitialFocus(-1);
        push(hdmiPage.page);
    }

    private ParentalPage parentalPage;

    /** Parental controls (ParentalPage): Lumen Home's state as a page of the menu, the password first. */
    private ParentalPage parental() {
        if (parentalPage == null) {
            parentalPage = new ParentalPage(app, new ParentalPage.Host() {
                @Override public void push(Page p) { MenuController.this.push(p); }
                @Override public void pop() { if (panel != null && panel.isShowing()) panel.pop(); }
                @Override public void refresh(Page p, int focus) { refreshPage(p, focus); }
                @Override public void confirm(CharSequence t, CharSequence m, CharSequence ok, Runnable yes) {
                    MenuController.this.confirm(t, m, ok, yes);
                }
                @Override public void failed() { host.toast(R.string.lumen_m_toast_failed); }
            });
        }
        return parentalPage;
    }

    private XgimiSystemPage xgimiPage;

    /**
     * Back to the XGIMI system (XgimiSystemPage), asked by Settings > About through the old screen's address: the menu
     * opens on All settings, General, asks the stick's erase warning first (focus on Cancel) and then shows the page.
     */
    public void showXgimiSystem() {
        openAll(MenuSpec.GENERAL, null);
        confirm(s(R.string.lumen_about_back), s(R.string.lumen_about_erases), s(R.string.lumen_continue), () -> {
            if (xgimiPage == null) xgimiPage = new XgimiSystemPage(app, this::refreshPage);
            xgimiPage.page.setInitialFocus(-1);
            push(xgimiPage.page);
        });
    }

    private BtPage bt() {
        if (btPage == null) {
            btPage = new BtPage(app, new BtPage.Host() {
                @Override public void push(Page p) { MenuController.this.push(p); }
                @Override public void refreshPage() { if (panel != null && panel.isShowing()) panel.refreshPage(); }
                @Override public void back() { if (panel != null && panel.isShowing()) panel.pop(); }
                @Override public void back(Page from) { backFrom(from); }
            });
        }
        return btPage;
    }

    /** Pops {@code from} when it is the page shown (an answer that comes later never closes another page). */
    private void backFrom(Page from) {
        if (panel != null && panel.isShowing() && panel.currentPage() == from) panel.pop();
    }

    /**
     * A Bluetooth pairing request while a panel of ours is up (BtPairing, org.lumen.menu.BtPairStep): on the menu's own
     * page while the menu shows its pages, else our panel closes so Android's prompt is in front with the keys.
     */
    private BtPairing.Host pairingHost() {
        return new BtPairing.Host() {
            @Override public boolean menuShown() { return ours() && !panel.isBar(); }
            @Override public boolean otherPanelShown() { return host.current() != null && !menuShown(); }
            @Override public void closePanels() { host.dismissAll(); }
            @Override public void push(Page p) { MenuController.this.push(p); }
            @Override public void back(Page p) { backFrom(p); }
        };
    }

    /** The tile's Android settings screen through the shared lumen-system module (its chain of ways), else a note. */
    private void openSystemPage(SettingsPage page) {
        Ui.wakeFromDream(app);
        if (!SystemPages.open(app, page)) host.toast(R.string.lumen_m_toast_failed);
    }

    // ================================================================== keys

    /** Every key of the menu window, before the rows (QpdPanel.onKeyEvent). */
    private boolean onKey(KeyEvent ev) {
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        if (down) popupUntouched = false;                    // the user's own focus from now on
        View f = focusedView();
        boolean onLamp = isLamp(f);
        int towardsStart = onLamp && ((SliderRow) f).isRtl() ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        if (down) sliderOff.key(onLamp && k == towardsStart);    // any other key drops the light-off question
        int towardsEnd = towardsStart == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        int sliderDir = !onLamp ? 0 : k == towardsEnd ? 1 : k == towardsStart ? -1 : 0;
        if (down) boostAsk.key(sliderDir);    // any other key drops the Boost question too
        if (editing()) return edit.onKey(ev);                 // the pencil editor's keys
        if (fullEdit != null && panel != null && fullEdit.onKey(ev, panel.currentPage())) return true;   // a row taken in the All settings editor
        if (adjust().onKey(ev, f)) return true;               // OK on a picture setting: the strip, its UP / DOWN / OK / BACK
        // BACK while an equalizer band is being adjusted only ends adjusting
        if (f instanceof EqBandsRow && ((EqBandsRow) f).isEditing() && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE)) {
            if (ev.getAction() == KeyEvent.ACTION_UP && !ev.isCanceled()) ((EqBandsRow) f).stopEditing();
            return true;
        }
        boolean step = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (step && (f instanceof SliderRow || f instanceof ChoiceRow)) {
            FeatureId feat = onLamp ? FeatureId.LAMP : featureOf.get(f);
            Note n = feat == null ? null : IrisRule.blocked(profile, feat, state);
            if (n == null && feat != null) n = dev.blocked(feat, null, state);
            if (n != null) {                                  // stock: a locked row does not move, one note per press
                if (first) note(n, feat);
                return true;
            }
        }
        if (step && f instanceof ChoiceRow && down) {          // the option list the user steps through stays until commit
            FeatureId feat = featureOf.get(f);
            if (feat != null) steppedAt.put(feat, SystemClock.uptimeMillis());
        }
        // leaving Boost: at "Boost" a press towards the start arms, a second one within 3 s turns it off
        if (boostOn() && onLamp && k == towardsStart) {
            if (first) boostPress(-1);
            return true;
        }
        return false;
    }

    private View focusedView() {
        if (card != null) for (QpdSliderRow s : card.sliders()) if (s.isFocused()) return s;
        Page top = panel == null ? null : panel.currentPage();
        View v = focused(top);
        if (v != null) return v;
        for (View r : rows.values()) if (r.isFocused()) return r;
        return null;
    }

    /** Boost: two presses beyond the top level to enter, two below Boost to leave. dir +1 enter, -1 leave. */
    private void boostPress(int dir) {
        if (boostAsk.press(dir, SystemClock.uptimeMillis())) {
            String v = dir > 0 ? "on" : "off";
            Note n = dev.blocked(FeatureId.BOOST, v, state);
            if (n != null) { note(n, FeatureId.BOOST); return; }
            set(FeatureId.BOOST, v);
            return;
        }
        host.note(IconText.keys(app, s(dir > 0 ? R.string.lumen_m_panel_boost_press_again
                : R.string.lumen_m_panel_boost_leave_press_again)));
    }

    // ================================================================== user actions

    private void onToggle(FeatureId f, ToggleRow row, boolean wanted) {
        if (FeatureId.PICTURE_INPUTS_SAME == f) {             // the menu's own switch: a question, then a copy
            if (wanted) row.setChecked(false);                // until the question is answered and the copy is done
            if (readyOrNote()) inputs.setSame(wanted);
            return;
        }
        String v = wanted ? "on" : "off";
        Note n = dev.blocked(f, v, state);
        if (n != null) {
            note(n, f);
            row.setChecked(!wanted);
            refresh();
            return;
        }
        ProjectorFeatures.Confirm c = dev.confirm(f, v, state);
        if (c != null) {
            row.setChecked(!wanted);                          // until confirmed; the read-back after OK shows the result
            ask(c, () -> setConfirmed(f, v));
            return;
        }
        set(f, v);
    }

    private void choose(FeatureId f, String token) {
        if (SKIP_SAME.contains(f) && state != null && token.equals(state.get(f))) return;
        if (SignalRule.greyed(profile, f, state).contains(token)) { refresh(); return; }
        if (SETUP_GATED.contains(f) && !setupDone(f.id)) { refresh(); return; }
        Note n = dev.blocked(f, token, state);
        if (n != null) {
            steppedAt.remove(f);                              // a refused step shows the device value at once
            note(n, f);
            refresh();
            return;
        }
        ProjectorFeatures.Confirm c = dev.confirm(f, token, state);
        if (c != null) {
            Runnable yes = CLOSE_FIRST.contains(f) ? () -> closeThen(() -> setConfirmed(f, token)) : () -> setConfirmed(f, token);
            ask(c, yes);
            Ui.main().postDelayed(this::refresh, CONFIRM_RECHECK_MS);   // a canceled question leaves the real value
            return;
        }
        if (CLOSE_FIRST.contains(f)) closeThen(() -> set(f, token));
        else set(f, token);
    }

    private void action(FeatureId f) {
        if (FeatureId.PICTURE_CUSTOM_NEW == f) { custom.create(); return; }
        if (FeatureId.PICTURE_CUSTOM_DELETE == f) { custom.delete(); return; }
        if (FeatureId.PICTURE_INPUTS_COPY == f || FeatureId.PICTURE_INPUTS_UNDO == f || FeatureId.PICTURE_INPUTS_GAME == f) {
            if (readyOrNote()) inputs.action(f);
            return;
        }
        if (MenuSpec.module(f)) {                             // a module's own action (the hotspot restore default)
            if (!ModuleScreens.run(app, profile, f)) host.toast(R.string.lumen_m_toast_failed);
            refresh();
            return;
        }
        Note n = dev.blocked(f, null, state);
        if (n != null) { note(n, f); return; }
        ProjectorFeatures.Confirm c = dev.confirm(f, null, state);
        if (c != null) {
            ask(c, () -> { if (dev.ready()) dev.runConfirmed(f, r -> after(f, r)); else readyOrNote(); });
            return;
        }
        if (CLOSE_FIRST.contains(f)) closeThen(() -> run(f));
        else run(f);
    }

    private void screen(FeatureId f) {
        if (FeatureId.SOURCE_LIST == f) { openSources(); return; }
        if (FeatureId.SETTINGS_HDMI == f) { showHdmiPage(); return; }
        if (FeatureId.SETTINGS_LICENCES == f) { push(LicencesPage.build(app)); return; }
        if (FeatureId.MIRROR_DIAG == f) { push(MirrorDiagPage.build(app)); return; }
        if (FeatureId.SETTINGS_PARENTAL == f) { parental().open(); return; }
        if (FeatureId.BLUETOOTH_ADD == f) { bt().openSearch(); return; }
        if (MenuSpec.MODULE_SCREENS.contains(f) && ModuleScreens.overMenu(f)) {   // the menu steps aside (KeyTools)
            if (!ModuleScreens.open(app, f, null)) host.toast(R.string.lumen_m_toast_failed);
            return;
        }
        if (MenuSpec.MODULE_SCREENS.contains(f)) {   // BACK on another app's screen: this page and row again, as stock
            final Runnable back = held(screenBack(lastSectionOf(f)));
            closeThen(() -> { if (!ModuleScreens.open(app, f, back)) host.toast(R.string.lumen_m_toast_failed); });
            return;
        }
        if (SETUP_GATED.contains(f) && !setupDone(f.id)) return;
        Note n = dev.blocked(f, null, state);
        if (n != null) { note(n, f); return; }
        Page p = devicePage(f);
        if (p != null) {
            p.setInitialFocus(-1);
            push(p);
            return;
        }
        final String section = lastSectionOf(f);
        // a screen row of a page inside a section (the X50 dynamic black page's subtitle masks): the panel waits under
        // the screen (KeyTools) and is back on that page and row by itself, BACK opens nothing, the card only when the
        // panel is gone by then
        final Runnable back = section != null ? screenBack(section) : () -> { if (!ours()) show(null, null); };
        if (CLOSE_FIRST.contains(f)) {
            closeThen(() -> { if (!dev.open(f, back)) Log.w(TAG, "screen " + f + " cannot open now"); });
            return;
        }
        if (!dev.open(f, back)) Log.w(TAG, "screen " + f + " cannot open now");   // it replaces the menu
    }

    private void ask(ProjectorFeatures.Confirm c, Runnable yes) {
        if (panel == null || !panel.isShowing()) return;
        String text = named(c.message);
        Page p = DialogPanel.confirmPage(app, panel, named(c.title), c.args.length == 0 ? text : String.format(locale(), text, c.args),
                named(c.ok), s(R.string.lumen_m_cancel), () -> safe("confirm", yes));
        if (c.okFirst) p.setInitialFocus(1);                                // the message, then its two buttons
        panel.push(p);
    }

    private String lastSectionOf(FeatureId f) {
        for (String sec : spec.sections.keySet()) if (spec.rowsOf(sec).contains(f)) return sec;
        return null;
    }

    // ================================================================== device calls

    private boolean readyOrNote() {
        if (dev.ready()) return true;
        host.toast(R.string.lumen_m_toast_not_ready);
        refresh();
        return false;
    }

    private void set(FeatureId f, String value) {
        if (MenuSpec.MODULE_SETTINGS.contains(f) || MenuSpec.EVERY_MODEL.contains(f)) { setModule(f, value); return; }
        if (!readyOrNote()) return;
        dev.set(f, value, r -> after(f, value, r));
    }

    /** A module setting: the module stores it, the row shows it at once (no device call). */
    private void setModule(FeatureId f, String value) {
        if (!ModuleScreens.set(app, f, value)) host.toast(R.string.lumen_m_toast_failed);
        else if (f == FeatureId.SETTINGS_MENU_SIDE || f == FeatureId.SETTINGS_MENU_DENSITY) { relook(f); return; }
        refresh();
    }

    /** The menu's side or size changed: it opens again at once in the new look, on the same row of General. */
    private void relook(FeatureId f) {
        View row = rows.get(f);
        closeThen(() -> openAll(MenuSpec.GENERAL, row));
    }

    private void setConfirmed(FeatureId f, String value) {
        if (MenuSpec.MODULE_SETTINGS.contains(f)) { setModule(f, value); return; }
        if (!readyOrNote()) return;
        dev.setConfirmed(f, value, r -> after(f, value, r));
    }

    private void run(FeatureId f) {
        if (!readyOrNote()) return;
        dev.run(f, r -> after(f, r));
    }

    private void after(FeatureId f, ProjectorFeatures.Result r) { after(f, null, r); }

    private void after(FeatureId f, String value, ProjectorFeatures.Result r) {
        outputWatch.after(f);                                         // eARC or output: the link comes up later
        if (r == null) { refresh(); return; }
        if (r.kind == ResultKind.DONE) FeatureWatch.changed(f, value);   // an event for Lumen Core's modules
        if (r.kind == ResultKind.DONE && InputPictures.on(profile)) {
            if (FeatureId.PICTURE_MODE == f) inputs.check();          // this input's copies of the new mode
            else inputs.afterWrite(f, r.after);                       // Same settings on all inputs: shared
        }
        if (ChoiceStep.forget(r.kind)) {                              // a step the device did not take: its value at once
            steppedAt.remove(f);
            forgetSlide(f);
        }
        switch (r.kind) {
            case REFUSED:
                if (r.note != null) note(r.note, f);
                else if (r.reason != null) note(Note.of(r.reason), f);
                break;
            case FAILED: host.toast(R.string.lumen_m_toast_failed); break;
            case NOT_READY: host.toast(R.string.lumen_m_toast_not_ready); break;
            case ASK:                                                 // the read-back first, the question on top
                if (r.after != null) apply(r.after); else refresh();  // (an apply after it moved the focus to its OK)
                if (r.confirm != null && value != null) ask(r.confirm, () -> setConfirmed(f, value));
                return;
            default:
                if (r.note != null) note(r.note, f);
                break;
        }
        if (r.after != null) apply(r.after); else refresh();
    }

    /** Shows a device note (R8: formatted, titled); {@code f} names the row for a row title. */
    private void note(ProjectorFeatures.Note n, FeatureId f) { note(n, f, null); }

    private void note(ProjectorFeatures.Note n, FeatureId f, CharSequence fallbackTitle) {
        if (n == null || n.res == null && n.text == null) return;   // a silent refusal: the rows only re-read
        if (n.toast) {
            int id = app.getResources().getIdentifier(n.res, "string", app.getPackageName());
            if (id != 0) host.toast(id);
            return;
        }
        CharSequence text = n.text;
        if (text == null) {
            Object[] args = new Object[n.args.length];
            for (int i = 0; i < args.length; i++) {
                Object a = n.args[i];
                args[i] = a instanceof String && ((String) a).startsWith("@") ? named(((String) a).substring(1)) : a;
            }
            int id = n.res == null ? 0 : app.getResources().getIdentifier(n.res, "string", app.getPackageName());
            if (id == 0) { Log.w(TAG, "note without a text: " + n); return; }
            text = args.length == 0 ? app.getString(id) : app.getString(id, args);
        }
        CharSequence title = null;
        if (ProjectorFeatures.Note.ROW_TITLE.equals(n.title)) title = rowTitle(f, fallbackTitle);
        else if (n.title != null && n.title.startsWith("@")) title = named(n.title.substring(1));
        else if (n.title != null && n.title.startsWith("=")) title = n.title.substring(1);
        if (title == null || title.length() == 0) host.note(text);
        else host.note(title, text);
    }

    private CharSequence rowTitle(FeatureId f, CharSequence fallback) {
        View v = f == null ? null : rows.get(f);
        if (v instanceof Row) return ((Row) v).getTitle();
        if (f != null && f.parent == FeatureId.PICTURE_PQ) {
            return s(MenuLabels.pq(f.item));
        }
        if (f != null) return s(MenuLabels.title(f));
        return fallback;
    }

    /** Re-reads every value and updates the rows (main thread); an older read arriving late is dropped. */
    public void refresh() {
        if (repaint.quiet()) return;        // the shown hook of a repaint (apply(), refreshPage): the values are fresh
        if (!dev.ready()) { apply(null); return; }
        final int gen = ++refreshGen;
        dev.read(st -> {
            if (gen == refreshGen) apply(st);
        });
    }

    /**
     * While the Network popup can be on screen, Android's hotspot state and a saved name or password read the rows
     * again (the switch follows a start that ends late or fails, the new name shows after the text screen). The
     * watch ends at the first change after the menu closed.
     */
    private void watchHotspot() {
        if (hotspotWatch != null) return;
        hotspotWatch = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                if (panel != null && panel.isShowing()) { refresh(); return; }
                try {
                    app.unregisterReceiver(this);
                } catch (RuntimeException e) {
                    Log.w(TAG, "hotspot watch: " + e);
                }
                hotspotWatch = null;
            }
        };
        app.registerReceiver(hotspotWatch, org.lumen.system.Hotspot.changes(), android.content.Context.RECEIVER_NOT_EXPORTED);
    }

    /** One row of {@code f} shown with the state read (the row, or its twin on another page). */
    private void applyRow(FeatureId f, View v, MenuState st) {
        boolean ok = st != null;
        if (ok) v.setVisibility(st.hidden(f) ? View.GONE : View.VISIBLE);
        boolean usable = ok && !st.disabled(f);
        String val = ok ? st.get(f) : null;
        if (v instanceof ToggleRow) {
            Boolean on = !ok ? null : switchChoice(f) ? (val == null ? null : "on".equals(val))
                    : switchWithModes(f) ? (val == null ? null : !QpdLayout.OFF.equals(val)) : st.on(f);
            ((ToggleRow) v).setChecked(on);
            ((ToggleRow) v).setRowEnabled(usable && on != null);
        } else if (v instanceof ChoiceRow) {
            applyChoice(f, (ChoiceRow) v, st, usable);
        } else if (v instanceof SliderRow) {
            Integer n = ok ? st.number(f) : null;
            if (!sliderBusy((SliderRow) v)) ((SliderRow) v).setValue(n);
            ((SliderRow) v).setRowEnabled(usable && n != null);
        } else if (v instanceof NavRow) {
            boolean opens = f.kind == FeatureKind.SCREEN || f.kind == FeatureKind.PAGE;
            if (f.kind == FeatureKind.INFO || opens) ((NavRow) v).setValue(val);
            if (opens) ((NavRow) v).setRowEnabled(st == null || !st.disabled(f));
        }
        // a row stock keeps closed now (the picture settings page in AI): dimmed like a stock disabled cell, its
        // value kept, still focusable so a press says why. A disabled row keeps its own dimming
        if (v instanceof Row && ((Row) v).isRowEnabled()) v.setAlpha(LockedRow.alpha(LockedRow.locked(dev, profile, f, st)));
    }

    /**
     * Shows a device state on every row: a full read or a write's read-back (Result.after), which carries only the
     * adapter's own rows. The menu's own values (module settings such as the power-on sound, General's Android facts,
     * the hotspot) and the user picture modes join it here, on every path, so a read-back after a sibling row changed
     * never leaves them on the loading dots until the page is opened again.
     */
    private void apply(MenuState st) {
        st = ModuleScreens.merge(app, profile, st, rows.containsKey(FeatureId.NETWORK_HOTSPOT));
        if (has(FeatureId.PICTURE_CUSTOM_NEW)) st = CustomPictures.merge(app, profile, st);
        if (InputPictures.on(profile)) st = inputs.merge(st);
        state = st;
        boolean ok = st != null;
        for (Map.Entry<FeatureId, View> e : rows.entrySet()) applyRow(e.getKey(), e.getValue(), st);
        for (Map.Entry<FeatureId, List<View>> e : twins.entrySet()) for (View v : e.getValue()) applyRow(e.getKey(), v, st);
        for (Map.Entry<NavRow, FeatureId> e : entries.entrySet()) {
            String val = ok ? st.get(e.getValue()) : null;
            e.getKey().setValue(val == null ? null : optionLabel(e.getValue(), val));
            if (ok) e.getKey().setVisibility(st.hidden(e.getValue()) ? View.GONE : View.VISIBLE);
        }
        for (Map.Entry<FeatureId, List<CheckRow>> e : inline.entrySet()) {
            String val = ok ? st.get(e.getKey()) : null;
            List<String> opts = profile.options(e.getKey());
            Set<String> greyed = SignalRule.greyed(profile, e.getKey(), st);
            for (int i = 0; i < e.getValue().size(); i++) {
                CheckRow r = e.getValue().get(i);
                r.setChecked(val != null && opts.get(i).equals(val));
                r.setRowEnabled(val != null && !greyed.contains(opts.get(i)));
                if (ok) r.setVisibility(st.hidden(e.getKey()) ? View.GONE : View.VISIBLE);
            }
        }
        Page relayout = null;
        for (Map.Entry<FeatureId, List<CheckRow>> e : modes.entrySet()) {
            String val = ok ? st.get(e.getKey()) : null;
            boolean on = val != null && !QpdLayout.OFF.equals(val) && !st.hidden(e.getKey());
            List<String> opts = modeOptions(e.getKey());
            for (int i = 0; i < e.getValue().size(); i++) {
                CheckRow r = e.getValue().get(i);
                r.setChecked(opts.get(i).equals(val));
                r.setRowEnabled(val != null);
                int vis = on ? View.VISIBLE : View.GONE;
                if (r.getVisibility() != vis) { r.setVisibility(vis); relayout = modePages.get(e.getKey()); }
            }
        }
        // only the page of the modes, and only while it is the page on screen (never a question pushed over it)
        if (relayout != null && panel != null && panel.isShowing() && panel.currentPage() == relayout) panel.refreshPage();
        CharSequence fmt = formatText(st);
        for (HeaderRow h : signalHeads) h.setState(fmt);
        if (modeListHead != null) modeListHead.setState(fmt);
        for (Map.Entry<String, TextRow> e : notes.entrySet()) {
            String t = ok ? st.note(e.getKey()) : null;
            e.getValue().setText(t);
            e.getValue().setVisibility(t == null ? View.GONE : View.VISIBLE);
        }
        for (Map.Entry<HeaderRow, List<FeatureId>> e : headers.entrySet()) {
            List<FeatureId> above = lineAbove.get(e.getKey());
            boolean shown = above == null ? spec.headerShown(e.getValue(), st) : spec.lineShown(above, e.getValue(), st);
            if (ok) e.getKey().setVisibility(shown ? View.VISIBLE : View.GONE);
        }
        View out = rows.get(FeatureId.SOUND_OUTPUT);
        if (outputs != null && out instanceof NavRow) {
            ((NavRow) out).setValue(ok ? outputs.summary(st) : null);
            outputs.apply(st);
        }
        applyRadios(st);
        applyLamp(st);
        applyChoiceSliders(st);
        applyNumberSliders(st);
        applyTiles(st);
        applyQuickValues(st);
        for (QpdTip t : setupTips) showSetup(t, st);
        if (panel != null && panel.isShowing()) {
            QpdPanel p = panel;
            // a radio list opened before its value was read lands on the checked row when it arrives
            repaint.repaint(() -> p.refreshPage(QpdLayout.popupFocus(popupUntouched && !p.isAllMode(), checkedIndex(p.currentPage()), -1)));
        }
        if (adjust != null) adjust.sync();                    // the strip shows the values read back
        for (Page p : subPages.values()) p.valuesShown();    // a remote key waiting for a page's values (ProKeys)
    }

    private AdjustMode adjust() {
        if (adjust == null) adjust = new AdjustMode(app, new AdjustMode.Menu() {
            @Override public void showStrip(AdjustStrip strip) {
                if (strip != null) stripPanel = panel;              // the strip lives in this window and ends with it
                QpdPanel in = strip == null && stripPanel != null ? stripPanel : panel;
                if (strip == null) stripPanel = null;
                if (in != null) in.showStrip(strip);
            }
            @Override public List<View> pageRows() {
                Page p = panel == null ? null : panel.currentPage();
                return p == null ? Collections.emptyList() : p.rows();
            }
        }, v -> AdjustMode.adjustableKind(v) && pictureSetting(featureOf.get(v)));
        return adjust;
    }

    /** A setting of the picture pages (stock type 54 rows open the adjustment strip), never the light slider. */
    static boolean pictureSetting(FeatureId f) {
        return f != null && f != FeatureId.LAMP && f.id.startsWith(MenuSpec.PICTURE + ".");
    }

    /** The options a choice lists now: the device's runtime subset, else the profile's. */
    private List<String> listed(FeatureId f, MenuState st) {
        return st == null || st.options(f) == null ? profile.options(f) : st.options(f);
    }

    /** The sound rows follow the audio devices while the menu is open (OutputWatch, OutputRefresh). */
    private void watchOutputs() {
        if (OutputRefresh.watch(rows.containsKey(FeatureId.SOUND_OUTPUT), rows.containsKey(FeatureId.SOUND_EARC))) {
            outputWatch.start();
        }
    }

    /** Options with a stock support list follow the content kind while the menu is open (SignalWatch). */
    private void watchSignal() {
        if (!signalHeads.isEmpty()) { signal.start(); return; }          // the picture page names the format live
        for (FeatureId f : profile.features()) {
            if (profile.hasSupport(f)) { signal.start(); return; }
        }
    }

    /** Tells a Live adapter the section on screen (null: the card or no menu); a change starts a new callback. */
    private void live(String section) {
        if (!(dev instanceof ProjectorFeatures.Live)) return;
        if (section == null ? liveSection == null : section.equals(liveSection)) return;
        liveSection = section;
        final int gen = ++liveGen;
        try {
            ((ProjectorFeatures.Live) dev).onScreen(section, section == null ? null : part -> {
                if (gen == liveGen) applyLive(part);
            });
        } catch (Throwable t) {
            Log.w(TAG, "live " + section + ": " + t);
        }
    }

    /** A live update: only the INFO rows it names change, nothing is re-rendered or read again. */
    private void applyLive(MenuState part) {
        if (part == null) return;
        state = state == null ? part : state.with(part);
        for (Map.Entry<String, String> e : part.asMap().entrySet()) {
            FeatureId f = FeatureId.of(e.getKey());
            View v = f == null ? null : rows.get(f);
            if (v instanceof NavRow && f.kind == FeatureKind.INFO) ((NavRow) v).setValue(e.getValue());
        }
    }

    private void applyChoice(FeatureId f, ChoiceRow r, MenuState st, boolean usable) {
        List<String> want = new ArrayList<>(listed(f, st));
        want.removeAll(SignalRule.greyed(profile, f, st));
        Long at = steppedAt.get(f);
        boolean stepping = at != null && SystemClock.uptimeMillis() - at < ChoiceStep.commitMs(f, CHOICE_COMMIT_MS) + ANSWER_MS;
        if (!stepping && (!want.equals(shownOptions.get(f)) || st != null && hasRuntimeLabels(f, want, st))) {
            shownOptions.put(f, want);
            r.setOptions(labels(f, want));
        }
        List<String> shown = shownOptions.get(f);
        String val = st == null ? null : st.get(f);
        int i = val == null ? -1 : shown.indexOf(val);
        if (!stepping) r.setSelected(i);
        String ph = st == null ? null : st.placeholder(f);
        r.setPlaceholder(UnlistedValue.showsLabel(ph, val, i >= 0, val != null && labelled(f, val)) ? optionLabel(f, val) : ph);
        r.setRowEnabled(usable && val != null);
    }

    /** The menu names {@code token} itself (a runtime label or a MenuLabels option), not as the raw token. */
    private boolean labelled(FeatureId f, String token) {
        if (state != null && state.label(f, token) != null) return true;
        String as = state == null ? null : state.shownAs(f, token);
        return (as != null && MenuLabels.option(f, as) != 0) || MenuLabels.option(f, token) != 0;
    }

    private static boolean hasRuntimeLabels(FeatureId f, List<String> opts, MenuState st) {
        for (String o : opts) if (st.label(f, o) != null) return true;
        return false;
    }

    private void applyRadios(MenuState st) {
        boolean ok = st != null;
        for (View r : customEntries.values()) showCustomEntry(r, st);
        String pm = ok ? st.get(FeatureId.PICTURE_MODE) : null;
        List<CheckRow> pr = radios.get(FeatureId.PICTURE_MODE);
        if (pr != null) {
            List<String> opts = listed(FeatureId.PICTURE_MODE, st);
            if (opts.size() != pr.size() || !opts.equals(currentRadioTokens(FeatureId.PICTURE_MODE))) {
                rebuildRadios(MenuSpec.PICTURE, FeatureId.PICTURE_MODE, R.string.lumen_qpd_picture_more, opts);
                radioTokens.put(FeatureId.PICTURE_MODE, opts);
                pr = radios.get(FeatureId.PICTURE_MODE);
                if (panel != null && panel.isShowing() && panel.currentPage() == popups.get(MenuSpec.PICTURE)) panel.refreshPage();
            }
            Set<String> greyed = SignalRule.greyed(profile, FeatureId.PICTURE_MODE, st);
            for (int i = 0; i < pr.size(); i++) {
                pr.get(i).setChecked(pm != null && opts.get(i).equals(pm));
                pr.get(i).setRowEnabled(!greyed.contains(opts.get(i)));
            }
        }
        List<CheckRow> sr = radios.get(FeatureId.SOUND_MODE);
        if (sr != null) {
            String sm = ok ? st.get(FeatureId.SOUND_MODE) : null;
            List<String> opts = profile.options(FeatureId.SOUND_MODE);
            for (int i = 0; i < sr.size() && i < opts.size(); i++) {
                sr.get(i).setTitle(optionLabel(FeatureId.SOUND_MODE, opts.get(i)));   // "AI · <sub-mode>" follows the app
                sr.get(i).setChecked(opts.get(i).equals(sm));
            }
        }
        List<CheckRow> td = radios.get(FeatureId.PICTURE_3D);
        if (td != null) {
            String now = ok ? st.get(FeatureId.PICTURE_3D) : null;
            List<String> opts = profile.options(FeatureId.PICTURE_3D);
            for (int i = 0; i < td.size() && i < opts.size(); i++) td.get(i).setChecked(opts.get(i).equals(now));
        }
        if (!gameRadios.isEmpty()) {
            String gm = ok ? st.get(FeatureId.GAME_MODE) : null;
            View mode = rows.get(FeatureId.GAME_MODE);
            List<String> opts = profile.options(FeatureId.GAME_MODE);
            for (int i = 0; i < gameRadios.size(); i++) {
                gameRadios.get(i).setChecked(opts.get(i).equals(gm));
                if (mode != null) gameRadios.get(i).setVisibility(mode.getVisibility());
            }
        }
    }

    /**
     * A light level row: the level read (1..max, greyed while unknown; 1..the device's top where it names one: f/5.5
     * and f/7 under the user's option Allow lowering brightness), Boost, or no level while the iris holds the light:
     * blank, as stock BrightFactory writes an empty value (not the dots of a level not read yet), drawn closed then
     * (LockedRow) and still focusable, so a press gives the stock note.
     */
    private void applyLampRow(SliderRow r, MenuState st) {
        boolean ok = st != null, held = IrisRule.holdsLight(profile, st), boost = boostOn() && !held;
        if (!sliderBusy(r)) {
            if (boost) r.setRange(lampMin(), spec.boostLevel()).setValue(spec.boostLevel());
            else if (held) r.setRange(lampMin(), lampMax()).setBlank();
            else r.setRange(lampMin(), IrisRule.lampTop(st, lampMin(), lampMax())).setValue(IrisRule.shownLevel(profile, st));
        }
        r.setRowEnabled(ok && (st.number(FeatureId.LAMP) != null || boostOn()));
        if (r.isRowEnabled()) r.setAlpha(LockedRow.alpha(LockedRow.locked(dev, profile, FeatureId.LAMP, st)));
    }

    private final Map<FeatureId, List<String>> radioTokens = new HashMap<>();

    private List<String> currentRadioTokens(FeatureId f) {
        List<String> l = radioTokens.get(f);
        return l != null ? l : profile.options(f);
    }

    private void applyLamp(MenuState st) {
        for (SliderRow r : pageLamps) applyLampRow(r, st);
        if (lamp == null) return;
        boolean ok = st != null;
        applyLampRow(lamp, st);
        Boolean b = ok && has(FeatureId.BOOST) ? st.on(FeatureId.BOOST) : null;
        if (QpdLayout.boostNoticeDue(lastBoost, b)) host.note(s(R.string.lumen_m_panel_boost), s(R.string.lumen_qpd_boost_note));
        if (b != null) lastBoost = b;
        lamp.invalidate();
    }

    /**
     * The card's choice sliders (the iris): the step of the value read (none while unread or outside the options),
     * dimmed like the page row while stock keeps the row closed (the iris in the office and performance modes).
     */
    private void applyChoiceSliders(MenuState st) {
        for (Map.Entry<FeatureId, QpdSliderRow> e : choiceSliders.entrySet()) {
            FeatureId f = e.getKey();
            QpdSliderRow r = e.getValue();
            Integer step = st == null ? null : MenuSpec.sliderStep(profile.options(f), st.get(f));
            if (!sliderBusy(r)) r.setValue(step);
            r.setRowEnabled(step != null && !st.disabled(f));
            if (r.isRowEnabled()) r.setAlpha(LockedRow.alpha(LockedRow.locked(dev, profile, f, st)));
            r.invalidate();
        }
    }

    private void applyTiles(MenuState st) {
        boolean ok = st != null;
        QpdTile pic = card.tile(MenuSpec.PICTURE);
        if (pic != null) {
            String m = ok ? st.get(FeatureId.PICTURE_MODE) : null;
            String over = ok ? st.tile(MenuSpec.PICTURE) : null;
            CharSequence name = over != null ? over : m == null ? null : tileLabel(FeatureId.PICTURE_MODE, m);
            HdrFormat f = ok ? st.format() : null;
            if (name != null && f != null && f.namedOnTile()) {         // "ISF Night (HDR10)", as the full menu names it
                name = app.getString(R.string.lumen_m_mode_with_format, name, named(f.label));
            }
            pic.setValue(name);
        }
        for (String id : new String[]{FeatureId.INPUT.id, MenuSpec.GAME, MenuSpec.SOUND, MenuSpec.PROJECTION}) {
            QpdTile t = card.tile(id);
            if (t != null && (ok && st.tile(id) != null || FeatureId.INPUT.id.equals(id) || MenuSpec.GAME.equals(id))) {
                t.setValue(ok ? st.tile(id) : null);
            }
        }
        QpdTile td = card.tile(FeatureId.PICTURE_3D.id);
        if (td != null) {
            ThreeDMode m = ok ? ThreeDMode.of(st.get(FeatureId.PICTURE_3D)) : null;
            td.setState(m == null || !m.on() ? null : optionLabel(FeatureId.PICTURE_3D, m.token));
            td.setActive(m != null && m.on());
            if (m != null && shown3d != null && m != shown3d) td.playIcon();
            if (m != null) shown3d = m;
        }
        QpdTile eye = card.tile(MenuSpec.EYE);
        String eyeNow = ok ? st.get(FeatureId.EYE) : null;
        boolean eyeOff = QpdLayout.OFF.equals(eyeNow);                   // crossed out only when it reads off
        if (eyeNow != null && !eyeOff && !eyeNow.equals(prefs.getString(KEY_EYE_ON, null))) {
            prefs.edit().putString(KEY_EYE_ON, eyeNow).apply();
        }
        if (eye != null && (eyeOff != eyeOffShown || eye != eyeTile)) {
            eyeOffShown = eyeOff;
            eyeTile = eye;
            eye.setIcon(eyeOff ? R.drawable.lumen_qpd_ic_eyeoff : R.drawable.lumen_qpd_ic_eye);
        }
        showTheme();
    }

    /** Tile value line: the short form where the full name does not fit a square tile in some languages. */
    private CharSequence tileLabel(FeatureId f, String token) {
        int r = MenuLabels.tileValue(f, token);
        return r != 0 ? s(r) : optionLabel(f, token);
    }

    private static void safe(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.e(TAG, what + " failed", t);
        }
    }

    private final QpdPanel.Host qpdHost = new QpdPanel.Host() {
        @Override public boolean onKey(KeyEvent ev) { return MenuController.this.onKey(ev); }
        @Override public void onClosed(QpdPanel p) {
            if (edit != null && (panel == p || editPanel == p)) endEditor();   // closed while editing: as Готово
            if (adjust != null && (panel == p || stripPanel == p)) adjust.stop();   // closed while adjusting: the strip goes too
            if (p.allCategory() != null) lastAllCat = p.allCategory();
            boostAsk.cancel();
            sliderOff.cancel();
            card.settle();
            String last = card.lastKey();
            if (last != null && !last.equals(prefs.getString(KEY_LAST_TILE, null))) prefs.edit().putString(KEY_LAST_TILE, last).apply();
            if (panel == p) {
                panel = null;
                live(null);
                outputWatch.stop();
            }
            if (panel == null && onClosed != null) safe("on closed", onClosed);   // no menu window left
        }
        @Override public void onTheme(Palette p) { safe("theme", () -> { restyle(p); showTheme(); }); }
        @Override public View tipFor(Page p) { return pageTips.get(p); }
        @Override public View tipForRow(View row) { return tips.get(row); }
        @Override public String anchorFor(Page sectionPage) {
            String q = quickKeyOf(sectionPage);
            if (q == null && QuickCatalog.PICTURE_PAGE.equals(card.lastKey()) && sectionPage == pages.get(MenuSpec.PICTURE)) {
                return QuickCatalog.PICTURE_PAGE;             // opened by its own tile, not from the Picture tile's list
            }
            return q != null ? q : sectionOf(sectionPage);
        }
        @Override public int iconFor(Page p) {
            String k = anchorFor(p);
            return k == null ? 0 : quickIcon(k);
        }
        @Override public CharSequence valueFor(Page p) {
            String k = anchorFor(p);
            QpdTile t = k == null ? null : card.tile(k);
            return t == null || t.kind == QpdTile.SMALL || t.kind == QpdTile.ROUND ? null : t.value();
        }
        @Override public boolean onSideBack() { return editing() && edit.onBack(); }
        @Override public boolean hasPopup(String key) {
            if (FeatureId.EYE.id.equals(key) && !eyeHasPopup()) return false;   // a switch only: OK is all it does
            if (quickItem(key)) return FeatureId.of(key).kind != FeatureKind.ACTION && quickPage(key) != null;
            return !MenuSpec.allSettingsOnly(key) && popupPage(key) != null;
        }
        @Override public void openPopup(String key) {
            if (FeatureId.EYE.id.equals(key)) MenuController.this.openPopup(key);
            else onTile(key);
        }
    };

    /** The profile this menu shows (tests, device glue). */
    public MenuProfile profile() { return profile; }

    private MenuRemote remote;

    /** The menu's engine for the network API (apps/core/lumen-netapi): the same rows, values and rules, no windows. */
    public synchronized org.lumen.netapi.Projector remote() {
        if (remote == null) remote = new MenuRemote(app, dev, profile, this::refreshIfShowing);
        return remote;
    }

    /** The last state read (null before the first read). */
    public MenuState state() { return state; }
}
