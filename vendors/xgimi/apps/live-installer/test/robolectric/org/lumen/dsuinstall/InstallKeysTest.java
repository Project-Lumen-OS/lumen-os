// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemProperties;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.io.File;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.page.PillButton;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** From the last yes to the restart nobody leaves the installer by accident, and nobody is locked in when the root side is gone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class InstallKeysTest {
    private static final String PLAN = "0123456789abcdef".repeat(4), STATE = "sys.lumen.dsu.state", REQUEST = "sys.lumen.dsu.request";
    private static final List<Integer> VOLUME = Arrays.asList(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE),
            RESTART = Arrays.asList(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER);

    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void aTrialWithAPlan() {
        NamedResources.use(R.class);
        for (String unset : new String[] {STATE, REQUEST, "sys.lumen.dsu.confirm", "sys.lumen.dsu.fail", Engine.FW_CONSENT, Engine.FW_PLAN, InstallLock.BEAT_PROP}) SystemProperties.set(unset, "");
        SystemProperties.set("ro.gsid.image_running", "1");
        SystemProperties.set("sys.lumen.dsu.live", "1");
        SystemProperties.set("sys.lumen.dsu.plan", PLAN);
    }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private static <A extends Activity> A open(Class<A> type) {
        A a = Robolectric.buildActivity(type).setup().get();
        pass(100);
        return a;
    }

    private static String started(Activity from) {
        Intent i = shadowOf(from).getNextStartedActivity();
        return i == null ? null : i.getComponent().getClassName();
    }

    private static boolean eaten(Activity a, int key) { return a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key)); }

    private static void press(View root, String text) {
        for (PillButton b : buttons(root, new ArrayList<>())) if (b.getText().toString().equals(text)) { b.performClick(); pass(100); return; }
        throw new AssertionError("no button " + text);
    }

    private static List<PillButton> buttons(View v, List<PillButton> out) {
        if (v instanceof PillButton) out.add((PillButton) v);
        else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) buttons(((ViewGroup) v).getChildAt(i), out);
        return out;
    }

    private static void answer(String text) { press(ShadowDialog.getLatestDialog().getWindow().getDecorView(), text); }

    private static View page(Activity a) { return a.findViewById(android.R.id.content); }

    private int lock() { return app.getSystemService(ActivityManager.class).getLockTaskModeState(); }

    // ------------------------------------------------------------------------------------------------ the request

    private InstallActivity ready(String filesToCopy) {
        SystemProperties.set(Engine.FW_PLAN, filesToCopy);
        InstallActivity a = open(InstallActivity.class);
        a.showChecked(true);
        pass(100);
        press(page(a), "btn_install");
        return a;
    }

    @Test
    public void theInstallStartsOnTheLockedScreen() {
        InstallActivity a = ready("0");
        assertThat(SystemProperties.get(REQUEST)).isEmpty();
        answer("confirm_yes");
        assertThat(SystemProperties.get(STATE)).isEqualTo("installing");
        assertThat(SystemProperties.get(REQUEST)).isEqualTo("install");
        assertThat(SystemProperties.get("sys.lumen.dsu.confirm")).isEqualTo(PLAN);
        assertThat(SystemProperties.get(Engine.FW_CONSENT)).isEmpty();
        assertThat(started(a)).isEqualTo(WriteActivity.class.getName());
        assertThat(a.isFinishing()).isTrue();
    }

    /** the copy of the XGIMI files is asked for unless the check said that there is none; the yes names the plan on the screen */
    @Test
    public void theCopyNeedsItsOwnYes() {
        for (String files : new String[] {"11", ""}) {
            SystemProperties.set(REQUEST, "");
            ready(files);
            answer("fw_allow");
            assertThat(SystemProperties.get(REQUEST)).isEmpty();
            answer("confirm_yes");
            assertThat(SystemProperties.get(Engine.FW_CONSENT)).isEqualTo(PLAN);
            assertThat(SystemProperties.get(REQUEST)).isEqualTo("install");
        }
    }

    @Test
    public void aNoStartsNothing() {
        ready("11");
        answer("fw_deny");
        InstallActivity a = ready("11");
        answer("fw_allow");
        answer("btn_cancel");
        assertThat(SystemProperties.get(REQUEST)).isEmpty();
        assertThat(SystemProperties.get(STATE)).isEmpty();
        // an earlier yes does not count for the next question
        press(page(a), "btn_install");
        assertThat(SystemProperties.get(Engine.FW_CONSENT)).isEmpty();
    }

    // ------------------------------------------------------------------------------------------------ the end of a screen

    /** a download that is ready at once, as after an earlier one */
    private InstallActivity downloading() throws Exception {
        InstallActivity a = open(InstallActivity.class);
        Google.Zip z = new Google.Zip();
        z.name = "ready.zip";
        z.size = 1;
        z.sha256 = "ab";
        File d = Fetch.folder(a.getFilesDir());
        d.mkdirs();
        Files.write(new File(d, z.name).toPath(), new byte[1]);
        Files.write(new File(d, z.name + ".sha256").toPath(), "ab".getBytes("US-ASCII"));
        a.offer = new Google.Offer(GoogleKind.ADDON, false, z, "");
        a.showDownload();
        return a;
    }

    @Test
    public void theCheckFollowsTheDownload() throws Exception {
        InstallActivity a = downloading();
        a.download.join();
        pass(100);
        assertThat(a.screen).isEqualTo("checking");
        assertThat(SystemProperties.get(REQUEST)).isEqualTo("check");
    }

    /** Back, or a screen that Android has taken away: a download that ends after it starts nothing */
    @Test
    public void aDownloadThatNobodyWaitsForStartsNoCheck() throws Exception {
        InstallActivity a = downloading();
        Thread t = a.download;
        a.onKeyDown(KeyEvent.KEYCODE_BACK, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        t.join();
        pass(100);
        assertThat(a.screen).isEqualTo("intro");
        InstallActivity b = downloading();
        t = b.download;
        b.onDestroy();
        t.join();
        pass(100);
        assertThat(SystemProperties.get(REQUEST)).isEmpty();
    }

    /** the screen that is gone does not go on asking how the check ended */
    @Test
    public void aScreenThatIsGoneFollowsNothing() {
        InstallActivity a = open(InstallActivity.class);
        a.startCheck();
        a.onDestroy();
        SystemProperties.set(STATE, "ready");
        pass(2000);
        assertThat(a.screen).isEqualTo("checking");
    }

    // ------------------------------------------------------------------------------------------------ the lock

    /** Android locks the screen of the install, and that one alone: the others can be left */
    @Test
    public void onlyTheScreenOfTheInstallIsLockedByTheSystem() throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        NodeList all = f.newDocumentBuilder().parse(new File(System.getProperty("installer.manifest"))).getElementsByTagName("activity");
        int locked = 0;
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            boolean write = e.getAttribute("android:name").equals(".WriteActivity");
            assertWithMessage(e.getAttribute("android:name")).that(e.getAttribute("android:lockTaskMode")).isEqualTo(write ? "always" : "");
            if (!write) continue;
            locked++;
            // a task of its own that nobody else can start and that is not among the recent apps
            assertThat(e.getAttribute("android:taskAffinity")).isEqualTo("org.lumen.dsuinstall.write");
            assertThat(e.getAttribute("android:exported") + " " + e.getAttribute("android:launchMode") + " " + e.getAttribute("android:excludeFromRecents")).isEqualTo("false singleTask true");
            assertThat(e.getElementsByTagName("intent-filter").getLength()).isEqualTo(0);
        }
        assertThat(locked).isEqualTo(1);
    }

    @Test
    public void aRunningOrFinishedInstallIsShownOnTheLockedScreen() {
        for (String state : new String[] {"installing", "done"}) {
            SystemProperties.set(STATE, state);
            InstallActivity a = open(InstallActivity.class);
            assertWithMessage(state).that(started(a)).isEqualTo(WriteActivity.class.getName());
            assertWithMessage(state).that(a.isFinishing()).isTrue();
        }
    }

    /** the volume always works; the last screen has one button more, and the failure gives every key back */
    @Test
    public void whichKeysPass() {
        SystemProperties.set(STATE, "installing");
        WriteActivity a = open(WriteActivity.class);
        a.startLockTask();
        assertThat(a.screen).isEqualTo("progress");
        for (int k = 1; k <= 320; k++) if (!VOLUME.contains(k)) assertWithMessage("progress, key " + k).that(eaten(a, k)).isTrue();
        for (int k : VOLUME) assertWithMessage("progress, volume " + k).that(InstallLock.eats(a.screen, k)).isFalse();
        a.onBackPressed();
        assertThat(a.isFinishing()).isFalse();

        SystemProperties.set(STATE, "done");
        pass(1000);
        assertThat(a.screen).isEqualTo("done");
        assertThat(lock()).isEqualTo(ActivityManager.LOCK_TASK_MODE_LOCKED);
        for (int k = 1; k <= 320; k++) assertWithMessage("done, key " + k).that(InstallLock.eats(a.screen, k)).isEqualTo(!VOLUME.contains(k) && !RESTART.contains(k));
        assertThat(eaten(a, KeyEvent.KEYCODE_BACK)).isTrue();
        a.onBackPressed();
        assertThat(a.isFinishing()).isFalse();

        a.showFailed(true);
        for (int k = 1; k <= 320; k++) assertWithMessage("failed, key " + k).that(InstallLock.eats(a.screen, k)).isFalse();
        assertThat(lock()).isEqualTo(ActivityManager.LOCK_TASK_MODE_NONE);
        a.onBackPressed();
        assertThat(a.isFinishing()).isTrue();
    }

    /** a failure that the root side tells opens the lock at once */
    @Test
    public void aFailureGivesTheKeysBack() {
        SystemProperties.set(STATE, "installing");
        WriteActivity a = open(WriteActivity.class);
        a.startLockTask();
        SystemProperties.set(STATE, "failed_stock_safe");
        pass(1000);
        assertThat(a.screen).isEqualTo("failed");
        assertThat(lock()).isEqualTo(ActivityManager.LOCK_TASK_MODE_NONE);
    }

    /** as long as the root side beats the screen waits; without a beat for half a minute it says so and ends the state that other apps ask */
    @Test
    public void aDeadRootSideGivesTheKeysBack() {
        SystemProperties.set(STATE, "installing");
        WriteActivity a = open(WriteActivity.class);
        a.startLockTask();
        for (int i = 0; i < 60; i++) {
            SystemProperties.set(InstallLock.BEAT_PROP, "" + i);
            pass(2000);
        }
        assertThat(a.screen).isEqualTo("progress");
        pass(InstallLock.STALE_MS - 3000);
        assertThat(a.screen).isEqualTo("progress");
        pass(5000);
        assertThat(a.screen).isEqualTo("failed");
        assertThat(SystemProperties.get(STATE)).isEqualTo("failed");
        assertThat(SystemProperties.get("sys.lumen.dsu.fail")).isEqualTo("stale");
        assertThat(lock()).isEqualTo(ActivityManager.LOCK_TASK_MODE_NONE);
    }

    /** the locked screen without an install closes at once */
    @Test
    public void nobodyIsLockedInWithoutAnInstall() {
        for (String state : new String[] {"", "ready"}) {
            SystemProperties.set(STATE, state);
            WriteActivity a = Robolectric.buildActivity(WriteActivity.class).get();
            a.startLockTask();
            a.onCreate(null);
            assertWithMessage(state).that(a.isFinishing()).isTrue();
            assertWithMessage(state).that(lock()).isEqualTo(ActivityManager.LOCK_TASK_MODE_NONE);
        }
    }

    @Test
    public void theScreenStaysOn() {
        SystemProperties.set(STATE, "installing");
        assertThat(open(WriteActivity.class).getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON).isNotEqualTo(0);
    }

    /** the sentence about a stock that is not open names the model and its version */
    @Test
    public void theRefusalNamesTheProjector() throws Exception {
        SystemProperties.set("sys.lumen.dsu.model", "G0111");
        SystemProperties.set("sys.lumen.dsu.stock", "9.9.9");
        NamedResources.texts(InstallerTextsTest.texts(""));
        InstallActivity a = open(InstallActivity.class);
        for (String gate : new String[] {"refuse", "dry"}) {
            SystemProperties.set("sys.lumen.dsu.gate", gate);
            assertWithMessage(gate).that(a.gateText()).contains("G0111");
            assertWithMessage(gate).that(a.gateText()).contains("9.9.9");
        }
        assertThat(a.gateText()).contains(Revisions.liveVersions("G0111").get(0));
    }
}
