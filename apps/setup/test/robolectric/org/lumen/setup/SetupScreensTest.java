// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.steps.DoneStep;
import org.lumen.setup.steps.NetworkStep;
import org.lumen.setup.steps.RemoteStep;
import org.lumen.setup.steps.ThemeStep;
import org.lumen.setup.steps.WelcomeStep;
import org.lumen.system.FirstSetup;
import org.lumen.system.HomeApp;
import org.lumen.system.HomeChoice;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.PaneRow;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** The wizard on a projector without a network and without its projector app: what can be read, and where the focus goes. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SetupScreensTest {
    private static final int BACK = KeyEvent.KEYCODE_BACK;
    private static final File RES = new File(System.getProperty("setup.res")), SHARED = new File(System.getProperty("shared.res"));

    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void aProjector() throws Exception {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        Legible.inter(new File(System.getProperty("inter")));
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;          // as its manifest says
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** What a thread of the wizard brings. */
    private static void until(BooleanSupplier there) throws Exception {
        for (int i = 0; i < 6_000 && !there.getAsBoolean(); i++) {
            Thread.sleep(10);
            idle(10);
        }
        assertThat(there.getAsBoolean()).isTrue();
    }

    private static Map<String, String> speak(String language) throws Exception {
        RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-w1920dp-h1080dp-mdpi");
        NamedResources.use(R.class);
        Map<String, String> t = AppTexts.shown(language, SHARED, RES);
        NamedResources.texts(t);
        return t;
    }

    private static SetupActivity open() {
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get();
        idle(500);
        return a;
    }

    private static ViewGroup page(SetupActivity a) { return a.findViewById(android.R.id.content); }

    private static void press(SetupActivity a, int key, boolean down) {
        a.dispatchKeyEvent(new KeyEvent(down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, key));
        idle(20);
    }

    private static PaneRow row(View v, String title) {
        if (v instanceof PaneRow && v.isShown() && title.contentEquals(((PaneRow) v).title())) return (PaneRow) v;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            PaneRow r = row(((ViewGroup) v).getChildAt(i), title);
            if (r != null) return r;
        }
        return null;
    }

    private static Ask ask(View v) {
        if (v instanceof Ask) return (Ask) v;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            Ask a = ask(((ViewGroup) v).getChildAt(i));
            if (a != null) return a;
        }
        return null;
    }

    private static String focus(SetupActivity a) {
        View f = page(a).findFocus();
        return f instanceof PaneRow ? ((PaneRow) f).title().toString() : f instanceof TextView ? ((TextView) f).getText().toString() : String.valueOf(f);
    }

    /** The step Done once offered every projector the name of one model. */
    @Test
    public void theProjectorHasItsOwnNames() {
        assertThat(DoneStep.ownNames("XGIMI X50 Ultra")).containsExactly("XGIMI X50 Ultra", "X50 Ultra").inOrder();
        assertThat(DoneStep.ownNames("JMGO  N5S Ultra Max")).containsExactly("JMGO N5S Ultra Max", "N5S Ultra Max").inOrder();
        assertThat(DoneStep.ownNames("Projector")).containsExactly("Projector");
        assertThat(DoneStep.ownNames(" ")).isEmpty();
    }

    @Test
    public void everyStepCanBeReadInEveryLanguage() throws Exception {
        List<String> faults = new ArrayList<>();
        Robolectric.setupContentProvider(Statistics.class, Bridge.AUTHORITY);
        for (String language : AppTexts.languages(RES, "strings.xml")) {
            Map<String, String> t = speak(language);
            SetupActivity a = open();
            for (String step : new String[] {RemoteStep.ID, WelcomeStep.ID, ThemeStep.ID, NetworkStep.ID, DoneStep.ID}) {
                a.goTo(step);
                idle(600);
                assertWithMessage(language).that(a.current().id()).isEqualTo(step);
                if (step.equals(DoneStep.ID)) until(() -> row(page(a), t.get("done_stats")) != null);
                look(faults, language + " " + step, page(a));
            }
            row(page(a), t.get("done_name")).performClick();
            idle(300);
            look(faults, language + " names", ask(page(a)));
            for (String missing : new String[] {"finish_failed_home", "finish_failed_end"}) {
                a.ask().question(t.get("finish_failed_title"), t.get(missing), t.get("action_continue"), t.get("net_try_again"), true, goOn -> { });
                idle(300);
                look(faults, language + " " + missing, ask(page(a)));
            }
        }
        assertWithMessage(String.join("\n", faults)).that(faults).isEmpty();
    }

    private static void look(List<String> faults, String where, ViewGroup page) {
        for (String f : Legible.faults(page)) faults.add(where + ": " + f);
    }

    /** The remote is Bluetooth only: until it is paired nothing else can be done with it. Then the words, the look, the network, and the end. */
    @Test
    public void theWizardGoesFromTheRemoteToTheEnd() throws Exception {
        speak("");
        SetupActivity a = open();
        List<String> way = new ArrayList<>();
        while (true) {
            String step = a.current().id();
            assertWithMessage("twice: " + way).that(way).doesNotContain(step);
            way.add(step);
            View f = page(a).findFocus();
            assertWithMessage(step + ": the focus of the first key").that(f).isNotNull();
            assertWithMessage(step + ": on something to press").that(f.isClickable() && f.isShown() && f.isEnabled()).isTrue();
            if (step.equals(DoneStep.ID)) break;
            a.next("next");
            idle(600);
        }
        assertThat(way.get(0)).isEqualTo(RemoteStep.ID);
        assertThat(way).containsAtLeast(RemoteStep.ID, WelcomeStep.ID, ThemeStep.ID, NetworkStep.ID, DoneStep.ID).inOrder();
        a.back();
        idle(600);
        assertThat(a.current().id()).isEqualTo(way.get(way.size() - 2));
    }

    /** The last step asks whether the statistics may be sent. Only a press is an answer, and it is stored at once. */
    @Test
    public void theStatisticsAreAskedFor() throws Exception {
        Map<String, String> t = speak("");
        Robolectric.setupContentProvider(Statistics.class, Bridge.AUTHORITY);
        for (boolean before : new boolean[] {true, false}) {
            app.createDeviceProtectedStorageContext().getSharedPreferences("setup", 0).edit().clear().commit();
            Settings.Global.putString(app.getContentResolver(), "lumen_statistics", null);
            Statistics.on = before;
            SetupActivity a = open();
            a.goTo(DoneStep.ID);
            idle(600);
            until(() -> row(page(a), t.get("done_stats")) != null);
            idle(100);
            PaneRow question = row(page(a), t.get("done_stats"));
            assertWithMessage("as it was before").that(question.isOn()).isEqualTo(before);
            assertThat(Legible.texts(page(a)).stream().map(v -> v.getText().toString())).contains(t.get("done_stats_what"));
            assertThat(focus(a)).isEqualTo(t.get("done_start"));
            assertWithMessage("one key up from Start").that(a.current().initialFocus().focusSearch(View.FOCUS_UP)).isSameInstanceAs(question);
            assertWithMessage("nobody has answered").that(a.state.statistics()).isNull();
            assertThat(StatisticsConsent.chosen(app)).isNull();
            question.performClick();
            assertThat(question.isOn()).isEqualTo(!before);
            until(() -> StatisticsConsent.chosen(app) != null);
            assertThat(StatisticsConsent.chosen(app)).isEqualTo(!before);
            // the projector app still says what it had read before: that does not turn the answer round
            a.goTo(ThemeStep.ID);
            idle(600);
            a.goTo(DoneStep.ID);
            idle(600);
            until(() -> row(page(a), t.get("done_stats")) != null);
            assertThat(row(page(a), t.get("done_stats")).isOn()).isEqualTo(!before);
            assertThat(a.state.statistics()).isEqualTo(!before);
        }
    }

    /** The projector app is being restarted when the step comes: the question is there once it answers, and it is not asked for behind the step. */
    @Test
    public void aBusyProjectorAppDoesNotSwallowTheQuestion() throws Exception {
        Map<String, String> t = speak("");
        Robolectric.setupContentProvider(Statistics.class, Bridge.AUTHORITY);
        Statistics.on = true;
        Statistics.busy = true;
        try {
            int asked = Statistics.asked;
            SetupActivity a = open();
            a.goTo(DoneStep.ID);
            until(() -> Statistics.asked >= asked + 3);
            assertThat(row(page(a), t.get("done_stats"))).isNull();
            Statistics.busy = false;
            until(() -> row(page(a), t.get("done_stats")) != null);
            Statistics.busy = true;
            a.goTo(ThemeStep.ID);
            a.goTo(DoneStep.ID);
            int again = Statistics.asked;
            until(() -> Statistics.asked > again);
            a.goTo(ThemeStep.ID);
            idle(100);
            Thread.sleep(100);
            int left = Statistics.asked;
            for (int i = 0; i < 10; i++) {
                idle(1_000);
                Thread.sleep(10);
            }
            assertThat(Statistics.asked).isEqualTo(left);
        } finally {
            Statistics.busy = false;
        }
    }

    /** An image that can send nothing: a question whose answer changes nothing is not asked. */
    @Test
    public void whereNothingIsSentNobodyIsAsked() throws Exception {
        Map<String, String> t = speak("");
        Robolectric.setupContentProvider(Statistics.class, Bridge.AUTHORITY);
        Statistics.available = false;
        try {
            int asked = Statistics.asked;
            SetupActivity a = open();
            a.goTo(DoneStep.ID);
            until(() -> Statistics.asked > asked);
            idle(500);
            assertThat(row(page(a), t.get("done_stats"))).isNull();
        } finally {
            Statistics.available = true;
        }
    }

    /** The projector app, which knows nothing but the statistics. */
    public static final class Statistics extends FinisherTest.Quiet {
        static volatile boolean on = true, available = true, busy;
        static volatile int asked;

        @Override public synchronized Bundle call(String method, String arg, Bundle extras) {
            boolean known = method.equals(Bridge.M_STATS);
            if (known) asked++;
            Bundle b = new Bundle();
            b.putBoolean("ok", known && !busy);
            if (!known || busy) b.putString("err", known ? "not_ready" : "unsupported");
            b.putBoolean("available", available);
            b.putBoolean("on", on);
            return b;
        }
    }

    /** The home screen does not switch, for there is no projector app: the setup asks, BACK tries again, and it ends only when the user goes on without it. */
    @Test
    public void anEndWithAGapAsks() throws Exception {
        Map<String, String> t = speak("");
        PackageInfo home = new PackageInfo();
        home.packageName = HomeApp.LUMEN.pkg;
        home.applicationInfo = new ApplicationInfo();
        home.applicationInfo.packageName = home.packageName;
        home.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED | ApplicationInfo.FLAG_SYSTEM;
        shadowOf(app.getPackageManager()).installPackage(home);
        SetupActivity a = open();
        a.goTo(DoneStep.ID);
        idle(600);
        a.finishSetup();
        for (int i = 0; i < 2; i++) {
            until(() -> ask(page(a)).shown());
            assertThat(Legible.texts(ask(page(a))).stream().map(v -> v.getText().toString())).contains(t.get("finish_failed_home"));
            assertThat(focus(a)).isEqualTo(t.get("net_try_again"));
            assertThat(FirstSetup.done(app)).isFalse();
            if (i > 0) break;
            press(a, BACK, true);
            press(a, BACK, false);
        }
        press(ask(page(a)), t.get("action_continue"));
        until(a::isFinishing);
        assertThat(FirstSetup.done(app)).isTrue();
        assertThat(HomeChoice.read(app).app()).isEqualTo(HomeApp.LUMEN);
    }

    /** The way out for somebody who holds BACK for 8 s: letting go of it is no answer, and nothing is skipped by a double OK. */
    @Test
    public void theHiddenSkipAsksAndStartsOnCancel() throws Exception {
        Map<String, String> t = speak("");
        SetupActivity a = open();
        a.goTo(ThemeStep.ID);
        idle(600);
        String before = focus(a);
        press(a, BACK, true);
        idle(8_100);
        assertThat(ask(page(a)).shown()).isTrue();
        assertThat(focus(a)).isEqualTo(t.get("action_cancel"));
        press(a, BACK, false);
        assertThat(ask(page(a)).shown()).isTrue();
        press(a, BACK, true);
        press(a, BACK, false);
        assertThat(ask(page(a)).shown()).isFalse();
        assertThat(a.current().id()).isEqualTo(ThemeStep.ID);
        assertThat(focus(a)).isEqualTo(before);
    }

    /** BACK goes down here and up in another window: nobody holds it, so nobody is asked about leaving */
    @Test
    public void aBackThatEndsElsewhereIsNoHold() throws Exception {
        speak("");
        ActivityController<SetupActivity> c = Robolectric.buildActivity(SetupActivity.class).setup();
        idle(500);
        press(c.get(), BACK, true);
        c.pause();
        idle(9_000);
        assertThat(ask(page(c.get())).shown()).isFalse();
    }

    /** Android may take the wizard away before its first picture, as when the resolution changes: nothing begins that nobody would end */
    @Test
    public void aWizardThatIsGoneStartsNothing() throws Exception {
        speak("");
        ActivityController<SetupActivity> c = Robolectric.buildActivity(SetupActivity.class).setup();
        idle(500);
        SetupActivity a = c.get();
        a.net = null;
        c.pause().stop().destroy();
        ReflectionHelpers.callInstanceMethod(a, "startBackgroundWork");
        assertThat(a.net).isNull();
    }

    /** All time zones: a region, then its zones, and the summary has the focus back at the end. */
    @Test
    public void aListLeadsToTheNextOne() throws Exception {
        Map<String, String> t = speak("");
        SetupActivity a = open();
        a.goTo(DoneStep.ID);
        idle(600);
        PaneRow zone = row(page(a), t.get("done_timezone"));
        zone.requestFocus();
        zone.performClick();
        until(() -> ask(page(a)).shown());
        PaneRow all = row(ask(page(a)), t.get("tz_all"));
        if (all != null) {
            all.performClick();
            idle(50);
        }
        PaneRow region = (PaneRow) page(a).findFocus();
        String name = region.title().toString();
        region.performClick();
        until(() -> ask(page(a)).shown() && !focus(a).equals(name));
        assertThat(row(ask(page(a)), name)).isNull();
        press(a, BACK, true);
        press(a, BACK, false);
        assertThat(ask(page(a)).shown()).isFalse();
        assertThat(page(a).findFocus()).isSameInstanceAs(zone);
    }

    /** A step whose list grows while a card is up does not take the focus from the card. */
    @Test
    public void theStepBelowACardTakesNoFocus() throws Exception {
        speak("");
        SetupActivity a = open();
        a.goTo(DoneStep.ID);
        idle(600);
        a.ask().confirmLoss("?", null, "yes", "no", () -> { });
        idle(100);
        View start = a.current().initialFocus();
        assertThat(start.requestFocus()).isFalse();
        assertThat(focus(a)).isEqualTo("no");
    }

    @Test
    public void aNameThatIsNoneKeepsTheCard() throws Exception {
        Map<String, String> t = speak("");
        SetupActivity a = open();
        a.goTo(DoneStep.ID);
        idle(600);
        row(page(a), t.get("done_name")).performClick();
        idle(50);
        row(ask(page(a)), t.get("name_other")).performClick();
        idle(400);
        EditText field = (EditText) page(a).findFocus();
        field.setText("   ");
        press(ask(page(a)), t.get("action_continue"));
        assertThat(ask(page(a)).shown()).isTrue();
        assertThat(Legible.texts(ask(page(a))).stream().map(v -> v.getText().toString())).contains(t.get("name_hint"));
        field.setText("Kino");
        press(ask(page(a)), t.get("action_continue"));
        assertThat(ask(page(a)).shown()).isFalse();
    }

    /** The password was wrong: it comes back, marked from its first to its last sign, so that the next key begins a new one. */
    @Test
    public void aWrongPasswordIsReplacedByTyping() throws Exception {
        Map<String, String> t = speak("");
        SetupActivity a = open();
        a.goTo(NetworkStep.ID);
        idle(600);
        ReflectionHelpers.callInstanceMethod(a.current(), "showPassword", from(WifiUtil.Ap.class, new WifiUtil.Ap("Home")), from(String.class, t.get("net_wrong_password")),
                from(String.class, "lumen-1234"));
        idle(600);
        EditText field = (EditText) page(a).findFocus();
        assertThat(field.getText().toString()).isEqualTo("lumen-1234");
        assertThat(field.getSelectionStart()).isEqualTo(0);
        assertThat(field.getSelectionEnd()).isEqualTo(10);
        assertThat(Legible.texts(page(a)).stream().map(v -> v.getText().toString())).contains(t.get("net_wrong_password"));
    }

    private static void press(Ask ask, String button) {
        for (TextView v : Legible.texts(ask)) if (button.contentEquals(v.getText()) && v.isClickable()) v.performClick();
        idle(50);
    }

    /** Arabic from right to left: the mark of a row stands on the left, the title on the right. */
    @Test
    public void arabicReadsFromTheRight() throws Exception {
        speak("ar");
        SetupActivity a = open();
        a.goTo(ThemeStep.ID);
        idle(600);
        PaneRow r = (PaneRow) page(a).findFocus();
        View mark = r.getChildAt(r.getChildCount() - 1);
        Rect row = Legible.place(page(a), r), end = Legible.place(page(a), mark);
        assertThat(end.left - row.left).isLessThan(row.right - end.right);
    }
}
