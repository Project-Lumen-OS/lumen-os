// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.projector.hal.Hal;
import org.lumen.projector.panel.Mt9681EyeRows;
import org.lumen.projector.panel.Mt9681Features;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.PaneRow;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The switch of the eye protection over LumenEyeGuard's cover, with the keys of the remote and a vendor that records its calls:
 * nothing is sent before the answer, and the protection goes off only after Turn off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class EyeCardTest {
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER, BACK = KeyEvent.KEYCODE_BACK;
    private static final List<String> SWITCH = List.of("off", "on"), MODES = List.of("off", "follow", "rest");
    /** 61, the property of the stock, 127, 62: a write of the switch. */
    private static final String[] OFF = {"set switch false", "persist.sys.humandetect.enable=false", "mode", "switch", "sys.lumen.eye=0"},
            ON = {"set switch true", "persist.sys.humandetect.enable=true", "mode", "switch", "sys.lumen.eye=1"};

    private final List<String> sent = new ArrayList<>(), written = new ArrayList<>();
    private boolean on = true, answers = true, takes = true, closed;
    private int mode = Hal.EYE_MODE_FOLLOW;
    private Ask ask;
    /** What waits for the vendor, null when it answers at once. */
    private List<Runnable> waiting;

    private final Hal vendor = (Hal) Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {Hal.class}, (p, m, a) -> {
        if (!answers) throw new IllegalStateException("no answer");
        switch (m.getName()) {
            case "eyeSwitch": sent.add("switch"); return on;
            case "eyeMode": sent.add("mode"); return mode;
            case "eyeSwitchSet":
                sent.add("set switch " + a[0]);
                if (takes) on = (Boolean) a[0];
                return true;
            case "eyeModeSet":
                sent.add("set mode " + a[0]);
                if (takes) mode = (Integer) a[0];
                return true;
            default: throw new AssertionError("no call of the eye protection: " + m.getName());
        }
    });

    @Before public void aRemote() {
        NamedResources.use(R.class);
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** {@code options}: the eye row of the model's menu. */
    private void open(List<String> options) {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        ask = new Ask(a, LumenTheme.DARK);
        a.setContentView(ask);
        Executor hal = r -> { if (waiting == null) r.run(); else waiting.add(r); }, main = new Handler(Looper.getMainLooper())::post;
        Mt9681EyeRows eye = new Mt9681Features(vendor, null, null, null, null, null, null, null, (k, v) -> sent.add(k + "=" + v), "G0111", "", hal, main,
                null, options).eye();
        new EyeCard(ask, eye, hal, main, written::add, () -> closed = true).open();
        idle(100);
    }

    private void press(int key) {
        View window = ask.getRootView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        idle(500);
    }

    /** The buttons and the rows of a list. */
    private static List<View> buttons(View v) {
        List<View> out = new ArrayList<>();
        if ((v instanceof TextView || v instanceof PaneRow) && v.isClickable() && v.isShown()) out.add(v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) out.addAll(buttons(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    private static String name(View b) { return (b instanceof PaneRow ? ((PaneRow) b).title() : ((TextView) b).getText()).toString(); }

    private List<String> choices() {
        List<String> out = new ArrayList<>();
        for (View b : buttons(ask)) out.add(name(b));
        return out;
    }

    /** Goes to the button and presses OK. */
    private void choose(String name) {
        for (View b : buttons(ask)) {
            if (!name.equals(name(b))) continue;
            b.requestFocus();
            press(OK);
            return;
        }
        throw new AssertionError("no " + name + " in " + choices());
    }

    private String focus() { return name(ask.findFocus()); }

    // ------------------------------------------------------------------ a model with the switch alone
    @Test public void theCardAsksBeforeAnythingIsSent() {
        open(SWITCH);
        assertThat(sent).containsExactly("switch", "sys.lumen.eye=1").inOrder();
        assertThat(choices()).containsExactly("lumen_cancel", "eye_off_confirm").inOrder();
        assertThat(focus()).isEqualTo("lumen_cancel");
        assertThat(closed).isFalse();
    }

    @Test public void turnOffIsTheStockSequence() {
        open(SWITCH);
        sent.clear();
        choose("eye_off_confirm");
        assertThat(sent).containsExactlyElementsIn(OFF).inOrder();
        assertThat(written).containsExactly("off");
        assertThat(closed).isTrue();
    }

    @Test public void cancelAndBackLeaveTheProtectionOn() {
        for (int key : new int[] {OK, BACK}) {
            open(SWITCH);
            sent.clear();
            press(key);                                                       // the focus is on Cancel
            assertThat(sent).isEmpty();
            assertThat(on).isTrue();
            assertThat(closed).isTrue();
            closed = false;
        }
        assertThat(written).isEmpty();
    }

    @Test public void aSwitchThatIsOffIsOfferedOnAndNoSendsOffAgainAsStock() {
        on = false;
        open(SWITCH);
        sent.clear();
        choose("eye_on_confirm");
        assertThat(sent).containsExactlyElementsIn(ON).inOrder();
        assertThat(written).containsExactly("on");
        on = false;
        open(SWITCH);
        sent.clear();
        press(BACK);
        assertThat(sent).containsExactlyElementsIn(OFF).inOrder();
    }

    /** MIRA and AURA: no row of the eye protection in the menu, but their picture can be covered too. */
    @Test public void aModelWithoutTheRowHasTheSwitch() {
        open(List.of());
        sent.clear();
        choose("eye_off_confirm");
        assertThat(on).isFalse();
        assertThat(sent).containsExactlyElementsIn(OFF).inOrder();
    }

    // ------------------------------------------------------------------ a model with modes
    @Test public void theModesAreListedAndOneOfThemNeedsNoQuestion() {
        open(MODES);
        assertThat(sent).containsExactly("switch", "sys.lumen.eye=1", "mode").inOrder();
        assertThat(choices()).containsExactly("lumen_off", "lumen_m_eye_follow", "lumen_m_eye_rest", "lumen_close").inOrder();
        sent.clear();
        choose("lumen_m_eye_rest");
        assertThat(sent).containsExactly("switch", "sys.lumen.eye=1", "set mode 1", "mode").inOrder();
        assertThat(written).containsExactly("rest");
        assertThat(closed).isTrue();
    }

    @Test public void offAsksOnAModelWithModesToo() {
        open(MODES);
        sent.clear();
        choose("lumen_off");
        assertThat(sent).isEmpty();
        assertThat(closed).isFalse();
        choose("eye_off_confirm");
        assertThat(sent).containsExactlyElementsIn(OFF).inOrder();
        assertThat(closed).isTrue();
    }

    @Test public void theModeThatIsSetAndCloseSendNothing() {
        for (String what : new String[] {"lumen_m_eye_follow", "lumen_close"}) {
            closed = false;
            open(MODES);
            sent.clear();
            choose(what);
            assertThat(sent).isEmpty();
            assertThat(closed).isTrue();
        }
    }

    /** The switch reads on and the mode does not: the protection can still be turned off. */
    @Test public void aModeNobodyKnowsDoesNotHideTheSwitch() {
        mode = 7;
        open(MODES);
        choose("lumen_off");
        choose("eye_off_confirm");
        assertThat(on).isFalse();
    }

    // ------------------------------------------------------------------ a vendor in trouble
    @Test public void withoutAnAnswerNothingIsOffered() {
        answers = false;
        open(SWITCH);
        assertThat(ask.shown()).isFalse();
        assertThat(sent).isEmpty();
        assertThat(closed).isTrue();
    }

    @Test public void aRefusedWriteIsNoChange() {
        takes = false;
        open(SWITCH);
        choose("eye_off_confirm");
        assertThat(written).isEmpty();
        assertThat(closed).isTrue();
    }

    @Test public void aVendorThatHangsCanBeLeft() {
        waiting = new ArrayList<>();
        open(SWITCH);
        assertThat(ask.shown()).isFalse();
        idle(EyeCard.WAIT_MS);
        assertThat(choices()).containsExactly("lumen_close");
        press(OK);
        assertThat(closed).isTrue();
        assertThat(sent).isEmpty();
    }
}
