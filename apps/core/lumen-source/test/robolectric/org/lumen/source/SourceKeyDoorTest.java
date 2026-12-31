// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.source;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeLock;
import org.lumen.testkit.FakeLock.Says;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.LateTvProvider;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** An input that the Source key, a list of the menu or the network opens: the child lock is asked first, and nobody says that it is open before it is. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, SourceKeyDoorTest.Inputs.class, SourceKeyDoorTest.Card.class})
public final class SourceKeyDoorTest {
    /** Two ports with something on them, and the home screen in front. */
    @Implements(value = SourceInputs.class, isInAndroidSdk = false)
    public static final class Inputs {
        @Implementation protected static SourceInputs read(Context c) {
            SourceInputs s = new SourceInputs();
            for (int port = 1; port <= 2; port++) {
                s.ids.put(port, FakePorts.id(port));
                s.connected.add(port);
            }
            return s;
        }

        @Implementation protected static int onScreen(Context c) { return SourceCycle.HOME; }
        @Implementation protected static boolean viewerQuiet(Context c) { return true; }
    }

    /** The card at the top left. */
    @Implements(value = SourceOsd.class, isInAndroidSdk = false)
    public static final class Card {
        static final List<String> SAID = new CopyOnWriteArrayList<>();

        @Implementation protected void show(int icon, String line, String name, long ms) { SAID.add(name); }
        @Implementation protected void update(String line, String name) { }
        @Implementation protected void hideNow() { }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final BlockingQueue<Opened> told = new LinkedBlockingQueue<>();

    @Before public void aProjector() {
        NamedResources.use(R.class);
        Card.SAID.clear();
        FakeLock.setupDone(app);
        press(false);
    }

    /** One press of the key, or only the end of what the test before has pressed: the key keeps that for the next press. */
    private void press(boolean key) {
        if (key) SourceKey.press(app, "test");
        else org.robolectric.util.ReflectionHelpers.<SourcePress>getStaticField(SourceKey.class, "PRESS").over();
        AppProcess.settle();
    }

    private String opened() {
        Intent i = shadowOf(app).getNextStartedActivity();
        return i == null ? null : i.getData().getLastPathSegment();
    }

    @Test public void withoutALockItOpensHereAndNow() {
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        SourceKey.openPort(app, 2, "test", told::add);
        assertThat(told).containsExactly(Opened.DONE);
        assertThat(opened()).isEqualTo(FakePorts.id(2));
        FakeLock.sign(app, FakeLock.HDMI1_PICKED);
        SourceKey.openPort(app, 1, "test", told::add);
        assertWithMessage("picked by the parent").that(opened()).isEqualTo(FakePorts.id(1));
        assertThat(FakeLock.CALLS).isEmpty();
    }

    @Test public void whoeverOpensItHearsWhatBecameOfIt() throws Exception {
        FakeLock.install(app, FakeLock.HDMI1_PICKED, Says.ASKED);
        SourceKey.openPort(app, 2, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.ASKED);
        assertThat(FakeLock.then.getData().getLastPathSegment()).isEqualTo(FakePorts.id(2));
        FakeLock.says = Says.NOTHING;
        SourceKey.openPort(app, 2, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.UNKNOWN);
        assertThat(opened()).isNull();
        FakeLock.says = Says.OPEN;
        SourceKey.openPort(app, 2, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.DONE);
        assertThat(opened()).isEqualTo(FakePorts.id(2));
        SourceKey.openPort(app, 3, "test", told::add);
        assertWithMessage("no such port").that(told.take()).isEqualTo(Opened.FAILED);
    }

    /** Android asks for the type of a link also when the viewer is named, and the lock gives the same intent to Home. */
    @Test public void rightAfterTheStartNobodyWaitsForTheTvProvider() throws Exception {
        LateTvProvider.install();
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        SourceKey.openPort(app, 2, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.DONE);
        assertThat(LateTvProvider.typeOf(app, shadowOf(app).getNextStartedActivity())).isEqualTo("vnd.android.cursor.item/channel");
        FakeLock.install(app, FakeLock.HDMI1_PICKED, Says.ASKED);
        SourceKey.openPort(app, 2, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.ASKED);
        assertThat(LateTvProvider.typeOf(app, FakeLock.then)).isEqualTo("vnd.android.cursor.item/channel");
    }

    /** Lumen Core comes through the Store to an image whose Home has no door yet: the inputs open as before unless the lock acts. */
    @Test public void anOlderHomeTellsItsState() throws Exception {
        FakeLock.install(app, null, Says.OLDER);
        FakeLock.state = "lock=1\nrange=child\nchild=0\n";
        SourceKey.openPort(app, 1, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.DONE);
        FakeLock.state = "lock=1\nrange=child\nchild=1\n";
        SourceKey.openPort(app, 1, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.UNKNOWN);
    }

    /** A console has an input of its own, and the parent has picked its port. */
    @Test public void aDeviceHasTheKeyOfItsPort() throws Exception {
        String console = "org.lumen.tvinput/.HdmiInputService/HDMI1000E1";
        FakeLock.install(app, FakeLock.HDMI1_PICKED, Says.ASKED);
        SourceKey.openInput(app, FakePorts.id(1), console, "test", told::add);
        assertThat(told).containsExactly(Opened.DONE);
        assertThat(opened()).isEqualTo(console);
        told.clear();
        SourceKey.openInput(app, FakePorts.id(2), console, "test", told::add);
        assertThat(told.take()).isEqualTo(Opened.ASKED);
        assertThat(FakeLock.CALLS).containsExactly("start input:" + FakePorts.id(2));
    }

    @Test public void theCardNamesOnlyWhatIsOpen() throws Exception {
        FakeLock.install(app, FakeLock.OFF, Says.NOTHING);
        press(true);
        assertThat(Card.SAID).hasSize(1);
        assertThat(opened()).isEqualTo(FakePorts.id(1));
        press(false);
        Card.SAID.clear();
        FakeLock.sign(app, FakeLock.ACTS);
        FakeLock.says = Says.ASKED;
        for (int i = 1; i <= 2; i++) {
            press(true);
            while (FakeLock.CALLS.size() < i) Thread.sleep(1);
        }
        assertWithMessage("a second press asks for the same input, for nothing was opened").that(FakeLock.CALLS)
                .containsExactly("start input:" + FakePorts.id(1), "start input:" + FakePorts.id(1));
        assertThat(Card.SAID).isEmpty();
        assertThat(opened()).isNull();
    }
}
