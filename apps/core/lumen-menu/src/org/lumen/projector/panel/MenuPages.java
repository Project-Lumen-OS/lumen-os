// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.View;

import org.lumen.icons.IconText;
import org.lumen.menu.Beside;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectionSetup;
import org.lumen.menu.RowForm;
import org.lumen.menu.Trait;
import org.lumen.menu.quick.FullLayout;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickStore;
import org.lumen.menu.utils.Texts;
import org.lumen.projector.R;
import org.lumen.projector.panel.MenuController.Extension;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.TextRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The pages of the menu, built once from the profile ({@link MenuSpec}): the section pages of All settings, the pages behind
 * their rows, the popups of the card's tiles; the rows that Store modules put on them beside the model's own; and the order the
 * user gave to All settings. The rows and their values are the {@link RowBinder}'s.
 */
final class MenuPages {
    private static final String TAG = MenuController.TAG;
    /** Lumen Home's Customize Home (its backup page holds the file of the quick menu, All settings and Home). */
    private static final String HOME_CUSTOMIZE = "org.lumen.home.action.CUSTOMIZE";

    private final MenuController menu;
    private final Context app;
    private final MenuProfile profile;
    private final MenuSpec spec;
    private final RowBinder rows;
    /** section -> its full page */
    private final Map<String, Page> pages = new LinkedHashMap<>();
    /** PAGE row -> its page */
    private final Map<FeatureId, Page> subPages = new HashMap<>();
    /** tile -> what opens beside it: a list of radio rows, or the section without the rows that have a tile of their own */
    private final Map<String, Page> popups = new HashMap<>();
    private final Set<String> tilePopups = new HashSet<>();
    /** The row of one item that the user put on the card, alone on a page. */
    private final Map<FeatureId, Page> quickPages = new HashMap<>();
    /** The group a header stands over, and for a line the page's rows above it. */
    private final Map<View, List<FeatureId>> groups = new IdentityHashMap<>(), linesAbove = new IdentityHashMap<>();
    private final Map<View, View> tips = new HashMap<>();                // row -> hint picture
    private final Map<Page, View> pageTips = new HashMap<>();
    /** The options of the picture popup now, null without one: the device lists others with another signal. */
    private List<String> pictureModes;
    private List<CheckRow> gameModes = Collections.emptyList();

    MenuPages(MenuController menu) {
        this.menu = menu;
        this.app = menu.app;
        this.profile = menu.profile;
        this.spec = menu.spec;
        this.rows = menu.rows;
        this.fullStore = new SecureQuickStore(app, FullLayout.KEY);
    }

    void build() {
        for (String sec : spec.sections.keySet()) pages.put(sec, section(sec));
        buildPopups();
    }

    /** After the card, whose tiles they leave out: the popups of the sections, the user's order, the modules' rows. */
    void finish(Map<String, List<Placed>> guests) {
        for (Map.Entry<String, List<Placed>> e : guests.entrySet()) for (Placed x : e.getValue()) place(e.getKey(), x);
        for (String sec : spec.popups.keySet()) tilePopup(sec);
        fullEditRow = fullEditRow();
        loadFull(true);
    }

    // ================================================================== which page is what

    /** The full page of a section, null when this menu has none. */
    Page page(String section) { return pages.get(section); }

    /** The page that the PAGE row {@code f} opens, null when it is none of the menu's own. */
    Page sub(FeatureId f) { return subPages.get(f); }

    /** What {@code key}'s tile opens beside the card, null: nothing. */
    Page popup(String key) {
        if (key == null) return null;
        if (QuickCatalog.PICTURE_PAGE.equals(key)) return pages.get(MenuSpec.PICTURE);
        if (FeatureId.INPUT.id.equals(key)) return menu.own.sources().page;
        if (FeatureId.MIRRORING.id.equals(key)) return menu.own.mirroring();
        if (MenuSpec.LAMP.equals(key) || MenuSpec.allSettingsOnly(key)) return null;
        if (MenuSpec.NETWORK.equals(key) && rows.row(FeatureId.NETWORK_HOTSPOT) == null) return null;   // Wi-Fi alone: no popup
        Page p = popups.get(key);
        return p != null ? p : pages.get(key);
    }

    boolean isGamePopup(Page p) { return p != null && p == popups.get(MenuSpec.GAME); }

    /** The section or tile whose page {@code p} is, else null. */
    String sectionOf(Page p) {
        if (p == null) return null;
        for (Map.Entry<String, Page> e : popups.entrySet()) if (e.getValue() == p) return e.getKey();
        String own = menu.own.keyOf(p);
        return own != null ? own : fullPageOf(p);
    }

    /** The section whose full page {@code p} is, else null (a page of the profile or a family's own page). */
    private String fullPageOf(Page p) {
        for (Map.Entry<String, Page> e : pages.entrySet()) if (e.getValue() == p) return e.getKey();
        return null;
    }

    /** The section whose page has the row {@code f}, null for none. */
    String home(FeatureId f) {
        for (String sec : spec.sections.keySet()) if (spec.rowsOf(sec).contains(f)) return sec;
        return null;
    }

    /** What the row {@code f} opens inside the menu: the profile's page or the family's; null: a screen, or nothing. */
    Page behind(FeatureId f) { return subPages.containsKey(f) ? subPages.get(f) : devicePage(f); }

    /** The row that opens the model's professional picture settings, null when it has none. */
    FeatureId proRow() {
        for (FeatureId f : FeatureId.with(Trait.PRO_PAGE)) if (rows.row(f) != null && home(f) != null) return f;
        return null;
    }

    Page proPage() {
        FeatureId f = proRow();
        return f == null ? null : behind(f);
    }

    /** The page that shows {@code row}, for a strip that walks its neighbours; null: none has it. */
    Page with(View row) {
        for (Page p : pages.values()) if (p.rows().contains(row)) return p;
        for (Page p : subPages.values()) if (p.rows().contains(row)) return p;
        return null;
    }

    View tip(Page p) { return pageTips.get(p); }

    View tip(View row) { return tips.get(row); }

    // ================================================================== building

    private Page section(String sec) {
        Page p = new Page(menu.s(MenuLabels.page(sec)));
        FullPageRows rec = new FullPageRows();
        rec.head(rows.note(p, null, sec));                       // the section's note line (state.note(sec))
        fullRows.put(sec, rec);
        List<FeatureId> above = new ArrayList<>();
        HeaderRow picture = null;
        for (MenuSpec.Group g : spec.sections.get(sec)) {
            List<FeatureId> present = present(g);
            if (present.isEmpty()) continue;
            HeaderRow hr = header(p, g, present, above);
            if (MenuSpec.PICTURE_HEADER.equals(g.header)) picture = hr;
            // rows of modules without a place of their own go behind the screensaver or, without its group, Display and menu,
            // so that Send a problem report stays at the bottom (option B 2026-11-26)
            FullPageRows.Block block = rec.block(hr, (MenuSpec.ownScreensaver(profile) ? MenuSpec.SCREENSAVER : MenuSpec.DISPLAY_MENU).equals(g.header));
            for (FeatureId f : present) {
                int before = p.rows().size();
                String home = MenuSpec.sectionOf(f);
                Page there = home == null || home.equals(sec) || rows.form(f) != RowForm.MODES ? null : pages.get(home);
                if (there != null) {                          // stock more_eye_state: an entry with its state
                    rows.entry(p, f, menu.s(MenuLabels.title(f)), () -> MenuController.safe("entry " + f, () -> open(f, there)));
                } else {
                    if (f == FeatureId.LAMP) rows.lampRow(p);          // the light slider (the lamp page: its tile look opens it)
                    if (f != FeatureId.LAMP || MenuSpec.LAMP.equals(sec)) add(p, f);   // the lamp page: then its key hints
                }
                rec.rows(block, f, new ArrayList<>(p.rows().subList(before, p.rows().size())));
            }
            above.addAll(present);
        }
        String foot = menu.dev.footer(sec);
        if (foot != null) p.add(new TextRow(app, menu.named(foot)));
        if (MenuSpec.PICTURE.equals(sec)) {
            // the title that names the signal format on its right (stock image_title_v4, SubTitleWithStateCellView)
            HeaderRow h = picture != null ? picture : firstTitle(p);
            if (h == null) {                                  // a new one stays on top in the user's order
                h = new HeaderRow(app, headerText(MenuSpec.PICTURE_HEADER));
                p.rows().add(Math.min(1, p.rows().size()), h);
                rec.head(h);
            }
            rows.format(p, h);
        }
        p.setOnShown(() -> shown(sec));
        return p;
    }

    /**
     * A page of the menu's own rows (MenuSpec.pages, {@link FeatureKind#PAGE}): built like a section page from the
     * profile (a row of it may be a page again), its values read again each time it shows; the device adapter sets
     * and refuses its rows as any other row.
     */
    private Page subPage(FeatureId page) {
        Page p = new Page(menu.s(MenuLabels.title(page)));
        for (MenuSpec.Group g : spec.pages.get(page)) {
            List<FeatureId> present = present(g);
            if (present.isEmpty()) continue;
            header(p, g, present, null);
            for (FeatureId f : present) add(p, f);
        }
        if (page.is(Trait.PRO_PAGE) && !p.rows().isEmpty()) {   // stock image_mode_two_title: the first title, format right
            HeaderRow h = firstTitle(p);
            rows.format(p, h != null ? h : formatHead(p));
        }
        p.setOnShown(() -> { menu.refresh(); menu.watchSignal(); guestsShown(p, page.id); });
        return p;
    }

    private List<FeatureId> present(MenuSpec.Group g) {
        List<FeatureId> out = new ArrayList<>();
        for (FeatureId f : g.rows) if (menu.has(f)) out.add(f);
        return out;
    }

    private HeaderRow header(Page p, MenuSpec.Group g, List<FeatureId> present, List<FeatureId> above) {
        if (g.header == null) return null;
        HeaderRow h = p.add(new HeaderRow(app, headerText(g.header)));
        groups.put(h, present);
        List<FeatureId> over = above != null && MenuSpec.LINE.equals(g.header) ? new ArrayList<>(above) : null;
        if (over != null) linesAbove.put(h, over);
        rows.header(p, h, present, over);
        return h;
    }

    /** A group header's text: its label, nothing for a line (the row frame draws the line), else the id. */
    private String headerText(String id) {
        if (MenuSpec.LINE.equals(id)) return "";
        int h = MenuLabels.header(id);
        return h != 0 ? menu.s(h) : id.toUpperCase();
    }

    /** The page's first group title when the page starts with one (no row above it), else null. */
    private static HeaderRow firstTitle(Page p) {
        for (View v : p.rows()) {
            if (v instanceof HeaderRow && PageAccess.headerText((HeaderRow) v).length() > 0) return (HeaderRow) v;
            if (v instanceof Row) break;                                   // a row before any header
        }
        return null;
    }

    /** A header with the signal format alone (stock image_mode_two_title on the professional page and the mode list). */
    private HeaderRow formatHead(Page p) {
        HeaderRow h = new HeaderRow(app, "");
        p.rows().add(0, h);
        return h;
    }

    /** The row of {@code f} at the end of {@code p} with what belongs to it: its page, its lines, its modes, its picture. */
    private void add(Page p, FeatureId f) {
        RowForm form = rows.form(f);
        Runnable open = null;
        switch (form) {
            case NONE:
                return;
            case HINT:                                        // the slider stands on the card, Boost is its top step
                p.add(new TextRow(app, f == FeatureId.BOOST ? menu.s(MenuLabels.boostSummary(profile.boostSummary()))
                        : IconText.keys(app, menu.s(MenuLabels.summary(f)))));
                return;
            case SLIDERS:
                for (String item : profile.items(f)) rows.add(p, FeatureId.pq(item), null);
                return;
            case RADIOS:
                rows.options(p, f, profile.options(f), RowBinder.Where.PAGE, o -> menu.change(f, o));
                return;
            case LIST:
                open = this::openModeList;
                break;
            case OPENS:
                if (f == FeatureId.SOUND_OUTPUT) open = () -> menu.own.outputs().open(menu.now());
                else if (f.kind == FeatureKind.PAGE) {
                    Page sub = subPage(f);
                    if (sub.rows().isEmpty()) return;            // no row of it the adapter implements: no row
                    subPages.put(f, sub);
                    open = () -> open(f, sub);
                } else open = () -> menu.screen(f);
                break;
            default:
                break;
        }
        final Runnable ok = open;
        boolean first = rows.row(f) == null;                 // a moved row has a second one on another page
        Row row = rows.add(p, f, ok == null ? null : () -> MenuController.safe("open " + f, ok));
        int sum = MenuLabels.summary(f);
        if (sum != 0) rows.line(p, f, menu.s(sum));
        if (form == RowForm.MODES && first) {                 // the stock modes under the switch
            List<String> modes = new ArrayList<>(profile.options(f));
            modes.remove(RowForm.OFF);
            rows.options(p, f, modes, RowBinder.Where.MODES, o -> menu.change(f, o));
        }
        View tip = tipOf(f);
        if (tip != null) {
            tips.put(row, tip);
            if (HintPicture.of(profile.hint(f)).headsPage()) pageTips.put(p, tip);   // a row's own picture: beside its row only
        }
    }

    /** The hint picture of a row: only where the profile names one and the module can draw it. */
    private View tipOf(FeatureId f) {
        String h = profile.hint(f);
        if (h == null) return null;
        HintPicture kind = HintPicture.of(h);
        if (kind == null) {
            Log.w(TAG, "hint picture " + h + " of " + f + " is not drawable yet: no picture");
            return null;
        }
        if (kind != HintPicture.PROJECTION) {                 // a picture alone where its text would only explain the row
            int text = MenuLabels.tipText(h);
            return new QpdTip(app, kind, text == 0 ? null : menu.s(text));
        }
        QpdTip t = new QpdTip(app, kind, null);
        showSetup(t, menu.now());
        rows.follow(null, null, t, st -> showSetup(t, st));
        return t;
    }

    /** The projection picture of the setup read back now: how the projector is placed, then the viewer's side. */
    private void showSetup(QpdTip t, MenuState st) {
        ProjectionSetup s = ProjectionSetup.of(st);
        t.show(s, s == null ? null : Texts.sentences(menu.s(MenuLabels.tipMount(s.mount)), menu.s(MenuLabels.tipSide(s.side()))));
    }

    // ================================================================== a page shows

    private void shown(String sec) {
        if (MenuSpec.BLUETOOTH.equals(sec)) menu.own.bluetooth().fill(pages.get(sec));
        if (MenuSpec.PICTURE.equals(sec)) menu.store.moved();        // this input takes its copies (none: no read)
        menu.refresh();
        menu.window.live(sec);
        menu.watchSignal();
        menu.watchOutputs();
        guestsShown(pages.get(sec), sec);
    }

    /** OK on a page row: the stock refusal of the page (a note, nothing opens), else the page above this one. */
    void open(FeatureId f, Page page) { if (!menu.refused(f)) menu.pushFirst(page); }

    /** Before the values are shown: a list whose options are others now is made again. */
    void follow(MenuState st) {
        if (pictureModes != null && !menu.text.options(FeatureId.PICTURE_MODE, st).equals(pictureModes)) pictureModes(st);
    }

    /** After them: a page that waits for its values has them (a remote key, ProKeys). */
    void valuesShown() { for (Page p : subPages.values()) p.valuesShown(); }

    // ================================================================== popups

    /** The wide tiles of picture, sound and game open a radio list (layout D). */
    private void buildPopups() {
        if (radioPopup(MenuSpec.PICTURE, FeatureId.PICTURE_MODE, R.string.lumen_m_panel_picture_mode)) pictureModes(menu.now());
        if (radioPopup(MenuSpec.SOUND, FeatureId.SOUND_MODE, R.string.lumen_m_panel_sound_mode)) {
            fill(MenuSpec.SOUND, FeatureId.SOUND_MODE, profile.options(FeatureId.SOUND_MODE), R.string.lumen_qpd_sound_more);
        }
        if (pages.containsKey(MenuSpec.GAME)) {
            Page g = new Page(menu.s(MenuLabels.section(MenuSpec.GAME)));
            g.setOnShown(() -> shown(MenuSpec.GAME));
            popups.put(MenuSpec.GAME, g);
            FeatureId mode = FeatureId.GAME_MODE;
            if (menu.has(mode) && rows.form(mode) != RowForm.SWITCH) {
                gameModes = rows.options(g, mode, profile.options(mode), RowBinder.Where.POPUP, o -> menu.change(mode, o));
            }
            layGamePopup();
        }
        if (menu.has(FeatureId.PICTURE_3D)) {
            FeatureId f = FeatureId.PICTURE_3D;
            Page p = new Page(menu.s(MenuLabels.title(f)));
            p.setOnShown(menu::refresh);
            rows.options(p, f, profile.options(f), RowBinder.Where.POPUP, o -> {
                if (o.equals(menu.value(f))) return;
                rows.mark(p, f, o);                           // the vendor blacks the picture for a moment before the read-back
                menu.change(f, o);
            });
            popups.put(f.id, p);
        }
    }

    private boolean radioPopup(String sec, FeatureId f, int title) {
        if (!menu.has(f) || !pages.containsKey(sec)) return false;
        Page p = new Page(menu.s(title));
        p.setOnShown(() -> { menu.refresh(); menu.window.live(sec); menu.watchSignal(); });
        popups.put(sec, p);
        return true;
    }

    private void pictureModes(MenuState st) {
        pictureModes = menu.text.options(FeatureId.PICTURE_MODE, st);
        fill(MenuSpec.PICTURE, FeatureId.PICTURE_MODE, pictureModes, R.string.lumen_qpd_picture_more);
    }

    private void fill(String sec, FeatureId f, List<String> tokens, int more) {
        Page p = popups.get(sec);
        rows.drop(p);
        p.clear();
        rows.options(p, f, tokens, RowBinder.Where.POPUP, o -> menu.change(f, o));
        if (f == FeatureId.PICTURE_MODE) customEntry(p, false);
        p.add(new NavRow(app, menu.s(more), () -> MenuController.safe("more " + sec, () -> menu.push(pages.get(sec)))));
        View tip = pageTips.containsKey(p) ? null : tipOf(f);
        if (tip != null) pageTips.put(p, tip);
    }

    /** The stock "Custom" entry at the end of a picture mode list while a user mode can still be made. */
    private void customEntry(Page p, boolean popFirst) {
        FeatureId f = FeatureId.PICTURE_CUSTOM_NEW;
        if (!menu.has(f)) return;
        rows.entry(p, f, menu.s(MenuLabels.title(f)), () -> MenuController.safe("custom new", () -> {
            if (popFirst) menu.window.pop();
            menu.action(f);
        }));
    }

    /**
     * The picture mode list (OK on the stepping row): the modes of this content, the current one marked. The device's
     * refusal first (stock SettingMutexManager refuses the list while the game mode runs): its note, nothing opens.
     */
    private void openModeList() {
        FeatureId f = FeatureId.PICTURE_MODE;
        String cur = menu.value(f);
        if (cur == null) { menu.readyOrNote(); return; }
        if (menu.refused(f)) return;
        if (modeList != null) rows.drop(modeList);
        Page p = modeList = new Page(menu.s(MenuLabels.title(f)));
        rows.format(p, formatHead(p));
        List<String> tokens = menu.text.options(f, menu.now());
        rows.options(p, f, tokens, RowBinder.Where.POPUP, o -> {
            menu.window.pop();
            menu.change(f, o);
        });
        customEntry(p, true);
        p.setInitialFocus(tokens.contains(cur) ? 1 + tokens.indexOf(cur) : -1);       // under the format header
        menu.push(p);
    }

    private Page modeList;

    /** Game popup: the mode radios, then every other row of the game page (speed, auto switch, console rows). */
    void layGamePopup() {
        Page g = popups.get(MenuSpec.GAME), full = pages.get(MenuSpec.GAME);
        if (g == null || full == null) return;
        int f = PageAccess.focusIndex(g);
        g.clear();
        View mode = rows.row(FeatureId.GAME_MODE);
        for (View v : full.rows()) {
            if (gameModes.isEmpty() || rows.of(v) != FeatureId.GAME_MODE) g.add(v);
            else if (v == mode) for (CheckRow r : gameModes) g.add(r);
        }
        g.setInitialFocus(f);
    }

    /**
     * The popup of a section tile whose section has rows with a card tile of their own (MenuSpec.popups: keystone
     * without Auto keystone now and zoom): the full page's rows minus those, the same views. All settings keeps them.
     * A section of All settings only (General with its eye protection row) never opens as a popup ({@link #popup}).
     */
    private void tilePopup(String sec) {
        Page full = pages.get(sec), p = popups.get(sec);
        List<FeatureId> keep = spec.popupRowsOf(sec);
        if (full == null || MenuSpec.allSettingsOnly(sec) || keep.isEmpty() || keep.equals(spec.rowsOf(sec))
                || (p != null && !tilePopups.contains(sec))) return;
        if (p == null) {
            p = new Page(full.getTitle());
            p.setOnShown(() -> shown(sec));
            popups.put(sec, p);
            tilePopups.add(sec);
        }
        p.clear();
        boolean rowAbove = false;
        for (View v : full.rows()) {
            FeatureId f = rows.of(v);
            if (f != null && !keep.contains(f.row())) continue;
            // a group title stays while a row of its group stays; a module's own title stays with its rows
            if (groups.containsKey(v) && Collections.disjoint(groups.get(v), keep)) continue;
            if (linesAbove.containsKey(v) && !rowAbove) continue;                // a line never opens the popup
            if (f != null) rowAbove = true;
            p.add(v);
        }
    }

    /** The panel of an item the user put on the card as a tile (a slider, a mode, the output): its row on a page. */
    Page quickPage(FeatureId f) {
        if (f == null) return null;
        if (f == FeatureId.LAMP) return pages.get(MenuSpec.LAMP);
        Page p = quickPages.get(f);
        if (p != null) return p;
        p = new Page(menu.quick.title(f.id));
        if (rows.row(f) != null) p.add(rows.row(f));
        else if (f == FeatureId.SOUND_VOLUME) rows.add(p, f, null);     // it stands on no page of the menu
        else return null;
        p.setOnShown(menu::refresh);
        quickPages.put(f, p);
        return p;
    }

    /** The item whose own panel {@code p} is, else null. */
    String quickKeyOf(Page p) {
        for (Map.Entry<FeatureId, Page> e : quickPages.entrySet()) if (e.getValue() == p) return e.getKey().id;
        return null;
    }

    // ================================================================== a family's own pages

    /** Device pages whose shown hook tells the rows placed on them. */
    private final Set<Page> hooked = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * A family's own page of {@code f} (MenuController.Pages), null for none. The first time the menu sees it, rows
     * other modules placed on it hear when it shows, as on the pages of the profile.
     */
    Page devicePage(FeatureId f) {
        Page p = f == FeatureId.SETTINGS_SLEEP_TIMER ? menu.own.sleepTimer() : menu.devicePages == null ? null : menu.devicePages.page(f, menu);
        if (p != null && hooked.add(p)) p.alsoOnShown(() -> guestsShown(p, f.id));
        if (f.is(Trait.PRO_PAGE)) familyPro = p;
        return p;
    }

    private Page familyPro;

    /** The professional picture page of the family's own, null while nobody asked for it and where the profile has the page. */
    Page familyPro() { return familyPro; }

    // ================================================================== rows other modules add, beside their anchors

    /** Rows another module adds and the menu rows they stand beside (a Store module's places, empty: none). */
    static final class Placed {
        final Extension x;
        final List<String> beside;

        Placed(Extension x, List<String> beside) {
            this.x = x;
            this.beside = beside;
        }
    }

    /** The rows each extension placed on a page (each page shown tells them: values read, a removed module's rows hide). */
    private final Map<Page, List<Extension>> placedOn = new IdentityHashMap<>();
    /** Per anchor row: the keys of the module rows standing beside it (their order, Beside.insertAt). */
    private final Map<View, Set<String>> besides = new IdentityHashMap<>();
    private final Map<String, Row> guests = new HashMap<>();

    /** The row of a Store module by its key (PACKAGE/ID), null when it is on no page of this menu. */
    Row guest(String key) { return guests.get(key); }

    /** The menu goes: the modules let the rows go that they made for it. */
    void gone() { for (List<Extension> l : placedOn.values()) for (Extension x : l) MenuController.safe("extension gone", x::onMenuGone); }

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
     * the end of {@code sec}. The page they went on, null for none.
     */
    private Page place(String sec, Placed px) {
        Anchor a = anchor(px.beside);
        Page on = a != null ? a.page : pages.get(sec);
        if (on == null) {
            Log.w(TAG, "extension for " + sec + " not shown: this profile has no such section");
            return null;
        }
        Page scratch = new Page("");
        MenuController.safe("extension rows " + sec, () -> px.x.addRows(app, scratch));
        List<View> views = new ArrayList<>(scratch.rows());
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) guests.put(((Row) v).key(), (Row) v);
        placedOn.computeIfAbsent(on, k -> new ArrayList<>()).add(px.x);
        if (a == null) {
            for (View v : views) on.add(v);
            return on;
        }
        if (views.isEmpty()) return on;
        String key = firstKey(views);
        Set<String> beside = besides.computeIfAbsent(a.row, k -> new HashSet<>());
        String home = fullPageOf(on);
        FullPageRows rec = home == null ? null : fullRows.get(home);
        List<View> list = rec != null && a.feature != null ? rec.viewsOf(a.feature) : null;
        if (list != null) {                               // a section page: they ride with the anchor (the user's order)
            int at = Beside.insertAt(owners(list), list.indexOf(a.row), beside, key);
            rec.ride(a.feature, at < 0 ? list.size() : at, views);
        } else {
            int at = Beside.insertAt(owners(on.rows()), on.rows().indexOf(a.row), beside, key);
            on.rows().addAll(at < 0 ? on.rows().size() : at, views);
        }
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) beside.add(((Row) v).key());
        Log.i(TAG, key + " beside " + ((Row) a.row).key());
        return on;
    }

    /** A module's rows while the menu stands: the page that has them shows them at once. */
    void add(String sec, Placed px) {
        Page p = place(sec, px);
        if (p == null) return;
        String home = fullPageOf(p);
        if (home != null) arrange(home);                     // the user's order, the editor's row stays last
        menu.window.changed(p, home == null ? null : popups.get(home));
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
        if (f != null && rows.row(f) != null) return new Anchor(f, rows.row(f), rows.pageOf(f));
        for (FeatureId pf : FeatureId.with(Trait.PRO_PAGE)) {
            if (rows.row(pf) == null || subPages.containsKey(pf)) continue;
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
            FeatureId f = rows.of(v);
            if (f != null) out.add(f.id);
            else if (v instanceof HeaderRow) out.add(Beside.HEADER);
            else if (v instanceof Row) out.add(((Row) v).key() != null ? ((Row) v).key() : Beside.ROW);
            else out.add(v instanceof TextRow ? null : Beside.ROW);
        }
        return out;
    }

    private static String firstKey(List<View> views) {
        for (View v : views) if (v instanceof Row && ((Row) v).key() != null) return ((Row) v).key();
        return "";
    }

    /** {@code p} shows: the rows other modules placed on it read their values (and hide when their module went). */
    private void guestsShown(Page p, String what) {
        List<Extension> l = p == null ? null : placedOn.get(p);
        if (l != null) for (Extension x : new ArrayList<>(l)) MenuController.safe("extension shown " + what, x::onPageShown);
    }

    // ================================================================== All settings as the user arranged it

    /**
     * The stock rows of each section page, the layout shown and its stored text (FullLayout in Settings.Secure
     * lumen_full_menu, read again whenever All settings opens: Lumen Home's settings backup may have restored it), the
     * editor's row at the end of the General page and the editor.
     */
    private final Map<String, FullPageRows> fullRows = new HashMap<>();
    private final QuickStore fullStore;
    private FullLayout full = FullLayout.EMPTY;
    private String fullRaw;
    private NavRow fullEditRow;
    private FullEditPages fullEdit;

    /** The editor of All settings, null in a menu without a General page. */
    FullEditPages editor() { return fullEdit; }

    /** Reads the stored layout of All settings and lays every section page out for it ({@code force}: also unchanged). */
    void loadFull(boolean force) {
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
        if (MenuSpec.GAME.equals(sec)) layGamePopup();
        tilePopup(sec);
    }

    /** The editor's row at the end of the General page (null without one): not a feature row, so never hidden. */
    private NavRow fullEditRow() {
        if (pages.get(MenuSpec.GENERAL) == null) return null;
        fullEdit = new FullEditPages(app, fullHost);
        return new NavRow(app, menu.s(R.string.lumen_fe_edit), () -> MenuController.safe("all settings editor", () -> menu.push(fullEdit.top())));
    }

    private final FullEditPages.Host fullHost = new FullEditPages.Host() {
        @Override public List<String> categories() {
            List<String> out = new ArrayList<>();
            for (String c : spec.allSettings) if (fullRows.containsKey(c)) out.add(c);
            return out;
        }

        @Override public CharSequence category(String sec) { return menu.s(MenuLabels.category(sec)); }

        @Override public List<List<FeatureId>> groups(String sec) {
            FullPageRows r = fullRows.get(sec);
            return r == null ? Collections.emptyList() : r.groups();
        }

        @Override public CharSequence title(String sec, FeatureId f) {
            FullPageRows r = fullRows.get(sec);
            CharSequence t = r == null ? null : r.title(f);
            return t != null ? t : menu.s(MenuLabels.title(f));
        }

        @Override public FullLayout layout() { return full; }

        @Override public void save(FullLayout l, String sec) {
            full = l;
            fullRaw = l.isEmpty() ? null : l.write();
            if (!(fullRaw == null ? fullStore.clear() : fullStore.save(fullRaw))) Log.w(TAG, "all settings layout not stored");
            arrange(sec);
        }

        @Override public void push(Page p) { menu.push(p); }

        @Override public void refresh(int index) { menu.window.redraw(index); }

        @Override public void openBackup() {
            menu.closeThen(() -> {
                Intent i = new Intent(HOME_CUSTOMIZE).putExtra("page", "backup").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    app.startActivity(i);
                } catch (RuntimeException e) {
                    Log.w(TAG, "home backup: " + e);
                    menu.host.toast(R.string.lumen_m_toast_failed);
                }
            });
        }
    };
}
