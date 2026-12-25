// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.lumen.audio.MediaPath;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.SwitchBlank;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.testkit.AppProcess;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** A console on HDMI: what an MT9681 vendor gets when its picture comes on screen and goes again, in the order of the stock player. */
@Config(qualifiers = "w1920dp-h1080dp-mdpi")
public final class X50InputTest extends X50Evening {
    private static final int BLANK = 0, SHOWN = 1;

    /** The app of the HDMI inputs, as far as others ask it. */
    public static final class HdmiApp extends ContentProvider {
        static volatile int[] ports = {};

        @Override public Bundle call(String method, String arg, Bundle extras) {
            Bundle b = new Bundle();
            b.putIntArray("ports", ports);
            b.putBoolean("announces_sessions", true);
            return b;
        }

        @Override public boolean onCreate() { return true; }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }

        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    private void projector(String model) {
        nothingIsShown();
        on(model);
        ProviderInfo i = new ProviderInfo();
        i.authority = HdmiPorts.AUTHORITY;
        i.name = HdmiApp.class.getName();
        i.packageName = app.getPackageName();
        i.applicationInfo = app.getApplicationInfo();
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(HdmiApp.class, HdmiPorts.AUTHORITY);
        area(1920, 1080);
        X50InputWindow.install(app);
        shows();
    }

    @After public void nothingIsShown() {
        HdmiApp.ports = new int[0];
        Object window = InputWindow.get();
        ReflectionHelpers.setField(window, "host", null);
        ReflectionHelpers.setField(window, "session", InputWindow.NONE);
        ReflectionHelpers.setField(window, "source", -1);
        ReflectionHelpers.setField(window, "before", new int[0]);
        blanks(false);
    }

    /** The feature file of a model may ask for a dark screen around the switch. */
    private static void blanks(boolean on) {
        ReflectionHelpers.setStaticField(X50SwitchScreen.class, "sRule", new SwitchBlank(on));
        ReflectionHelpers.setStaticField(X50SwitchScreen.class, "sRead", true);
    }

    private static void area(int width, int height) {
        FakeVendor.answersStruct("getOutputTimingInfo", 6, 1920, 1080, 6, 1920, 1080, 60);
        FakeVendor.answersStruct("getDisplayArea", 0, 0, width, height);
    }

    /** What went to the vendor when these inputs came on screen. */
    private List<String> shows(int... ports) {
        FakeVendor.asked();
        HdmiApp.ports = ports;
        app.getContentResolver().notifyChange(HdmiPorts.PORTS_URI, null);
        for (int i = 0; i < 5; i++) {
            AppProcess.settle();
            pass(100);
        }
        return sentOf("switchInputSource", "setScreenOnOffWithAction", "restoreWinByAspRatio");
    }

    @Test public void theVendorFollowsWhatIsOnScreen() {
        for (String m : MODELS) {
            projector(m);
            for (int port = 1; port <= 3; port++) assertWithMessage(m).that(shows(port)).containsExactly("switchInputSource " + port);
            assertWithMessage(m + ", the same again").that(shows(3)).isEmpty();
            assertWithMessage(m + ", back in Lumen Home").that(shows()).containsExactly("switchInputSource 0");
        }
    }

    /** A picture that was moved or made smaller stays so until the next player: that of an input starts with the full one. */
    @Test public void aPictureThatWasMovedIsWholeAgain() {
        projector("g0111");
        FakeVendor.answers("getAspectRatio", 5);
        area(1600, 900);
        assertThat(shows(1)).containsExactly("restoreWinByAspRatio 5", "switchInputSource 1").inOrder();
        assertWithMessage("from one input to the other").that(shows(2)).containsExactly("switchInputSource 2");
    }

    @Test public void theScreenIsDarkWhileTheInputChanges() {
        projector("g0111");
        blanks(true);
        assertThat(shows(2)).containsExactly("setScreenOnOffWithAction " + BLANK + "," + SwitchBlank.ACTION_SWITCH_SOURCE, "switchInputSource 2").inOrder();
        pass(SwitchBlank.NO_SIGNAL_ON_MS);
        assertThat(sentOf("setScreenOnOffWithAction")).containsExactly("setScreenOnOffWithAction " + SHOWN + "," + SwitchBlank.ACTION_SWITCH_SOURCE);
        shows(1);
        X50SwitchScreen.onTvEvent(0, "status:3");
        settle();
        pass(SwitchBlank.SIGNAL_ON_MS);
        assertWithMessage("with the signal").that(sentOf("setScreenOnOffWithAction")).containsExactly("setScreenOnOffWithAction " + SHOWN + "," + SwitchBlank.ACTION_SWITCH_SOURCE);
    }

    /** The vendor switches its sound in two steps, and then says where it goes. */
    @Test public void theSoundGoesThroughTheSwitchToItsPath() {
        on("h0063");
        FakeVendor.answers("getAudioOutput", MediaPath.OPTICAL);
        List<Integer> read = new ArrayList<>();
        ReflectionHelpers.<AudioPath>getStaticField(AudioPath.class, "VENDOR").post("path", out -> {
            out.select(MediaPath.SWITCHING);
            out.select(MediaPath.OPTICAL);
            read.add(out.read());
        }, null);
        settle();
        assertThat(FakeVendor.asked()).containsExactly("setAudioOutput 100", "setAudioOutput 1", "getAudioOutput").inOrder();
        assertThat(read).containsExactly(MediaPath.OPTICAL);
    }
}
