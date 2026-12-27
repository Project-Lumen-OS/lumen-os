// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.system.FirstSetup;

import java.util.List;

/**
 * When the user is reminded of a remote that does not answer: the full-screen {@link RemotePrompt} asks to hold Back + Home. Only while the
 * user has it on ({@link #on}: General, "Show the remote reminder at start"; off as it comes, as stock: a projector on a smart plug starts
 * with its remote asleep in a drawer, and the stock remote service only scans for a remote in pairing mode while the screen is on, the
 * pairing page is the bootwizard's). Then: after the setup, with the screen on, not in standby, and only if this projector had an XGIMI
 * remote before, when no XGIMI remote is bonded any more ({@value #UNBOND_GRACE_MS} ms after the bond went, or at a wake), or when none
 * connected within a minute of boot / SCREEN_ON ({@link LostRemote}; not after an HDMI-CEC wake, and not after a boot that followed an
 * unattended restart, see {@link BootReason}). At most once per wake; a dismissal by the user snoozes it (30 min, 4 h, 24 h), and after
 * three it stays quiet until a remote connects again. While it is shown the pairing scans as a NEW window at LOW_LATENCY (strict match, new
 * remotes allowed) and it closes itself once the remote is connected.
 *
 * On the thread of the pairing, but for what says otherwise.
 */
public final class RemoteReminder {
    private static final String TAG = RemotePairing.TAG;

    private static final long UNBOND_GRACE_MS = 5_000;     // a removed bond: let a re-pair finish first
    private static final long RETRY_MS = 30_000;           // a blocker (dream, other panel) went away?
    /** After a remote's link came up its input device follows a moment later. */
    private static final int INPUT_LOOKS = 3;
    private static final long INPUT_LOOK_MS = 4_000;

    /** boolean: an XGIMI remote was connected on this projector at least once (the precondition). */
    private static final String KEY_HAD_REMOTE = "had_remote";
    /** long, wall clock: nothing before this (the user dismissed the last one). */
    private static final String KEY_SNOOZE = "lost_snooze_until";
    /** int: dismissed by the user since a remote was last connected. */
    private static final String KEY_DISMISSALS = "lost_dismissals";
    /** boolean: it may come by itself ({@link #on}); unset = no, as stock. */
    private static final String KEY_ON = "ask_reconnect";

    private final Context app;
    private final SafeHandler h;
    private final RemoteHost host;
    private final Bluetooth bluetooth;
    private final BondedRemotes remotes;
    private final LostRemote lost = new LostRemote();
    /** It is on the screen. */
    private volatile boolean open;
    private int inputLooks;

    private final Runnable check = this::check;
    private final Runnable inputCheck = this::inputCheck;

    RemoteReminder(Context app, SafeHandler h, RemoteHost host, Bluetooth bluetooth, BondedRemotes remotes) {
        this.app = app;
        this.h = h;
        this.host = host;
        this.bluetooth = bluetooth;
        this.remotes = remotes;
    }

    // =================================================================== the user's choice

    /**
     * "Show the remote reminder at start" (lumen-menu settings.remote_reminder). Unset = false, the stock rule: the stock remote service
     * (btservices BluRemConService) only scans for a remote in pairing mode while the screen is on and never asks. Pairing, by itself or by
     * {@link RemotePairing#startPairing}, is the same with and without it. Any thread.
     */
    public static boolean on(Context c) {
        try {
            return c != null && prefs(c.getApplicationContext()).getBoolean(KEY_ON, false);
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
            return false;
        }
    }

    /** Stores the choice above; false when it was not stored. Any thread. */
    public static boolean set(Context c, boolean on) {
        try {
            return prefs(c.getApplicationContext()).edit().putBoolean(KEY_ON, on).commit();
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
            return false;
        }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(BondedRemotes.PREFS, Context.MODE_PRIVATE); }

    // =================================================================== what the pairing tells

    /** Boot / SCREEN_ON: a new wake. */
    void woke() {
        lost.woke(SystemClock.elapsedRealtime());
        checkIn(LostRemote.AFTER_MS);
    }

    /**
     * The wake of a boot. After a restart nobody started at the remote (update, its rollback / stuck gate, the interface resolution, rescue /
     * fastboot) the remote is only asleep: no reminder this boot (a removed bond or the next SCREEN_ON re-arm it).
     */
    void booted() {
        woke();
        String why = BootReason.unattended(SystemProperties.get("sys.boot.reason", ""),
                SystemProperties.get("sys.boot.reason.last", ""), SystemProperties.get("persist.sys.boot.reason", ""),
                SystemProperties.get("ro.boot.bootreason", ""));
        if (why == null) return;
        lost.settle();
        stop();
        Log.i(TAG, "boot after an unattended restart (" + why + "): the remote is asleep, no remote-lost prompt this boot");
    }

    /** The screen goes off. OverlayHost closes a shown window itself. */
    void stop() { h.removeCallbacks(check); }

    /** Somebody else removed the bond of a remote: ask for Back + Home if no other XGIMI remote stays bonded. */
    void unbonded() {
        lost.unbonded();
        checkIn(UNBOND_GRACE_MS);
    }

    /** The link of a remote came up: is it usable (HID up)? Looked at a few times. */
    void linkedSoon(long delayMs) {
        inputLooks = INPUT_LOOKS;
        h.removeCallbacks(inputCheck);
        h.postDelayed(inputCheck, delayMs);
    }

    /** The remotes changed: the window shows it. */
    void changed() {
        if (open) tellWindow();
    }

    boolean open() { return open; }

    // =================================================================== the rule

    private void checkIn(long ms) {
        h.removeCallbacks(check);
        h.postDelayed(check, ms);
    }

    private void inputCheck() {
        BluetoothAdapter a = bluetooth.on();
        if (a == null) return;
        BluetoothDevice d = remotes.inUse(a);
        if (d != null) {
            RemotePairing.used(d);
            connected("hid up");
        } else if (inputLooks-- > 0 && BondedRemotes.anyLinked(remotes.bonded(a))) {
            h.postDelayed(inputCheck, INPUT_LOOK_MS);
        }
    }

    /** A remote is usable (HID up): the projector "had a remote", the snooze and the dismissals are forgotten, nobody is asked this wake. */
    private void connected(String why) {
        lost.back();
        stop();
        try {
            SharedPreferences p = prefs(app);
            if (!p.getBoolean(KEY_HAD_REMOTE, false) || p.contains(KEY_DISMISSALS) || p.contains(KEY_SNOOZE)) {
                p.edit().putBoolean(KEY_HAD_REMOTE, true).remove(KEY_DISMISSALS).remove(KEY_SNOOZE).apply();
                Log.i(TAG, "remote usable (" + why + "): remote-lost prompt armed, snooze cleared");
            }
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
        }
        changed();
    }

    /** Is it due now? See the class comment for the rules. */
    private void check() {
        stop();
        if (open || lost.settled() || !FirstSetup.done(app) || !RemotePairing.interactive(app)) return;
        if (!on(app)) {
            // the stock rule: a remote asleep after a power-on (a smart plug, the remote in a drawer) is no lost remote;
            // it pairs again in its pairing mode (the windows keep scanning) or by Pair remote
            Log.i(TAG, "the reminder of the remote is off: none this wake");
            lost.settle();
            return;
        }
        BluetoothAdapter a = bluetooth.on();
        if (a == null) return;
        SharedPreferences p = prefs(app);
        if (!p.getBoolean(KEY_HAD_REMOTE, false) && !remotes.knowsAny()) return;     // never had an XGIMI remote: nothing was lost
        if (RemotePairing.busy()) {
            h.postDelayed(check, RETRY_MS);
            return;
        }
        if (remotes.inUse(a) != null) {
            connected("lost check");
            return;
        }
        List<BluetoothDevice> bonded = remotes.bonded(a);
        boolean linked = BondedRemotes.anyLinked(bonded);
        long now = SystemClock.elapsedRealtime();
        long next = lost.look(now, !bonded.isEmpty(), linked);
        if (next > 0) {
            h.postDelayed(check, next);
            return;
        }
        if (next == LostRemote.FINE) {
            if (linked) Log.i(TAG, "XGIMI remote linked " + LostRemote.LINK_LOOKS * LostRemote.LINK_LOOK_MS / 1000
                    + " s without a recognised input device: counted as back this wake");
            return;
        }
        ask(p, bonded.isEmpty() ? "no XGIMI remote bonded any more"
                : "no XGIMI remote connected " + lost.sinceWake(now) / 1000 + " s after the wake");
    }

    private void ask(SharedPreferences p, String reason) {
        int dismissed = p.getInt(KEY_DISMISSALS, 0);
        long snooze = p.getLong(KEY_SNOOZE, 0);
        if (LostRemote.quiet(dismissed, snooze, System.currentTimeMillis())) {
            Log.i(TAG, "remote lost (" + reason + "): prompt quiet (" + dismissed + " dismissals" + (snooze > 0 ? ", snoozed" : "") + ")");
            lost.settle();
            return;
        }
        Ui.main().post(() -> {
            int r = RemotePrompt.maybeShow(app, reason, host, this);
            h.post(() -> asked(r, reason));
        });
    }

    /** RemotePrompt.maybeShow's answer. */
    private void asked(int r, String reason) {
        if (r == RemotePrompt.LATER) {
            h.postDelayed(check, RETRY_MS);
            return;
        }
        lost.settle();
        if (r != RemotePrompt.SHOWN) return;
        Log.i(TAG, "remote lost (" + reason + "): prompt shown, pairing window open");
        RemotePairing.evaluateNow();
        tellWindow();
    }

    // =================================================================== the window

    /** Main thread: it is on the screen; the scan becomes a fast NEW window. */
    void shown() { open = true; }

    /**
     * Any thread (RemotePrompt.onDismissed): how = connected | user | off. A user's dismissal snoozes the next one and after
     * LostRemote.MAX_DISMISSALS keeps it quiet until a remote connects.
     */
    void closed(String how) {
        h.post(() -> {
            open = false;
            if (RemotePrompt.CLOSED_CONNECTED.equals(how)) {
                connected("prompt");
            } else if (RemotePrompt.CLOSED_USER.equals(how)) {
                dismissed();
            } else {
                Log.i(TAG, "remote-lost prompt closed (" + how + ")");
            }
            RemotePairing.evaluateNow();
        });
    }

    private void dismissed() {
        try {
            SharedPreferences p = prefs(app);
            int n = p.getInt(KEY_DISMISSALS, 0) + 1;
            long ms = LostRemote.snoozeMs(n);
            p.edit().putInt(KEY_DISMISSALS, n).putLong(KEY_SNOOZE, System.currentTimeMillis() + ms).apply();
            Log.i(TAG, "remote-lost prompt dismissed (" + n + "): quiet for " + ms / 60_000 + " min"
                    + (n >= LostRemote.MAX_DISMISSALS ? ", then until a remote connects" : ""));
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
        }
    }

    /** Main thread (the window asks each second): the state is read on the thread of the pairing and shown on the main thread. */
    void requestState() { h.post(this::tellWindow); }

    private void tellWindow() {
        final RemoteState st = RemotePairing.state(app);
        Ui.main().post(() -> RemotePrompt.apply(st));
    }
}
