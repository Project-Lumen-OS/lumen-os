// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Notification;
import android.app.NotificationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.PowerManager;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

import org.junit.Test;
import org.lumen.testkit.PrefsDisk;

/**
 * What the user can rely on while an update is loaded and installed: nothing is installed that he has not confirmed,
 * nothing that is not ours, a small package that fails gives way to the whole one, and the projector never restarts by
 * itself.
 */
public final class UpdateServiceTest extends OnAProjector {
    private static final String SWITCH_LATER = " SWITCH_SLOT_ON_REBOOT=0", SWITCH = " SWITCH_SLOT_ON_REBOOT=1";
    private static final int CHANGED = ApplyEnd.CODE_SOURCE_CHANGED, WRITTEN = Ota.ERR_UPDATED_BUT_NOT_ACTIVE;

    /** The user looks for an update, sees it and presses "Download and install". */
    private void confirm() {
        assertThat(Checker.check(p.app).outcome).isEqualTo(CheckOutcome.OFFER);
        Store st = p.store();
        st.setFirmwareConsent(true);
        st.setConfirmedSha(offer().sha256);
    }

    private void confirmAndInstall() {
        confirm();
        p.ask(UpdateService.ACTION_DOWNLOAD, true);
    }

    private UpdateManifest.Pkg offer() {
        try {
            return UpdateManifest.Pkg.parse(p.store().packageJson());
        } catch (org.json.JSONException e) {
            throw new AssertionError(p.store().packageJson(), e);
        }
    }

    private String offered() { return offer().fileName(); }

    private String told() {
        Notification n = shadowOf(p.app.getSystemService(NotificationManager.class)).getNotification(UpdateNotices.RESULT);
        return n == null ? "nothing" : n.extras.getString(Notification.EXTRA_TITLE);
    }

    private int restarts() { return shadowOf(p.app.getSystemService(PowerManager.class)).getTimesRebooted(); }

    private Bundle whatHomeShows() {
        shadowOf(p.app).grantPermissions(Ota.PERM_STATE);
        StateProvider home = new StateProvider();
        home.attachInfo(p.app, new android.content.pm.ProviderInfo());
        return home.call("state", null, null);
    }

    // ------------------------------------------------------------------ the user's word
    @Test
    public void theConfirmedPackageIsInstalledAndWaitsForTheRestart() throws Exception {
        another(Projector.COPIES_ALL);
        FakeGitHub.Release r = p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        assertThat(p.engine).containsExactly("apply " + r.full + SWITCH);
        assertThat(p.store().pendingTarget()).isEqualTo("lumen-1.0.11");
        p.ends(Ota.ERR_SUCCESS);
        p.until(UpdateState.READY);
        p.until("the end of the service", p::idle);
        assertThat(told()).isEqualTo("n_ready_title");
        assertThat(p.copies).isEmpty();
        assertWithMessage("the user restarts").that(restarts()).isEqualTo(0);
    }

    /** After the restart nobody could say how the update went, so it does not begin, and the user hears of it. */
    @Test
    public void withoutItsMarkOnTheDiskNoInstallBegins() throws Exception {
        p.release("1.0.11", null).publish();
        confirm();
        p.ask(UpdateService.ACTION_DOWNLOAD, false);
        p.until("the end of the service", p::idle);
        PrefsDisk disk = new PrefsDisk(p.app.createDeviceProtectedStorageContext()).refuses();
        try {
            p.ask(UpdateService.ACTION_INSTALL, false);
            p.until(UpdateState.ERROR);
            p.until("the end of the service", p::idle);
        } finally {
            disk.accepts();
        }
        assertThat(p.engine).isEmpty();
        assertThat(p.store().errorRes()).isEqualTo("err_install_unknown");
        assertThat(p.store().pendingTarget()).isEmpty();
    }

    @Test
    public void withoutTheUsersWordItIsOnlyLoaded() {
        FakeGitHub.Release r = p.release("1.0.11", null).publish();
        confirm();
        p.store().setConfirmedSha("");
        p.ask(UpdateService.ACTION_DOWNLOAD, true);
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
        assertThat(p.files()).contains(r.full);
        assertThat(told()).isEqualTo("avail_title");
        assertThat(p.engine).isEmpty();
    }

    /** What he saw was 1.0.11: 1.0.12 is loaded in its place and waits for him with its own notes. */
    @Test
    public void aNewerVersionWaitsForItsOwnWord() {
        p.release("1.0.11", null).publish();
        confirm();
        p.ask(UpdateService.ACTION_DOWNLOAD, false);
        p.until("the end of the service", p::idle);
        FakeGitHub.Release newer = p.release("1.0.12", null).publish();
        p.ask(UpdateService.ACTION_INSTALL, false);
        p.until("the end of the service", p::idle);
        assertThat(offered()).isEqualTo(newer.full);
        assertThat(p.files()).containsExactly(newer.full, newer.full + ".metadata");
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
        assertThat(p.store().confirmedSha()).isEmpty();
        assertThat(told()).isEqualTo("avail_title");
        assertThat(p.engine).isEmpty();
        // and now he confirms this one
        p.store().setConfirmedSha(offer().sha256);
        p.ask(UpdateService.ACTION_INSTALL, false);
        p.waitForInstall(1);
        assertThat(p.engine).containsExactly("apply " + newer.full + SWITCH_LATER);
    }

    @Test
    public void nothingIsInstalledBeforeTheUserAllowsTheFirmware() {
        p.release("1.0.11", null).publish();
        confirm();
        p.store().setFirmwareConsent(false);
        p.ask(UpdateService.ACTION_DOWNLOAD, true);
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
        assertThat(p.engine).isEmpty();
    }

    @Test
    public void aSecondPressChangesNothing() {
        p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        p.ask(UpdateService.ACTION_INSTALL, false);
        p.ask(UpdateService.ACTION_DOWNLOAD, true);
        p.ask(UpdateService.ACTION_WATCH, false);
        p.ends(WRITTEN);
        p.until(UpdateState.READY);
        assertThat(p.applied()).isEqualTo(1);
    }

    /** From the last check on Lumen Home shows the install, not once more an offer. */
    @Test
    public void theInstallIsShownFromItsLastCheckOn() {
        p.release("1.0.11", null).publish();
        confirm();
        p.ask(UpdateService.ACTION_DOWNLOAD, false);
        p.until("the end of the service", p::idle);
        assertThat(whatHomeShows().getString("state")).isEqualTo("downloaded");
        List<String> shown = new java.util.concurrent.CopyOnWriteArrayList<>();
        p.github.onRead = () -> {
            Bundle b = whatHomeShows();
            shown.add(b.getString("state") + " " + b.getFloat("progress"));
        };
        p.ask(UpdateService.ACTION_INSTALL, false);
        p.waitForInstall(1);
        assertThat(shown).isNotEmpty();
        assertThat(new java.util.TreeSet<>(shown)).containsExactly("installing 0.0");
        p.github.onRead = () -> { };
        p.ends(Ota.ERR_USER_CANCELED);
        p.until("the end of the service", p::idle);
        assertWithMessage("and an offer again when the install is over").that(whatHomeShows().getString("state")).isEqualTo("downloaded");
    }

    /** Home compares the word. In Turkish a small I has no dot, and an update that waits was none. */
    @Test
    public void aStateHasOneWordInEveryLanguage() {
        Locale before = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr"));
        try {
            p.store().setState(UpdateState.AVAILABLE);
            assertThat(whatHomeShows().getString("state")).isEqualTo("available");
        } finally {
            Locale.setDefault(before);
        }
    }

    // ------------------------------------------------------------------ what is ours
    @Test
    public void aManifestThatWeDidNotSignIsRefused() {
        FakeGitHub.Release r = p.release("1.0.11", null).publish();
        p.github.put(Projector.STABLE, r.json().replace("Faster", "Foster").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Newest.pairPauseMs = 1;
        assertThat(Checker.check(p.app).res).isEqualTo("err_signature");
        assertThat(p.store().packageJson()).isEmpty();
        assertThat(p.store().state()).isEqualTo(UpdateState.ERROR);
    }

    @Test
    public void theUpdateOfAnotherProjectorIsRefused() {
        p.github.release("x50", Projector.STABLE, "1.0.11", null).publish();
        assertThat(Checker.check(p.app).res).isEqualTo("err_signature");
        assertThat(p.store().packageJson()).isEmpty();
    }

    /** Every byte counts: the package that update_engine would get is not the one that we signed. */
    @Test
    public void aDamagedPackageIsNotInstalled() {
        FakeGitHub.Release r = p.release("1.0.11", null).publish();
        spoil(r.full);
        confirmAndInstall();
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.ERROR);
        assertThat(p.store().errorRes()).isEqualTo("err_hash");
        assertThat(p.engine).isEmpty();
    }

    @Test
    public void aPackageThatUpdateEngineDoesNotTrustIsNotInstalled() {
        FakeGitHub.Release r = p.release("1.0.11", null).publish();
        p.unsigned.add(r.full + ".metadata");
        confirmAndInstall();
        p.until("the end of the service", p::idle);
        assertThat(p.store().errorRes()).isEqualTo("err_signature");
        assertThat(p.engine).isEmpty();
    }

    private void spoil(String file) {
        byte[] b = p.github.get(file).clone();
        b[b.length - 1] ^= 1;
        p.github.put(file, b);
    }

    // ------------------------------------------------------------------ the small package
    @Test
    public void aSmallPackageThatCannotBeLoadedGivesWayToTheWholeOne() throws Exception {
        for (String fault : List.of("damaged", "not there", "damaged at its start", "not there at its start")) {
            another(Projector.HB);
            FakeGitHub.Release r = p.release("1.0.11", "lumen-1.0.10").publish();
            confirm();
            assertWithMessage(fault).that(offered()).isEqualTo(r.delta);
            String file = fault.endsWith("start") ? FakeGitHub.Release.metadata(r.delta) : r.delta;
            if (fault.startsWith("damaged")) spoil(file);
            else p.github.remove(file);
            p.ask(UpdateService.ACTION_DOWNLOAD, true);
            p.until("the end of the service", p::idle);
            assertWithMessage(fault).that(offered()).isEqualTo(r.full);
            assertWithMessage(fault).that(p.files()).containsExactly(r.full, r.full + ".metadata");
            assertWithMessage(fault).that(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
            // he has confirmed the small one, so the whole one waits for him
            assertWithMessage(fault).that(p.engine).isEmpty();
            // and the next check does not come back with the one that failed
            Checker.check(p.app);
            assertWithMessage(fault).that(offered()).isEqualTo(r.full);
        }
    }

    @Test
    public void aSmallPackageThatCannotBeInstalledGivesWayToTheWholeOne() {
        FakeGitHub.Release r = p.release("1.0.11", "lumen-1.0.10").publish();
        confirmAndInstall();
        p.waitForInstall(1);
        assertThat(p.engine).containsExactly("apply " + r.delta + SWITCH_LATER);
        p.ends(15);
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
        assertThat(offered()).isEqualTo(r.full);
        assertThat(p.store().pendingTarget()).isEmpty();
        assertThat(p.applied()).isEqualTo(1);
    }

    @Test
    public void aSmallPackageThatUpdateEngineDoesNotTrustGivesWayToTheWholeOne() {
        FakeGitHub.Release r = p.release("1.0.11", "lumen-1.0.10").publish();
        p.unsigned.add(r.delta + ".metadata");
        confirmAndInstall();
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
        assertThat(offered()).isEqualTo(r.full);
        assertThat(p.engine).isEmpty();
    }

    // ------------------------------------------------------------------ a partition changed during the install
    /** An input or the picture was switched meanwhile. The package is fine, so the same one goes once more, without a new download. */
    @Test
    public void theSamePackageOnceMoreThenTheWholeOne() {
        FakeGitHub.Release r = p.release("1.0.11", "lumen-1.0.10").publish();
        confirmAndInstall();
        p.waitForInstall(1);
        int loaded = p.github.asked.size();
        p.ends(CHANGED);
        p.waitForInstall(2);
        assertThat(p.engine).containsExactly("apply " + r.delta + SWITCH_LATER, "apply " + r.delta + SWITCH_LATER);
        assertThat(p.github.asked.subList(loaded, p.github.asked.size())).doesNotContain(r.delta);
        p.ends(CHANGED);
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
        assertThat(offered()).isEqualTo(r.full);
    }

    @Test
    public void theWholePackageTwiceThenTheReason() {
        p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        p.ends(CHANGED);
        p.waitForInstall(2);
        p.ends(CHANGED);
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.ERROR);
        assertThat(p.store().errorRes()).isEqualTo("err_install_changed");
        assertThat(p.applied()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ the last copy
    @Test
    public void theSlotIsSwitchedOnlyAfterTheLastCopy() {
        FakeGitHub.Release r = p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        assertThat(Projector.notices()).isEmpty();
        assertThat(org.lumen.remote.keys.UpdateHold.active()).isFalse();
        p.ends(WRITTEN);
        p.until(UpdateState.READY);
        assertThat(p.copies).containsExactly("notice 1, remote held true, slot switched false");
        assertThat(p.engine).containsExactly("apply " + r.full + SWITCH_LATER, "switch").inOrder();
        shadowOf(Looper.getMainLooper()).idle();
        assertWithMessage("the notice is gone").that(Projector.notices()).isEmpty();
        assertWithMessage("the remote is free").that(org.lumen.remote.keys.UpdateHold.active()).isFalse();
        assertThat(restarts()).isEqualTo(0);
    }

    @Test
    public void withoutTheLastCopyTheSlotStays() throws Exception {
        for (String answer : List.of("bad:changed xgimiconfig", "bad:never vbmeta")) {
            another(Projector.HB);
            p.copyAnswer = answer;
            p.release("1.0.11", null).publish();
            confirmAndInstall();
            p.waitForInstall(1);
            p.ends(WRITTEN);
            p.until("the end of the service", p::idle);
            assertWithMessage(answer).that(p.store().state()).isEqualTo(UpdateState.ERROR);
            assertWithMessage(answer).that(p.store().errorRes()).isEqualTo(answer.contains("changed") ? "err_install_changed" : "err_install_unknown");
            assertWithMessage(answer).that(p.engine).doesNotContain("switch");
            assertWithMessage(answer).that(p.store().pendingTarget()).isEmpty();
            assertWithMessage(answer).that(org.lumen.remote.keys.UpdateHold.active()).isFalse();
            shadowOf(Looper.getMainLooper()).idle();
            assertWithMessage(answer).that(Projector.notices()).isEmpty();
        }
    }

    /** Android stopped the app between the install and its last copy: the next start of the app does the copy. */
    @Test
    public void theLastCopyIsNotForgotten() {
        p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        p.restartApp();
        p.store().setFinishDue(true);
        p.reports(Ota.UE_IDLE);
        p.ask(UpdateService.ACTION_WATCH, false);
        p.until(UpdateState.READY);
        assertThat(p.copies).hasSize(1);
        assertThat(p.engine).contains("switch");
    }

    /** Nobody tells the end of an install whose update_engine died. The user gets an error in place of a bar that stands still for ever. */
    @Test
    public void updateEngineDiesDuringTheInstall() {
        p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        p.engineDies();
        p.until("the end of the service", p::idle);
        assertThat(p.store().state()).isEqualTo(UpdateState.ERROR);
        assertThat(p.store().errorRes()).isEqualTo("err_install_unknown");
        assertThat(p.store().pendingTarget()).isEmpty();
        // the next try is heard by the new one
        p.store().setState(UpdateState.DOWNLOADED);
        p.ask(UpdateService.ACTION_INSTALL, false);
        p.waitForInstall(2);
        p.ends(WRITTEN);
        p.until(UpdateState.READY);
    }

    // ------------------------------------------------------------------ a stick
    @Test
    public void aStickWithoutThePackageTakesNothingAway() throws Exception {
        FakeGitHub.Release loaded = p.release("1.0.11", null).publish();
        confirm();
        p.ask(UpdateService.ACTION_DOWNLOAD, false);
        p.until("the end of the service", p::idle);
        FakeGitHub.Release newer = p.release("1.0.12", null).publish();
        p.stick(Projector.STABLE, Projector.STABLE + ".sig");
        assertThat(Checker.checkUsb(p.app).res).isEqualTo("usb_none");
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
        assertThat(offered()).isEqualTo(loaded.full);
        assertThat(p.files()).containsExactly(loaded.full, loaded.full + ".metadata");
        p.stick(Projector.STABLE, Projector.STABLE + ".sig", newer.full);
        assertThat(Checker.checkUsb(p.app).outcome).isEqualTo(CheckOutcome.OFFER);
        assertThat(offered()).isEqualTo(newer.full);
        assertThat(p.store().fromUsb()).isTrue();
    }

    // ------------------------------------------------------------------ cancel
    /** The server says nothing in this moment. Cancel does not wait for it, and what it says later comes to nobody. */
    @Test
    public void cancelDoesNotWaitForAServer() throws Exception {
        for (String silent : List.of("the start of the package", "the package")) {
            another(Projector.HB);
            FakeGitHub.Release r = p.release("1.0.11", null).publish();
            confirm();
            String file = silent.equals("the package") ? r.full : FakeGitHub.Release.metadata(r.full);
            CountDownLatch speaks = new CountDownLatch(1);
            p.github.onRead = () -> {
                if (p.github.asked.contains(file)) awaits(speaks);
            };
            p.ask(UpdateService.ACTION_DOWNLOAD, true);
            p.until("the server is asked", () -> p.github.asked.contains(file));
            p.nobodyIsLeftBehind();
            p.ask(UpdateService.ACTION_CANCEL, false);
            p.until("the end of the service, with the server still silent", p::idle);
            speaks.countDown();
            Projector.pass(500);
            assertWithMessage(silent).that(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
            assertWithMessage(silent).that(p.files()).isEmpty();
        }
    }

    private static void awaits(CountDownLatch l) {
        try {
            l.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** update_engine answers a cancel only when it stops writing. The screen must not wait for that. */
    @Test
    public void cancelDoesNotHoldTheScreen() {
        p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        p.cancelHeld = new CountDownLatch(1);
        p.ask(UpdateService.ACTION_CANCEL, false);
        assertWithMessage("the press came back while update_engine still writes").that(p.engine).doesNotContain("cancel");
        assertThat(p.files()).isNotEmpty();
        p.cancelHeld.countDown();
        p.until("the end of the service", p::idle);
        assertThat(p.cancelledOn).isNotSameInstanceAs(Thread.currentThread());
        assertThat(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
        assertThat(p.files()).isEmpty();
    }

    /** The install ended in the moment of the press: the next restart must not bring it. */
    @Test
    public void cancelTakesBackAnInstallThatHasJustEnded() throws Exception {
        another(Projector.COPIES_ALL);
        p.release("1.0.11", null).publish();
        confirmAndInstall();
        p.waitForInstall(1);
        p.reports(Ota.UE_NEED_REBOOT);
        p.ask(UpdateService.ACTION_CANCEL, false);
        p.until("the end of the service", p::idle);
        assertThat(p.engine).contains("do not switch");
        assertThat(p.store().pendingTarget()).isEmpty();
        assertThat(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
    }

    /** update_engine tells the end of the install on its own thread, while the clean-up of Cancel is at work on another one. */
    @Test
    public void afterCancelTheOfferIsBackWhoeverComesFirst() throws Exception {
        for (int end : new int[] {Ota.ERR_USER_CANCELED, WRITTEN, CHANGED}) {
            for (String first : List.of("the end", "the clean-up", "both at once")) {
                String order = "code " + end + ", first " + first;
                another(Projector.HB);
                p.release("1.0.11", null).publish();
                confirmAndInstall();
                p.waitForInstall(1);
                p.endsAfterCancel = true;
                CountDownLatch cancel = new CountDownLatch(1);
                if (first.equals("the clean-up")) cancel.countDown();
                if (first.equals("both at once")) {
                    p.whileItEnds = () -> {
                        cancel.countDown();
                        Projector.holdUntil(() -> p.store().state() == UpdateState.AVAILABLE || cleanUpWaits());
                    };
                }
                p.cancelHeld = cancel;
                p.ask(UpdateService.ACTION_CANCEL, false);
                if (first.equals("the clean-up")) p.until("the end of the service", p::idle);
                p.ends(end);
                p.heard();
                cancel.countDown();
                p.until("the end of the service", p::idle);
                assertWithMessage(order).that(p.store().state()).isEqualTo(UpdateState.AVAILABLE);
                assertWithMessage(order).that(p.files()).isEmpty();
                assertWithMessage(order + ": no last copy for the next install").that(p.store().finishDue()).isFalse();
                assertWithMessage(order).that(p.store().pendingTarget()).isEmpty();
                assertWithMessage(order).that(p.applied()).isEqualTo(1);
            }
        }
    }

    /** The worker of the service stands before a door that another thread has closed. */
    private static boolean cleanUpWaits() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(t -> t.getName().equals("updater") && t.getState() == Thread.State.BLOCKED);
    }

    // ------------------------------------------------------------------ Lumen OS Live
    @Test
    public void lumenOsLiveNeverLoadsOrInstalls() {
        p.release("1.0.11", null).publish();
        Projector.set("ro.gsid.image_running", "1");
        for (String action : List.of(UpdateService.ACTION_DOWNLOAD, UpdateService.ACTION_INSTALL)) {
            UpdateService.start(p.app, action, true);
            assertWithMessage(action).that(shadowOf(p.app).getNextStartedService()).isNull();
        }
    }
}
