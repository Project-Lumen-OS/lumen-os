// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Instrumentation;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.projector.ui.NewProcess;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Row;

/** The real menu in its window, and the remote of the user in front of it. */
final class MenuOnScreen {
    static final int UP = KeyEvent.KEYCODE_DPAD_UP, DOWN = KeyEvent.KEYCODE_DPAD_DOWN, LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT,
            OK = KeyEvent.KEYCODE_DPAD_CENTER, BACK = KeyEvent.KEYCODE_BACK;

    final MenuController menu;
    private final Application app;

    MenuOnScreen(Application app, FeatureStore store) {
        this.app = app;
        NewProcess.start();
        new Instrumentation().setInTouchMode(false);           // nobody touches a projector: a window that waits for a finger gives no row the focus
        menu = new MenuController(app, store, null, OverlayPanelHost.get(app));
        idle(0);
    }

    /** Opens a place of the menu, null is the card, and waits until it stands. */
    MenuOnScreen show(String place) {
        menu.show(place);
        idle(1_000);
        return this;
    }

    /** Opens the page of {@code section} in All settings, beside the rail, with the focus on {@code row}. */
    MenuOnScreen settings(String section, String row) {
        menu.window.openAll(section, menu.rows.row(FeatureId.known(row)));
        idle(1_000);
        return this;
    }

    /** The projector has other values now, and the menu has heard of it. */
    void refresh() {
        menu.refresh();
        idle(100);
    }

    static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** Nothing of the menu is left for the next test. */
    void close() {
        OverlayPanelHost.get(app).dismissAll();
        idle(2_000);
        menu.dispose();
        idle(2_000);
    }

    QpdPanel panel() { return (QpdPanel) menu.host().current(); }

    View root() { return panel().rootView(); }

    void press(int... keys) {
        for (int key : keys) {
            down(key, 0);
            up(key);
        }
    }

    /** A key that goes down and comes again while it is held, {@code repeats} times, and then up. */
    void hold(int key, int repeats) {
        for (int i = 0; i <= repeats; i++) down(key, i);
        up(key);
    }

    private void down(int key, int repeat) { send(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, key, repeat)); }

    private void up(int key) { send(new KeyEvent(0, 0, KeyEvent.ACTION_UP, key, 0)); }

    private void send(KeyEvent e) {
        if (menu.host().current() == null) return;
        root().getRootView().dispatchKeyEvent(e);
        idle(20);
    }

    static <T extends View> List<T> all(View v, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(v)) out.add(type.cast(v));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(all(((ViewGroup) v).getChildAt(i), type));
        return out;
    }

    /** The tile of the card, null when it has none. */
    QpdTile tile(String key) {
        for (QpdTile t : all(root(), QpdTile.class)) if (key.equals(t.key)) return t;
        return null;
    }

    QpdSliderRow slider(String key) {
        for (QpdCard c : all(root(), QpdCard.class)) if (c.isSlider(key)) return (QpdSliderRow) c.cell(key);
        return null;
    }

    /** The keys of the rows of the page on top that are shown, in their order. */
    List<String> rows() {
        List<String> out = new ArrayList<>();
        for (View v : panel().currentPage().rows()) if (v instanceof Row && v.getVisibility() == View.VISIBLE) out.add(((Row) v).key());
        return out;
    }

    Row row(String key) {
        for (View v : panel().currentPage().rows()) if (v instanceof Row && key.equals(((Row) v).key())) return (Row) v;
        throw new AssertionError("no row " + key + " on " + panel().currentPage().getTitle() + ": " + rows());
    }
}
