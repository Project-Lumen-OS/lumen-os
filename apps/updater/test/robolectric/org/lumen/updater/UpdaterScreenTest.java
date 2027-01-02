// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;

import org.junit.Before;
import org.junit.Test;
import org.lumen.testkit.NamedResources;
import org.lumen.ui.page.PillButton;
import org.robolectric.Robolectric;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The update screen: what stands on it before the user says yes, what his presses do, and that none of them is a trap. */
public final class UpdaterScreenTest extends OnAProjector {
    private UpdaterActivity screen;

    @Before
    public void texts() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        NamedResources.texts(Map.of("avail_title", "new %1$s", "avail_sha256", "sha256 %1$s", "status_version", "runs %1$s"));
    }

    /** The screen opens, without a look at the server of its own. */
    private void open() {
        ReflectionHelpers.setStaticField(UpdaterActivity.class, "sAutoCheck", SystemClock.elapsedRealtime());
        screen = Robolectric.buildActivity(UpdaterActivity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void open(UpdateState s) {
        p.store().setState(s);
        open();
    }

    private FakeGitHub.Release offered(String version) {
        FakeGitHub.Release r = p.release(version, null).publish();
        assertThat(Checker.check(p.app).outcome).isEqualTo(CheckOutcome.OFFER);
        return r;
    }

    /** What stands on the screen, in the order of its places. */
    private List<TextView> texts(View v) {
        List<TextView> out = new ArrayList<>();
        if (v instanceof TextView && v.isShown()) out.add((TextView) v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) out.addAll(texts(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    private List<String> words() {
        List<String> out = new ArrayList<>();
        for (TextView t : texts(screen.getWindow().getDecorView())) out.add(t.getText().toString());
        return out;
    }

    private List<PillButton> buttons() {
        List<PillButton> out = new ArrayList<>();
        for (TextView t : texts(screen.getWindow().getDecorView())) if (t instanceof PillButton) out.add((PillButton) t);
        return out;
    }

    private List<String> labels() {
        List<String> out = new ArrayList<>();
        for (PillButton b : buttons()) out.add(b.getText().toString());
        return out;
    }

    /** A press on the text, or on the row that it stands in, once the screen has drawn it: it asks for its state on a thread of its own. */
    private void press(String text) {
        p.until(text, () -> words().contains(text));
        for (TextView t : texts(screen.getWindow().getDecorView())) {
            if (!text.contentEquals(t.getText())) continue;
            for (View v = t; v.getParent() instanceof View; v = (View) v.getParent()) {
                if (!v.hasOnClickListeners()) continue;
                v.performClick();
                shadowOf(Looper.getMainLooper()).idle();
                return;
            }
        }
        throw new AssertionError("no " + text + " in " + words());
    }

    private Intent started() { return shadowOf(p.app).getNextStartedService(); }

    private int restarts() { return shadowOf(p.app.getSystemService(PowerManager.class)).getTimesRebooted(); }

    /** The version, what is new and the file stand there before the button is pressed, and the notes never push it away. */
    @Test
    public void whatTheUserSaysYesTo() throws Exception {
        offered("1.0.11");
        open();
        List<String> words = words();
        String sha = UpdateManifest.Pkg.parse(p.store().packageJson()).sha256;
        assertThat(words).containsAtLeast("new 1.0.11", "sha256 " + sha, "btn_download_install", "avail_whats_new", "Faster start\nNew menu").inOrder();
    }

    @Test
    public void hisYesIsForThisPackageOnly() throws Exception {
        offered("1.0.11");
        String sha = UpdateManifest.Pkg.parse(p.store().packageJson()).sha256;
        open();
        assertThat(p.store().confirmedSha()).isEmpty();
        press("btn_download_install");
        assertThat(p.store().confirmedSha()).isEqualTo(sha);
        // the first time the updater asks before it copies the firmware of the projector, and does nothing until then
        p.until("the question", () -> words().contains("consent_allow"));
        assertThat(started()).isNull();
        press("consent_allow");
        Intent i = started();
        assertThat(i.getAction()).isEqualTo(UpdateService.ACTION_DOWNLOAD);
        assertThat(i.getBooleanExtra(UpdateService.EXTRA_THEN_INSTALL, false)).isTrue();
    }

    /** The screen looks for updates when it opens, last whether there is a beta. A press in these seconds is not lost: it is done when the look is over. */
    @Test
    public void aPressDuringTheLookCounts() throws Exception {
        offered("1.0.11");
        p.github.asked.clear();
        CountDownLatch answers = new CountDownLatch(1);
        p.github.onRead = () -> {
            if (!p.github.asked.contains(Projector.BETA)) return;
            try {
                answers.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        };
        ReflectionHelpers.setStaticField(UpdaterActivity.class, "sAutoCheck", -1L);
        screen = Robolectric.buildActivity(UpdaterActivity.class).setup().get();
        p.until("the server is asked for a beta", () -> p.github.asked.contains(Projector.BETA));
        press("btn_download_install");
        assertThat(words()).doesNotContain("consent_allow");
        answers.countDown();
        p.until("the question", () -> words().contains("consent_allow"));
    }

    @Test
    public void aNoStartsNothing() {
        offered("1.0.11");
        open();
        press("btn_download_install");
        p.until("the question", () -> words().contains("consent_deny"));
        press("consent_deny");
        assertThat(started()).isNull();
        assertThat(p.store().firmwareConsent()).isFalse();
        assertThat(labels()).contains("btn_download_install");
    }

    /** The other half could not start an updated system: the user reads why, and nothing begins. */
    @Test
    public void aProjectorThatIsNotReadySaysWhy() {
        Projector.set("sys.lumen.vbmeta_other.flags", "0");
        p.store().setFirmwareConsent(true);
        offered("1.0.11");
        open();
        press("btn_download_install");
        p.until("the reason", () -> words().contains("blk_vbmeta_title"));
        assertThat(started()).isNull();
    }

    /** OK right after the screen opened never throws an update away, and only a Cancel does. */
    @Test
    public void theFirstPressThrowsNothingAway() {
        offered("1.0.11");
        TreeSet<String> destructive = new TreeSet<>();
        for (UpdateState s : UpdateState.values()) {
            if (s == UpdateState.CHECKING) continue;            // nothing to press
            if (s == UpdateState.ERROR) p.store().setError("err_network", "");
            open(s);
            View focus = screen.getWindow().getDecorView().findFocus();
            assertWithMessage("%s: %s", s, focus).that(focus).isInstanceOf(PillButton.class);
            assertWithMessage("%s", s).that(((PillButton) focus).role).isNotEqualTo(PillButton.Role.DESTRUCTIVE);
            for (PillButton b : buttons()) if (b.role == PillButton.Role.DESTRUCTIVE) destructive.add(b.getText().toString());
            screen.finish();
        }
        assertThat(destructive).containsExactly("btn_cancel", "btn_cancel_update");
    }

    /** Nobody knows what starts next: the screen says that and what helps, and offers no try that would only be refused. */
    @Test
    public void anUpdateThatCouldNotBeTakenBack() {
        p.store().setError("err_install_half", "");
        open();
        assertThat(words()).containsAtLeast("err_install_half", "err_install_half_body").inOrder();
        assertThat(labels()).containsExactly("btn_later");
        screen.finish();
        p.store().setError("err_install_unknown", "");
        open();
        assertThat(labels()).containsExactly("btn_retry", "btn_later");
    }

    @Test
    public void onlyAPressRestarts() {
        offered("1.0.11");
        open(UpdateState.READY);
        press("btn_restart_later");
        assertThat(restarts()).isEqualTo(0);
        assertThat(screen.isFinishing()).isTrue();
        open(UpdateState.READY);
        press("btn_restart_now");
        p.until("the restart", () -> restarts() == 1);
    }

    /** While an install makes its last check the screen shows the install, not the offer with its buttons. */
    @Test
    public void anInstallThatPreparesIsNoOffer() {
        offered("1.0.11");
        p.store().setInstallQueued(true);
        for (UpdateState s : new UpdateState[] {UpdateState.DOWNLOADED, UpdateState.CHECKING, UpdateState.AVAILABLE}) {
            open(s);
            assertWithMessage("%s", s).that(words()).contains("inst_preparing");
            assertWithMessage("%s", s).that(labels()).containsExactly("btn_close", "btn_cancel");
            screen.finish();
        }
        p.store().setInstallQueued(false);
    }

    /** Lumen OS Live runs beside the system of the projector: a newer version is news there, never a download. */
    @Test
    public void lumenOsLiveOffersNoDownload() {
        offered("1.0.11");
        Projector.set("ro.gsid.image_running", "1");
        for (UpdateState s : new UpdateState[] {UpdateState.AVAILABLE, UpdateState.PAUSED, UpdateState.DOWNLOADED}) {
            open(s);
            assertWithMessage("%s", s).that(words()).containsAtLeast("new 1.0.11", "runs 1.0.10");
            assertWithMessage("%s", s).that(labels()).containsExactly("btn_live_next", "btn_later");
            screen.finish();
        }
    }

    /** Where a trial starts by a jump the system of the maker never sees the request: no button that promises it, and the way by hand stays. */
    @Test
    public void lumenOsLivePromisesOnlyWhatTheOtherSystemCanDo() {
        offered("1.0.11");
        Projector.set("ro.gsid.image_running", "1");
        Projector.set(ViaAreas.SPARE, "cache");
        open(UpdateState.AVAILABLE);
        assertThat(words()).containsAtLeast("new 1.0.11", "live_newer_body");
        assertThat(words()).doesNotContain("live_next_body");
        assertThat(labels()).containsExactly("btn_later");
    }

    /** The settings of Android show the row "Lumen OS update" only while this screen can be opened. */
    @Test
    public void anImageWithoutUpdatesHidesTheScreen() {
        ComponentName row = new ComponentName(p.app, UpdaterActivity.class);
        for (String device : new String[] {"", "hb"}) {
            Projector.set("ro.lumen.ota.device", device);
            LumenApp app = new LumenApp();
            ReflectionHelpers.callInstanceMethod(ContextWrapper.class, app, "attachBaseContext", ClassParameter.from(Context.class, p.app));
            app.onCreate();
            assertWithMessage("'%s'", device).that(p.app.getPackageManager().getComponentEnabledSetting(row))
                    .isEqualTo(device.isEmpty() ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);
        }
    }

    @Test
    public void theRowOfTheModes() {
        open(UpdateState.IDLE);
        JobScheduler jobs = p.app.getSystemService(JobScheduler.class);
        assertThat(words()).contains("auto_notify");
        press("row_auto");
        assertThat(p.store().autoMode()).isEqualTo(AutoMode.DOWNLOAD);
        assertThat(words()).containsAtLeast("auto_download", "auto_hint");
        assertThat(jobs.getPendingJob(IdleInstall.JOB)).isNull();
        press("row_auto");
        assertThat(p.store().autoMode()).isEqualTo(AutoMode.INSTALL);
        assertThat(words()).containsAtLeast("auto_install", "auto_hint_install");
        assertThat(jobs.getPendingJob(IdleInstall.JOB)).isNotNull();
        press("row_auto");
        assertThat(p.store().autoMode()).isEqualTo(AutoMode.NOTIFY);
        assertThat(jobs.getPendingJob(IdleInstall.JOB)).isNull();
    }
}
