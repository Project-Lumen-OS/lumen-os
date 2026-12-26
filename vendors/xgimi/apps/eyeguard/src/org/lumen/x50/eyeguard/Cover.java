// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.app.DreamManager;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * The one owner of what this app holds over the picture: the blank ({@link CoverActivity}) or the window for somebody near
 * the lens ({@link PersonActivity}). What is wanted is said here, and the windows obey ({@link CoverWindow#settle}): one that
 * is not wanted closes itself, also when Android starts it long after it was asked for. The blank wins, and the person window
 * is there again when the blank goes and somebody still stands there.
 *
 * <p>No vendor call and no stored state: it lives in this process and is gone after a reboot (stock analysis: the vendor's
 * own eye-protection calls 61 / 126 are stored outside /data and 66 drives the vendor cover, so none is used). A persistent
 * system app may start an activity from the background (as NoticeActivity). {@link #blank} and {@link #unblank} wait for the
 * result and run on the HAL thread, never on the main thread; {@link #ensure} puts the window back within
 * {@link #RELAUNCH_MS} when another one (Home, an app) hid it.
 *
 * <p>Android keeps a screensaver over every other window. It ends for the blank, which protects somebody. The window for a person only
 * tells why the picture is gone, so it waits until the screensaver is over: somebody who walks past does not wake the projector.
 */
final class Cover {
    private static final String TAG = "LumenEye";
    static final long WAIT_MS = 3_000L, POLL_MS = 100L, RELAUNCH_MS = 2_000L;

    /** What was asked for, one picture for the whole process; the windows read it through {@link #wanted}. */
    private static volatile boolean sBlank, sPerson;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile long lastStart = -RELAUNCH_MS;

    Cover(Context app) {
        this.app = app;
    }

    /** The window that has to be on screen now. */
    static CoverState wanted() {
        return sBlank ? CoverState.BLANK : sPerson ? CoverState.PERSON : CoverState.NONE;
    }

    /** true while the blank is on screen: the window for a person does not count */
    boolean blankShown() {
        return CoverWindow.visible(CoverState.BLANK);
    }

    /** The picture must be covered from now on; {@link #ensure} brings the window. */
    void wantBlank() {
        sBlank = true;
    }

    /** Cover the picture and wait until the blank is on screen (at most {@link #WAIT_MS}). */
    boolean blank() {
        wantBlank();
        if (!blankShown()) start(CoverState.BLANK);
        return waitFor(true);
    }

    /** The picture may be seen again: wait until the blank is gone (at most {@link #WAIT_MS}). */
    boolean unblank() {
        sBlank = false;
        follow();
        return waitFor(false);
    }

    /** Somebody is near the lens and the vendor turned its light down, or gave it back. Does not wait. */
    void person(boolean near) {
        if (sPerson == near) return;
        sPerson = near;
        Log.i(TAG, near ? "the vendor turned the light down (someone close to the lens): the eye window"
                : "the vendor gave the light back: the eye window goes");
        follow();
    }

    /** Watch thread, every tick while a window has to be there: start it again when something hid it. */
    void ensure() {
        CoverState w = wanted();
        if (w == CoverState.NONE || CoverWindow.visible(w)) return;
        if (SystemClock.elapsedRealtime() - lastStart < RELAUNCH_MS) return;
        Log.w(TAG, w + " window not on screen: starting it again");
        start(w);
    }

    /** The windows after a change. The blank is started by {@link #blank} and {@link #ensure} alone, at the pace of Guard. */
    private void follow() {
        if (wanted() == CoverState.PERSON && !CoverWindow.visible(CoverState.PERSON)) start(CoverState.PERSON);
        main.post(CoverWindow::settle);
    }

    /** The window for a person waits for a picture that it could explain ({@link #ensure} asks again): switched off, or in a screensaver, there is none. */
    private void start(CoverState w) {
        lastStart = SystemClock.elapsedRealtime();
        boolean screensaver = screensaver();
        if (w == CoverState.PERSON && (screensaver || !screenOn())) return;
        if (screensaver) endScreensaver();
        app.startActivity(new Intent(app, w == CoverState.BLANK ? CoverActivity.class : PersonActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    private boolean screenOn() {
        PowerManager pm = app.getSystemService(PowerManager.class);
        return pm == null || pm.isInteractive();
    }

    private boolean screensaver() {
        DreamManager dm = app.getSystemService(DreamManager.class);
        try {
            return dm != null && dm.isDreaming();
        } catch (RuntimeException e) {
            Log.w(TAG, "screensaver: " + e);
            return false;
        }
    }

    private void endScreensaver() {
        try {
            app.getSystemService(DreamManager.class).stopDream();
            Log.i(TAG, "a screensaver ends: the picture must be covered");
        } catch (RuntimeException e) {
            Log.w(TAG, "the screensaver does not end: " + e);
        }
    }

    private boolean waitFor(boolean visible) {
        long t0 = SystemClock.elapsedRealtime();
        while (blankShown() != visible && SystemClock.elapsedRealtime() - t0 < WAIT_MS) {
            SystemClock.sleep(POLL_MS);
        }
        return blankShown() == visible;
    }
}
