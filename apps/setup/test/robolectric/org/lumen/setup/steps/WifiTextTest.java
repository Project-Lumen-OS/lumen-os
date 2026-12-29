// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.net.wifi.WifiConfiguration;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;

import java.io.File;
import java.time.Duration;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.setup.R;
import org.lumen.setup.SetupActivity;
import org.lumen.setup.net.WifiAttempt;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.ui.Field;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** What a keyboard types into the name and the password of a network arrives at Android as it was typed, with every space. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "en-w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class WifiTextTest {
    private Map<String, String> texts;
    private SetupActivity a;
    private NetworkStep step;

    @Before
    public void theNetworkStep() throws Exception {
        NamedResources.use(R.class);
        texts = AppTexts.shown("", new File(System.getProperty("shared.res")), new File(System.getProperty("setup.res")));
        NamedResources.texts(texts);
        a = Robolectric.buildActivity(SetupActivity.class).setup().get();
        idle(500);
        a.goTo(NetworkStep.ID);
        idle(600);
        step = (NetworkStep) a.current();
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private ViewGroup page() { return a.findViewById(android.R.id.content); }

    /** The password page of the network Home, after a wrong try with {@code wrong} (null: before the first). */
    private Field password(String wrong) {
        WifiUtil.Ap home = new WifiUtil.Ap("Home");
        home.sec = WifiUtil.SEC_PSK;
        ReflectionHelpers.callInstanceMethod(step, "showPassword", ClassParameter.from(WifiUtil.Ap.class, home),
                ClassParameter.from(String.class, wrong == null ? null : texts.get("net_wrong_password")), ClassParameter.from(String.class, wrong));
        idle(600);
        return (Field) page().findFocus();
    }

    /** One key after the other, as a keyboard does it. */
    private static InputConnection type(Field f, String keys) {
        InputConnection ic = f.onCreateInputConnection(new EditorInfo());
        for (String key : keys.split("")) {
            ic.commitText(key, 1);
            idle(20);
        }
        return ic;
    }

    private void press(String words) {
        for (TextView v : Legible.texts(page())) {
            if (!words.contentEquals(v.getText())) continue;
            View x = v;
            while (!x.isClickable()) x = (View) x.getParent();
            x.performClick();
            idle(20);
            return;
        }
        throw new AssertionError("nothing says " + words);
    }

    private static String drawn(Field f) { return f.getLayout().getText().toString(); }

    @Test
    public void aPasswordKeepsItsSpaces() {
        type(password(null), " my home  wifi ");
        press(texts.get("net_connect"));
        WifiAttempt tried = step.mJoin.now();
        assertThat(tried.password).isEqualTo(" my home  wifi ");
        for (int sec : new int[] {WifiUtil.SEC_PSK, WifiUtil.SEC_SAE}) {
            WifiConfiguration c = WifiUtil.config(tried.ssid, sec, tried.password, false);
            assertThat(c.preSharedKey).isEqualTo("\" my home  wifi \"");
        }
    }

    /** Eight spaces are a password too, and a shown one has a sign for each: before, nobody could tell whether the key had done anything. */
    @Test
    public void aShownSpaceCanBeSeen() {
        Field f = password(null);
        type(f, "a b        c");
        assertThat(drawn(f)).doesNotContain("a");
        press(texts.get("net_show_password"));
        assertThat(drawn(f)).isEqualTo("a\u2423b\u2423\u2423\u2423\u2423\u2423\u2423\u2423\u2423c");
        assertThat(f.getSelectionEnd()).isEqualTo(f.length());
        press(texts.get("net_show_password"));
        assertThat(drawn(f)).doesNotContain("\u2423");
        press(texts.get("net_connect"));
        assertThat(step.mJoin.now().password).isEqualTo("a b        c");
    }

    /** A space at an end of the name belongs to it. Without it there is no such network, and nobody could join it. */
    @Test
    public void theNameOfAHiddenNetworkKeepsItsSpaces() {
        step.showManual();
        idle(600);
        Field name = (Field) page().findFocus();
        type(name, " Our home ");
        assertThat(drawn(name)).isEqualTo("\u2423Our\u2423home\u2423");
        press(texts.get("net_security"));
        press(texts.get("net_connect"));
        assertThat(step.mJoin.now().ssid).isEqualTo(" Our home ");
        assertThat(WifiUtil.config(" Our home ", WifiUtil.SEC_OPEN, null, true).SSID).isEqualTo("\" Our home \"");
    }

    /** A name has 32 bytes, and a letter of another alphabet takes more than one. */
    @Test
    public void theLongestName() {
        assertThat(WifiUtil.name("")).isFalse();
        assertThat(WifiUtil.name(" ")).isTrue();
        assertThat(WifiUtil.name("x".repeat(32))).isTrue();
        assertThat(WifiUtil.name("x".repeat(33))).isFalse();
        assertThat(WifiUtil.name("д".repeat(16))).isTrue();
        assertThat(WifiUtil.name("д".repeat(17))).isFalse();
    }

    /** The password was refused, for the space in it was forgotten: the cursor goes there, and the space is all that comes. */
    @Test
    public void aForgottenSpaceIsPutIntoAWrongPassword() {
        for (boolean shown : new boolean[] {false, true}) {
            Field f = password("myhome12");
            if (shown) press(texts.get("net_show_password"));
            assertWithMessage("marked, shown: " + shown).that(f.getSelectionStart() + " " + f.getSelectionEnd()).isEqualTo("0 8");
            InputConnection ic = f.onCreateInputConnection(new EditorInfo());
            for (int at : new int[] {0, 1, 2}) {
                ic.setSelection(at, at);
                idle(20);
            }
            assertThat(f.getSelectionEnd()).isEqualTo(2);
            type(f, " ");
            assertThat(f.getText().toString()).isEqualTo("my home12");
        }
    }

    /** A keyboard that puts the cursor to the end when it opens has not chosen a place: the first key still begins a new password. */
    @Test
    public void aWrongPasswordIsStillReplacedByTheFirstKey() {
        Field f = password("myhome12");
        f.onCreateInputConnection(new EditorInfo()).setSelection(8, 8);
        idle(20);
        assertThat(f.getSelectionStart()).isEqualTo(0);
        type(f, "a b");
        assertThat(f.getText().toString()).isEqualTo("a b");
    }
}
