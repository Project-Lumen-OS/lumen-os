// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.util.Log;

/**
 * Puts the HDMI input on the X50's video window (port of the Z9X / HB source/HdmiSource). The vendor TV input HAL only
 * hands out a sideband handle and never switches the video window: on stock the HDMI player does it, xhplayer
 * TV.switchInputSource = GmTvManager 3 switchInputSource(inputToInt: HDMI 1..3 -> 1..3) when InputActivity tunes and
 * TV.switchToMM = (0) when it leaves. org.lumen.tvinput (TIF) never calls the HAL, so without this the HDMI picture stays
 * black (HB hb-t9; the HB and Z9X ship the same seam).
 *
 * Which ports tvinput shows comes from its HdmiStateProvider (call "hdmi_state" -> "ports", signature permission
 * org.lumen.tvinput.permission.HDMI_STATE; the X50 image signs both apps with the g0111 platform key). tvinput announces
 * its session changes only to org.lumen.projector (HDMI_EVENT broadcast, absent on the X50), so the provider is read
 * every {@value #POLL_MS} ms while the screen is on and on every change of its port-state URI. The decision (on
 * "lumen-hal"): the shown port (the latest one when several) -> its source, none -> 0; TV 3 only when that differs from
 * the last value sent, or from TV 4 getCurrentInputSource when nothing was sent yet. A provider that cannot be read
 * sends nothing. SCREEN_ON: self-heal only (TV 4 reads HDMI while tvinput shows none -> 0). One X50Hdmi line per TV 3.
 * Each port change also goes to the shared HDMI relink (lumen-hdmi HdmiRelink.onShownPort, main thread). Every TV 3 is
 * preceded by the stock player's screen blank of the model (X50SwitchScreen, lumen-hdmi SwitchBlank), and a switch from a
 * non HDMI source to a port by the stock player start's display area check (X50AreaReset, lumen-hdmi AreaReset); a
 * port on the window gets the stock player's game mode close check (X50NonGameClose, core NonGameClose).
 */
final class HdmiSource {
    private static final String TAG = "LumenHdmi";
    static final String AUTHORITY = "org.lumen.tvinput.hdmistate";
    static final String PORTS_URI = "content://org.lumen.tvinput.hdmistate/ports";
    private static final Uri URI = Uri.parse("content://" + AUTHORITY);
    static final long POLL_MS = 1_000L;
    private static final Runnable POLL = HdmiSource::poll;
    private static final Handler MAIN = new Handler(android.os.Looper.getMainLooper());

    private static Context sApp;
    private static Handler sH;
    private static volatile boolean sScreenOn = true;
    /** lumen-hal: the last source TV 3 delivered; -1 = not known (TV 4 is read first). */
    private static volatile int sLastSent = -1;
    /** The port set last seen ("" none, null unknown) and the latest port that came on. */
    private static String sLastPorts;
    private static int sLastPort = -1;

    private HdmiSource() {}

    /** App.onCreate (X50 only), main thread. No HAL call here. */
    /** True while an HDMI input is on the video window (the last source sent is a port). */
    static boolean onHdmi() { return sLastSent > 0; }

    static synchronized void install(Context ctx) {
        if (sApp != null) return;
        sApp = ctx.getApplicationContext();
        HandlerThread t = new HandlerThread("lumen-hdmisource");
        t.start();
        sH = new Handler(t.getLooper());
        try {
            PowerManager pm = sApp.getSystemService(PowerManager.class);
            sScreenOn = pm == null || pm.isInteractive();
            sApp.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    boolean on = Intent.ACTION_SCREEN_ON.equals(i.getAction());
                    sScreenOn = on;
                    if (on) {
                        HalThread.post("self-heal", g -> selfHeal(g, "screen on"));
                        sH.post(POLL);
                    }
                }
            }, screenFilter(), Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable e) {
            Log.w(TAG, "screen receiver: " + e);
        }
        try {
            sApp.getContentResolver().registerContentObserver(Uri.parse(PORTS_URI), true, new ContentObserver(sH) {
                @Override public void onChange(boolean self) { read("port state changed"); }
            });
        } catch (Throwable e) {
            Log.w(TAG, "port state observer (polling only): " + e);
        }
        sH.post(POLL);
        Log.i(TAG, "armed: TV 3 switchInputSource follows tvinput's HDMI sessions (ports 1..3)");
    }

    private static IntentFilter screenFilter() {
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        return f;
    }

    /** lumen-hdmisource: one provider read, then the next poll while the screen is on. */
    private static void poll() {
        sH.removeCallbacks(POLL);
        read("poll");
        if (sScreenOn) sH.postDelayed(POLL, POLL_MS);
    }

    /** lumen-hdmisource: the ports tvinput shows; a change schedules a decision on lumen-hal. */
    private static void read(String why) {
        int[] ports = readPorts(sApp);
        if (ports == null) return;                      // unknown: nothing decided
        StringBuilder b = new StringBuilder();
        for (int p : ports) b.append(p).append(',');
        String key = b.toString();
        if (key.equals(sLastPorts)) return;
        String was = sLastPorts;
        sLastPorts = key;
        for (int p : ports) if (was == null || !was.contains(p + ",")) sLastPort = p;
        final int port = AudioRules.pickPort(ports, sLastPort);
        MAIN.post(() -> org.lumen.hdmi.HdmiRelink.onShownPort(port));   // the shared relink follows the shown port
        HalThread.post("decide", g -> decide(g, port, why + ": ports [" + key + "]"));
    }

    /** lumen-hal: port shown -> its source, none -> 0; TV 3 only on a change. */
    private static void decide(Gmpf g, int port, String why) {
        int target = port < 0 ? HdmiHal.SOURCE_MEDIA : AudioRules.sourceOfPort(port);
        if (target < 0) {
            Log.w(TAG, "HDMI " + port + " has no vendor source (" + why + "): nothing sent");
            return;
        }
        int now = sLastSent < 0 ? read4(g) : sLastSent;
        if (now == target) {
            sLastSent = target;
            return;
        }
        // the stock player starting on a port: its display area check comes first (onCreate, before checkInSignal)
        if (AudioRules.isHdmi(target) && !AudioRules.isHdmi(now)) X50AreaReset.onPlayerStart(screen(), g);
        send(g, target, why + (now < 0 ? "" : ", was " + now));
    }

    /** lumen-hal: TV 4 reads HDMI while tvinput shows no HDMI -> 0. Never switches to HDMI. */
    private static void selfHeal(Gmpf g, String why) {
        int cur = read4(g);
        if (!AudioRules.isHdmi(cur)) {
            if (cur >= 0) sLastSent = cur;
            return;
        }
        int[] ports = readPorts(sApp);
        if (ports == null || ports.length > 0) {
            sLastSent = cur;
            return;
        }
        send(g, HdmiHal.SOURCE_MEDIA, "self-heal on " + why + ": TV 4 reads " + cur + ", no HDMI session");
    }

    private static void send(Gmpf g, int source, String why) {
        String head = "TV 3 switchInputSource(" + source + ")";
        X50SwitchScreen.onSwitch(g, source);    // the stock player's screen blank around the switch (its model's feature)
        X50BlackFrame.onSourceChange();         // Full frame to black (beta): the light back, a picture again first
        X50DynamicLight.onSourceChange();       // Dynamic laser (beta): the user's light back, the rule anew
        try {
            boolean r = g.switchInputSource(source);
            sLastSent = source;
            Log.i(TAG, head + " -> " + r + " (" + why + ")");
            X50NonGameClose.onSwitch(source);       // the stock player's game mode close for a source that is not a game
        } catch (Throwable t) {
            Log.w(TAG, head + " -> not delivered (" + why + "): " + t);
        }
    }

    /** {width, height} of the default display's metrics (stock ScreenUtils.getScreenWidth / getScreenHeight). */
    private static int[] screen() {
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        sApp.getSystemService(android.view.WindowManager.class).getDefaultDisplay().getMetrics(m);
        return new int[] {m.widthPixels, m.heightPixels};
    }

    private static int read4(Gmpf g) {
        try {
            return g.currentInputSource();
        } catch (Throwable t) {
            Log.w(TAG, "TV 4: " + t);
            return -1;
        }
    }

    /**
     * The HDMI source on the video window (TV 3 sent or TV 4 read, 1..3), -1 for none or unknown. Any thread: the game
     * menu's port (GameBridge.activePort; X50 HDMI port n = vendor source n, AudioRules.sourceOfPort).
     */
    static int shownHdmiSource() {
        int s = sLastSent;
        return AudioRules.isHdmi(s) ? s : -1;
    }

    /** tvinput's shown HDMI ports, [] without tvinput, null when unknown. Never the main thread. */
    static int[] readPorts(Context ctx) {
        try {
            if (ctx.getPackageManager().resolveContentProvider(AUTHORITY, 0) == null) return new int[0];
            Bundle b = ctx.getContentResolver().call(URI, "hdmi_state", null, null);
            return b == null ? null : b.getIntArray("ports");
        } catch (Throwable t) {
            Log.w(TAG, "hdmi_state ports: " + t);
            return null;
        }
    }
}
