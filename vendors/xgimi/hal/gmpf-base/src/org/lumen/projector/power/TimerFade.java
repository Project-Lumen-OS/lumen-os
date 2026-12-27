// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.app.DreamManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.projector.Marks;
import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;

import java.util.Arrays;

/**
 * The way down of the sleep timer on the families with a wake curtain: for {@link #FADE_MS} the picture fades to black, the
 * music steps down to index 1 (never 0: a zero index latches a stream mute) and the lamp steps down where the family can
 * ({@link CurtainSleep#dim}; not while a screensaver runs, which dims the lamp itself). Then the player pauses and the
 * projector sleeps.
 *
 * <p>Any key keeps watching: a small focusable window takes the keys of the app, global keys come through {@link PowerUi}.
 * Volume keys and HOME reach no window, so a change of STREAM_MUSIC that is not a step of the fade and the "homekey"
 * broadcast end it too. The volume before the fade stands on disk before its first step, until it is given back: at the next SCREEN_ON, or
 * after a cold boot. A disk that refuses it leaves the volume alone: the sound plays on until the player pauses at the end. The lamp is given back before it goes off, so the next wake has the user's brightness. Main thread only,
 * except {@link #restoreVolume}.
 */
final class TimerFade implements TimerStyle.End {
    private static final String TAG = "LumenTimerFade";
    static final long FADE_MS = 20_000;
    private static final int VOLUME_STEPS = 20;
    /** Under an auto keystone run nothing may darken; a power action that runs owns the curtain. */
    private static final long AFTER_KEYSTONE_MS = 30_000, AFTER_ACTION_MS = 5_000;
    private static final long SLEEP_CHECK_MS = 3_000;
    private static final String PREFS = "lumen_power", VOLUME = "timer_vol";
    /** Hidden AudioManager constants. */
    private static final String VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION",
            VOLUME_STREAM = "android.media.EXTRA_VOLUME_STREAM_TYPE", VOLUME_NOW = "android.media.EXTRA_VOLUME_STREAM_VALUE",
            VOLUME_BEFORE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE";
    private static final Object TOKEN = new Object();

    private final CurtainSleep path;
    private Context app;
    private static boolean sRunning;
    /** The fade of now, for a mark that comes back from the disk; null = none. */
    private static Object sFade;
    /** The sleep is on its way: a late key does not stop it any more. */
    private boolean sleepSent;
    private View keys;
    private BroadcastReceiver watch;
    /** The last volume changes that the fade itself made (from, to): their broadcasts are ours. */
    private final int[][] own = new int[4][];
    private int ownNext;

    TimerFade(CurtainSleep path) { this.path = path; }

    @Override public boolean running() { return sRunning; }

    @Override public long begin(Context app) {
        this.app = app;
        if (AkOverlay.isActive()) {
            Log.i(TAG, "auto keystone runs: later");
            return AFTER_KEYSTONE_MS;
        }
        if (PowerActions.isBusy() || WakeCurtain.isFadingToBlack()) {
            Log.i(TAG, "a power action runs: later");
            return AFTER_ACTION_MS;
        }
        Log.i(TAG, "fading out over " + FADE_MS + " ms");
        sRunning = true;
        sleepSent = false;
        OverlayHost.get(app).dismissAll(false);
        Notify.hide();
        fadeVolume();
        WakeCurtain.fadeToBlack(app, FADE_MS, false, true, null);
        if (dreaming()) Log.i(TAG, "a screensaver runs: its own lamp dim stays");
        else path.dim(app, 1, FADE_MS - 2_000);
        Ui.main().postDelayed(() -> {
            leave();
            sleep("sleep timer");
        }, TOKEN, FADE_MS + 100);
        addKeys();
        addWatch();
        return 0;
    }

    private void fadeVolume() {
        AudioManager am = app.getSystemService(AudioManager.class);
        int from = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (from <= 1) return;
        final SharedPreferences p = prefs(app);
        final long began = SystemClock.uptimeMillis();
        if (p.contains(VOLUME)) {                                // a fade that the app did not live to end left its volume: that one is the user's
            steps(am, from, began);
            return;
        }
        final Object mine = new Object();
        sFade = mine;
        Marks.keepThen(p, e -> e.putInt(VOLUME, from), kept -> {
            if (sFade == mine && sRunning && !sleepSent) {
                if (kept) steps(am, from, began);
                else Log.w(TAG, "the volume of the user is not on the disk: no step down");
            } else if (kept && (sFade == null || sFade == mine)) {
                Marks.paid(p, e -> e.remove(VOLUME));            // over before its first step: the volume is still the user's
            }
        }, VOLUME);
    }

    /** On the clock of the fade that {@code began}: the disk may have taken a moment. */
    private void steps(AudioManager am, int from, long began) {
        final long late = SystemClock.uptimeMillis() - began;
        for (int i = 1; i <= VOLUME_STEPS; i++) {
            final int to = Math.max(1, Math.round(from - (from - 1) * (i / (float) VOLUME_STEPS)));
            Ui.main().postDelayed(() -> {
                int now = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                if (now == to) return;
                own[ownNext] = new int[] {now, to};
                ownNext = (ownNext + 1) % own.length;
                am.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0);
            }, TOKEN, Math.max(0, FADE_MS * i / VOLUME_STEPS - late));
        }
    }

    private boolean dreaming() {
        try {
            DreamManager dm = app.getSystemService(DreamManager.class);
            return dm != null && dm.isDreaming();
        } catch (Throwable t) {
            Log.w(TAG, "isDreaming: " + t);
            return false;
        }
    }

    /** The fade itself is over: no key and no volume is watched any more, the player pauses. */
    private void leave() {
        Ui.main().removeCallbacksAndMessages(TOKEN);
        removeKeys();
        removeWatch();
        pausePlayer();
    }

    private void sleep(String why) {
        sleepSent = true;
        PowerActions.sleepNow(why);
        Ui.main().postDelayed(() -> {
            if (!sRunning || !ScreenState.now(app).isOn()) return;
            sleepSent = false;
            SleepTimer.keepWatching("the sleep did not happen");
        }, SLEEP_CHECK_MS);
    }

    @Override public void finish(String why) {
        if (sleepSent) return;
        Log.i(TAG, "sleep now: " + why);
        leave();
        sleepSent = true;
        Runnable go = () -> sleep("sleep timer, " + why);
        if (!WakeCurtain.fadeToBlack(app, CurtainSleep.FADE_SLEEP_MS, false, false, go)) go.run();
    }

    @Override public boolean stop(String why) {
        if (sleepSent) {
            Log.i(TAG, "goes on (" + why + "): the sleep is on its way");
            return false;
        }
        Log.i(TAG, "stopped" + (why == null ? "" : ": " + why));
        asleep();
        WakeCurtain.fastReveal();
        path.undim();
        restoreVolume(app);
        if (why != null) Notify.show(app, app.getString(R.string.lumen_sleep_timer_off));
        return true;
    }

    /** The volume and the lamp are given back at the wake and before the lamp goes off. */
    @Override public void asleep() {
        if (!sRunning) return;
        sRunning = false;
        sleepSent = false;
        sFade = null;
        Ui.main().removeCallbacksAndMessages(TOKEN);
        removeKeys();
        removeWatch();
    }

    private void pausePlayer() {
        AudioManager am = app.getSystemService(AudioManager.class);
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
    }

    // ------------------------------------------------------------------ the volume before the fade

    /** Process start: gives back what a fade left that ended in a cold boot, once the boot is complete. */
    static void restoreAfterBoot(Context app, SafeHandler worker) { restoreAfterBoot(app, worker, 0); }

    private static void restoreAfterBoot(Context app, SafeHandler worker, int tries) {
        worker.postDelayed(() -> {
            if (!"1".equals(SystemProperties.get("sys.boot_completed", "")) && tries < 60) restoreAfterBoot(app, worker, tries + 1);
            else if (ScreenState.now(app).isOn()) restoreVolume(app);
        }, tries == 0 ? 3_000 : 5_000);
    }

    /** The volume before the fade, if one is still owed; not while a fade runs. Any thread. */
    static void restoreVolume(Context ctx) {
        if (sRunning) return;
        try {
            SharedPreferences p = prefs(ctx);
            int v = p.getInt(VOLUME, -1);
            if (v < 0) return;
            ctx.getSystemService(AudioManager.class).setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
            Marks.paid(p, e -> e.remove(VOLUME));
            Log.i(TAG, "volume back to " + v);
        } catch (Throwable t) {
            Log.w(TAG, "volume back: " + t);
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ somebody is watching

    /** A transparent pixel with the focus: the D-pad, OK, BACK and the media keys go to it and not to the app. */
    private void addKeys() {
        View v = new View(app) {
            @Override public boolean dispatchKeyEvent(KeyEvent ev) {
                if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                    Ui.main().post(() -> SleepTimer.keepWatching("key " + ev.getKeyCode()));
                }
                return true;
            }
        };
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        WindowManager.LayoutParams lp = OverlayHost.params(1, 1, Gravity.TOP | Gravity.START);
        lp.setTitle("LumenTimerKeys");
        if (!OverlayHost.get(app).addStatic(v, lp)) return;
        keys = v;
        v.post(v::requestFocus);
    }

    private void removeKeys() {
        View v = keys;
        keys = null;
        if (v != null) OverlayHost.get(app).removeStatic(v);
    }

    private void addWatch() {
        Arrays.fill(own, null);
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent in) {
                if (watch != this) return;
                String who = watching(in);
                if (who != null) Ui.main().post(() -> SleepTimer.keepWatching(who));
            }
        };
        IntentFilter f = new IntentFilter(VOLUME_CHANGED);
        f.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        app.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        watch = r;
    }

    /** HOME, or a volume that the fade did not set; null for our own steps. */
    private String watching(Intent in) {
        if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(in.getAction())) {
            return "homekey".equals(in.getStringExtra("reason")) ? "home key" : null;
        }
        if (in.getIntExtra(VOLUME_STREAM, -1) != AudioManager.STREAM_MUSIC) return null;
        int now = in.getIntExtra(VOLUME_NOW, -1), before = in.getIntExtra(VOLUME_BEFORE, -1);
        if (now < 0 || now == before) return null;
        for (int[] o : own) if (o != null && o[1] == now && (before < 0 || o[0] == before)) return null;
        return "volume " + before + " -> " + now;
    }

    private void removeWatch() {
        BroadcastReceiver r = watch;
        watch = null;
        if (r != null) app.unregisterReceiver(r);
    }
}
