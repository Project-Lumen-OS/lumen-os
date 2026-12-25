// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

/** The question card with the keys of the remote: BACK never does what was asked for, and nothing is lost by a double OK. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NoVirtualDevices.class)
public final class AskTest {
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER, BACK = KeyEvent.KEYCODE_BACK, LEFT = KeyEvent.KEYCODE_DPAD_LEFT,
            RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;

    private final List<String> did = new ArrayList<>();
    private Activity screen;
    private Button below;

    @Before
    public void aScreenWithAButton() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        screen = Robolectric.buildActivity(Activity.class).setup().get();
        below = new Button(screen);
        below.setFocusableInTouchMode(true);
        screen.setContentView(below);
        below.requestFocus();
        idle(0);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private static void press(Ask ask, int... keys) {
        for (int k : keys) {
            View window = ask.getRootView();
            if (!window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, k))) {
                View from = window.findFocus(), next = from == null ? null : from.focusSearch(k == LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
                if (next != null && (k == LEFT || k == RIGHT)) next.requestFocus();
            }
            window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, k));
            idle(500);
        }
    }

    private static String focus(Ask ask) {
        View f = ask.findFocus();
        return f instanceof TextView ? ((TextView) f).getText().toString() : null;
    }

    private static List<TextView> texts(View v) {
        List<TextView> out = new ArrayList<>();
        if (v instanceof TextView && v.isShown()) out.add((TextView) v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) out.addAll(texts(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    private static List<String> words(View v) {
        List<String> out = new ArrayList<>();
        for (TextView t : texts(v)) out.add(t.getText().toString());
        return out;
    }

    private Ask dialog(boolean loss) {
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        ask.question("Delete film.mkv?", "This cannot be undone.", "Delete", "Cancel", loss, yes -> did.add(yes ? "yes" : "no"));
        ask.whenClosed(() -> did.add("closed"));
        AskDialog.show(screen, ask);
        idle(500);
        return ask;
    }

    // ------------------------------------------------------------------ a question
    @Test
    public void aLossStartsOnTheSafeAnswer() {
        Ask ask = dialog(true);
        assertThat(focus(ask)).isEqualTo("Cancel");
        press(ask, OK);
        assertThat(did).containsExactly("closed", "no").inOrder();
    }

    @Test
    public void aLossIsConfirmedOnPurpose() {
        Ask ask = dialog(true);
        press(ask, RIGHT);
        assertThat(focus(ask)).isEqualTo("Delete");
        press(ask, OK);
        assertThat(did).containsExactly("closed", "yes").inOrder();
    }

    @Test
    public void anyOtherQuestionStartsOnYes() {
        assertThat(focus(dialog(false))).isEqualTo("Delete");
    }

    /** After a finger or a mouse a button takes no focus by itself, and a remote would press nothing. */
    @Test
    public void aCardThatComesUpInTouchModeHasItsFocus() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
        assertThat(focus(dialog(true))).isEqualTo("Cancel");
    }

    @Test
    public void backIsTheSafeAnswerWhereverTheFocusIs() {
        Ask ask = dialog(false);
        press(ask, BACK);
        assertThat(did).containsExactly("closed", "no").inOrder();
        assertThat(ask.shown()).isFalse();
    }

    /** The key that opened the card is still down when it comes up, or Android took the key away: that is no answer. */
    @Test
    public void halfABackIsNoAnswer() {
        Ask ask = dialog(false);
        ask.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, BACK));
        ask.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, BACK));
        ask.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_UP, BACK, 0, 0, 0, 0, KeyEvent.FLAG_CANCELED));
        assertThat(did).isEmpty();
        assertThat(ask.shown()).isTrue();
    }

    @Test
    public void theWindowGoesWithTheCard() {
        Ask ask = dialog(true);
        Dialog window = ShadowDialog.getLatestDialog();
        assertThat(window.isShowing()).isTrue();
        ask.hide();
        idle(0);
        assertThat(window.isShowing()).isFalse();
        assertThat(did).containsExactly("closed");
    }

    /** Two long answers do not fit side by side: they stand one over the other, inside the card. */
    @Test
    public void longAnswersStayInsideTheCard() {
        Ask ask = new Ask(screen, LumenTheme.DARK);
        String yes = "Alles löschen und Lumen OS jetzt installieren", no = "Nicht jetzt, später noch einmal nachfragen";
        ask.confirmLoss("?", null, yes, no, () -> { });
        AskDialog.show(screen, ask);
        idle(500);
        Rect card = new Rect();
        ask.getChildAt(0).getGlobalVisibleRect(card);
        int seen = 0;
        for (TextView t : texts(ask)) {
            if (!(t instanceof PillButton)) continue;
            Rect r = new Rect();
            t.getGlobalVisibleRect(r);
            assertThat(card.contains(r)).isTrue();
            assertThat(t.getLayout().getEllipsisCount(0)).isEqualTo(0);
            seen++;
        }
        assertThat(seen).isEqualTo(2);
        assertThat(focus(ask)).isEqualTo(no);
    }

    // ------------------------------------------------------------------ what is drawn
    private static Bitmap drawn(Ask ask) {
        Bitmap b = Bitmap.createBitmap(ask.getWidth(), ask.getHeight(), Bitmap.Config.ARGB_8888);
        ask.draw(new Canvas(b));
        return b;
    }

    /** Nobody presses a button that only looks chosen. */
    @Test
    public void onlyTheButtonWithTheFocusIsFilled() {
        for (boolean loss : new boolean[] {true, false}) {
            Ask ask = dialog(loss);
            Bitmap b = drawn(ask);
            int filled = 0;
            for (TextView t : texts(ask)) {
                if (!(t instanceof PillButton)) continue;
                Rect r = new Rect();
                t.getGlobalVisibleRect(r);
                boolean full = b.getPixel(r.left + 12, r.centerY()) == LumenTheme.LIGHT.focus;
                assertThat(full).isEqualTo(t.isFocused());
                if (full) filled++;
            }
            assertThat(filled).isEqualTo(1);
            ask.hide();
        }
    }

    @Test
    public void aNewScreenStartsOnItsMainButtonAndNeverOnALoss() {
        PillButton later = button(PillButton.Role.SECONDARY), restart = button(PillButton.Role.PRIMARY), cancel = button(PillButton.Role.DESTRUCTIVE);
        assertThat(PillButton.first(List.of(later, restart, cancel))).isSameInstanceAs(restart);
        assertThat(PillButton.first(List.of(cancel, later))).isSameInstanceAs(later);
        assertThat(PillButton.first(List.of(cancel))).isNull();
    }

    private PillButton button(PillButton.Role role) { return new PillButton(screen, LumenTheme.LIGHT, "x", role); }

    // ------------------------------------------------------------------ a list
    @Test
    public void aListStartsOnTheCurrentChoiceAndScrollsToIt() {
        List<Ask.Choice> all = new ArrayList<>();
        for (int i = 0; i < 60; i++) all.add(new Ask.Choice("Zone " + i));
        all.get(40).current();
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        ask.choose("Time zone", null, all, "Cancel", n -> did.add("zone " + n));
        AskDialog.show(screen, ask);
        idle(500);
        View row = ask.findFocus();
        assertThat(((PaneRow) row).title().toString()).isEqualTo("Zone 40");
        Rect card = new Rect(), seen = new Rect();
        ask.getChildAt(0).getGlobalVisibleRect(card);
        assertThat(row.getGlobalVisibleRect(seen)).isTrue();
        assertThat(card.contains(seen)).isTrue();
        assertThat(card.bottom).isLessThan(ask.getHeight());
        press(ask, OK);
        assertThat(did).containsExactly("zone 40");
        assertThat(ask.shown()).isFalse();
    }

    @Test
    public void theArrowsStayOnTheCard() {
        FrameLayout page = new FrameLayout(screen);
        Button behind = new Button(screen);
        page.addView(behind, new FrameLayout.LayoutParams(100, 100, android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL));
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        page.addView(ask);
        screen.setContentView(page);
        ask.confirmLoss("Delete?", null, "Delete", "Cancel", () -> { });
        idle(500);
        press(ask, LEFT, LEFT);
        assertThat(focus(ask)).isEqualTo("Cancel");
        assertThat(behind.isFocused()).isFalse();
    }

    @Test
    public void aLongTextStaysInsideTheCard() {
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        ask.read("GPL-3.0.txt", "A line of a licence\n".repeat(400), true, "Close");
        AskDialog.show(screen, ask);
        idle(500);
        Rect card = new Rect();
        ask.getChildAt(0).getGlobalVisibleRect(card);
        assertThat(card.bottom).isLessThan(ask.getHeight());
        Bitmap b = drawn(ask);
        for (int x = card.left; x < card.right; x++) assertThat(b.getPixel(x, card.bottom + 20)).isEqualTo(b.getPixel(1, 1));
    }

    // ------------------------------------------------------------------ typed values
    @Test
    public void anErrorKeepsTheCardAndWhatWasTyped() {
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        ask.form("Fixed code", null, new Ask.Field[] {new Ask.Field(null, "12", "4 digits").max(4)}, "OK", "Cancel", v -> {
            if (v[0].length() != 4) return "Enter exactly 4 digits";
            did.add(v[0]);
            ask.hide();
            return null;
        });
        AskDialog.show(screen, ask);
        idle(500);
        EditText field = (EditText) ask.findFocus();
        PillButton ok = (PillButton) texts(ask).stream().filter(t -> t instanceof PillButton && t.getText().toString().equals("OK")).findFirst().get();
        ok.performClick();
        assertThat(ask.shown()).isTrue();
        assertThat(words(ask)).contains("Enter exactly 4 digits");
        assertThat(field.getText().toString()).isEqualTo("12");
        field.setText("123456");
        ok.performClick();
        assertThat(did).containsExactly("1234");
        assertThat(ask.shown()).isFalse();
    }

    // ------------------------------------------------------------------ a job
    @Test
    public void backStopsAJobOnceAndTheCardWaitsForItsEnd() {
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        ask.progress("Copying", "Cancel", () -> did.add("stop"));
        AskDialog.show(screen, ask);
        idle(500);
        press(ask, BACK, BACK, OK);
        assertThat(did).containsExactly("stop");
        assertThat(ask.busy()).isTrue();
        ask.hide();
        assertThat(ask.busy()).isFalse();
    }

    // ------------------------------------------------------------------ on a page
    @Test
    public void onAPageTheFocusGoesBackToWhereItWas() {
        FrameLayout page = new FrameLayout(screen);
        screen.setContentView(page);
        page.addView(below);
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        ask.whenLost(() -> did.add("lost"));
        page.addView(ask);
        below.requestFocus();
        ask.confirm("Unpack?", null, "Unpack", "Cancel", () -> did.add("yes"));
        idle(500);
        assertThat(ask.owns(page.getRootView().findFocus())).isTrue();
        press(ask, BACK);
        assertThat(below.isFocused()).isTrue();
        assertThat(did).isEmpty();
        ask.confirm("Unpack?", null, "Unpack", "Cancel", () -> did.add("yes"));
        idle(500);
        page.removeView(below);
        press(ask, OK);
        assertThat(did).containsExactly("lost", "yes").inOrder();
    }

    // ------------------------------------------------------------------ over any app
    @Test
    public void overAnAppAQuestionTakesTheKeysAndACodeDoesNot() {
        Ask ask = AskWindow.card(RuntimeEnvironment.getApplication());
        ask.question("Phone wants to show its screen", null, "Allow", "Decline", false, yes -> did.add(yes ? "yes" : "no"));
        assertThat(AskWindow.show(ask, "test", true)).isTrue();
        idle(500);
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) ask.getLayoutParams();
        assertThat(lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).isEqualTo(0);
        assertThat(lp.type).isEqualTo(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        assertThat(focus(ask)).isEqualTo("Allow");
        press(ask, LEFT, OK);
        assertThat(did).containsExactly("no");
        assertThat(ask.isAttachedToWindow()).isFalse();

        Ask code = AskWindow.card(RuntimeEnvironment.getApplication());
        code.code("Enter this code on Phone", "12345678");
        assertThat(AskWindow.show(code, "test", false)).isTrue();
        idle(500);
        lp = (WindowManager.LayoutParams) code.getLayoutParams();
        assertThat(lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).isNotEqualTo(0);
        assertThat(words(code)).containsExactly("Enter this code on Phone", "1234 5678").inOrder();
        code.hide();
        assertThat(code.isAttachedToWindow()).isFalse();
    }

    @Test
    public void theTextIsAsLargeAsTheUserWantsIt() {
        float normal = title();
        RuntimeEnvironment.setFontScale(1.3f);
        screen = Robolectric.buildActivity(Activity.class).setup().get();
        assertThat(title()).isGreaterThan(normal);                  // by how much is Android's curve for large text
    }

    private float title() {
        Ask ask = new Ask(screen, LumenTheme.LIGHT);
        ask.confirm("Unpack?", null, "Unpack", "Cancel", () -> { });
        return ((TextView) ((ViewGroup) ask.getChildAt(0)).getChildAt(0)).getTextSize();
    }
}
