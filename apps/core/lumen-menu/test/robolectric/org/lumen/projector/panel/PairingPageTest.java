// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Headphones that ask to be paired while the menu is on screen: its own page answers, and Android's prompt never opens behind it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class PairingPageTest {
    private Application app;
    private MenuOnScreen screen;
    /** Android's own prompt, which hears of a request behind the menu. */
    private final List<Integer> prompts = new ArrayList<>();
    private final BroadcastReceiver prompt = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { prompts.add(i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)); }
    };

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}");
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_PRIVILEGED, Manifest.permission.BLUETOOTH_CONNECT);
        screen = new MenuOnScreen(app, AppStore.of(app, new TestProjector(FeatureId.PICTURE_MODE), new OneThread()));
        IntentFilter last = new IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST);
        app.registerReceiver(prompt, last, Context.RECEIVER_EXPORTED);
    }

    @After
    public void close() {
        app.unregisterReceiver(prompt);
        screen.close();
    }

    private void request(int variant, int key) {
        BluetoothDevice headphones = BluetoothAdapter.getDefaultAdapter().getRemoteDevice("00:11:22:33:44:55");
        app.sendOrderedBroadcast(new Intent(BluetoothDevice.ACTION_PAIRING_REQUEST).putExtra(BluetoothDevice.EXTRA_DEVICE, headphones)
                .putExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, variant).putExtra(BluetoothDevice.EXTRA_PAIRING_KEY, key), null);
        MenuOnScreen.idle(1_000);
    }

    @Test
    public void theMenuOnScreenAnswersOnAPageOfItsOwn() {
        screen.show(null);
        request(BluetoothDevice.PAIRING_VARIANT_CONSENT, BluetoothDevice.ERROR);
        assertThat(prompts).isEmpty();
        assertThat(screen.panel().depth()).isEqualTo(2);
        assertThat(screen.panel().currentPage().getTitle().toString()).contains("lumen_m_bt_pair_request");
        screen.press(MenuOnScreen.BACK);
        MenuOnScreen.idle(1_000);
        assertThat(screen.panel().depth()).isEqualTo(1);
        assertThat(screen.menu.isShowing()).isTrue();
    }

    @Test
    public void aCodeThatHasToBeTypedGoesToAndroidWithTheMenuClosed() {
        screen.show(null);
        request(BluetoothDevice.PAIRING_VARIANT_PIN, BluetoothDevice.ERROR);
        assertThat(prompts).containsExactly(BluetoothDevice.PAIRING_VARIANT_PIN);
        assertThat(screen.menu.isShowing()).isFalse();
    }

    @Test
    public void withoutAMenuOnScreenAndroidAsks() {
        request(BluetoothDevice.PAIRING_VARIANT_CONSENT, BluetoothDevice.ERROR);
        assertThat(prompts).containsExactly(BluetoothDevice.PAIRING_VARIANT_CONSENT);
        assertThat(screen.menu.isShowing()).isFalse();
    }
}
