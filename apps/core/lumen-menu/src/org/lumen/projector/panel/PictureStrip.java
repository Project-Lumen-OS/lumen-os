// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.view.KeyEvent;
import android.view.View;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;

import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/** The stock picture adjustment in the menu's window: which rows open it, which rows it walks, and that it ends with its window ({@link AdjustMode} does the rest). */
final class PictureStrip {
    private final MenuController menu;
    /** The menu's window now, null without one. */
    private final Supplier<MenuView> now;

    PictureStrip(MenuController menu, Supplier<MenuView> now) {
        this.menu = menu;
        this.now = now;
    }

    /** The stock picture adjustment: the menu hides, a three row strip adjusts (null until first used). */
    private AdjustMode adjust;
    /** The window the strip shows in, null without one. It ends with that window. */
    private MenuView window;

    private AdjustMode strip() {
        if (adjust == null) adjust = new AdjustMode(menu.app, new AdjustMode.Menu() {
            @Override public void showStrip(AdjustStrip strip) {
                if (strip != null) window = now.get();
                MenuView in = strip == null && window != null ? window : now.get();
                if (strip == null) window = null;
                if (in != null) in.showStrip(strip);
            }
            @Override public List<View> pageRows() {
                Page p = now.get() == null ? null : now.get().currentPage();
                return p == null ? Collections.emptyList() : p.rows();
            }
        }, this::adjustable);
        return adjust;
    }

    /** OK on a setting of the picture pages opens the strip (stock type 54 rows), never on the light slider. */
    private boolean adjustable(View v) {
        if (!AdjustMode.adjustableKind(v)) return false;
        FeatureId f = menu.rows.of(v);
        return f != null && f != FeatureId.LAMP && f.id.startsWith(MenuSpec.PICTURE + ".");
    }

    /** The strip on {@code row} from its tile: it walks the page of the full menu that has the row, else the row alone. */
    void on(Row row) {
        Page p = menu.pages.with(row);
        strip().startOn(row, p == null ? Collections.singletonList(row) : p.rows());
    }

    /** OK on a picture setting, then UP, DOWN, OK and BACK of the strip. True: it was one of them. */
    boolean onKey(KeyEvent ev, View focused) { return strip().onKey(ev, focused); }

    /** The strip shows the values read back. */
    void sync() { if (adjust != null) adjust.sync(); }

    boolean isIn(MenuView w) { return window == w; }

    void stop() { if (adjust != null && adjust.active()) adjust.stop(); }
}
