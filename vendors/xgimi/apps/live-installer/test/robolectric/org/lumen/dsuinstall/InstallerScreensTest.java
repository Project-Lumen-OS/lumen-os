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
        all.put("welcome, Google later", a -> {
            a.offer = later();
            a.googleOn = false;
            a.showIntro();
        });
        all.put("ready, Google later", a -> {
            a.offer = later();
            a.report = READY;
            a.showChecked(true);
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

    private static Google.Offer later() {
        Google.Zip z = new Google.Zip();
        z.name = "later.zip";
        z.size = 1;
        z.sha256 = "ab";
        return new Google.Offer(GoogleKind.LATER, false, z, "");
    }

    /** the page of an installed system that runs with this word of its reader, and what the next start will have */
    private static GoogleActivity google(String now, String next) {
        ShadowSystemProperties.override("ro.gsid.image_running", "0");
        SystemProperties.set(GoogleMain.NOW, now);
        SystemProperties.set(GoogleMain.NEXT, next);
        SystemProperties.set(GoogleMain.STATE, "");
        GoogleActivity a = open(GoogleActivity.class);
        a.offer = later();
        a.show();
        idle();
        return a;
    }

    private static void press(Activity a, String text) {
        for (TextView v : Legible.texts(page(a))) {
            if (text.contentEquals(v.getText())) {
                v.performClick();
                idle();
                return;
            }
        }
        throw new AssertionError("no button " + text);
    }

    private static void pass(int seconds) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds)); }

    @Test
    public void thePageOfTheGoogleServicesInEveryLanguage() throws Exception {
        List<String> faults = new ArrayList<>();
        for (String language : InstallerTextsTest.languages()) {
            speak(language);
            for (String[] c : new String[][] {{"none", ""}, {"mounted:6", ""}, {"bad:missing", ""}, {"off", ""}, {"bad:overlay", ""}, {"none", "on"}, {"mounted:6", "off"}}) look(faults, language + " " + c[0] + " " + c[1], page(google(c[0], c[1])));
            GoogleActivity a = google("none", "");
            for (String why : new String[] {GoogleMain.FAILED, Fetch.BAD, Fetch.NET + ": x", Fetch.SPACE + CheckText.needs(425L << 20, 90L << 20)}) {
                a.failed(why);
                idle();
                look(faults, language + " " + why, page(a));
            }
            a.ask("on");
            idle();
            look(faults, language + " at work", page(a));
            synchronized (Fetch.class) {
                a.load();
                idle();
                look(faults, language + " download", page(a));
                a.onDestroy();
            }
        }
        assertWithMessage(String.join("\n", faults)).that(faults).isEmpty();
    }

    /** Nobody gets them without a yes: the page asks the root side only when somebody presses the button, and what it has done begins with a restart. */
    @Test
    public void theUserAddsTheGoogleServicesAndRemovesThem() throws Exception {
        Map<String, String> t = speak("en");
        GoogleActivity a = google("none", "");
        pass(60);
        assertThat(a.screen).isEqualTo("off");
        assertThat(SystemProperties.get(GoogleMain.REQUEST, "")).isEmpty();
        press(a, t.get("google_page_add"));
        assertThat(SystemProperties.get(GoogleMain.REQUEST, "")).isEqualTo("on");
        SystemProperties.set(GoogleMain.STATE, GoogleMain.WORKING);
        SystemProperties.set("init.svc.lumen_gapps_on", "running");
        pass(120);
        assertThat(a.screen).isEqualTo("working");
        SystemProperties.set(GoogleMain.NEXT, "on");
        SystemProperties.set(GoogleMain.STATE, GoogleMain.DONE);
        pass(1);
        assertThat(a.screen).isEqualTo("next on");
        // the next start has them
        GoogleActivity b = google("mounted:6", "");
        assertThat(b.screen).isEqualTo("on");
        SystemProperties.set(GoogleMain.REQUEST, "");
        press(b, t.get("google_page_remove"));
        assertWithMessage("a question first").that(SystemProperties.get(GoogleMain.REQUEST, "")).isEmpty();
        assertThat(ask()).isNotNull();
        ShadowDialog.getLatestDialog().dismiss();
    }

    /** Each word of the reader has a page that is true and that leads on: nobody is sent round in a circle, and what does not run can be removed as well. */
    @Test
    public void aStartWithoutThemSaysWhyAndWhatHelps() throws Exception {
        Map<String, String> t = speak("en");
        String[][] words = {{"off", "again", "google_page_no_start", "google_page_add"}, {"bad:size", "again", "google_page_broken", "google_page_add"}, {"bad:zip", "again", "google_page_broken", "google_page_add"},
                {"bad:slow", "not now", "google_page_not_now", "btn_restart"}, {"bad:overlay", "not now", "google_page_not_now", "btn_restart"}, {"bad:mount", "not now", "google_page_not_now", "btn_restart"}};
        for (String[] w : words) {
            GoogleActivity a = google(w[0], "");
            assertWithMessage(w[0]).that(a.screen).isEqualTo(w[1]);
            List<String> said = new ArrayList<>();
            for (TextView v : Legible.texts(page(a))) said.add("" + v.getText());
            assertWithMessage(w[0]).that(said).containsAtLeast(t.get(w[2]), t.get(w[3]), t.get("google_page_remove"));
            assertWithMessage(w[0]).that(said.contains(t.get("google_page_add"))).isEqualTo(w[1].equals("again"));
            press(a, t.get("google_page_remove"));
            assertThat(ask()).isNotNull();
            ShadowDialog.getLatestDialog().dismiss();
            // the root side has left its mark
            assertThat(google(w[0], "off").screen).isEqualTo("next off");
            assertThat(google(w[0], "on").screen).isEqualTo("next on");
        }
        assertThat(google("mounted:6", "on").screen).isEqualTo("on");
    }

    /** The root side finds no package, so the page loads it. One that is there and is not taken is thrown away. */
    @Test
    public void thePageLoadsThePackageWhenThereIsNone() throws Exception {
        speak("en");
        GoogleActivity a = google("none", "");
        a.ask("on");
        SystemProperties.set(GoogleMain.STATE, GoogleMain.MISSING);
        synchronized (Fetch.class) {            // one download at a time: this one waits here and ends with its page
            pass(1);
            assertThat(a.screen).isEqualTo("download");
            assertThat(a.download).isNotNull();
            a.onDestroy();
            assertThat(a.download).isNull();
        }
        GoogleActivity b = google("none", "");
        File folder = Fetch.folder(b.getFilesDir());
        folder.mkdirs();
        java.nio.file.Files.write(new File(folder, "later.zip").toPath(), new byte[1]);
        java.nio.file.Files.write(new File(folder, "later.zip.sha256").toPath(), "ab".getBytes("US-ASCII"));
        b.ask("on");
        SystemProperties.set(GoogleMain.STATE, GoogleMain.MISSING);
        pass(1);
        assertThat(b.screen).isEqualTo("failed");
        assertThat(new File(folder, "later.zip").exists()).isFalse();
    }

    /** A root side that was killed says nothing any more: the page does not wait for ever. In a trial, and on a projector that keeps none on its data, there is nothing to press. */
    @Test
    public void thePageDoesNotWaitForEver() throws Exception {
        speak("en");
        GoogleActivity a = google("none", "");
        SystemProperties.set("init.svc.lumen_gapps_on", "stopped");
        a.ask("on");
        pass(60);
        assertThat(a.screen).isEqualTo("failed");
        ShadowSystemProperties.override("ro.gsid.image_running", "1");
        a.show();
        assertThat(a.screen).isEqualTo("elsewhere");
        ShadowSystemProperties.override("ro.gsid.image_running", "0");
        a.offer = Google.Offer.none("x");
        a.show();
        assertThat(a.screen).isEqualTo("elsewhere");
    }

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
