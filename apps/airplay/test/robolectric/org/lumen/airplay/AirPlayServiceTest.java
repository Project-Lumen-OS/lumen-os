/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.NotificationManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Surface;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.PrefsDisk;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowBuild;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.ShadowNetwork;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.shadows.util.DataSource;

/**
 * The receiver of AirPlay over a made-up native server: how it starts, and starts again after a failure, what a session of a phone holds and
 * gives back, and who draws on the screen. The calls to the server, to the network and to the player of Android are written down in their order.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, instrumentedPackages = "org.lumen.airplay.NativeBridge", shadows = {NamedResources.class, NoVirtualDevices.class, AirPlayServiceTest.Native.class,
        AirPlayServiceTest.Nsd.class, AirPlayServiceTest.Session.class})
public final class AirPlayServiceTest {
    private static final List<String> CALLS = new ArrayList<>();
    private static final long MINUTE = 60_000;

    /** libz9xairplay.so. */
    @Implements(NativeBridge.class)
    public static final class Native {
        static boolean loads, serves;
        static int firstFreePort;
        static long handles;
        static NativeBridge.Callback phone;

        @Implementation protected static boolean load() { return loads; }

        @Implementation protected static long create(NativeBridge.Callback cb, byte[] hwAddr6, String name, String keyFile, int pinMode, int fixedPin, boolean nohold,
                boolean hevc4k, boolean videoUrl, int width, int height, int fps, int latencyMs) {
            phone = cb;
            CALLS.add("create " + name + " " + width + "x" + height + "@" + fps + " pin " + pinMode + " latency " + latencyMs);
            return ++handles;
        }

        @Implementation protected static int start(long h, int port) { return port < firstFreePort ? -1 : port; }
        @Implementation protected static String[] txt(long h, int service) { return new String[] {"service", String.valueOf(service)}; }
        @Implementation protected static String raopServiceName(long h) { return "0123@tv"; }
        @Implementation protected static void setSurface(long h, Surface s) { CALLS.add("surface of " + h + (s == null ? " none" : " set")); }
        @Implementation protected static void disconnectAll(long h) { CALLS.add("disconnect all"); }
        @Implementation protected static void setOutputMuted(long h, boolean muted) { CALLS.add("muted " + muted); }
        @Implementation protected static void updatePlaybackInfo(long h, float pos, float dur, float rate, boolean ready) { CALLS.add("playback " + pos + " " + dur); }
        @Implementation protected static boolean isRunning(long h) { return serves; }
        @Implementation protected static void stop(long h) { CALLS.add("stop " + h); }
        @Implementation protected static void destroy(long h) { CALLS.add("destroy " + h); }
    }

    /** The network finds the receiver at once. */
    @Implements(NsdManager.class)
    public static final class Nsd {
        @Implementation protected void registerService(NsdServiceInfo i, int protocol, NsdManager.RegistrationListener l) {
            CALLS.add("advertise " + i.getServiceType() + " " + i.getServiceName() + " " + i.getPort());
            l.onServiceRegistered(i);
        }

        @Implementation protected void unregisterService(NsdManager.RegistrationListener l) { CALLS.add("goodbye"); }
    }

    @Implements(MediaSession.class)
    public static final class Session {
        static boolean active;
        static PlaybackState state;
        static MediaMetadata music;
        static MediaSession.Callback keys;

        @Implementation protected void __constructor__(android.content.Context c, String tag) { }
        @Implementation protected void __constructor__(android.content.Context c, String tag, Bundle info) { }
        @Implementation protected void setCallback(MediaSession.Callback cb, android.os.Handler h) { keys = cb; }
        @Implementation protected boolean isActive() { return active; }
        @Implementation protected void setActive(boolean on) { active = on; }
        @Implementation protected void setPlaybackState(PlaybackState s) { state = s; }
        @Implementation protected void setMetadata(MediaMetadata m) { music = m; }
        @Implementation protected void release() { CALLS.add("session released"); }
    }

    /** The receiver of screen mirroring of the image: how long it is asked to keep quiet. */
    public static final class Mirroring extends ContentProvider {
        @Override public Bundle call(String method, String arg, Bundle extras) {
            CALLS.add(method + " " + arg);
            return null;
        }

        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
        @Override public String getType(Uri u) { return null; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final AudioManager audio = app.getSystemService(AudioManager.class);
    private ServiceController<AirPlayService> service;
    private AirPlayService s;

    @Before public void aProjectorInTheNetwork() {
        NamedResources.use(R.class);
        CALLS.clear();
        Native.loads = Native.serves = true;
        Native.firstFreePort = 7000;
        Native.handles = 0;
        Session.active = false;
        Session.state = null;
        Session.music = null;
        ShadowContentResolver.registerProviderInternal("org.lumen.miracast", Robolectric.setupContentProvider(Mirroring.class, "org.lumen.miracast"));
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "TV");
        ShadowPowerManager.clearWakeLocks();
        service = Robolectric.buildService(AirPlayService.class, new Intent(app, AirPlayService.class)).create();
        s = service.get();
    }

    @After public void end() {
        service.destroy();
        AppProcess.settle();
    }

    private void start() {
        service.startCommand(0, 1);
        AppProcess.settle();
    }

    private static List<String> calls() {
        AppProcess.settle();
        List<String> out = new ArrayList<>(CALLS);
        CALLS.clear();
        return out;
    }

    private String notice() {
        return String.valueOf(shadowOf(app.getSystemService(NotificationManager.class)).getAllNotifications().get(0).extras.getCharSequence("android.text"));
    }

    private static void phone(int event, int a, int b) {
        Native.phone.onEvent(event, a, b);
        AppProcess.settle();
    }

    private static boolean held() {
        PowerManager.WakeLock l = ShadowPowerManager.getLatestWakeLock();
        return l != null && l.isHeld();
    }

    private static String ui() {
        Intent i = shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity();
        return i == null ? null : i.getComponent().getClassName().replaceAll(".*\\.", "");
    }

    private void address(String... ips) throws Exception {
        LinkProperties lp = new LinkProperties();
        lp.setInterfaceName("wlan0");
        for (String ip : ips) lp.addLinkAddress(new LinkAddress(InetAddress.getByName(ip), 24));
        for (ConnectivityManager.NetworkCallback c : shadowOf(app.getSystemService(ConnectivityManager.class)).getNetworkCallbacks()) {
            c.onLinkPropertiesChanged(ShadowNetwork.newInstance(1), lp);
        }
        AppProcess.settle();
    }

    // ------------------------------------------------------------------ the server
    @Test public void aProjectorWithoutANameIsCalledByItsModel() {
        ShadowBuild.setModel("JMGO N5S Ultra Max");
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "");
        start();
        assertThat(calls().get(0)).startsWith("create JMGO N5S Ultra Max ");
    }

    @Test public void itServesUnderTheNameOfTheProjector() {
        Native.firstFreePort = 7002;
        start();
        assertThat(s.serverState).isEqualTo(ServerState.RUNNING);
        assertThat(s.port).isEqualTo(7002);
        assertThat(calls()).containsExactly("create TV 1920x1080@60 pin 0 latency 250", "advertise _raop._tcp 0123@tv 7002", "advertise _airplay._tcp TV 7002").inOrder();
        assertThat(notice()).startsWith("notif_ready");
        start();                                                 // the settings are the same
        assertThat(calls()).isEmpty();
    }

    @Test public void aStartThatFailsIsTriedAgainLaterAndLater() {
        Native.firstFreePort = 8000;
        start();
        assertThat(s.serverState).isEqualTo(ServerState.ERROR);
        assertThat(notice()).startsWith("notif_error");
        assertThat(calls()).containsExactly("create TV 1920x1080@60 pin 0 latency 250", "destroy 1").inOrder();
        int[] seconds = {5, 15, 60, 300, 300};
        for (int i = 0; i < seconds.length; i++) {
            AppProcess.run(seconds[i] * 1_000 - 500, 500);
            assertThat(CALLS).isEmpty();
            AppProcess.run(500, 500);
            assertThat(calls()).containsExactly("create TV 1920x1080@60 pin 0 latency 250", "destroy " + (i + 2)).inOrder();
        }
        Native.firstFreePort = 7000;
        AppProcess.run(300_000, 500);
        assertThat(s.serverState).isEqualTo(ServerState.RUNNING);
        assertThat(notice()).startsWith("notif_ready");
    }

    @Test public void aNetworkThatComesUpBringsTheNextTryForward() throws Exception {
        Native.loads = false;
        start();
        AppProcess.run(100_000, 500);
        assertThat(s.serverState).isEqualTo(ServerState.ERROR);
        Native.loads = true;
        address("192.0.2.7");
        assertThat(s.serverState).isEqualTo(ServerState.ERROR);
        AppProcess.run(2_000, 500);
        assertThat(s.serverState).isEqualTo(ServerState.RUNNING);
    }

    @Test public void aServerThatStoppedIsMadeAgain() {
        start();
        calls();
        Native.serves = false;
        AppProcess.run(MINUTE - 500, 500);
        assertThat(CALLS).isEmpty();
        AppProcess.run(500, 500);
        assertThat(calls()).containsExactly("goodbye", "goodbye", "stop 1", "destroy 1", "create TV 1920x1080@60 pin 0 latency 250",
                "advertise _raop._tcp 0123@tv 7000", "advertise _airplay._tcp TV 7000").inOrder();
    }

    /** Only another address counts. The first one after the start is the one that it was advertised with. */
    @Test public void anotherAddressIsAnnounced() throws Exception {
        start();
        address("192.0.2.7");
        calls();
        address("192.0.2.7");
        AppProcess.run(10_000, 500);
        assertThat(calls()).isEmpty();
        address("192.0.2.9");
        assertThat(calls()).isEmpty();
        AppProcess.run(5_000, 500);
        assertThat(calls()).containsExactly("goodbye", "goodbye", "advertise _raop._tcp 0123@tv 7000", "advertise _airplay._tcp TV 7000").inOrder();
    }

    @Test public void aNewNameOfTheProjectorWaitsForTheEndOfTheMusic() {
        start();
        phone(NativeBridge.EV_AUDIO_FORMAT, 2, 0);
        calls();
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "Cinema");
        app.getContentResolver().notifyChange(Settings.Global.getUriFor(Settings.Global.DEVICE_NAME), null);
        AppProcess.run(20_000, 500);
        assertThat(CALLS.toString()).doesNotContain("create");
        phone(NativeBridge.EV_AUDIO_TEARDOWN, 0, 0);
        AppProcess.run(30_000, 500);
        assertThat(CALLS).contains("create Cinema 1920x1080@60 pin 0 latency 250");
        assertThat(s.advertisedName).isEqualTo("Cinema");
    }

    @Test public void turnedOffItIsGone() {
        start();
        calls();
        Prefs.get(app).edit().putBoolean(Prefs.ENABLED, false).commit();
        start();
        assertThat(calls()).containsExactly("goodbye", "goodbye", "stop 1", "destroy 1").inOrder();
        assertThat(s.serverState).isEqualTo(ServerState.STOPPED);
        assertThat(shadowOf(s).isStoppedBySelf()).isTrue();
    }

    // ------------------------------------------------------------------ a session
    @Test public void aPhoneThatShowsItsScreenHoldsTheProjector() {
        start();
        calls();
        phone(NativeBridge.EV_CONN_INIT, 1, 0);
        assertThat(held()).isFalse();
        phone(NativeBridge.EV_MIRROR_ON, 0, 0);
        assertThat(ui()).isEqualTo("MirrorActivity");
        assertThat(held()).isTrue();
        assertThat(notice()).startsWith("notif_session");
        assertThat(calls()).containsExactly("hold_discovery 90000");
        assertThat(shadowOf(audio).getLastAudioFocusRequest().durationHint).isEqualTo(AudioManager.AUDIOFOCUS_GAIN);
        assertThat(Session.active).isFalse();                    // its keys belong to the phone
        phone(NativeBridge.EV_VIDEO_SIZE, 1280, 720);
        phone(NativeBridge.EV_FIRST_FRAME, 0, 0);
        assertThat(s.session.firstFrame).isTrue();
        assertThat(s.session.mirrorW).isEqualTo(1280);
        phone(NativeBridge.EV_CONN_DESTROY, 0, 0);
        assertThat(s.session.active()).isFalse();
        assertThat(held()).isFalse();
        assertThat(shadowOf(audio).getLastAbandonedAudioFocusRequest()).isNotNull();
        assertThat(calls()).containsExactly("hold_discovery 0");
        assertThat(notice()).startsWith("notif_ready");
    }

    @Test public void musicHasItsPlaceItsNameAndItsKeys() {
        start();
        phone(NativeBridge.EV_AUDIO_FORMAT, 2, 0);
        assertThat(ui()).isEqualTo("MirrorActivity");
        byte[] title = {'m', 'i', 'n', 'm', 0, 0, 0, 4, 'S', 'o', 'n', 'g'};
        Native.phone.onMetadata(title);
        Native.phone.onProgress(44_100, 44_100 * 11, 44_100 * 201);
        AppProcess.settle();
        assertThat(Session.active).isTrue();
        assertThat(Session.music.getString(MediaMetadata.METADATA_KEY_TITLE)).isEqualTo("Song");
        assertThat(Session.music.getLong(MediaMetadata.METADATA_KEY_DURATION)).isEqualTo(200_000);
        assertThat(Session.state.getState()).isEqualTo(PlaybackState.STATE_PLAYING);
        assertThat(Session.state.getPosition()).isEqualTo(10_000);
        AppProcess.run(5_000, 500);
        Session.keys.onPause();
        assertThat(Session.state.getState()).isEqualTo(PlaybackState.STATE_PAUSED);
        assertThat(Session.state.getPosition()).isEqualTo(15_000);
        AppProcess.run(5_000, 500);
        Session.keys.onPlay();
        assertThat(Session.state.getState()).isEqualTo(PlaybackState.STATE_PLAYING);
        assertThat(Session.state.getPosition()).isEqualTo(15_000);
        Native.phone.onProgress(44_100, 44_100, 44_100);         // what a phone sends around a pause
        AppProcess.run(400_000, 1_000);
        s.session.togglePlay(null);
        assertThat(Session.state.getPosition()).isEqualTo(200_000);         // never past the end
        phone(NativeBridge.EV_AUDIO_TEARDOWN, 0, 0);
        assertThat(Session.active).isFalse();
    }

    @Test public void anotherPlayerEndsTheSessionInSilence() {
        start();
        phone(NativeBridge.EV_MIRROR_ON, 0, 0);
        calls();
        shadowOf(audio).getLastAudioFocusRequest().listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
        shadowOf(audio).getLastAudioFocusRequest().listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN);
        assertThat(calls()).containsExactly("muted true", "muted false").inOrder();
        shadowOf(audio).getLastAudioFocusRequest().listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS);
        assertThat(calls()).containsExactly("muted true", "disconnect all", "hold_discovery 0").inOrder();
        assertThat(s.session.active()).isFalse();
        phone(NativeBridge.EV_MIRROR_ON, 0, 0);
        assertThat(calls()).containsExactly("muted false", "hold_discovery 90000").inOrder();
    }

    @Test public void aPhoneThatDoesNotAnswerIsLetGo() {
        start();
        phone(NativeBridge.EV_MIRROR_ON, 0, 0);
        calls();
        phone(NativeBridge.EV_CONN_RESET, NativeBridge.RESET_NO_FEEDBACK, 0);
        assertThat(calls()).containsExactly("disconnect all");
    }

    /** A code that was closed does not come back for half a minute, whoever asks. Too many wrong ones lock it. */
    @Test public void aClosedCodeStaysAway() {
        start();
        Native.phone.onPin("1234");
        AppProcess.settle();
        assertThat(s.session.pin).isEqualTo("1234");
        assertThat(ui()).isEqualTo("MirrorActivity");
        assertThat(notice()).startsWith("notif_pin");
        s.session.pinScreenClosed();
        Native.phone.onPin("5678");
        AppProcess.run(29_000, 500);
        assertThat(s.session.pin).isNull();
        assertThat(ui()).isNull();
        AppProcess.run(1_000, 500);
        Native.phone.onPin("5678");
        AppProcess.settle();
        assertThat(s.session.pin).isEqualTo("5678");
        phone(NativeBridge.EV_PIN_LOCKOUT, 10, 0);
        assertThat(s.session.pin).isNull();
        assertThat(s.session.pinLocked()).isTrue();
        AppProcess.run(10_100, 100);
        assertThat(s.session.pinLocked()).isFalse();
    }

    @Test public void aKnownPhoneIsRemembered() {
        start();
        assertThat(Native.phone.isTrustedClient("key")).isFalse();
        Native.phone.onTrustClient("id", "key", "phone");
        AppProcess.settle();
        assertThat(Native.phone.isTrustedClient("key")).isTrue();
        assertThat(Prefs.trusted(Prefs.get(app))).containsExactly("key");
        assertThat(AirPlayService.forgetTrusted(app)).isTrue();
        assertThat(Native.phone.isTrustedClient("key")).isFalse();
        PrefsDisk.powerCut();
        assertThat(Prefs.trusted(Prefs.get(app))).isEmpty();
    }

    /** The disk keeps the phones: they are not said to be forgotten. */
    @Test public void phonesThatStayOnTheDiskAreNotForgotten() throws Exception {
        assertThat(Prefs.get(app).edit().putStringSet(Prefs.TRUSTED, java.util.Set.of("key")).commit()).isTrue();
        start();
        PrefsDisk disk = new PrefsDisk(app).refuses();
        assertThat(AirPlayService.forgetTrusted(app)).isFalse();
        disk.accepts();
        PrefsDisk.powerCut();
        assertThat(Prefs.trusted(Prefs.get(app))).containsExactly("key");
        assertThat(AirPlayService.forgetTrusted(app)).isTrue();
    }

    // ------------------------------------------------------------------ the screen
    @Test public void oneDrawsOnTheScreen() {
        start();
        calls();
        Surface first = new Surface(new android.graphics.SurfaceTexture(1)), second = new Surface(new android.graphics.SurfaceTexture(2));
        s.session.setDisplaySurface(first);
        s.session.setDisplaySurface(first);
        assertThat(calls()).containsExactly("surface of 1 set");
        s.session.setDisplaySurface(second);
        s.session.releaseDisplaySurface(first);                          // the screen before says goodbye late
        assertThat(calls()).containsExactly("surface of 1 set");
        s.session.releaseDisplaySurface(second);
        assertThat(calls()).containsExactly("surface of 1 none");
        s.session.setDisplaySurface(second);
        Native.serves = false;
        AppProcess.run(MINUTE, 500);                             // the server after it gets the screen too
        assertThat(CALLS).contains("surface of 2 set");
    }

    @Test public void aVideoTakesTheScreenFromTheMirror() {
        start();
        s.session.setDisplaySurface(new Surface(new android.graphics.SurfaceTexture(1)));
        calls();
        String film = "http://127.0.0.1:7000/a.m3u8";
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(film), new ShadowMediaPlayer.MediaInfo((int) MINUTE, -1));
        Native.phone.onVideoPlay(film, 0f);
        assertThat(calls()).containsExactly("playback 0.0 0.0", "surface of 1 none", "hold_discovery 90000").inOrder();
        assertThat(ui()).isEqualTo("MirrorActivity");
        s.session.endVideo(true);
        assertThat(calls()).containsExactly("playback 0.0 -1.0", "surface of 1 set", "hold_discovery 0").inOrder();
        assertThat(s.session.active()).isFalse();
    }
}
