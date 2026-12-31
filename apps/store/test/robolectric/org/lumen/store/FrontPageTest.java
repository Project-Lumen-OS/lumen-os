// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.theme.Theme;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The front page while the Store works. The Engine tells of everything, a list that is read again, a picture that has arrived, each per cent of a
 * download, and the page is shown anew each time: what has the focus stays as large as it is, in every frame.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class FrontPageTest {
    private static final String KEY = "a".repeat(64), ALL = "store_tab_all", UPDATES = "store_tab_updates", PICTURE = "store_cat_picture", SOUND = "store_cat_sound";
    private static final PassportView.Extras NOTHING = new PassportView.Extras() {
        @Override public Bitmap art(Catalog.Art a) { return null; }

        @Override public boolean coreRows() { return false; }

        @Override public Released released(Access.Offer o) { return null; }
    };

    private final List<String> opened = new ArrayList<>();
    private ShowcaseView page;

    @Before public void open() {
        NamedResources.use(R.class);
        NamedResources.texts(Map.of("store_state_downloading", "%1$d of 100"));
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        page = new ShowcaseView(a, LumenTheme.DARK, "en", NOTHING, c -> opened.add(c.module().id + " " + c.state));
        a.setContentView(page);
    }

    // ------------------------------------------------------------------ what the Engine has
    /** The list as the Store reads it each time, every module of it anew. An id that begins with s is one for the sound; {@code old}: installed, and an update waits. */
    private static Shelf read(Set<String> old, Map<String, Card.Op> ops, String... ids) throws Exception {
        List<String> modules = new ArrayList<>();
        for (String id : ids) {
            modules.add("{\"id\": \"" + id + "\", \"package\": \"org.lumen.module." + id + "\", \"kind\": \"module\", \"level\": \"optional\", \"name\": {\"en\": \"Module " + id
                    + "\"}, \"category\": \"" + (id.startsWith("s") ? "sound" : "picture") + "\", \"builds\": [{\"version_code\": 2, \"version_name\": \"2.0\", \"url\": \"https://store.invalid/"
                    + id + ".apk\", \"sha256\": \"" + KEY + "\", \"size\": 9, \"signer\": \"" + KEY + "\", \"models\": [\"*\"], \"min_os\": \"1.0.10\", \"min_os_code\": 1}]}");
        }
        List<Access.Offer> offers = new ArrayList<>();
        for (Catalog.Module m : Catalog.parse("{\"format\": 4, \"serial\": 1, \"modules\": [" + String.join(", ", modules) + "]}", KEY).modules) {
            Access.Installed in = old.contains(m.id) ? new Access.Installed(true, 1, Set.of(KEY), false) : Access.ABSENT;
            offers.add(Access.decide(m, new Access.Unit("g0111", 1, 1), in, KEY));
        }
        return Shelf.of(offers, Map.of(), ops);
    }

    private static Shelf read(String... ids) throws Exception { return read(Set.of(), Map.of(), ids); }

    private static Map<String, Card.Op> downloading(String id, int percent) { return Map.of("org.lumen.module." + id, Card.Op.downloading(percent)); }

    // ------------------------------------------------------------------ what is on the page
    static <T extends View> List<T> all(View v, Class<T> type, List<T> to) {
        if (type.isInstance(v)) to.add(type.cast(v));
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) all(g.getChildAt(i), type, to);
        return to;
    }

    private View card(String id) {
        List<CardView> found = all(page, CardView.class, new ArrayList<>());
        found.removeIf(v -> !v.card.module().id.equals(id));
        assertWithMessage("cards of " + id).that(found).hasSize(1);
        return found.get(0);
    }

    private View tab(String name) {
        for (View v : all(page, ShowcaseView.TabView.class, new ArrayList<>())) if (words(v).get(0).equals(name)) return v;
        throw new AssertionError("no tab " + name);
    }

    private List<String> tabs() {
        List<String> out = new ArrayList<>();
        for (View v : all(page, ShowcaseView.TabView.class, new ArrayList<>())) out.add(words(v).get(0));
        return out;
    }

    private static List<String> words(View v) {
        List<String> out = new ArrayList<>();
        for (TextView t : all(v, TextView.class, new ArrayList<>())) out.add(t.getText().toString());
        return out;
    }

    private void press(int... keys) {
        for (int key : keys) {
            page.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        }
    }

    private interface Look {
        View at();
    }

    /** The page is shown with {@code s}. What {@code look} finds has the focus and its size from the first frame on, for a second. */
    private void steady(String what, Shelf s, Look look, float size) {
        page.show(s, "");
        for (int ms = 0; ms < 1_000; ms += 16) {
            assertWithMessage(what + ", the size after " + ms + " ms").that(look.at().getScaleX()).isWithin(0.001f).of(size);
            assertWithMessage(what + ", the focus after " + ms + " ms").that(look.at().isFocused()).isTrue();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
    }

    private void open(Shelf s, int... keys) {
        page.show(s, "");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        press(keys);
    }

    // ------------------------------------------------------------------ the tests
    /** Nothing that the Engine tells of makes the card in the focus smaller, and each card says what is true now. */
    @Test public void theCardInTheFocusDoesNotBlink() throws Exception {
        open(read("p1", "p2", "p3"), KeyEvent.KEYCODE_DPAD_RIGHT);
        Look p2 = () -> card("p2");
        steady("the list is read again", read("p1", "p2", "p3"), p2, StoreStyle.CARD_FOCUS);
        for (int percent : new int[] {0, 1, 50}) {
            steady("another one is fetched", read(Set.of(), downloading("p1", percent), "p1", "p2", "p3"), p2, StoreStyle.CARD_FOCUS);
            assertThat(words(card("p1"))).containsExactly("Module p1", percent + " of 100").inOrder();
            steady("it is fetched", read(Set.of(), downloading("p2", percent), "p1", "p2", "p3"), p2, StoreStyle.CARD_FOCUS);
            assertThat(words(card("p2"))).containsExactly("Module p2", percent + " of 100").inOrder();
            assertThat(words(card("p1"))).containsExactly("Module p1", "store_card_available").inOrder();
        }
        card("p2").performClick();
        assertWithMessage("OK opens what the card shows now").that(opened).containsExactly("p2 DOWNLOADING");
    }

    /** Cards that come and go around the one in the focus: it goes to its new place and keeps the focus. When it goes itself, its neighbour has the focus. */
    @Test public void cardsComeAndGo() throws Exception {
        open(read("p2", "p4"));
        Look p2 = () -> card("p2");
        assertThat(card("p2").isFocused()).isTrue();
        int first = card("p2").getLeft();
        steady("one more before it", read("p1", "p2", "p4"), p2, StoreStyle.CARD_FOCUS);
        assertThat(card("p1").getLeft()).isEqualTo(first);
        assertThat(card("p2").getLeft()).isGreaterThan(first);
        steady("four rows, and it stands in the last", read("p0", "p00", "p01", "p02", "p03", "p04", "p05", "p06", "p07", "p2"), p2, StoreStyle.CARD_FOCUS);
        assertThat(card("p2").getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(card("p0").getVisibility()).isEqualTo(View.INVISIBLE);
        steady("it is alone", read("p2"), p2, StoreStyle.CARD_FOCUS);
        assertThat(all(page, CardView.class, new ArrayList<>())).hasSize(1);
        open(read("p5"));
        assertThat(card("p5").isFocused()).isTrue();
    }

    /** The same for a tab in the focus, whose number changes, and when another tab comes or goes. When it goes itself, the first one has the focus. */
    @Test public void theTabInTheFocusDoesNotBlink() throws Exception {
        open(read("p1", "s1"), KeyEvent.KEYCODE_DPAD_UP);
        steady("one more", read("p1", "p2", "s1"), () -> tab(ALL), Theme.Focus.BUTTON);
        assertThat(words(tab(ALL))).containsExactly(ALL, "3").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT);
        steady("one more for the sound", read("p1", "p2", "s1", "s2"), () -> tab(SOUND), Theme.Focus.BUTTON);
        assertThat(words(tab(SOUND))).containsExactly(SOUND, "2").inOrder();
        assertThat(all(page, CardView.class, new ArrayList<>())).hasSize(2);
        int left = tab(SOUND).getLeft();
        steady("an update waits", read(Set.of("p1"), Map.of(), "p1", "p2", "s1", "s2"), () -> tab(SOUND), Theme.Focus.BUTTON);
        assertThat(tabs()).containsExactly(ALL, UPDATES, PICTURE, SOUND).inOrder();
        assertThat(words(tab(UPDATES))).containsExactly(UPDATES, "1").inOrder();
        assertThat(tab(SOUND).getLeft()).isGreaterThan(left);
        steady("it is fetched", read(Set.of("p1"), downloading("p1", 0), "p1", "p2", "s1", "s2"), () -> tab(SOUND), Theme.Focus.BUTTON);
        assertThat(tabs()).containsExactly(ALL, PICTURE, SOUND).inOrder();
        assertThat(tab(SOUND).getLeft()).isEqualTo(left);
        open(read(Set.of("p1"), Map.of(), "p1", "p2", "s1", "s2"), KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(tab(UPDATES).isFocused()).isTrue();
        open(read("p1", "p2", "s1", "s2"));
        assertThat(tab(ALL).isFocused()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(tab(SOUND).isFocused()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        card("s1").performClick();
        assertThat(opened).containsExactly("s1 AVAILABLE");
    }
}
