// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.view.View;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.BtPairStep;
import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.TextRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Headphones that ask to be paired while the menu is on screen: its own page answers, and Android's prompt never opens behind it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class PairingPageTest {
    private static final String HEADPHONES = "00:11:22:33:44:55", KEYBOARD = "00:11:22:33:44:66";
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

    private static BluetoothDevice device(String address) { return BluetoothAdapter.getDefaultAdapter().getRemoteDevice(address); }

    private void request(int variant, int key) { request(HEADPHONES, variant, key); }

    /** The device is being paired, and asks. */
    private void request(String address, int variant, int key) {
        BluetoothDevice headphones = device(address);
        shadowOf(headphones).setBondState(BluetoothDevice.BOND_BONDING);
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

    /** Whether Android was told yes, or was told to stop, or still waits. */
    private static String answer(String address) {
        if (Boolean.TRUE.equals(shadowOf(device(address)).getPairingConfirmation())) return "yes";
        return shadowOf(device(address)).getPin() != null ? "pin " + new String(shadowOf(device(address)).getPin(), StandardCharsets.UTF_8)
                : device(address).getBondState() == BluetoothDevice.BOND_NONE ? "stopped" : "waits";
    }

    private void bonded(String address, int state) {
        shadowOf(device(address)).setBondState(state);
        app.sendBroadcast(new Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED).putExtra(BluetoothDevice.EXTRA_DEVICE, device(address))
                .putExtra(BluetoothDevice.EXTRA_BOND_STATE, state));
        MenuOnScreen.idle(1_000);
    }

    @Test
    public void okOnPairIsTheYesAndClosesThePage() {
        screen.show(null);
        request(BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION, 1234);
        assertThat(texts()).contains("001234");
        assertThat(answer(HEADPHONES)).isEqualTo("waits");
        screen.press(MenuOnScreen.OK);                         // the focus is on Pair
        MenuOnScreen.idle(1_000);
        assertThat(answer(HEADPHONES)).isEqualTo("yes");
        assertThat(screen.panel().depth()).isEqualTo(1);
        assertThat(device(HEADPHONES).getBondState()).isEqualTo(BluetoothDevice.BOND_BONDING);     // the page that goes takes nothing back
    }

    /** Whoever does not answer has not said yes: Cancel, BACK, and a menu that closes. */
    @Test
    public void everyOtherWayOffThePageStopsThePairing() {
        Runnable[] ways = {
                () -> {
                    List<View> rows = screen.panel().currentPage().rows();
                    assertThat(rows.get(rows.size() - 1).requestFocus()).isTrue();             // where Android takes DOWN
                    screen.press(MenuOnScreen.OK);
                },
                () -> screen.press(MenuOnScreen.BACK),
                () -> screen.menu.dismiss()};
        for (int i = 0; i < ways.length; i++) {
            screen.show(null);
            request(BluetoothDevice.PAIRING_VARIANT_CONSENT, BluetoothDevice.ERROR);
            assertWithMessage("way " + i).that(answer(HEADPHONES)).isEqualTo("waits");
            ways[i].run();
            MenuOnScreen.idle(2_000);
            assertWithMessage("way " + i).that(answer(HEADPHONES)).isEqualTo("stopped");
        }
    }

    /** A code that the keyboard has to type: Android has it as soon as it is on screen, and the page goes when the keyboard is paired. */
    @Test
    public void aCodeForTheOtherSideIsShownUntilTheBondStands() {
        screen.show(null);
        request(KEYBOARD, BtPairStep.DISPLAY_PIN, 42);
        assertThat(texts()).contains("0042");
        assertThat(answer(KEYBOARD)).isEqualTo("pin 0042");
        assertThat(screen.panel().depth()).isEqualTo(2);
        bonded(KEYBOARD, BluetoothDevice.BOND_BONDED);
        assertThat(screen.panel().depth()).isEqualTo(1);
        assertThat(device(KEYBOARD).getBondState()).isEqualTo(BluetoothDevice.BOND_BONDED);
    }

    @Test
    public void aSecondDeviceTakesThePageAndTheFirstOneIsStopped() {
        screen.show(null);
        request(BluetoothDevice.PAIRING_VARIANT_CONSENT, BluetoothDevice.ERROR);
        request(KEYBOARD, BluetoothDevice.PAIRING_VARIANT_CONSENT, BluetoothDevice.ERROR);
        assertThat(answer(HEADPHONES)).isEqualTo("stopped");
        assertThat(answer(KEYBOARD)).isEqualTo("waits");
        assertThat(screen.panel().depth()).isEqualTo(2);
        screen.press(MenuOnScreen.OK);
        MenuOnScreen.idle(1_000);
        assertThat(answer(KEYBOARD)).isEqualTo("yes");
    }

    private List<String> texts() {
        List<String> out = new ArrayList<>();
        for (View v : screen.panel().currentPage().rows()) if (v instanceof TextRow) out.add(PageAccess.text((TextRow) v).toString());
        return out;
    }
}
