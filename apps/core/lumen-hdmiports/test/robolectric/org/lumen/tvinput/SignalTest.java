// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.graphics.SurfaceTexture;
import android.media.tv.TvContract;
import android.media.tv.TvInputHardwareInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.media.tv.TvInputService;
import android.media.tv.TvStreamConfig;
import android.net.Uri;
import android.os.Bundle;
import android.view.Surface;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.testkit.AppProcess;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/**
 * A source that sends nothing although its cable is in: the stream of the session is open and black. The projector app reads the vendor and tells it
 * (HdmiPorts), and the viewer hears that there is no video. In doubt there is a picture.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {SignalTest.Inputs.class, SignalTest.Framework.class, SignalTest.Port.class, SignalTest.Viewer.class})
public final class SignalTest {
    private static final String PICTURE = "picture", NO_VIDEO = "no video " + TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN;

    @Implements(value = HdmiInputs.class, isInAndroidSdk = false)
    public static final class Inputs {
        @Implementation protected static TvInputManager tim(Context c) { return Shadow.newInstanceOf(TvInputManager.class); }
        @Implementation protected static List<TvInputInfo> portInputs(Context c) { return List.of(); }
    }

    @Implements(TvInputManager.class)
    public static final class Framework {
        static TvInputManager.HardwareCallback cable;

        @Implementation protected TvInputManager.Hardware acquireTvInputHardware(int device, TvInputInfo info, TvInputManager.HardwareCallback c) {
            cable = c;
            return Shadow.newInstanceOf(TvInputManager.Hardware.class);
        }

        @Implementation protected void releaseTvInputHardware(int device, TvInputManager.Hardware h) { }
    }

    @Implements(TvInputManager.Hardware.class)
    public static final class Port {
        static boolean open;

        @Implementation protected boolean setSurface(Surface s, TvStreamConfig config) {
            open = s != null;
            return true;
        }

        @Implementation protected void setStreamVolume(float volume) { }
    }

    /** What the session tells the app with the TvView. */
    @Implements(TvInputService.Session.class)
    public static final class Viewer {
        static String hears;

        @Implementation protected void notifyVideoAvailable() { hears = PICTURE; }
        @Implementation protected void notifyVideoUnavailable(int reason) { hears = "no video " + reason; }
        @Implementation protected void notifyTuned(Uri channel) { }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private HdmiSession session;

    @Before public void aCableWithFiveVolts() {
        shadowOf(app).grantPermissions(HdmiStateProvider.PERMISSION);
        ProviderInfo i = new ProviderInfo();
        i.authority = HdmiPorts.AUTHORITY;
        i.name = HdmiStateProvider.class.getName();
        i.packageName = app.getPackageName();
        i.applicationInfo = app.getApplicationInfo();
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(HdmiStateProvider.class, HdmiPorts.AUTHORITY);
        opens();
    }

    private void opens() {
        TvInputHardwareInfo port = new TvInputHardwareInfo.Builder().deviceId(1).type(TvInputHardwareInfo.TV_INPUT_TYPE_HDMI).hdmiPortId(1).build();
        session = new HdmiSession(app, "in1", null, port, -1, true);
        session.onSetSurface(new Surface(new SurfaceTexture(0)));
        session.onTune(TvContract.buildChannelUriForPassthroughInput("in1"));
        AppProcess.settle();
        cable(1);
        assertThat(Viewer.hears).isEqualTo(PICTURE);
    }

    @After public void closes() {
        session.onRelease();
        AppProcess.settle();
        assertThat(HdmiStateProvider.streaming(1) || HdmiStateProvider.noSignal(1)).isFalse();
    }

    private static void cable(int generation) {
        Framework.cable.onStreamConfigChanged(new TvStreamConfig[] {new TvStreamConfig.Builder().streamId(1)
                .type(TvStreamConfig.STREAM_TYPE_INDEPENDENT_VIDEO_SOURCE).maxWidth(3840).maxHeight(2160).generation(generation).build()});
        AppProcess.settle();
    }

    private void told(int port, boolean none) {
        assertThat(HdmiPorts.tellSignal(app, port, none)).isTrue();
        AppProcess.settle();
    }

    private int[] streams() {
        Bundle b = app.getContentResolver().call(HdmiPorts.URI, "hdmi_state", null, null);
        assertWithMessage("the port stays on screen, the relink asks for it").that(b.getIntArray("ports")).asList().containsExactly(1);
        return b.getIntArray("streams");
    }

    @Test public void theViewerHearsItAndTheStreamStaysOpen() {
        assertThat(streams()).asList().containsExactly(1);
        for (int s = 0; s < 30; s += 2) {
            told(1, true);
            assertThat(Viewer.hears).isEqualTo(NO_VIDEO);
            AppProcess.run(2_000, 250);
            assertWithMessage("said again every 2 s").that(Viewer.hears).isEqualTo(NO_VIDEO);
        }
        assertThat(streams()).isEmpty();
        assertThat(Port.open).isTrue();
        told(1, false);
        assertThat(Viewer.hears).isEqualTo(PICTURE);
        assertThat(streams()).asList().containsExactly(1);
    }

    /** The projector app has died, or its vendor answers no more. */
    @Test public void aWordThatNobodyRepeatsIsForgotten() {
        told(1, true);
        AppProcess.run(8_000, 250);
        assertThat(Viewer.hears).isEqualTo(PICTURE);
    }

    @Test public void aWordAboutSomethingElseCoversNoPicture() {
        told(2, true);
        assertWithMessage("another port").that(Viewer.hears).isEqualTo(PICTURE);
        told(1, true);
        assertThat(Viewer.hears).isEqualTo(NO_VIDEO);
        cable(2);
        assertWithMessage("another cable").that(Viewer.hears).isEqualTo(PICTURE);
        told(1, true);
        closes();
        opens();                                                        // and it shows a picture: another session
    }
}
