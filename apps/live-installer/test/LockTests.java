// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Host tests of InstallLock (the lock of the final install, 2026-11-11): the writing rule other apps share, the
 * key rule of the locked screens, the heartbeat watch that gives the keys back when the root side is gone, and the
 * heartbeat itself. android.view.KeyEvent is only read for its constants (inlined by javac, so the run needs no
 * Android class): InstallLock's own key codes must equal the framework's. Run by test/lock_tests.sh.
 */
public final class LockTests {
    static int fail, pass;

    static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] args) throws Exception {
        writingRule();
        keyCodes();
        keyRule();
        watch();
        beat();
        System.out.println("lock: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    static void writingRule() {
        check(InstallLock.writing("1", "installing"), "a trial in the writing state is writing");
        for (String st : new String[] {"", "checking", "ready", "blocked", "done", "dry_done", "failed", "failed_stock_safe",
                "Installing", "installing ", null})
            check(!InstallLock.writing("1", st), "state '" + st + "' is not writing (the keys are back)");
        for (String run : new String[] {"", "0", "true", "11", null})
            check(!InstallLock.writing(run, "installing"), "ro.gsid.image_running '" + run + "' is not writing");
        check("sys.lumen.dsu.state".equals(InstallLock.STATE_PROP), "state property name");
        check("installing".equals(InstallLock.WRITING) && "done".equals(InstallLock.DONE), "state values of RootMain");
        check("sys.lumen.dsu.beat".equals(InstallLock.BEAT_PROP), "heartbeat property name");
        check(InstallLock.STALE_MS >= 10 * InstallLock.BEAT_MS, "a few slow beats never look like a dead root side");
        check(InstallLock.STALE_MS <= 60_000, "a dead root side gives the keys back within a minute");
        check(InstallLock.STALE_MSG.length() <= 91, "the stale message fits a property value");
    }

    static void keyCodes() {
        check(InstallLock.KEYCODE_DPAD_UP == KeyEvent.KEYCODE_DPAD_UP, "DPAD_UP");
        check(InstallLock.KEYCODE_DPAD_DOWN == KeyEvent.KEYCODE_DPAD_DOWN, "DPAD_DOWN");
        check(InstallLock.KEYCODE_DPAD_LEFT == KeyEvent.KEYCODE_DPAD_LEFT, "DPAD_LEFT");
        check(InstallLock.KEYCODE_DPAD_RIGHT == KeyEvent.KEYCODE_DPAD_RIGHT, "DPAD_RIGHT");
        check(InstallLock.KEYCODE_DPAD_CENTER == KeyEvent.KEYCODE_DPAD_CENTER, "DPAD_CENTER");
        check(InstallLock.KEYCODE_ENTER == KeyEvent.KEYCODE_ENTER, "ENTER");
        check(InstallLock.KEYCODE_NUMPAD_ENTER == KeyEvent.KEYCODE_NUMPAD_ENTER, "NUMPAD_ENTER");
        check(InstallLock.KEYCODE_VOLUME_UP == KeyEvent.KEYCODE_VOLUME_UP, "VOLUME_UP");
        check(InstallLock.KEYCODE_VOLUME_DOWN == KeyEvent.KEYCODE_VOLUME_DOWN, "VOLUME_DOWN");
        check(InstallLock.KEYCODE_VOLUME_MUTE == KeyEvent.KEYCODE_VOLUME_MUTE, "VOLUME_MUTE");
    }

    /** Every key that could close or cover the screen; none of them may pass on a locked screen. */
    static final int[] LEAVE = {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_ASSIST,
            KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_TV_CONTENTS_MENU, KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_STB_POWER, KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_ALL_APPS, KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_TV_SATELLITE_SERVICE,
    };
    static final int[] NAV_OK = {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
    };
    static final int[] VOLUME = {KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE};

    static void keyRule() {
        check(InstallLock.lockedScreen("progress") && InstallLock.lockedScreen("done"), "progress and success screens are locked");
        check("progress".equals(InstallLock.SCREEN_PROGRESS) && "done".equals(InstallLock.SCREEN_DONE), "screen ids");
        for (String s : new String[] {"intro", "notdsu", "download", "dlfailed", "checking", "checked", "failed", "", null})
            check(!InstallLock.lockedScreen(s), "screen '" + s + "' is not locked");
        for (int k : LEAVE) {
            check(InstallLock.eats("progress", k), "progress eats key " + k);
            check(InstallLock.eats("done", k), "success screen eats key " + k);
        }
        for (int k : NAV_OK) {
            check(InstallLock.eats("progress", k), "progress eats D-pad / OK " + k + " (nothing to press there)");
            check(!InstallLock.eats("done", k), "success screen lets D-pad / OK " + k + " reach Restart");
        }
        for (int k : VOLUME) {
            check(!InstallLock.eats("progress", k), "volume " + k + " passes on the progress screen");
            check(!InstallLock.eats("done", k), "volume " + k + " passes on the success screen");
        }
        // the error screen and every screen before the install keep all keys (Back closes, Home leaves)
        for (String s : new String[] {"failed", "intro", "checked", "download", "notdsu"})
            for (int k : LEAVE) check(!InstallLock.eats(s, k), "screen " + s + " keeps key " + k);
        // every key code there is: on the progress screen only the volume passes
        for (int k = 0; k <= 400; k++) {
            boolean vol = k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE;
            if (InstallLock.eats("progress", k) == vol) check(false, "progress screen: key " + k + (vol ? " eaten" : " passes"));
        }
    }

    static void watch() {
        long s = InstallLock.STALE_MS;
        InstallLock.Watch w = new InstallLock.Watch();
        check(!w.stale("100", 0), "first poll is never stale");
        check(!w.stale("100", s - 1), "same beat just under the limit");
        check(w.stale("100", s), "same beat for the whole limit = stale");
        w = new InstallLock.Watch();
        long t = 1_000_000;
        for (int i = 0; i < 200; i++) {     // a beat every 2 s for 400 s, polled every 500 ms
            for (int j = 0; j < 4; j++) {
                check(!w.stale(Long.toString(t / 2000), t), "a living root side never looks stale (t=" + t + ")");
                t += 500;
            }
        }
        w = new InstallLock.Watch();
        check(!w.stale("", 5) && !w.stale("", 5 + s - 1), "no beat yet: not stale before the limit");
        check(w.stale("", 5 + s), "the root side never started: stale after the limit");
        w = new InstallLock.Watch();
        check(!w.stale(null, 0) && w.stale(null, s) && w.stale("", s + 1), "an unreadable beat counts as no beat");
        w = new InstallLock.Watch();
        check(!w.stale("old", 0), "beat of an earlier run");
        check(!w.stale("new", s - 10), "a new beat restarts the clock");
        check(!w.stale("new", 2 * s - 11) && w.stale("new", 2 * s - 10), "stale counts from the last change");
    }

    static void beat() throws Exception {
        List<String> got = Collections.synchronizedList(new ArrayList<>());
        Thread t = InstallLock.beat(got::add, 20);
        check(t.isDaemon(), "the heartbeat never keeps RootMain alive");
        Thread.sleep(250);
        t.interrupt();
        t.join(1000);
        check(!t.isAlive(), "the heartbeat stops when interrupted");
        int n = got.size();
        check(n >= 4, "a beat every 20 ms gives at least 4 values in 250 ms (" + n + ")");
        check(new HashSet<>(got).size() == n, "every beat value is new (" + got + ")");
        AtomicInteger calls = new AtomicInteger();
        Thread t2 = InstallLock.beat(v -> { calls.incrementAndGet(); throw new IllegalStateException("setprop failed"); }, 10);
        Thread.sleep(120);
        check(t2.isAlive() && calls.get() >= 3, "a failing sink does not stop the heartbeat (" + calls.get() + " calls)");
        t2.interrupt();
        t2.join(1000);
    }
}
