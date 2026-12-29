// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemProperties;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.privacy.Choice;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.PillButton;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowSystemProperties;

/** The screens of the installer in every language: all of it can be read, and the engine's own words are on none of them. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class InstallerScreensTest {
    private static final String ENGINE = "partition odm_a of super";
    /** What the check of a projector says when all is well, and one of each kind of refusal. */
    private static final String[] READY = {"0\tmodel\t" + ENGINE, "0\trevision\t" + ENGINE, "0\tproduct\t" + ENGINE, "1\tota\t" + ENGINE, "3\tleftover\t" + ENGINE,
            "0\tsuper\t" + ENGINE, "0\tslotset\t" + ENGINE, "0\tvbmeta\t" + ENGINE, "0\tblobs\t" + ENGINE, "1\tgsi\t" + ENGINE, "3\tpower\t" + ENGINE, "3\tstick\t" + ENGINE},
            BLOCKED = {"0\tmodel\t" + ENGINE, "2\tota\t" + ENGINE, "2\tleftover\t" + ENGINE, "2\tsuper\t" + ENGINE, "2\tslotset\t" + ENGINE, "2\teye\t" + ENGINE, "2\tsomething\t" + ENGINE};

    /** The installer with the report of a check in place of the file that its root side writes. */
    public static final class Installer extends InstallActivity {
        String[] report = {};

        @Override String[] report() { return report; }
    }

    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void lumenOsLiveRuns() throws Exception {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        Legible.inter(new File(System.getProperty("inter")));
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;          // as its manifest says
        ShadowSystemProperties.override("ro.gsid.image_running", "1");
        ShadowSystemProperties.override("sys.lumen.dsu.live", "1");
        ShadowSystemProperties.override("sys.lumen.dsu.plan", "0123456789abcdef".repeat(4));
        ShadowSystemProperties.override("sys.lumen.dsu.model", "G0111");
        ShadowSystemProperties.override("sys.lumen.dsu.step", "blobs");
        ShadowSystemProperties.override("sys.lumen.dsu.fail", "io");
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)); }

    private static Map<String, String> speak(String language) throws Exception {
        RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-w1920dp-h1080dp-mdpi");
        NamedResources.use(R.class);
        Map<String, String> t = InstallerTextsTest.texts(language);
        NamedResources.texts(t);
        return t;
    }

    private static <A extends Activity> A open(Class<A> type) {
        A a = Robolectric.buildActivity(type).setup().get();
        idle();
        return a;
    }

    private static ViewGroup page(Activity a) { return a.findViewById(android.R.id.content); }

    private static Map<String, Consumer<Installer>> screens() {
        Map<String, Consumer<Installer>> all = new LinkedHashMap<>();
        all.put("welcome", a -> {
            a.offer = new Google.Offer(GoogleKind.ADDON, false, null, "");
            a.googleOn = true;
            a.showIntro();
        });
        all.put("welcome, Google off", a -> {
            a.offer = new Google.Offer(GoogleKind.ADDON, false, null, "");
            a.googleOn = false;
            a.showIntro();
        });
        all.put("download failed", a -> a.downloadFailed(Fetch.NET + ": x"));
        all.put("no space for the download", a -> a.downloadFailed(Fetch.SPACE + CheckText.needs(800L << 20, 90L << 20)));
        all.put("does not fit with the Google services", a -> {
            a.report = new String[] {"2\tsuper\tno plan for slot b: no free region of 8 bytes" + CheckText.needs(1120L << 20, 700L << 20) + CheckText.WITHOUT_GOOGLE};
            a.showChecked(false);
        });
        all.put("ready", a -> {
            a.report = READY;
            a.showChecked(true);
            details(a).performClick();
        });
        all.put("blocked", a -> {
            a.report = BLOCKED;
            a.showChecked(false);
            details(a).performClick();
        });
        all.put("progress", a -> {
            a.showProgress();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        });
        all.put("done", InstallActivity::showDone);
        all.put("failed, the old system starts", a -> a.showFailed(true));
        all.put("failed", a -> {
            a.showFailed(false);
            details(a).performClick();
        });
        return all;
    }

    private static PillButton details(Installer a) { return page(a).findViewWithTag("details"); }

    @Test
    public void everyScreenCanBeReadInEveryLanguage() throws Exception {
        List<String> faults = new ArrayList<>();
        for (String language : InstallerTextsTest.languages()) {
            speak(language);
            Installer a = open(Installer.class);
            for (Map.Entry<String, Consumer<Installer>> screen : screens().entrySet()) {
                screen.getValue().accept(a);
                idle();
                look(faults, language + " " + screen.getKey(), page(a));
            }
            a.report = READY;
            a.showChecked(true);
            a.confirmErase();
            idle();
            look(faults, language + " question", ask());
            ShadowDialog.getLatestDialog().dismiss();
            look(faults, language + " about", page(open(AboutActivity.class)));
        }
        assertWithMessage(String.join("\n", faults)).that(faults).isEmpty();
    }

    private static void look(List<String> faults, String where, ViewGroup page) {
        for (String f : Legible.faults(page)) faults.add(where + ": " + f);
        for (TextView t : Legible.texts(page)) {
            if (t instanceof PillButton && t.getLineCount() > 1) faults.add(where + ": the button \"" + t.getText() + "\" takes " + t.getLineCount() + " lines");
            if (t.getText().toString().contains(ENGINE)) faults.add(where + ": words of the engine: " + t.getText());
        }
    }

    private static Ask ask() { return find(ShadowDialog.getLatestDialog().getWindow().getDecorView()); }

    private static Ask find(View v) {
        if (v instanceof Ask) return (Ask) v;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            Ask a = find(((ViewGroup) v).getChildAt(i));
            if (a != null) return a;
        }
        return null;
    }

    /** What is missing is a number on the screen, and the way out is the switch of the Google services, one button away. */
    @Test
    public void aRefusalForWantOfSpaceSaysHowMuch() throws Exception {
        Map<String, String> t = speak("ru");
        Installer a = open(Installer.class);
        screens().get("does not fit with the Google services").accept(a);
        idle();
        List<String> shown = new ArrayList<>();
        for (TextView v : Legible.texts(page(a))) shown.add(v.getText().toString());
        assertThat(shown).containsAtLeast(t.get("chk_super_room"), "Нужно 1120 МБ, свободно 700 МБ.", t.get("chk_super_google"));
        for (TextView v : Legible.texts(page(a))) if (t.get("btn_back").contentEquals(v.getText())) v.performClick();
        assertThat(a.screen).isEqualTo("intro");
        screens().get("no space for the download").accept(a);
        idle();
        shown.clear();
        for (TextView v : Legible.texts(page(a))) shown.add(v.getText().toString());
        assertThat(shown).containsAtLeast(t.get("chk_data"), "Нужно 800 МБ, свободно 90 МБ.");
        assertThat(shown).doesNotContain(t.get("dl_failed"));
    }

    /** The last answer in this Lumen OS Live goes with the installation, before one that an older app has carried in. Without any the installed system asks. */
    @Test
    public void theAnswerAboutTheStatisticsGoesWithTheInstallation() throws Exception {
        speak("en");
        String[][] cases = {{null, "", ""}, {null, "1", "1"}, {null, "0", "0"}, {"0", "1", "0"}, {"0", "", "0"}, {"1", "", "1"}, {"1", "0", "1"}};
        for (String[] c : cases) {
            Installer a = open(Installer.class);
            Settings.Global.putString(app.getContentResolver(), "lumen_statistics", c[0]);
            SystemProperties.set(Choice.STATS_PROP, c[1]);
            a.startInstall();
            assertWithMessage("answer " + c[0] + ", carried in " + c[1]).that(SystemProperties.get(Engine.STATS_CHOICE, "none")).isEqualTo(c[2]);
        }
    }

    /** Arabic from right to left: the first button is the one on the right, its edge under that of the title. */
    @Test
    public void arabicReadsFromTheRight() throws Exception {
        Map<String, String> t = speak("ar");
        Installer a = open(Installer.class);
        a.report = READY;
        a.showChecked(true);
        idle();
        assertThat(page(a).getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        Rect install = place(a, t.get("btn_install")), cancel = place(a, t.get("btn_cancel")), title = place(a, t.get("ready_title"));
        assertThat(install.left).isGreaterThan(cancel.right);
        assertThat(title.right - install.right).isLessThan(20);
    }

    private static Rect place(Activity a, String text) {
        for (TextView v : Legible.texts(page(a))) {
            if (text.contentEquals(v.getText())) return Legible.place(page(a), v);
        }
        throw new AssertionError("no " + text);
    }
}
