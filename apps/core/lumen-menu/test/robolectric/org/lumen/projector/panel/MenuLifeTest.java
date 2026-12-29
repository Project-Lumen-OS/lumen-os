// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.R;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.SliderRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The menu from its first window to its end: what it shows is what the store holds, and nothing of it stays when it is gone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MenuLifeTest {
    private Application app;
    private final TestProjector device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ, FeatureId.GAME_MODE,
            FeatureId.SOUND_OUTPUT);
    private FeatureStore store;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.pq\": {\"items\": [\"contrast\"], \"min\": 0, \"max\": 100}, \"game.mode\": {\"options\": [\"off\", \"on\", \"fast\"]},"
                + " \"sound.output\": {\"options\": [\"speaker\", \"arc\"]}");
        device.holds.put(FeatureId.PICTURE_MODE, "standard");
        device.holds.put(FeatureId.PQ_CONTRAST, "25");
        device.holds.put(FeatureId.GAME_MODE, "off");
        device.holds.put(FeatureId.SOUND_OUTPUT, "speaker");
        store = AppStore.of(app, device, new OneThread());
    }

    @After
    public void close() {
        OverlayPanelHost.get(app).dismissAll();
        idle(2_000);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private MenuController menu() {
        MenuController m = new MenuController(app, store, null, OverlayPanelHost.get(app));
        idle(0);
        return m;
    }

    /** Play 6 builds its menu for every opening. Its receivers piled up until Android stopped the app. */
    @Test
    public void aMenuTakesItsReceiversWithIt() {
        MenuController first = menu();
        first.show(MenuSpec.SOUND);                            // the sound page listens to the audio devices
        idle(1_000);
        first.dispose();
        idle(2_000);
        int before = shadowOf(app).getRegisteredReceivers().size();
        for (int i = 0; i < 5; i++) {
            MenuController m = menu();
            m.show(MenuSpec.SOUND);
            idle(1_000);
            m.dispose();
            idle(2_000);
        }
        assertThat(shadowOf(app).getRegisteredReceivers()).hasSize(before);
        assertThat(first.isShowing()).isFalse();
    }

    @Test
    public void aMenuThatIsGoneIsToldNothing() {
        MenuController m = menu();
        m.dispose();
        View row = rowOf(m);
        store.refresh();
        assertThat(((ChoiceRow) row).getSelected()).isEqualTo(-1);
        m.show(MenuRequest.ROW + FeatureId.GAME_MODE.id);     // BACK of a screen that it opened: it is there again
        assertThat(((ChoiceRow) row).getSelected()).isEqualTo(0);
    }

    private static View rowOf(MenuController m) {
        m.show(MenuRequest.ROW + FeatureId.GAME_MODE.id);
        View row = null;
        for (View v : ((MenuView) m.host().current()).currentPage().rows()) if (v instanceof ChoiceRow) row = v;
        m.dispose();
        idle(2_000);
        ((ChoiceRow) row).setSelected(-1);
        return row;
    }

    /** Play 6 lets its menu go when nothing of it is left, and only then; one that a screen comes back to is the menu again. */
    @Test
    public void theOwnerHearsWhenNothingOfTheMenuIsLeft() {
        List<String> said = new ArrayList<>();
        MenuController m = menu();
        m.setOwner(new MenuController.Owner() {
            @Override public void opens(MenuController x) { said.add("opens"); }
            @Override public void idle(MenuController x) { said.add("idle"); }
        });
        m.show((String) null);
        assertThat(said).containsExactly("opens");
        m.closeThen(() -> said.add("the action"));             // the menu is gone before the action behind it runs
        idle(5_000);
        assertThat(said).containsExactly("opens", "the action", "idle").inOrder();
        said.clear();
        idle(60_000);
        device.sectionRefusal = Note.of("lumen_m_toast_failed");
        m.show(MenuSpec.GAME);
        assertThat(said).containsExactly("idle");              // refused after a read: no window came
        m.dispose();
        device.sectionRefusal = null;
        m.show(MenuSpec.GAME);
        assertThat(said).contains("opens");
    }

    /** A module's rows are made anew for every menu; those of the menu before it are let go. */
    @Test
    public void theRowsOfOthersHearThatTheMenuIsGone() {
        List<String> said = new ArrayList<>();
        MenuController m = menu();
        MenuController.addExtension(MenuSpec.PICTURE, null, new MenuController.Extension() {
            @Override public void addRows(Context c, Page page) { said.add("rows"); }
            @Override public void onMenuGone() { said.add("gone"); }
        }, m);
        m.dispose();
        menu().dispose();
        assertThat(said).containsExactly("rows", "gone", "rows", "gone").inOrder();
    }

    /** Read on Home, the input changed while the menu was closed, then the key: it answered "only on HDMI" from memory. */
    @Test
    public void aClosedMenuReadsBeforeItRefuses() {
        MenuController m = menu();
        TestProjector asked = device;
        m.show((String) null);
        m.dismiss();
        idle(60_000);
        device.sectionRefusal = Note.of("lumen_m_toast_failed");
        int reads = asked.reads;
        m.show(MenuSpec.GAME);
        assertThat(asked.reads).isEqualTo(reads + 1);
        assertThat(m.isShowing()).isFalse();
        device.sectionRefusal = null;
        m.show(MenuSpec.GAME);
        assertThat(m.isShowing()).isTrue();
    }

    /** A value outside the list has words of its own: the vendor's game picture, a mode nobody knows. Never the bare token. */
    @Test
    public void aValueOutsideTheListIsNamedTheSameEverywhere() {
        MenuController m = menu();
        String[][] cases = {{"movie", word(R.string.lumen_m_pm_movie)}, {"game", word(R.string.lumen_m_pm_game)}, {"custom_26", word(R.string.lumen_other)}};
        for (String[] c : cases) {
            device.holds.put(FeatureId.PICTURE_MODE, c[0]);
            m.show(MenuRequest.ROW + FeatureId.PICTURE_MODE.id);
            store.refresh();
            ChoiceRow row = null;
            for (View v : ((MenuView) m.host().current()).currentPage().rows()) if (v instanceof ChoiceRow) row = (ChoiceRow) v;
            assertThat(row.getSelectedText().toString()).isEqualTo(c[1]);
            m.show((String) null);
            assertThat(tile(m, MenuSpec.PICTURE).value().toString()).isEqualTo(c[1]);
        }
    }

    /** The picture tile names an HDR signal after the mode; SDR has no name there. */
    @Test
    public void thePictureTileNamesTheSignal() {
        MenuController m = menu();
        device.holds.put(FeatureId.PICTURE_MODE, "movie");
        m.show((String) null);
        assertThat(tile(m, MenuSpec.PICTURE).value().toString()).isEqualTo(word(R.string.lumen_m_pm_movie));
        device.format = HdrFormat.HDR10;
        store.refresh();
        assertThat(tile(m, MenuSpec.PICTURE).value().toString()).isEqualTo(app.getString(R.string.lumen_m_mode_with_format, word(R.string.lumen_m_pm_movie), word(R.string.lumen_m_fmt_hdr10)));
    }

    /** OK on a picture slider hides the menu for a strip; the strip ends with BACK and with the window. */
    @Test
    public void thePictureStripLivesInItsWindow() {
        MenuController m = menu();
        m.show(MenuRequest.ROW + FeatureId.PICTURE_PQ.id);
        m.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        idle(1_000);
        SliderRow row = focusedSlider(m);
        press(m, KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(strips(m)).isEqualTo(1);
        press(m, KeyEvent.KEYCODE_DPAD_RIGHT);
        idle(1_000);
        assertThat(device.sent).containsExactly("picture.pq.contrast=26");
        press(m, KeyEvent.KEYCODE_BACK);
        assertThat(m.isShowing()).isTrue();
        assertThat(strips(m)).isEqualTo(0);
    }

    /**
     * The menu closed by itself over an open strip. The strip gave the focus back to a row that was in no window any more, that row had it for ever,
     * and took every OK of every window after it: no tile and no row opened anything until the projector was restarted.
     */
    @Test
    public void aStripThatWasLeftOpenTakesNoKeyOfTheNextWindow() {
        MenuController m = menu();
        for (boolean byItself : new boolean[] {true, false}) {
            m.show(MenuRequest.PAGE + MenuSpec.PICTURE);
            idle(1_000);
            SliderRow row = focusedSlider(m);
            press(m, KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(strips(m)).isEqualTo(1);
            if (byItself) idle(10 * 60_000);
            else m.dismiss();
            idle(2_000);
            assertThat(m.isShowing()).isFalse();
            assertThat(row.isFocused()).isFalse();
            m.show((String) null);
            idle(1_000);
            assertThat(tile(m, MenuSpec.PICTURE).requestFocus()).isTrue();
            press(m, KeyEvent.KEYCODE_DPAD_CENTER);
            assertThat(((MenuView) m.host().current()).depth()).isEqualTo(2);
            m.dismiss();
            idle(2_000);
        }
    }

    /** Whoever left the focus on a row of a page that is gone: a key goes to what is on the screen. */
    @Test
    public void aRowOutOfEveryWindowTakesNoKey() {
        MenuController m = menu();
        m.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        idle(1_000);
        SliderRow row = focusedSlider(m);
        m.dismiss();
        idle(2_000);
        assertThat(row.requestFocus()).isTrue();
        m.show((String) null);
        idle(1_000);
        assertThat(tile(m, MenuSpec.PICTURE).requestFocus()).isTrue();
        press(m, KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(((MenuView) m.host().current()).depth()).isEqualTo(2);
    }

    /**
     * A step on a slider goes out 200 ms later, or when its row leaves the list. The projector refuses this one, and the menu draws its page anew
     * for that, in the middle of the change that has just taken the row away. Three projectors crashed in the next drawing.
     */
    @Test
    public void aStepThatIsRefusedAsItsRowLeavesLeavesTheListWhole() {
        MenuController m = menu();
        m.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        idle(1_000);
        SliderRow row = focusedSlider(m);
        row.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertThat(row.getValue()).isEqualTo(26);
        ViewGroup list = (ViewGroup) row.getParent().getParent();
        device.refusal = Note.of("lumen_m_toast_failed");
        m.show(MenuRequest.ROW + FeatureId.GAME_MODE.id);
        assertThat(device.sent).isEmpty();
        assertThat(row.getValue()).isEqualTo(25);
        List<View> there = new ArrayList<>();
        for (int i = 0; i < list.getChildCount(); i++) there.add(((MenuRowFrame) list.getChildAt(i)).row);
        assertThat(there).containsExactlyElementsIn(((MenuView) m.host().current()).currentPage().rows()).inOrder();
        m.host().current().rootView().draw(new Canvas(Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)));
    }

    /** The list drawn anew, the same page, while a step waits: the step goes out then, and the row keeps the focus. */
    @Test
    public void aStepGoesOutWhenItsPageIsDrawnAnew() {
        MenuController m = menu();
        m.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        idle(1_000);
        SliderRow row = focusedSlider(m);
        row.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertThat(device.sent).isEmpty();
        ((MenuView) m.host().current()).refreshPage();
        idle(0);
        assertThat(device.sent).containsExactly("picture.pq.contrast=26");
        idle(1_000);
        assertThat(row.isFocused()).isTrue();
        assertThat(device.sent).hasSize(1);
    }

    private static SliderRow focusedSlider(MenuController m) {
        SliderRow row = null;
        for (View v : ((MenuView) m.host().current()).currentPage().rows()) if (v instanceof SliderRow) row = (SliderRow) v;
        assertThat(row.requestFocus()).isTrue();
        return row;
    }

    private static void press(MenuController m, int key) {
        View window = m.host().current().rootView().getRootView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        idle(1_000);
    }

    private static int strips(MenuController m) { return count(m.host().current().rootView()); }

    private static int count(View v) {
        int n = v instanceof AdjustStrip ? 1 : 0;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) n += count(((ViewGroup) v).getChildAt(i));
        return n;
    }

    private static CardTile tile(MenuController m, String key) {
        for (CardTile t : tiles(m.host().current().rootView())) if (key.equals(t.key)) return t;
        throw new AssertionError("no tile " + key);
    }

    private String word(int res) { return app.getString(res); }

    private static List<CardTile> tiles(View v) {
        List<CardTile> out = new ArrayList<>();
        if (v instanceof CardTile) out.add((CardTile) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(tiles(((ViewGroup) v).getChildAt(i)));
        return out;
    }
}
