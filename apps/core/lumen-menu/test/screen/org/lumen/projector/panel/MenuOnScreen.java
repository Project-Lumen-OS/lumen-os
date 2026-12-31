// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.NewProcess;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Row;

/** The real menu in its window, and the remote of the user in front of it. For the tests of the menu and for those of an adapter under it. */
public final class MenuOnScreen {
    static final int UP = KeyEvent.KEYCODE_DPAD_UP, DOWN = KeyEvent.KEYCODE_DPAD_DOWN, LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT,
            OK = KeyEvent.KEYCODE_DPAD_CENTER, BACK = KeyEvent.KEYCODE_BACK;

    public final MenuController menu;
    private final Application app;

    MenuOnScreen(Application app, FeatureStore store) { this(app, store, null); }

    /** {@code pages}: the pages that the family of the projector adds. */
    public MenuOnScreen(Application app, FeatureStore store, MenuController.Pages pages) {
        this.app = app;
        NewProcess.start();
        new Instrumentation().setInTouchMode(false);           // nobody touches a projector: a window that waits for a finger gives no row the focus
        menu = new MenuController(app, store, pages, OverlayPanelHost.get(app));
        idle(0);
    }

    /** The values of {@code projector} for this menu, all of it on the thread of the test. */
    public static FeatureStore store(Application app, ProjectorFeatures projector) { return AppStore.of(app, projector, new OneThread()); }

    /** Makes {@code profile} the menu.json of the app, on a projector whose first setup is over. */
    public static void install(Context app, String profile) throws Exception {
        File assets = File.createTempFile("profile", ".zip", app.getCacheDir());     // the last one added is the one read
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/" + MenuController.PROFILE_ASSET));
            z.write(profile.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        if (app.getAssets().addAssetPath(assets.getPath()) == 0) throw new AssertionError("no profile");
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        if (!MenuController.profile(app).ok()) throw new AssertionError(MenuController.profile(app).problems().toString());
    }

    /** Opens a place of the menu, null is the card, and waits until it stands. */
    public MenuOnScreen show(String place) {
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

    public static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** Nothing of the menu is left for the next test. */
    public void close() {
        OverlayPanelHost.get(app).dismissAll();
        idle(2_000);
        menu.dispose();
        idle(2_000);
    }

    MenuView panel() { return (MenuView) menu.host().current(); }

    View root() { return panel().rootView(); }

    void press(int... keys) {
        for (int key : keys) {
            down(key, 0);
            up(key);
        }
    }

    /** A key that goes down and comes again while it is held, {@code repeats} times, and then up: Android repeats a key after 400 ms, then every 50. */
    void hold(int key, int repeats) {
        for (int i = 0; i <= repeats; i++) down(key, i);
        send(new KeyEvent(0, repeats == 0 ? 0 : 350 + 50L * repeats, KeyEvent.ACTION_UP, key, 0));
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

    /** What the tile says under its name, null when it says nothing. */
    public String tileSays(String key) {
        CharSequence v = tile(key).value();
        return v == null ? null : v.toString();
    }

    /** What stands between the arrows of a choice on the page on top. */
    public String choiceSays(String key) {
        CharSequence v = ((ChoiceRow) row(key)).getSelectedText();
        return v == null ? null : v.toString();
    }

    /** The lines of the list on top. */
    public List<String> lines() {
        List<String> out = new ArrayList<>();
        for (View v : panel().currentPage().rows()) if (v instanceof CheckRow) out.add(((CheckRow) v).getTitle().toString());
        return out;
    }

    /** The marked ones of them. */
    public List<String> marked() {
        List<String> out = new ArrayList<>();
        for (View v : panel().currentPage().rows()) if (v instanceof CheckRow && ((CheckRow) v).isChecked()) out.add(((CheckRow) v).getTitle().toString());
        return out;
    }

    /** The tile of the card, null when it has none. */
    CardTile tile(String key) {
        for (CardTile t : all(root(), CardTile.class)) if (key.equals(t.key)) return t;
        return null;
    }

    CardSliderRow slider(String key) {
        for (QuickCardView c : all(root(), QuickCardView.class)) if (c.isSlider(key)) return (CardSliderRow) c.cell(key);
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
