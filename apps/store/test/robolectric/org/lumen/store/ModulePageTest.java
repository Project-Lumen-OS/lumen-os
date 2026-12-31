// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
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
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The page of a module while the Store works. It is shown again with everything that the Engine tells of, and the button in the focus keeps the focus and its size in every frame.
 * Everything else on it is as on a page that is opened now.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ModulePageTest {
    private static final String KEY = "a".repeat(64), UPDATE = "store_state_update", AGAIN = "store_action_retry", OFF = "lumen_turn_off", REMOVE = "store_action_remove",
            BACK = "lumen_back", CANCEL = "lumen_cancel";

    private final List<String> pressed = new ArrayList<>();
    /** The picture of the module, null until it has arrived. */
    private Bitmap art;
    private final PassportView.Extras extras = new PassportView.Extras() {
        @Override public Bitmap art(Catalog.Art a) { return art; }

        @Override public boolean coreRows() { return false; }

        @Override public Released released(Access.Offer o) { return null; }
    };
    /** The window of the page, and one for a page that is only opened to be compared with it: there it takes no focus away. */
    private Activity screen, beside;
    private DetailView page;

    @Before public void names() {
        NamedResources.use(R.class);
        NamedResources.texts(Map.of("store_state_downloading", "%1$d of 100"));
        screen = Robolectric.buildActivity(Activity.class).setup().get();
        beside = Robolectric.buildActivity(Activity.class).setup().get();
    }

    // ------------------------------------------------------------------ what the Engine has
    /** The module as the Store reads it each time, all of it anew: version {@code have} is installed, the list has {@code offered}, and {@code op} runs. */
    private static Card card(int have, int offered, Card.Op op) throws Exception {
        Catalog.Module m = Catalog.parse("{\"format\": 4, \"serial\": 1, \"modules\": [{\"id\": \"sample\", \"package\": \"org.lumen.module.sample\", \"kind\": \"module\""
                + ", \"level\": \"optional\", \"name\": {\"en\": \"Sample\"}, \"builds\": [{\"version_code\": " + offered + ", \"version_name\": \"" + offered
                + ".0\", \"url\": \"https://store.invalid/sample.apk\", \"sha256\": \"" + String.valueOf(offered).repeat(64) + "\", \"size\": 9, \"signer\": \"" + KEY
                + "\", \"models\": [\"*\"], \"min_os\": \"1.0.10\", \"min_os_code\": 1}]}]}", KEY).modules.get(0);
        return new Card(Access.decide(m, new Access.Unit("g0111", 1, 1), new Access.Installed(true, have, Set.of(KEY), false), KEY), have + ".0", op);
    }

    // ------------------------------------------------------------------ what is on the page
    private DetailView page(Card c) { return new DetailView(screen, LumenTheme.DARK, "en", c, extras, (a, now) -> pressed.add(a + " " + now.offer.build.versionName)); }

    private static void pass(int ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void open(Card c) {
        page = page(c);
        screen.setContentView(page);
        pass(1_000);
    }

    private List<String> buttons() {
        List<String> out = new ArrayList<>();
        for (PillButton b : FrontPageTest.all(page, PillButton.class, new ArrayList<>())) out.add(b.getText().toString());
        return out;
    }

    private PillButton button(String name) {
        for (PillButton b : FrontPageTest.all(page, PillButton.class, new ArrayList<>())) if (b.getText().toString().equals(name)) return b;
        throw new AssertionError("no button " + name + " but " + buttons());
    }

    private void focus(String name) {
        button(name).requestFocus();
        pass(1_000);
        inFocus("before", name);
    }

    private void inFocus(String when, String name) {
        assertWithMessage(when + ": the focus on " + name).that(button(name).isFocused()).isTrue();
        assertWithMessage(when + ": the size of " + name).that(button(name).getScaleX()).isWithin(0.001f).of(Theme.Focus.BUTTON);
    }

    /** What stands on {@code p}, in its order and each in its place. */
    private static List<String> drawn(DetailView p) {
        p.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
        p.layout(0, 0, 1920, 1080);
        List<String> out = new ArrayList<>();
        for (View v : FrontPageTest.all(p, View.class, new ArrayList<>())) {
            Rect at = new Rect(v.getLeft(), v.getTop(), v.getRight(), v.getBottom());
            // from its parent on: a button scrolls its own words to the middle, and only when it is drawn for the first time
            if (v != p) p.offsetDescendantRectToMyCoords((View) v.getParent(), at);
            out.add(v.getClass().getSimpleName() + " " + at.toShortString() + (v instanceof TextView t ? " " + t.getText() : "") + (v instanceof PillButton b ? " " + b.role : ""));
        }
        return out;
    }

    /** The page is shown with {@code now}, and looks like one that is opened with it. */
    private void show(Card now) {
        page.show(now);
        DetailView opened = page(now);
        beside.setContentView(opened);
        assertThat(drawn(page)).isEqualTo(drawn(opened));
    }

    /** The same, and {@code button} has the focus and its size from the first frame on, for a second. */
    private void steady(String what, Card now, String button) {
        page.show(now);
        for (int ms = 0; ms < 1_000; ms += 16) {
            inFocus(what + ", after " + ms + " ms", button);
            pass(16);
        }
        show(now);
        inFocus(what, button);
    }

    // ------------------------------------------------------------------ the tests
    /** While another module is fetched, the list is read again or a picture arrives, nothing is different for the button in the focus, whichever it is. */
    @Test public void theButtonInTheFocusDoesNotBlink() throws Exception {
        open(card(1, 2, null));
        assertThat(buttons()).containsExactly(UPDATE, OFF, REMOVE).inOrder();
        inFocus("a new page", UPDATE);
        for (String button : List.of(REMOVE, OFF, UPDATE)) {
            art = null;
            focus(button);
            steady("the list is read again", card(1, 2, null), button);
            art = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
            steady("its picture is there", card(1, 2, null), button);
            assertThat(FrontPageTest.all(page, ArtView.class, new ArrayList<>())).hasSize(1);
        }
    }

    /** An update is found while the page is open: its button comes before the others and does not take the focus. When the button in the focus goes, the first one has it. */
    @Test public void aButtonComesAndGoes() throws Exception {
        for (String button : List.of(OFF, REMOVE)) {
            open(card(2, 2, null));
            assertThat(buttons()).containsExactly(OFF, REMOVE).inOrder();
            focus(button);
            steady("an update is found", card(2, 3, null), button);
            assertThat(buttons()).containsExactly(UPDATE, OFF, REMOVE).inOrder();
            steady("it is taken back", card(2, 2, null), button);
            assertThat(buttons()).containsExactly(OFF, REMOVE).inOrder();
        }
        show(card(2, 3, null));
        focus(UPDATE);
        show(card(2, 2, null));
        pass(1_000);
        inFocus("the update is gone", OFF);
    }

    /** An update from its button to its end, with the steps in between. */
    @Test public void anUpdateRuns() throws Exception {
        open(card(1, 2, null));
        show(card(1, 2, Card.Op.downloading(0)));
        pass(1_000);
        assertThat(buttons()).containsExactly(BACK, CANCEL).inOrder();
        inFocus("it has begun", BACK);
        focus(CANCEL);
        for (int percent : new int[] {1, 50}) steady(percent + " per cent", card(1, 2, Card.Op.downloading(percent)), CANCEL);
        focus(BACK);
        steady("it is installed", card(1, 2, Card.Op.installing()), BACK);
        assertThat(buttons()).containsExactly(BACK);
        show(card(1, 2, Card.Op.failed(Card.Why.INSTALL)));
        pass(1_000);
        assertThat(buttons()).containsExactly(AGAIN, OFF, REMOVE).inOrder();
        inFocus("it has failed", AGAIN);
        show(card(1, 2, Card.Op.installing()));
        show(card(2, 2, null));
        pass(1_000);
        assertThat(buttons()).containsExactly(OFF, REMOVE).inOrder();
        inFocus("it is there", OFF);
    }

    private void key(int action) { page.dispatchKeyEvent(new KeyEvent(action, KeyEvent.KEYCODE_DPAD_CENTER)); }

    /** OK that is held down while the page is shown again still counts, but not for a build that has come in the meantime. */
    @Test public void aPressIsForTheBuildThatItBeganOn() throws Exception {
        open(card(1, 2, null));
        key(KeyEvent.ACTION_DOWN);
        show(card(1, 2, null));
        key(KeyEvent.ACTION_UP);
        assertThat(pressed).containsExactly("UPDATE 2.0");
        key(KeyEvent.ACTION_DOWN);
        show(card(1, 3, null));
        key(KeyEvent.ACTION_UP);
        assertWithMessage("nobody has seen version 3 before he pressed").that(pressed).containsExactly("UPDATE 2.0");
        key(KeyEvent.ACTION_DOWN);
        key(KeyEvent.ACTION_UP);
        assertThat(pressed).containsExactly("UPDATE 2.0", "UPDATE 3.0").inOrder();
    }
}
