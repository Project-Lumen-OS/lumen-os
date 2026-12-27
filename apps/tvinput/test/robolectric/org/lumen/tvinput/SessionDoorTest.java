// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Context;
import android.media.tv.TvContract;
import android.media.tv.TvInputHardwareInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.view.KeyEvent;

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
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** An app with a TvView of its own shows HDMI without our viewer: the session asks the child lock before it takes the hardware or calls the console. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {SessionDoorTest.Inputs.class, SessionDoorTest.Cec.class})
public final class SessionDoorTest {
    private static final String ONE = FakePorts.id(1);

    @Implements(value = HdmiInputs.class, isInAndroidSdk = false)
    public static final class Inputs {
        /** How often a session reached for the hardware, nothing else asks for this manager here. */
        static int reached;

        @Implementation protected static TvInputManager tim(Context c) {
            reached++;
            return null;
        }

        @Implementation protected static TvInputInfo info(Context c, String input) { return null; }
        @Implementation protected static String stateInputId(Context c, String input) { return input; }
    }

    @Implements(value = CecHelper.class, isInAndroidSdk = false)
    public static final class Cec {
        static final List<String> CALLS = new ArrayList<>();

        @Implementation protected static void route(Context c, int device, int port) { CALLS.add("route " + port); }
        @Implementation protected static void selectInternal(Context c) { }
        @Implementation protected static boolean sourceKnown(Context c, int port) { return true; }
        @Implementation protected static boolean isForwardableKey(int code) { return true; }

        @Implementation protected static boolean sendKey(Context c, int code, boolean down) { return CALLS.add("key " + code); }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final Executor before = HdmiDoor.worker;
    private HdmiSession session;

    @Before public void aProjectorWithHome() {
        HdmiDoor.worker = Runnable::run;
        FakeLock.setupDone(app);
        Inputs.reached = 0;
        Cec.CALLS.clear();
    }

    @After public void gone() {
        session.onRelease();
        AppProcess.settle();
        HdmiDoor.worker = before;
    }

    private void tune() {
        TvInputHardwareInfo port = new TvInputHardwareInfo.Builder().deviceId(1).type(TvInputHardwareInfo.TV_INPUT_TYPE_HDMI).hdmiPortId(1).build();
        session = new HdmiSession(app, ONE, null, port, -1, HdmiDoor.session(app, ONE));
        session.onSetMain(true);
        session.onTune(TvContract.buildChannelUriForPassthroughInput(ONE));
        session.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP));
        AppProcess.settle();
    }

    @Test public void withoutALockItPlaysAsBefore() {
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        tune();
        assertThat(Inputs.reached).isAtLeast(1);
        assertThat(Cec.CALLS).containsExactly("route 1", "key " + KeyEvent.KEYCODE_DPAD_UP);
        assertThat(FakeLock.CALLS).isEmpty();
    }

    @Test public void behindTheLockThereIsNoPictureNoSoundAndNoConsole() {
        for (Says says : new Says[] {Says.ASKED, Says.NOTHING}) {
            FakeLock.install(app, FakeLock.ACTS, says);
            tune();
            assertThat(FakeLock.CALLS).containsExactly("start input:" + ONE);
            assertWithMessage(says + "").that(Inputs.reached).isEqualTo(0);
            assertWithMessage(says + "").that(Cec.CALLS).isEmpty();
        }
    }

    @Test public void whatHomeLetsInPlaysAfterTheAnswer() {
        FakeLock.install(app, null, Says.OPEN);
        tune();
        assertThat(FakeLock.CALLS).containsExactly("start input:" + ONE);
        assertThat(Inputs.reached).isAtLeast(1);
        assertWithMessage("the key came before the answer").that(Cec.CALLS).containsExactly("route 1");
    }

    /** The viewer has asked already. */
    @Test public void theSessionOfTheViewerAsksNothing() {
        FakeLock.install(app, FakeLock.ACTS, Says.NOTHING);
        HdmiDoor viewer = new HdmiDoor(app);
        viewer.shows(ONE);
        tune();
        assertThat(FakeLock.CALLS).isEmpty();
        assertThat(Inputs.reached).isAtLeast(1);
        viewer.stopped();
        assertThat(HdmiDoor.session(app, ONE)).isFalse();
    }
}
