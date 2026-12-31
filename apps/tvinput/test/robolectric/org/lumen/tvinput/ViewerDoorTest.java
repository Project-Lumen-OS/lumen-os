// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeLock;
import org.lumen.testkit.FakeLock.Says;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.LateTvProvider;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPowerManager;

/** The child lock at the HDMI viewer, where every way to an input ends: nothing is tuned and no sound is taken before the lock lets the input in. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-xhdpi", shadows = {NamedResources.class, NoVirtualDevices.class, ViewerTest.Ports.class, ViewerDoorTest.Inputs.class, ViewerTest.Picture.class})
public final class ViewerDoorTest {
    private static final String ONE = FakePorts.id(1), TWO = FakePorts.id(2), CONSOLE = "org.lumen.tvinput/.HdmiInputService/HDMI1000E1";

    /** Two ports, and a console on the first one with an input of its own. */
    @Implements(value = HdmiInputs.class, isInAndroidSdk = false)
    public static final class Inputs {
        @Implementation protected static TvInputManager tim(Context c) { return null; }
        @Implementation protected static boolean isOurPortInput(Context c, String input) { return true; }
        @Implementation protected static boolean there(Context c, String input) { return true; }
        @Implementation protected static String labelOf(Context c, String input) { return "HDMI"; }
        @Implementation protected static String stateInputId(Context c, String input) { return CONSOLE.equals(input) ? ONE : input; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final Executor before = HdmiDoor.worker;
    /** The questions to Home that are on their way. */
    private final List<Runnable> out = new ArrayList<>();
    private ActivityController<PassthroughActivity> viewer;

    @Before public void aProjectorWithHome() {
        NamedResources.use(R.class);
        ViewerTest.Picture.calls.clear();
        ViewerTest.Ports.now = new PortState.Snapshot();
        ViewerTest.Ports.now.port = 1;
        ViewerTest.Ports.now.portLabel = "HDMI 1";
        ViewerTest.Ports.now.state = PortState.ON;
        PassthroughActivity.sShowingInputId = null;
        HdmiDoor.worker = out::add;
        FakeLock.setupDone(app);
    }

    @After public void gone() {
        if (viewer != null) viewer.close();
        HdmiDoor.worker = before;
    }

    private static List<String> tuned() { return ViewerTest.Picture.calls; }

    /** The viewer comes to the screen. Nothing of what it has begun on another thread has an answer yet. */
    private void start(String input, String reason) {
        viewer = Robolectric.buildActivity(PassthroughActivity.class, HdmiInputs.viewerIntent(app, input, reason)).create().start().resume();
    }

    /** Home answers what it was asked. */
    private void answer(Says says) {
        FakeLock.says = says;
        for (Runnable r : new ArrayList<>(out)) r.run();
        out.clear();
        AppProcess.settle();
    }

    private Object focus() { return shadowOf(app.getSystemService(AudioManager.class)).getLastAudioFocusRequest(); }

    private void screen(boolean on) { ((ShadowPowerManager) shadowOf(app.getSystemService(PowerManager.class))).turnScreenOn(on); }

    // ------------------------------------------------------------------ nothing against it

    @Test public void withoutALockItOpensAtOnce() {
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        start(ONE, "boot");
        assertThat(tuned()).containsExactly("tune " + ONE);
        assertThat(focus()).isNotNull();
        assertThat(out).isEmpty();
    }

    @Test public void anInputThatTheParentHasPickedOpensAtOnce() {
        FakeLock.install(app, FakeLock.HDMI1_PICKED, Says.NOTHING);
        start(CONSOLE, "cec");
        assertWithMessage("a console is on its port").that(tuned()).containsExactly("tune " + CONSOLE);
        assertThat(out).isEmpty();
    }

    @Test public void anImageWithoutHomeAndTheFirstSetupAskNobody() {
        start(ONE, "boot");
        assertThat(tuned()).containsExactly("tune " + ONE);
        viewer.close();
        tuned().clear();
        FakeLock.install(app, null, Says.NOTHING);
        android.provider.Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", 0);
        start(ONE, "boot");
        assertThat(tuned()).containsExactly("tune " + ONE);
        assertThat(out).isEmpty();
    }

    // ------------------------------------------------------------------ the lock is asked

    /** The source of the power on, a console that wakes, a cable, a key of the remote, the list, an app with the address of the input: all of them come here. */
    @Test public void noWayPassesTheLock() {
        for (String way : new String[] {"boot", "wake", "cec", "cec_wake", "plug", "key", "source_key", "source_page", null}) {
            FakeLock.install(app, FakeLock.ACTS, Says.ASKED);
            Intent i = way != null ? HdmiInputs.viewerIntent(app, ONE, way)
                    : new Intent(Intent.ACTION_VIEW, Uri.parse(TvContract.buildChannelUriForPassthroughInput(ONE).toString()));
            viewer = Robolectric.buildActivity(PassthroughActivity.class, i).create().start().resume();
            AppProcess.settle();
            assertWithMessage(way).that(tuned()).isEmpty();
            assertWithMessage(way).that(focus()).isNull();
            assertWithMessage(way).that(viewer.get().isFinishing()).isFalse();
            answer(Says.ASKED);
            assertWithMessage(way).that(FakeLock.CALLS).containsExactly("enter input:" + ONE);
            assertWithMessage(way).that(tuned()).isEmpty();
            assertWithMessage("the password screen opens it again").that(viewer.get().isFinishing()).isTrue();
            assertThat(FakeLock.then.getComponent().getClassName()).isEqualTo(PassthroughActivity.class.getName());
            assertThat(FakeLock.then.getData()).isEqualTo(TvContract.buildChannelUriForPassthroughInput(ONE));
            viewer.close();
            tuned().clear();
        }
    }

    /** Lumen Home starts the viewer again behind the password, and an app without the rights of the system waits for the type of a link that has none. */
    @Test public void whatHomeStartsLaterDoesNotWaitForTheTvProvider() {
        LateTvProvider.install();
        FakeLock.install(app, FakeLock.ACTS, Says.ASKED);
        start(ONE, "boot");
        AppProcess.settle();
        answer(Says.ASKED);
        assertThat(LateTvProvider.typeOf(app, FakeLock.then)).isEqualTo(TvContract.Channels.CONTENT_ITEM_TYPE);
    }

    /** The first start after an update: how the lock stands is not known until Home is there. */
    @Test public void unknownIsNotOpen() {
        FakeLock.install(app, null, Says.OPEN);
        start(CONSOLE, "boot");
        AppProcess.settle();
        assertThat(tuned()).isEmpty();
        answer(Says.OPEN);
        assertThat(FakeLock.CALLS).containsExactly("enter input:" + ONE);
        assertThat(tuned()).containsExactly("tune " + CONSOLE);
        assertThat(focus()).isNotNull();
    }

    @Test public void aHomeThatSaysNothingOpensNothing() {
        FakeLock.install(app, FakeLock.ACTS, Says.NOTHING);
        start(ONE, "key");
        answer(Says.NOTHING);
        assertThat(tuned()).isEmpty();
        assertThat(viewer.get().isFinishing()).isTrue();
    }

    @Test public void theInputOnScreenStaysWhileAnotherOneIsAskedFor() {
        FakeLock.install(app, FakeLock.HDMI1_PICKED, Says.ASKED);
        start(ONE, "key");
        viewer.newIntent(HdmiInputs.viewerIntent(app, TWO, "cec"));
        answer(Says.ASKED);
        assertThat(FakeLock.CALLS).containsExactly("enter input:" + TWO);
        assertThat(viewer.get().isFinishing()).isFalse();
        assertThat(tuned()).containsExactly("tune " + ONE);
        viewer.pause().stop().restart().resume();          // back from under the password screen
        assertThat(tuned()).containsExactly("tune " + ONE, "reset", "tune " + ONE).inOrder();
    }

    /** The answer to the first question comes after the second one was asked: only the newest counts. */
    @Test public void aLateAnswerOpensNothing() {
        FakeLock.install(app, FakeLock.HDMI1_PICKED, Says.OPEN);
        start(ONE, "key");
        viewer.newIntent(HdmiInputs.viewerIntent(app, TWO, "cec"));
        viewer.newIntent(HdmiInputs.viewerIntent(app, ONE, "key"));
        answer(Says.OPEN);
        assertThat(tuned()).containsExactly("tune " + ONE);
    }

    // ------------------------------------------------------------------ how long it is let in

    @Test public void theSleepOfTheProjectorAsksNoSecondTime() {
        FakeLock.install(app, FakeLock.ACTS, Says.OPEN);
        start(ONE, "key");
        answer(Says.OPEN);
        screen(false);
        viewer.pause().stop();
        screen(true);
        viewer.restart().resume();
        assertThat(out).isEmpty();
        assertThat(tuned()).containsExactly("tune " + ONE, "reset", "tune " + ONE).inOrder();
    }

    @Test public void behindAnotherScreenItAsksAgain() {
        FakeLock.install(app, FakeLock.ACTS, Says.OPEN);
        start(ONE, "key");
        answer(Says.OPEN);
        viewer.pause().stop();
        viewer.newIntent(HdmiInputs.viewerIntent(app, ONE, "source_key"));
        viewer.restart().resume();
        assertThat(tuned()).containsExactly("tune " + ONE, "reset").inOrder();
        answer(Says.ASKED);
        assertThat(FakeLock.CALLS).containsExactly("enter input:" + ONE, "enter input:" + ONE);
        assertThat(tuned()).containsExactly("tune " + ONE, "reset").inOrder();
        assertThat(viewer.get().isFinishing()).isTrue();
    }

    @Test public void aTimeThatIsUsedUpAsksAlsoAfterTheSleep() {
        FakeLock.install(app, FakeLock.ACTS, Says.OPEN);
        start(ONE, "key");
        answer(Says.OPEN);
        screen(false);
        viewer.pause().stop();
        FakeLock.sign(app, FakeLock.TIME_OVER);
        screen(true);
        viewer.restart().resume();
        assertThat(tuned()).containsExactly("tune " + ONE, "reset").inOrder();
        answer(Says.ASKED);
        assertThat(viewer.get().isFinishing()).isTrue();
    }

    @Test public void homeHearsThatTheViewerIsGone() throws Exception {
        FakeLock.install(app, FakeLock.ACTS, Says.OPEN);
        start(ONE, "key");
        answer(Says.OPEN);
        viewer.pause().stop().destroy();
        while (!FakeLock.CALLS.contains("left input:" + ONE)) Thread.sleep(1);
    }
}
