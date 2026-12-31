// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.IrisRule;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.RowForm;
import org.lumen.menu.RowLook;
import org.lumen.menu.ThreeDMode;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.MenuItems;
import org.lumen.menu.quick.QuickItem;
import org.lumen.projector.R;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.system.SettingsPage;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.ThemeMode;

import java.util.List;

/**
 * Every setting of the menu. One with a tile on the card of the model does what that tile always did; any other is its row of the full menu,
 * and says and does what the row does (RowBinder).
 */
final class SettingTiles implements QuickSource {
    private final MenuController menu;
    private final MenuSpec spec;
    private final RowBinder rows;

    SettingTiles(MenuController menu) {
        this.menu = menu;
        this.spec = menu.spec;
        this.rows = menu.rows;
    }

    @Override public List<QuickItem> items() { return MenuItems.settings(spec, this::there, this::rowThere); }

    /** The setting is usable, screen mirroring only with its receiver installed. A picture slider: the picture.pq row. */
    private boolean there(String id) {
        return FeatureId.MIRRORING.id.equals(id) ? menu.own.mirroring() != null : menu.has(FeatureId.of(id).row());
    }

    /** The full menu built its row for this projector. */
    private boolean rowThere(String id) {
        FeatureId f = FeatureId.of(id);
        return there(id) && (rows.row(f) != null || rows.form(f) == RowForm.RADIOS);
    }

    @Override public CharSequence title(String id) { return menu.s(FeatureId.of(id).tile); }

    // ================================================================== what a tile says

    @Override public Face now(String id, MenuState st) {
        FeatureId f = FeatureId.of(id);
        return switch (f) {
            case INPUT -> Face.says(menu.text.input(st));
            case KEYSTONE_AK_NOW -> Face.says(menu.s(R.string.lumen_qpd_autocorrect_value));
            case PICTURE_3D -> stereo(st);
            case EYE -> new Face(menu.text.now(f, st), null, false, true,
                    st != null && RowForm.OFF.equals(st.get(f)) ? TileIcon.of(R.drawable.lumen_qpd_ic_eyeoff) : null, null);
            case LAMP -> lamp(st);
            case THEME -> theme(st);
            default -> spec.ownTile(id) ? Face.PLAIN : row(f, st);
        };
    }

    /** The words of its row, and closed when the row is. */
    private Face row(FeatureId f, MenuState st) {
        RowLook l = rows.look(f, st);
        return new Face(rows.words(f, st), null, Boolean.TRUE.equals(l.on), l.shown && l.open, null, null);
    }

    /** The one in force: the menu has its colours at once, and {@code st} only when the whole projector has been read again. */
    private Face theme(MenuState st) {
        ThemeMode m = LumenTheme.mode(menu.app);
        return new Face(menu.text.option(FeatureId.THEME, m.id, st), null, false, true, TileIcon.of(MenuLabels.themeIcon(m)), null);
    }

    private Face stereo(MenuState st) {
        ThreeDMode m = st == null ? null : ThreeDMode.of(st.get(FeatureId.PICTURE_3D));
        boolean on = m != null && m.on();
        return new Face(null, on ? menu.text.option(FeatureId.PICTURE_3D, m.token, st) : null, on, true, null, m == null ? null : m.token);
    }

    /** No level while the iris holds the light, as its rows. */
    private Face lamp(MenuState st) {
        boolean held = IrisRule.holdsLight(menu.profile, st);
        CharSequence level = rows.boostOn() ? menu.s(R.string.lumen_m_panel_boost) : rows.words(FeatureId.LAMP, st);
        return new Face(held ? null : level, null, false, !held, null, null);
    }

    // ================================================================== what OK does

    @Override public void press(String id) {
        FeatureId f = FeatureId.of(id);
        if (spec.ownTile(id)) tile(f);
        else row(f);
    }

    /** The tiles that every model with the feature has on its card. */
    private void tile(FeatureId f) {
        switch (f) {
            case KEYSTONE_AK_NOW -> menu.changes.action(f);
            case EYE -> menu.changes.toggleEye();
            case ZOOM, ZOOM_DIGITAL -> {                      // BACK comes back here
                if (!menu.store.open(f, () -> menu.show(null))) Log.w(MenuController.TAG, f + " cannot open now");
            }
            case BLUETOOTH, NETWORK -> {                      // the menu's own popup (the hotspot, the Bluetooth page), else Android's
                if (!menu.setupDone(f.id)) return;
                if (menu.pages.popup(f.id) == null) {
                    menu.closeThen(() -> menu.openAndroid(f == FeatureId.NETWORK ? SettingsPage.NETWORK : SettingsPage.BLUETOOTH));
                    return;
                }
                if (f == FeatureId.NETWORK) menu.watchHotspot();
                menu.window.openPopup(f.id);
            }
            case INPUT -> { if (menu.setupDone(f.id)) menu.window.openPopup(f.id); }      // the input picker (SourcePage), every model
            default -> menu.window.openPopup(f.id);
        }
    }

    /**
     * What OK on its row of the full menu does, through that row (any
     * setting as a tile): a switch flips, a choice steps to its next option (held OK: its chooser), a slider opens
     * the stock three row strip at the bottom, a page, screen or action opens or runs; what is greyed or hidden now
     * (signal, picture mode) only says so. A
     * choice the card can draw as a slider (the iris) opens its row beside the card in every tile look, as the light
     * level opens its panel: a small tile shows no value, so a blind step would change it unseen.
     */
    private void row(FeatureId f) {
        RowLook look = rows.look(f, menu.now());
        if (!look.shown || !look.open) {
            menu.host.toast(R.string.lumen_qe_unavailable);
            return;
        }
        if (rows.row(f) == null) menu.pages.quickPage(f);        // the volume: its row stands on no page of the menu
        Row row = rows.row(f);
        if (row instanceof SliderRow) menu.window.adjust(row);
        else if (row instanceof ChoiceRow && slides(f)) menu.window.openChooser(f.id);
        else if (row instanceof ChoiceRow choice && !choice.opensOnCenter()) choice.cycle();
        else if (row != null) row.activate();
        else if (rows.form(f) == RowForm.RADIOS) menu.window.openPopup(MenuSpec.sectionOf(f));       // a radio list of its section
        else if (f.kind == FeatureKind.ACTION) menu.changes.action(f);
        else menu.window.openChooser(f.id);
    }

    private boolean slides(FeatureId f) { return MenuItems.kindOf(spec, f) == ItemKind.SLIDER; }

    /** Eye protection has its modes there, a choice its options, and both behind them the way to move or remove the tile (MenuPages). */
    @Override public Runnable held(String id) {
        FeatureId f = FeatureId.of(id);
        if (f == FeatureId.EYE && rows.form(f) == RowForm.MODES) return () -> menu.window.openPopup(id);
        return !spec.ownTile(id) && rows.form(f) == RowForm.STEPS && !slides(f) ? () -> menu.window.openChooser(id) : null;
    }

    @Override public Runnable panel(String id) {
        FeatureId f = FeatureId.of(id);
        if (f == FeatureId.EYE) return rows.form(f) == RowForm.MODES ? () -> menu.window.openPopup(id) : null;   // a switch only: OK is all it does
        boolean opens = spec.ownTile(id) ? menu.pages.popup(id) != null : f.kind != FeatureKind.ACTION && menu.pages.quickPage(f) != null;
        return opens ? () -> press(id) : null;
    }

    /** The light level, a choice with one step per option (the iris), a number. */
    @Override public CardSliderRow slider(String id) {
        FeatureId f = FeatureId.of(id);
        boolean number = f.kind == FeatureKind.SLIDER;
        if (!number && !MenuSpec.isSliderTile(id)) return null;
        return rows.cardSlider(f, menu.s(number ? f.tile : f.title), MenuLabels.icon(id));
    }
}
