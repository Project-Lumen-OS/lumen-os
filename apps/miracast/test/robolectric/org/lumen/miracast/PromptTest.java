// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.text.Layout;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.PillButton;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** A phone wants to show its screen: it gets one answer, whatever the user does or does not do. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class PromptTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final List<Boolean> answers = new ArrayList<>();
    private PromptOverlay prompt;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        prompt = new PromptOverlay(app);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private Ask card() { return ReflectionHelpers.getField(prompt, "shown"); }

    private void press(int key) {
        View window = card();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        idle(500);
    }

    private static List<TextView> texts(View v) {
        List<TextView> out = new ArrayList<>();
        if (v instanceof TextView && v.isShown()) out.add((TextView) v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) out.addAll(texts(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    @Test
    public void okAllowsAndBackDeclines() {
        prompt.ask("Pixel", answers::add);
        idle(500);
        assertThat(prompt.asking()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(answers).containsExactly(true);
        prompt.ask("Pixel", answers::add);
        idle(500);
        press(KeyEvent.KEYCODE_BACK);
        assertThat(answers).containsExactly(true, false).inOrder();
        assertThat(prompt.asking()).isFalse();
        assertThat(card()).isNull();
    }

    @Test
    public void nobodyAnswersForHalfAMinute() {
        prompt.ask("Pixel", answers::add);
        Ask card = card();
        idle(29_000);
        assertThat(answers).isEmpty();
        idle(1_500);
        assertThat(answers).containsExactly(false);
        assertThat(card.isAttachedToWindow()).isFalse();
        assertThat(prompt.lastHow()).contains("30 s");
    }

    @Test
    public void anotherPhoneOrTheEndOfTheReceiverAnswersTheFirstOne() {
        prompt.ask("Pixel", answers::add);
        prompt.ask("Galaxy", allow -> answers.add(allow));
        assertThat(answers).containsExactly(false);
        assertThat(prompt.asking()).isTrue();
        prompt.hide();
        assertThat(answers).containsExactly(false, false);
        idle(60_000);
        assertThat(answers).hasSize(2);
    }

    @Test
    public void thePinStaysLongEnoughToTypeIt() {
        prompt.showPin("Pixel", "12345670");
        Ask card = card();
        List<String> words = new ArrayList<>();
        for (TextView t : texts(card)) words.add(t.getText().toString());
        assertThat(words).contains("1234 5670");
        idle(89_000);
        assertThat(card.isAttachedToWindow()).isTrue();
        idle(1_500);
        assertThat(card.isAttachedToWindow()).isFalse();
    }

    /** The two halves of the number would change their places, and the phone would refuse what the user types. */
    @Test
    public void thePinReadsTheSameWayInArabic() {
        RuntimeEnvironment.setQualifiers("ar-w1920dp-h1080dp-mdpi");
        prompt.showPin("Pixel", "12345670");
        idle(500);
        List<Integer> direction = new ArrayList<>();
        for (TextView t : texts(card())) if (t.getText().toString().equals("1234 5670")) direction.add(t.getLayout().getParagraphDirection(0));
        assertThat(direction).containsExactly(Layout.DIR_LEFT_TO_RIGHT);
    }

    /** The whole question can be read, and both answers are on the card, in every language. */
    @Test
    public void everyLanguageFits() throws Exception {
        File res = new File(System.getProperty("miracast.res"));
        List<String> languages = AppTexts.languages(res, "strings.xml");
        assertThat(languages).hasSize(18);
        for (String language : languages) {
            Map<String, String> t = AppTexts.of(res, "strings.xml", language);
            RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-w1920dp-h1080dp-mdpi");
            NamedResources.use(R.class);
            NamedResources.texts(t);
            prompt.ask("Galaxy S26 Ultra", answers::add);
            idle(500);
            Rect card = new Rect(), r = new Rect();
            assertThat(card().getChildAt(0).getGlobalVisibleRect(card)).isTrue();
            int answersSeen = 0;
            for (TextView v : texts(card())) {
                String what = language + ": " + v.getText();
                assertWithMessage(what).that(v.getGlobalVisibleRect(r) && card.contains(r)).isTrue();
                assertWithMessage(what).that(v.getLayout().getEllipsisCount(v.getLineCount() - 1)).isEqualTo(0);
                if (v instanceof PillButton) answersSeen++;
            }
            assertWithMessage(language).that(answersSeen).isEqualTo(2);
            prompt.hide();
        }
    }
}
