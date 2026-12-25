// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmiports.HdmiPorts;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

/**
 * Which HDMI ports are on screen, as every app reads it (HdmiPorts), over the provider of the HDMI app itself and over the
 * answers of older HDMI apps, which announce nothing.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class ShownPortsTest {
    private static final String PERMISSION = "org.lumen.tvinput.permission.HDMI_STATE";

    /** An HDMI app that answers what the test says and counts the questions. */
    public static final class OldProvider extends ContentProvider {
        static Bundle answer;
        static int asked;

        @Override public boolean onCreate() { return true; }

        @Override public Bundle call(String method, String arg, Bundle extras) {
            asked++;
            return answer;
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }

        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    private Application app;
    private HandlerThread thread;
    private final List<String> heard = new ArrayList<>();
    private HdmiPorts.Watch watch;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(PERMISSION);
        thread = new HandlerThread("ports");
        thread.start();
        OldProvider.answer = null;
        OldProvider.asked = 0;
    }

    @After
    public void tearDown() {
        for (int p = 1; p <= 3; p++) HdmiStateProvider.onSessionHardware(app, p, false);
        if (watch != null) watch.close();
        shadowOf(thread.getLooper()).idle();
        thread.quit();
    }

    private void install(Class<? extends ContentProvider> c) {
        ProviderInfo i = new ProviderInfo();
        i.authority = HdmiPorts.AUTHORITY;
        i.name = c.getName();
        i.packageName = app.getPackageName();
        i.applicationInfo = app.getApplicationInfo();
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(c, HdmiPorts.AUTHORITY);
    }

    private static Bundle old(int... ports) {
        Bundle b = new Bundle();
        b.putBoolean("active", ports.length > 0);
        b.putIntArray("ports", ports);
        return b;
    }

    private void follow() {
        watch = HdmiPorts.watchShown(app, new Handler(thread.getLooper()), ports -> heard.add(Arrays.toString(ports)));
        settle();
    }

    /** What waits on the main thread and on the thread of the watch. */
    private void settle() {
        for (int i = 0; i < 4; i++) {                       // what one thread does can be work for the other
            shadowOf(Looper.getMainLooper()).idle();
            shadowOf(thread.getLooper()).idle();
        }
    }

    private void pass(int seconds) {
        shadowOf(thread.getLooper()).idleFor(Duration.ofSeconds(seconds));
    }

    /** The answer on a worker thread. */
    private int[] shown() {
        AtomicReference<int[]> out = new AtomicReference<>();
        new Handler(thread.getLooper()).post(() -> out.set(HdmiPorts.shown(app)));
        shadowOf(thread.getLooper()).idle();
        return out.get();
    }

    @Test
    public void sessionsOfTheHdmiAppArriveByThemselves() {
        install(HdmiStateProvider.class);
        follow();
        assertThat(heard).containsExactly("[]");

        HdmiStateProvider.onSessionHardware(app, 2, true);
        settle();
        assertThat(heard).containsExactly("[]", "[2]").inOrder();
        assertThat(shown()).asList().containsExactly(2);

        HdmiStateProvider.onSessionHardware(app, 1, true);
        HdmiStateProvider.onSessionHardware(app, 2, false);
        settle();
        assertThat(heard.get(heard.size() - 1)).isEqualTo("[1]");
        assertThat(shadowOf(thread.getLooper()).getNextScheduledTaskTime()).isEqualTo(Duration.ZERO);     // no question waits for its time
    }

    /** The process of the HDMI app died with its sessions: the new one says so at its start. */
    @Test
    public void newProcessOfTheHdmiAppAnnounces() {
        OldProvider.answer = old(1);
        OldProvider.answer.putBoolean("announces_sessions", true);
        install(OldProvider.class);
        follow();
        OldProvider.answer = old();
        OldProvider.answer.putBoolean("announces_sessions", true);
        pass(60);
        assertThat(heard).containsExactly("[1]");
        HdmiStateProvider.announceShown(app);
        settle();
        assertThat(heard).containsExactly("[1]", "[]").inOrder();
    }

    @Test
    public void olderHdmiAppIsAskedEverySecondWhileTheScreenIsOn() {
        OldProvider.answer = old();
        install(OldProvider.class);
        follow();
        OldProvider.answer = old(1);
        pass(1);
        assertThat(heard).containsExactly("[]", "[1]").inOrder();

        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        settle();
        pass(2);
        int before = OldProvider.asked;
        pass(60);
        assertThat(OldProvider.asked).isEqualTo(before);

        OldProvider.answer = old();
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        settle();
        assertThat(heard).containsExactly("[]", "[1]", "[]").inOrder();
        pass(10);
        assertThat(OldProvider.asked).isGreaterThan(before + 9);
    }

    @Test
    public void noAnswerIsUnknownAndAskedAgain() {
        install(OldProvider.class);
        follow();
        assertThat(heard).isEmpty();
        assertThat(shown()).isNull();
        OldProvider.answer = old(3);
        pass(1);
        assertThat(heard).containsExactly("[3]");
    }

    /** "active" without the ports: something is shown, nobody knows what. */
    @Test
    public void hdmiAppThatNamesNoPort() {
        install(OldProvider.class);
        OldProvider.answer = new Bundle();
        OldProvider.answer.putBoolean("active", true);
        assertThat(shown()).isNull();
        OldProvider.answer.putBoolean("active", false);
        assertThat(shown()).isEmpty();
        OldProvider.answer = new Bundle();
        assertThat(shown()).isNull();
    }

    @Test
    public void withoutAnHdmiAppNothingIsShown() {
        assertThat(shown()).isEmpty();
    }

    /** The provider answers from another process: the main thread never waits for it. */
    @Test
    public void mainThreadGetsNoAnswer() {
        OldProvider.answer = old(1);
        install(OldProvider.class);
        assertThat(HdmiPorts.shown(app)).isNull();
        assertThat(HdmiPorts.showing(app)).isNull();
        assertThat(OldProvider.asked).isEqualTo(0);
    }
}
