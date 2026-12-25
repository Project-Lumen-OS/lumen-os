// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import java.time.Duration;
import java.util.Collections;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * "Show the remote reminder at start": the window that asks for the remote comes by itself only while the switch is on, and then
 * only when it is of use. The projector here knows a remote that sleeps in a drawer.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class},
        instrumentedPackages = AppProcess.OWN_CLASSES)
public final class ReminderTest {
    private static final AppProcess PROCESS = new AppProcess(RemotePairing.class, RemotePrompt.class, OverlayHost.class, Notify.class, Ui.class);
    private static final String REMOTE = "F4:22:7A:00:00:01";
    private static final long MINUTE = 60_000;

    private Application app;
    /** What the projector app answers: {@link RemoteHost#promptGate}, and whether an HDMI device woke the projector. */
    private int gate = RemoteHost.FREE;
    private boolean wokenByHdmi;

    private final RemoteHost host = new RemoteHost() {
        @Override public void remoteChanged(Context c) { }
        @Override public int promptGate(Context c, boolean bondedCase) { return bondedCase && wokenByHdmi ? SKIP : gate; }
        @Override public boolean inStandby() { return false; }
    };

    @Before public void aProjectorWhoseRemoteSleeps() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        ShadowChoreographer.setPaused(true);                     // the picture of the remote pulses without an end
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(100));
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT);
        setup(1);
        BluetoothAdapter bluetooth = app.getSystemService(BluetoothManager.class).getAdapter();
        shadowOf(bluetooth).setEnabled(true);
        BluetoothDevice remote = bluetooth.getRemoteDevice(REMOTE);
        shadowOf(remote).setName("XGIMI RC");
        shadowOf(remote).setBondState(BluetoothDevice.BOND_BONDED);
        shadowOf(bluetooth).setBondedDevices(Collections.singleton(remote));
        store().edit().putStringSet("bonded_addrs", Collections.singleton(REMOTE)).commit();
    }

    @After public void end() { PROCESS.end(); }

    private android.content.SharedPreferences store() { return app.getSharedPreferences("lumen_remote", Context.MODE_PRIVATE); }

    private void setup(int done) {
        Settings.Secure.putInt(app.getContentResolver(), Settings.Secure.USER_SETUP_COMPLETE, done);
        Settings.Secure.putInt(app.getContentResolver(), Settings.Secure.TV_USER_SETUP_COMPLETE, done);
    }

    /** The projector starts, and {@code ms} go by. */
    private void start(long ms) {
        PROCESS.end();
        RemotePairing.install(app, host);
        AppProcess.run(ms, 500);
    }

    private void wake(long ms) {
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        AppProcess.run(ms, 500);
    }

    private boolean reminded() { return OverlayHost.get(app).current() instanceof RemotePrompt; }

    @Test public void nobodyIsRemindedAsItComes() {
        assertThat(RemotePairing.reminderOn(app)).isFalse();
        start(3 * MINUTE);
        assertThat(reminded()).isFalse();
        wake(3 * MINUTE);
        assertThat(reminded()).isFalse();
    }

    @Test public void theReminderComesAMinuteAfterAStartWithoutTheRemote() {
        assertThat(RemotePairing.setReminder(app, true)).isTrue();
        start(MINUTE - 5_000);
        assertThat(reminded()).isFalse();
        AppProcess.run(10_000, 500);
        assertThat(reminded()).isTrue();
    }

    /** The key is the one of the released builds, where true already meant that the window may come. */
    @Test public void aChoiceOfAReleasedBuildStays() {
        store().edit().putBoolean("ask_reconnect", true).commit();
        assertThat(RemotePairing.reminderOn(app)).isTrue();
        RemotePairing.setReminder(app, false);
        assertThat(store().getBoolean("ask_reconnect", true)).isFalse();
        start(3 * MINUTE);
        assertThat(RemotePairing.reminderOn(app)).isFalse();
        assertThat(reminded()).isFalse();
    }

    /** Off says nothing about pairing: the user still opens the window of two minutes. */
    @Test public void pairingByHandIsTheSameWithoutTheReminder() {
        start(20_000);
        RemotePairing.startPairing(app);
        AppProcess.run(5_000, 500);
        RemoteState st = RemotePairing.state(app);
        assertThat(st.mode).isEqualTo("manual");
        assertThat(st.scanning).isTrue();
        assertThat(reminded()).isFalse();
    }

    @Test public void itWaitsForTheEyeProtection() {
        RemotePairing.setReminder(app, true);
        gate = RemoteHost.LATER;
        start(3 * MINUTE);
        assertThat(reminded()).isFalse();
        gate = RemoteHost.FREE;
        AppProcess.run(MINUTE, 500);
        assertThat(reminded()).isTrue();
    }

    /** The cover of the eye protection lies under every window of the app. Nobody said "Not now", so the next start asks again. */
    @Test public void itGoesWhenTheEyeProtectionComes() {
        RemotePairing.setReminder(app, true);
        start(70_000);
        assertThat(reminded()).isTrue();
        gate = RemoteHost.LATER;
        AppProcess.run(3_000, 500);
        assertThat(reminded()).isFalse();
        assertThat(store().contains("lost_snooze_until")).isFalse();
        gate = RemoteHost.FREE;
        wake(70_000);
        assertThat(reminded()).isTrue();
    }

    @Test public void whoeverWokeTheProjectorOverHdmiIsNotAsked() {
        RemotePairing.setReminder(app, true);
        wokenByHdmi = true;
        start(3 * MINUTE);
        assertThat(reminded()).isFalse();
        wokenByHdmi = false;
        wake(70_000);
        assertThat(reminded()).isTrue();
    }

    @Test public void afterARestartOfTheSystemItselfTheRemoteOnlySleeps() {
        RemotePairing.setReminder(app, true);
        ShadowSystemProperties.override("sys.boot.reason", "reboot,lumen-ota");
        start(3 * MINUTE);
        assertThat(reminded()).isFalse();
        wake(70_000);
        assertThat(reminded()).isTrue();
    }

    @Test public void theFirstSetupHasItsOwnStep() {
        RemotePairing.setReminder(app, true);
        setup(0);
        start(3 * MINUTE);
        assertThat(reminded()).isFalse();
    }
}
