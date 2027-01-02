// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.MacAddress;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.net.wifi.WpsInfo;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.net.wifi.p2p.WifiP2pManager.ActionListener;
import android.net.wifi.p2p.WifiP2pManager.Channel;
import android.net.wifi.p2p.WifiP2pManager.ExternalApproverRequestListener;
import android.net.wifi.p2p.WifiP2pWfdInfo;
import android.os.Handler;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.miracast.core.Diag;
import org.lumen.miracast.core.P2pHealth;
import org.lumen.miracast.core.P2pState;
import org.lumen.miracast.core.P2pVerdict;
import org.lumen.miracast.core.ReceiverStatus;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;

/**
 * The receiver and Android's Wi-Fi Direct (P2pController): a phone finds the projector, the second phone is asked about like
 * the first, a link that stopped answering is opened again, nobody searches while AirPlay or a film plays or around the sleep, and a
 * projector without Wi-Fi Direct shows no tile. How the real chips behave needs a projector: docs/casting/README.md.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, WifiDirectTest.Service.class, WifiDirectTest.Link.class})
public final class WifiDirectTest {
    private static final String PHONE = "02:00:00:00:00:01";

    /** Android's service for Wi-Fi Direct: it writes down what it is asked for, and answers as the test wants. */
    @Implements(value = WifiP2pManager.class, isInAndroidSdk = false)
    public static final class Service {
        static final List<String> asked = new ArrayList<>();
        /** The calls that fail, each with its reason. */
        static final Set<String> failing = new TreeSet<>();
        static ExternalApproverRequestListener approver;
        static WifiP2pWfdInfo sink;
        /** Who wants to hear of the end of which channel. */
        static final Map<Channel, WifiP2pManager.ChannelListener> links = new IdentityHashMap<>();

        /** The channel has ended, whoever ended it: Android tells the app a moment later. */
        static void ended(Channel c) {
            WifiP2pManager.ChannelListener l = links.remove(c);
            if (l != null) new Handler(Looper.getMainLooper()).post(l::onChannelDisconnected);
        }

        private static void answer(String what, ActionListener l) {
            asked.add(what);
            if (l == null) return;
            if (failing.contains(what.split(" ")[0])) l.onFailure(WifiP2pManager.ERROR);
            else l.onSuccess();
        }

        @Implementation
        protected Channel initialize(Context c, Looper main, WifiP2pManager.ChannelListener lost) {
            asked.add("open");
            Channel made = ReflectionHelpers.newInstance(Channel.class);
            links.put(made, lost);
            return made;
        }

        @Implementation
        protected void setDeviceName(Channel c, String name, ActionListener l) { answer("name " + name, l); }

        @Implementation
        protected void setWfdInfo(Channel c, WifiP2pWfdInfo info, ActionListener l) {
            sink = info;
            answer("sink " + info.isEnabled(), l);
        }

        @Implementation
        protected void discoverPeers(Channel c, ActionListener l) { answer("search", l); }

        @Implementation
        protected void stopPeerDiscovery(Channel c, ActionListener l) { answer("quiet", l); }

        /** The driver of these projectors loses its interface with this call. */
        @Implementation
        protected void startListening(Channel c, ActionListener l) { throw new AssertionError("never listen"); }

        @Implementation
        protected void addExternalApprover(Channel c, MacAddress who, ExternalApproverRequestListener l) {
            asked.add("approver " + who);
            approver = l;
            l.onAttached(who);
        }

        @Implementation
        protected void removeExternalApprover(Channel c, MacAddress who, ActionListener l) {
            answer("no approver", l);
            approver.onDetached(who, ExternalApproverRequestListener.APPROVER_DETACH_REASON_REMOVE);
        }

        @Implementation
        protected void setConnectionRequestResult(Channel c, MacAddress who, int result, ActionListener l) {
            answer("answer " + result, l);
            // Android takes the approver away after every answer
            approver.onDetached(MacAddress.BROADCAST_ADDRESS, ExternalApproverRequestListener.APPROVER_DETACH_REASON_REMOVE);
        }

        @Implementation
        protected void removeGroup(Channel c, ActionListener l) { answer("end", l); }
    }

    @Implements(value = Channel.class, isInAndroidSdk = false)
    public static final class Link {
        @RealObject private Channel me;

        @Implementation
        protected void close() {
            // A channel that nobody holds any more closes itself once again, on the thread that clears away (Channel.finalize). That is no wish of the app.
            if (Looper.myLooper() != Looper.getMainLooper()) return;
            Service.asked.add("close");
            Service.ended(me);
        }
    }

    /** What the receiver is told. */
    private static final class Told implements P2pController.Callback {
        final List<String> requests = new ArrayList<>(), capability = new ArrayList<>();
        boolean broken;

        @Override public void onConnectionRequest(WifiP2pDevice d, WifiP2pConfig c, int type) { requests.add(d.deviceAddress); }
        @Override public void onPin(String peer, String pin) { requests.add("PIN " + pin); }
        @Override public void onGroupFormed(WifiP2pInfo i, WifiP2pGroup g) { }
        @Override public void onGroupGone() { }
        @Override public void onStateChanged() { }
        @Override public void onCapability(P2pVerdict v, String why, boolean definitive) { capability.add(v + (definitive ? " for good" : "")); }
        @Override public void onConnectBroken() { broken = true; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final Told told = new Told();
    private final P2pController p2p = new P2pController(app, told, new Diag(() -> 0, l -> { }));

    @Before
    public void aProjectorWithWifiDirect() {
        NamedResources.use(R.class);
        Service.asked.clear();
        Service.links.clear();
        Service.failing.clear();
        shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_WIFI_DIRECT, true);
        app.getSystemService(WifiManager.class).setWifiEnabled(true);
    }

    private static void pass(long seconds) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds)); }

    private void on() {
        p2p.start("Living room");
        app.sendBroadcast(new Intent(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                .putExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_ENABLED));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static int count(String call) {
        int n = 0;
        for (String s : Service.asked) if (s.equals(call)) n++;
        return n;
    }

    private static void request(int wps, WifiP2pDevice known) {
        WifiP2pConfig c = new WifiP2pConfig();
        c.deviceAddress = PHONE;
        c.wps.setup = wps;
        Service.approver.onConnectionRequested(ExternalApproverRequestListener.REQUEST_TYPE_NEGOTIATION, c, known);
    }

    @Test
    public void aPhoneFindsTheProjector() {
        on();
        assertThat(Service.asked).containsExactly("open", "name Living room", "sink true", "approver ff:ff:ff:ff:ff:ff", "search").inOrder();
        assertThat(Service.sink.getDeviceType()).isEqualTo(WifiP2pWfdInfo.DEVICE_TYPE_PRIMARY_SINK);
        assertThat(Service.sink.isSessionAvailable()).isTrue();
        assertThat(Service.sink.getControlPort()).isEqualTo(Prefs.CONTROL_PORT);
        assertThat(p2p.state()).isEqualTo(P2pState.VISIBLE);
        assertThat(told.capability).containsExactly("YES");
        pass(61);
        assertWithMessage("again and again, Android stops it by itself").that(count("search")).isEqualTo(2);
        p2p.rename("Bedroom");
        assertThat(Service.asked).contains("name Bedroom");
    }

    /** Android asks the receiver only once. Without a new approver its own dialog would ask about the second phone. */
    @Test
    public void theSecondPhoneIsAskedAboutToo() {
        on();
        for (int phone = 1; phone <= 3; phone++) {
            assertThat(count("approver ff:ff:ff:ff:ff:ff")).isEqualTo(phone);
            request(WpsInfo.PBC, null);
            assertThat(told.requests).hasSize(phone);
            p2p.answer(PHONE, false, "test");
            pass(1);
        }
        assertThat(count("answer " + WifiP2pManager.CONNECTION_REQUEST_REJECT)).isEqualTo(3);
        p2p.stop();
        pass(10);
        assertWithMessage("a receiver that is off asks nobody").that(count("approver ff:ff:ff:ff:ff:ff")).isEqualTo(4);
    }

    /** Android does not know the name of a phone that it has not found itself, but the phone waits for an answer. */
    @Test
    public void aPhoneThatNobodyHasSeenIsAskedAbout() {
        on();
        request(WpsInfo.PBC, null);
        assertThat(told.requests).containsExactly(PHONE);
    }

    @Test
    public void aComputerThatWantsAPinGetsTheDialogOfAndroid() {
        on();
        for (int wps : new int[] {WpsInfo.KEYPAD, WpsInfo.DISPLAY}) request(wps, null);
        assertThat(told.requests).isEmpty();
        assertThat(count("answer " + WifiP2pManager.CONNECTION_REQUEST_DEFER_TO_SERVICE)).isEqualTo(2);
    }

    /** The search takes the radio away from the Wi-Fi network, and the sound of AirPlay would stop with every search. */
    @Test
    public void nobodySearchesWhileAirPlayPlays() {
        on();
        p2p.holdDiscovery(90_000);
        assertThat(Service.asked).contains("quiet");
        int before = count("search");
        for (int i = 0; i < 10; i++) {
            pass(30);
            p2p.holdDiscovery(90_000);
        }
        assertThat(count("search")).isEqualTo(before);
        assertWithMessage("once is enough").that(count("quiet")).isEqualTo(1);
        p2p.holdDiscovery(0);
        assertThat(count("search")).isEqualTo(before + 1);
    }

    /** The network of the projector goes over this from now on, and Android tells whoever wants to know. -1: there is none. */
    private void network(int transport) {
        ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
        NetworkCapabilities n = ShadowNetworkCapabilities.newInstance();
        if (transport >= 0) shadowOf(n).addTransportType(transport);
        for (ConnectivityManager.NetworkCallback c : shadowOf(cm).getNetworkCallbacks()) {
            if (transport < 0) c.onLost(cm.getActiveNetwork());
            else c.onCapabilitiesChanged(cm.getActiveNetwork(), n);
        }
    }

    private void onOverWifi() {
        on();
        network(NetworkCapabilities.TRANSPORT_WIFI);
    }

    private void sounds(int seconds) {
        p2p.sound(true);
        pass(seconds);
        p2p.sound(false);
    }

    private static void android(String action, String extra, int state) {
        RuntimeEnvironment.getApplication().sendBroadcast(new Intent(action).putExtra(extra, state));
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** A film from the network stutters when the radio goes searching every second. */
    @Test
    public void nobodySearchesWhileAFilmPlays() {
        onOverWifi();
        p2p.sound(true);
        pass(6);
        assertThat(count("quiet")).isEqualTo(1);
        assertThat(p2p.quietForFilm()).isTrue();
        int before = count("search");
        pass(3600);
        // the film waits for the network for a moment: its sound stops, and the radio has even less time for a search
        p2p.sound(false);
        pass(14);
        p2p.sound(true);
        pass(3600);
        assertThat(count("search")).isEqualTo(before);
        assertWithMessage("once is enough").that(count("quiet")).isEqualTo(1);
        p2p.sound(false);
        pass(16);
        assertWithMessage("a pause of the film").that(count("search")).isEqualTo(before + 1);
        assertThat(p2p.quietForFilm()).isFalse();
    }

    /** The search itself can be why a film never sounds for five seconds in one piece. */
    @Test
    public void aFilmThatStuttersIsAFilm() {
        onOverWifi();
        sounds(3);
        pass(2);
        assertThat(p2p.quietForFilm()).isFalse();
        sounds(3);
        assertThat(p2p.quietForFilm()).isTrue();
        // another player that begins or ends beside it changes nothing
        p2p.sound(true);
        for (int i = 0; i < 20; i++) {
            pass(1);
            p2p.sound(true);
        }
        assertThat(count("quiet")).isEqualTo(1);
    }

    @Test
    public void shortSoundsAreNoFilm() {
        onOverWifi();
        for (int i = 0; i < 10; i++) {
            sounds(4);
            pass(16);
        }
        assertThat(count("quiet")).isEqualTo(0);
    }

    /** With a cable the radio belongs to the search alone. */
    @Test
    public void withACableTheSearchGoesOnBehindAFilm() {
        on();
        network(NetworkCapabilities.TRANSPORT_ETHERNET);
        int before = count("search");
        p2p.sound(true);
        pass(121);
        assertThat(count("quiet")).isEqualTo(0);
        assertThat(count("search")).isEqualTo(before + 2);
        // somebody pulls the cable, and the film goes on over Wi-Fi
        network(-1);
        network(NetworkCapabilities.TRANSPORT_WIFI);
        assertThat(count("quiet")).isEqualTo(1);
    }

    /** After a connection that failed Android searches by itself, for two minutes. */
    @Test
    public void aSearchOfAndroidEndsBehindAFilmToo() {
        onOverWifi();
        p2p.sound(true);
        pass(6);
        android(WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION, WifiP2pManager.EXTRA_DISCOVERY_STATE, WifiP2pManager.WIFI_P2P_DISCOVERY_STARTED);
        assertThat(count("quiet")).isEqualTo(2);
        int before = count("search");
        android(WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION, WifiP2pManager.EXTRA_DISCOVERY_STATE, WifiP2pManager.WIFI_P2P_DISCOVERY_STOPPED);
        pass(120);
        assertThat(count("search")).isEqualTo(before);
        assertThat(count("quiet")).isEqualTo(2);
    }

    /** Wi-Fi Direct comes back behind a film: the receiver is ready without a search, and does not say for the whole film that it starts. */
    @Test
    public void behindAFilmTheReceiverIsReadyWithoutASearch() {
        onOverWifi();
        p2p.sound(true);
        pass(6);
        int before = count("search");
        android(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION, WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_DISABLED);
        assertThat(p2p.state()).isNotEqualTo(P2pState.VISIBLE);
        android(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION, WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_ENABLED);
        assertThat(p2p.state()).isEqualTo(P2pState.VISIBLE);
        assertThat(count("search")).isEqualTo(before);
    }

    /** A word about a player that was on its way when the receiver ended. */
    @Test
    public void aReceiverThatIsOffHearsNothing() {
        onOverWifi();
        p2p.stop();
        int before = Service.asked.size();
        p2p.sound(true);
        pass(60);
        assertThat(p2p.quietForFilm()).isFalse();
        assertThat(Service.asked).hasSize(before);
        assertThat(shadowOf(app.getSystemService(ConnectivityManager.class)).getNetworkCallbacks()).isEmpty();
    }

    /** AirPlay has crashed and says nothing more: the projector can be found again all the same. */
    @Test
    public void theSilenceEndsByItself() {
        on();
        p2p.holdDiscovery(90_000);
        int before = count("search");
        pass(89);
        assertThat(count("search")).isEqualTo(before);
        pass(2);
        assertThat(count("search")).isEqualTo(before + 1);
    }

    /** The Wi-Fi module sleeps with the projector, and after the wake the radio first belongs to the network. */
    @Test
    public void nobodySearchesAroundTheSleep() {
        on();
        p2p.sleeps(true);
        assertThat(count("quiet")).isEqualTo(1);
        int before = count("search");
        pass(200);
        // the module has come back after the wake: Android sets Wi-Fi Direct up again, and asks for everything anew
        p2p.sleeps(false);
        app.sendBroadcast(new Intent(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                .putExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_ENABLED));
        pass(14);
        assertThat(count("search")).isEqualTo(before);
        pass(2);
        assertThat(count("search")).isEqualTo(before + 1);
    }

    /** Off, on for a moment and off again: the end of the first wake does not start a search in the second sleep. */
    @Test
    public void aShortWakeStartsNoSearch() {
        on();
        p2p.sleeps(true);
        p2p.sleeps(false);
        pass(5);
        p2p.sleeps(true);
        int before = count("search");
        pass(200);
        assertThat(count("search")).isEqualTo(before);
    }

    /** The end of AirPlay does not wake the search of a projector that sleeps. */
    @Test
    public void theEndOfAirPlayStartsNoSearchInTheSleep() {
        on();
        p2p.holdDiscovery(90_000);
        p2p.sleeps(true);
        int before = count("search");
        p2p.holdDiscovery(0);
        assertThat(count("search")).isEqualTo(before);
        p2p.sleeps(false);
        pass(16);
        assertThat(count("search")).isEqualTo(before + 1);
    }

    @Test
    public void aLinkThatStoppedAnsweringIsOpenedAgain() {
        on();
        Service.failing.add("search");
        pass(121);
        assertThat(Service.asked).contains("close");
        assertThat(p2p.fault()).isEqualTo(P2pHealth.Fault.RESTARTING);
        Service.failing.clear();
        Service.asked.clear();
        pass(1);
        assertWithMessage("Android has not taken its interface down yet").that(Service.asked).isEmpty();
        pass(3);
        assertThat(Service.asked).containsExactly("open", "name Living room", "sink true", "approver ff:ff:ff:ff:ff:ff", "search").inOrder();
        assertThat(p2p.fault()).isEqualTo(P2pHealth.Fault.NONE);
        assertThat(p2p.state()).isEqualTo(P2pState.VISIBLE);
    }

    @Test
    public void aLinkThatAndroidEndsIsOpenedAgain() {
        on();
        Service.asked.clear();
        Service.ended(Service.links.keySet().iterator().next());
        pass(3);
        assertThat(Service.asked).containsExactly("open", "name Living room", "sink true", "approver ff:ff:ff:ff:ff:ff", "search").inOrder();
    }

    /** On some projectors Android cannot finish a connection and loses the link. The user is told, and can still be found. */
    @Test
    public void aLinkThatBreaksWithAConnectionIsOpenedAgain() {
        on();
        request(WpsInfo.PBC, null);
        p2p.answer(PHONE, true, "test");
        Service.failing.add("sink");
        pass(5);
        assertThat(told.broken).isTrue();
        assertThat(Service.asked).contains("close");
        Service.failing.clear();
        pass(4);
        assertThat(count("open")).isEqualTo(2);
        assertThat(p2p.fault()).isEqualTo(P2pHealth.Fault.CONNECT_BROKEN);
    }

    // ------------------------------------------------------------------ the receiver as a whole
    private boolean tile() {
        return app.getPackageManager().getComponentEnabledSetting(new ComponentName(app, StateProvider.class))
                != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    @Test
    public void withoutWifiDirectThereIsNoTileAndNoReceiver() {
        shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_WIFI_DIRECT, false);
        MiracastService s = Robolectric.buildService(MiracastService.class).create().get();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(tile()).isFalse();
        assertThat(shadowOf(s).isStoppedBySelf()).isTrue();
        s.onDestroy();
        // the same image on a projector that has it
        shadowOf(app.getPackageManager()).setSystemFeature(PackageManager.FEATURE_WIFI_DIRECT, true);
        s = Robolectric.buildService(MiracastService.class).create().get();
        app.sendBroadcast(new Intent(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                .putExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_ENABLED));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(tile()).isTrue();
        assertThat(shadowOf(s).isStoppedBySelf()).isFalse();
        s.onDestroy();
    }

    private void plays(int... usages) {
        List<AudioAttributes> all = new ArrayList<>();
        for (int u : usages) all.add(new AudioAttributes.Builder().setUsage(u).build());
        shadowOf(app.getSystemService(AudioManager.class)).setActivePlaybackConfigurationsFor(all, true);
    }

    @Test
    public void theStatusLineSaysThatAFilmKeepsPhonesAway() {
        MiracastService s = Robolectric.buildService(MiracastService.class).create().get();
        network(NetworkCapabilities.TRANSPORT_WIFI);
        app.sendBroadcast(new Intent(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                .putExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_ENABLED));
        shadowOf(Looper.getMainLooper()).idle();
        plays(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION);
        pass(30);
        assertWithMessage("the clicks of the menu").that(s.quietForFilm()).isFalse();
        plays(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, AudioAttributes.USAGE_MEDIA);
        pass(6);
        assertThat(s.quietForFilm()).isTrue();
        assertThat(StatusText.of(app, ReceiverStatus.READY)).isEqualTo(app.getString(R.string.status_quiet));
        assertWithMessage("what the casting screen of AirPlay shows").that(StatusText.detail(app, ReceiverStatus.READY)).isEqualTo(app.getString(R.string.status_quiet));
        plays();
        pass(16);
        assertThat(StatusText.of(app, ReceiverStatus.READY)).isEqualTo(app.getString(R.string.status_ready, Prefs.name(app)));
        assertThat(StatusText.detail(app, ReceiverStatus.READY)).isNull();
        plays(AudioAttributes.USAGE_UNKNOWN);
        pass(6);
        assertWithMessage("a player whose app says nothing about it").that(s.quietForFilm()).isTrue();
        s.onDestroy();
    }

    @Test
    public void theReceiverSleepsAndWakesWithTheScreen() {
        MiracastService s = Robolectric.buildService(MiracastService.class).create().get();
        app.sendBroadcast(new Intent(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                .putExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_ENABLED));
        shadowOf(Looper.getMainLooper()).idle();
        int before = count("search");
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        pass(100);
        assertThat(count("quiet")).isEqualTo(1);
        assertThat(count("search")).isEqualTo(before);
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        pass(16);
        assertThat(count("search")).isEqualTo(before + 1);
        s.onDestroy();
    }
}
