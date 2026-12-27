// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.app.DreamManager;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import org.lumen.projector.Marks;
import org.lumen.projector.Ui;
import org.lumen.projector.power.PowerActions;

/**
 * The idle time of the projector is ours: it starts a screensaver and never a sleep of Android, and after a screensaver comes the
 * sleep of the family ({@link PowerActions#sleepNow}), with the steps that the vendor wants before it. Android's own sleep would leave
 * them out, and on the families whose standby switches off the light alone a display that goes off and on again leaves block noise.
 *
 * <p>The stock does the same once per projector (its services write screensaver_activate_on_sleep 1 and sleep_timeout -1, and
 * stay_on_while_plugged_in reads 0 there); this Android has the values of a tablet on its charger:
 * <ul>
 * <li>Global stay_on_while_plugged_in 1: with mains power the idle time never came. It is 0 here.
 * <li>Secure screensaver_activate_on_sleep 0: the idle time was Android's sleep. It is 1 here.
 * <li>Secure sleep_timeout 24 h and attentive_timeout: Android would end the screensaver with its own sleep, the second one even over
 *     the wake lock of a standby. Both are -1 here, and the time is counted here from the start of the screensaver, whichever it is:
 *     the row "Standby after". A value that the TV settings write there is taken over as its time. There is no "never": a
 *     screensaver keeps the light on, and that is more heat than any sleep; a stored one became the longest time.
 * <li>Secure screensaver_enabled stays 1 also while the user has the screensaver switched off, since only a screensaver keeps Android's
 *     sleep away: the active one is then the black {@link StandbyIdleDream}, and the chosen one is kept and comes back with the switch,
 *     or when the user picks one in the TV settings. A 0 that the TV settings write is that switch.
 * </ul>
 * The process may start while a screensaver runs already ({@link #checkAlreadyDreaming}): its time counts from then. If a screensaver
 * cannot start, Android's sleep follows, and the family hears of it with the display.
 *
 * <p>Every write runs on "lumen-lamp" and only when the value differs; an observer looks again when anybody else changes one.
 * Whatever keeps the display on, an HDMI picture, a film, keeps the idle time away: that is Android's.
 */
public final class IdleOwner {
    private static final String TAG = "LumenIdle";

    private static final String SCREENSAVER_ENABLED = "screensaver_enabled";
    static final String SCREENSAVER_COMPONENTS = "screensaver_components";
    private static final String ACTIVATE_ON_SLEEP = "screensaver_activate_on_sleep";
    private static final String SLEEP_TIMEOUT = "sleep_timeout";
    private static final String ATTENTIVE_TIMEOUT = "attentive_timeout";
    private static final String STAY_ON_WHILE_PLUGGED_IN = Settings.Global.STAY_ON_WHILE_PLUGGED_IN;

    static final String K_USER_OFF = "dream_user_off";
    private static final String K_SAVED = "dream_saved_components";
    static final String K_TURN_OFF_MS = "dream_turn_off_ms";
    private static final String K_ADOPTED = "dream_turn_off_adopted_v1";
    /** The first start was seen (the log says once what Android had). */
    private static final String K_MIGRATED = "idle_migrated_v65";

    /** Android TV's default sleep_timeout (24 h), and the 4 h that Lumen has in its place for a forgotten screensaver. */
    private static final long ATV_DEFAULT_SLEEP_MS = 86_400_000L;
    static final long DEFAULT_TURN_OFF_MS = 14_400_000L;
    /** The longest choice of the row "Standby after"; a stored "never" (-1) becomes it. */
    static final long LONGEST_TURN_OFF_MS = 86_400_000L;
    private static final long ENFORCE_DEBOUNCE_MS = 300;

    private static Context sApp;
    private static volatile boolean sUserOff;
    private static volatile long sTurnOffMs = DEFAULT_TURN_OFF_MS;
    private static long sDreamStartedAt = -1;
    private static final Runnable sEnforce = () -> enforce("settings change", false);
    private static final Runnable sTurnOff = IdleOwner::onTurnOffTime;

    private IdleOwner() {}

    /** {@link Screensaver#install}, main thread. */
    static void install(Context app) {
        sApp = app;
        Screensaver.worker().post(() -> {
            loadPrefs();
            enforce("install", false);
            Ui.main().post(IdleOwner::checkAlreadyDreaming);    // after the prefs (sTurnOffMs)
        });
        Screensaver.worker().post(() -> IdleTime.decide(sApp, prefs(), IdleTime::settings));
        try {
            ContentObserver obs = new ContentObserver(Screensaver.worker()) {
                @Override public void onChange(boolean selfChange) {
                    Screensaver.worker().removeCallbacks(sEnforce);
                    Screensaver.worker().postDelayed(sEnforce, ENFORCE_DEBOUNCE_MS);
                }
            };
            ContentResolver cr = sApp.getContentResolver();
            for (String k : new String[]{SCREENSAVER_ENABLED, SCREENSAVER_COMPONENTS, ACTIVATE_ON_SLEEP, SLEEP_TIMEOUT,
                    ATTENTIVE_TIMEOUT}) {
                cr.registerContentObserver(Settings.Secure.getUriFor(k), false, obs);
            }
            cr.registerContentObserver(Settings.Global.getUriFor(STAY_ON_WHILE_PLUGGED_IN), false, obs);
        } catch (Throwable t) {
            Log.w(TAG, "observer: " + t);
        }
        try {
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    try {
                        if (Intent.ACTION_DREAMING_STARTED.equals(i.getAction())) onDreamingStarted();
                        else if (Intent.ACTION_DREAMING_STOPPED.equals(i.getAction())) onDreamingStopped();
                    } catch (Throwable t) {
                        Log.w(TAG, "dreaming: " + t);
                    }
                }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_DREAMING_STARTED);
            f.addAction(Intent.ACTION_DREAMING_STOPPED);
            sApp.registerReceiver(r, f, Context.RECEIVER_EXPORTED);       // main-thread delivery
        } catch (Throwable t) {
            Log.w(TAG, "dreaming receiver: " + t);
        }
    }

    // =================================================================== user-facing values

    /** The user wants no screensaver (the idle time goes straight to standby). Any thread. */
    static boolean isUserOff() {
        return sUserOff;
    }

    /** "Standby after" of a running screensaver, ms, always above 0. Any thread. */
    static long turnOffMs() {
        return sTurnOffMs;
    }

    /** The row Screensaver, on or off. "lumen-lamp" (DreamSettings). */
    static void setUserOff(boolean off) {
        sUserOff = off;
        try { prefs().edit().putBoolean(K_USER_OFF, off).commit(); } catch (Throwable t) { Log.w(TAG, "save: " + t); }
        enforce(off ? "screensaver turned off" : "screensaver turned on", true);
    }

    /** The row "Standby after". "lumen-lamp" (DreamSettings). */
    static void setTurnOffMs(long ms) {
        if (ms <= 0) ms = LONGEST_TURN_OFF_MS;                  // no "never" (class comment)
        sTurnOffMs = ms;
        try { prefs().edit().putLong(K_TURN_OFF_MS, ms).commit(); } catch (Throwable t) { Log.w(TAG, "save: " + t); }
        Log.i(TAG, "turn off after -> " + ms);
        Ui.main().post(IdleOwner::rearmIfDreaming);
    }

    // =================================================================== Secure settings (lumen-lamp)

    private static SharedPreferences prefs() {
        return Screensaver.prefs(sApp);
    }

    private static void loadPrefs() {
        try {
            SharedPreferences p = prefs();
            sUserOff = p.getBoolean(K_USER_OFF, false);
            long v = p.getLong(K_TURN_OFF_MS, DEFAULT_TURN_OFF_MS);
            if (v == -1) {
                v = LONGEST_TURN_OFF_MS;
                p.edit().putLong(K_TURN_OFF_MS, v).commit();
                Log.w(TAG, "turn off after 'never' is not offered any more: " + v / 3_600_000L + " h");
            }
            sTurnOffMs = v >= 60_000L ? v : DEFAULT_TURN_OFF_MS;
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
        }
    }

    /** The first of {@code comps}, the one that Android starts, is the black stand-in: the user has the screensaver switched off. */
    static boolean isIdle(String comps) {
        if (TextUtils.isEmpty(comps)) return false;
        ComponentName cn = ComponentName.unflattenFromString(comps.split(",")[0].trim());
        return cn != null && StandbyIdleDream.class.getName().equals(cn.getClassName());
    }

    /** A sound is on the way to the loudspeaker: music goes on without a picture. */
    static boolean soundPlays(Context c) {
        AudioManager am = c.getSystemService(AudioManager.class);
        return am != null && am.isMusicActive();
    }

    private static int enabledDefault() {
        return boolDefault("config_dreamsEnabledByDefault", 1);
    }

    /** PowerManagerService's default for an unset screensaver_activate_on_sleep. */
    private static int activateOnSleepDefault() {
        return boolDefault("config_dreamsActivatedOnSleepByDefault", 0);
    }

    /** What the framework has under {@code name}, {@code fallback} when it knows none. */
    static int boolDefault(String name, int fallback) {
        int id = Resources.getSystem().getIdentifier(name, "bool", "android");
        return id == 0 ? fallback : Resources.getSystem().getBoolean(id) ? 1 : 0;
    }

    /** PowerManagerService's default for an unset attentive_timeout (config_attentiveTimeout), else -1. */
    private static long attentiveDefault() {
        int id = Resources.getSystem().getIdentifier("config_attentiveTimeout", "integer", "android");
        return id == 0 ? -1 : Resources.getSystem().getInteger(id);
    }

    /**
     * lumen-lamp. Idempotent: writes only what differs. userAction: our own panel just changed
     * dream_user_off, so the components are not read as a choice made in TvSettings.
     */
    static synchronized void enforce(String why, boolean userAction) {
        if (sApp == null) return;
        try {
            ContentResolver cr = sApp.getContentResolver();
            SharedPreferences p = prefs();
            // 0. first start: the screensaver is on; Android's activate_on_sleep 0 is its default, no choice of the user
            if (!p.getBoolean(K_MIGRATED, false)) {
                int aos = Settings.Secure.getInt(cr, ACTIVATE_ON_SLEEP, activateOnSleepDefault());
                Log.i(TAG, "first start: " + ACTIVATE_ON_SLEEP + "=" + aos + ": screensaver on (default dream)");
                p.edit().putBoolean(K_MIGRATED, true).commit();
            }
            // 1. sleep_timeout: take a positive value over as our "turn off after", then never again
            long st = Settings.Secure.getLong(cr, SLEEP_TIMEOUT, Long.MIN_VALUE);
            if (st != -1) {
                if (st > 0) {
                    long adopt = st;
                    if (!p.getBoolean(K_ADOPTED, false) && st == ATV_DEFAULT_SLEEP_MS) adopt = DEFAULT_TURN_OFF_MS;
                    sTurnOffMs = adopt;
                    p.edit().putLong(K_TURN_OFF_MS, adopt).commit();
                    Log.i(TAG, "sleep_timeout " + st + " taken over as turn off after " + adopt + " (" + why + ")");
                }
                boolean ok = Settings.Secure.putLong(cr, SLEEP_TIMEOUT, -1);
                Log.i(TAG, "sleep_timeout " + st + " -> -1: " + ok);
            }
            if (!p.getBoolean(K_ADOPTED, false)) p.edit().putBoolean(K_ADOPTED, true).commit();
            // 1b. attentive_timeout: enforced by PowerManagerService even over wakelocks -> ours
            long at = Settings.Secure.getLong(cr, ATTENTIVE_TIMEOUT, attentiveDefault());
            if (at > 0) {
                long adopt = Math.max(60_000L, at);
                sTurnOffMs = adopt;
                p.edit().putLong(K_TURN_OFF_MS, adopt).commit();
                boolean ok = Settings.Secure.putLong(cr, ATTENTIVE_TIMEOUT, -1);
                Log.i(TAG, "attentive_timeout " + at + " taken over as turn off after " + adopt + ", setting -> -1: "
                        + ok + " (" + why + ")");
                Ui.main().post(IdleOwner::rearmIfDreaming);
            }
            // 2. the idle time starts a dream, never an Android sleep
            if (Settings.Secure.getInt(cr, ACTIVATE_ON_SLEEP, 0) != 1) {
                boolean ok = Settings.Secure.putInt(cr, ACTIVATE_ON_SLEEP, 1);
                Log.i(TAG, ACTIVATE_ON_SLEEP + " -> 1: " + ok);
            }
            // 3. screensaver on / off is ours; Android's switch stays on
            int en = Settings.Secure.getInt(cr, SCREENSAVER_ENABLED, enabledDefault());
            String comps = Settings.Secure.getString(cr, SCREENSAVER_COMPONENTS);
            boolean off = sUserOff;
            if (userAction) {
                // as the row set it
            } else if (en == 0 && !off) {
                off = true;
                Log.i(TAG, "screensaver_enabled=0 written elsewhere (TvSettings): screensaver off");
            } else if (off && !TextUtils.isEmpty(comps) && !isIdle(comps)) {
                off = false;
                Log.i(TAG, "a screensaver was chosen elsewhere (" + comps + "): screensaver on");
            }
            if (off != sUserOff) {
                sUserOff = off;
                p.edit().putBoolean(K_USER_OFF, off).commit();
            }
            if (off) {
                if (!isIdle(comps)) {
                    if (TextUtils.isEmpty(comps) || Marks.keep(p, e -> e.putString(K_SAVED, comps), K_SAVED)) {
                        boolean ok = Settings.Secure.putString(cr, SCREENSAVER_COMPONENTS, new ComponentName(sApp, StandbyIdleDream.class).flattenToString());
                        Log.i(TAG, "screensaver off: blank standby dream active (saved " + comps + "): " + ok);
                    } else {
                        Log.w(TAG, "the user's screensaver " + comps + " is not on the disk: it stays, and is not switched off");
                    }
                }
            } else if (isIdle(comps)) {
                String back = p.getString(K_SAVED, "");
                if (TextUtils.isEmpty(back) || isIdle(back)) back = DreamSettings.unchosen(sApp);
                boolean ok = Settings.Secure.putString(cr, SCREENSAVER_COMPONENTS, back);
                Log.i(TAG, "screensaver on: " + back + " active again: " + ok);
            }
            if (en != 1) {
                boolean ok = Settings.Secure.putInt(cr, SCREENSAVER_ENABLED, 1);
                Log.i(TAG, "screensaver_enabled -> 1 (idle time = dream, never Android sleep): " + ok);
            }
        } catch (Throwable t) {
            Log.w(TAG, "enforce (" + why + "): " + t);
        }
        // 4. PowerManagerService's idle time must run on mains power too (class comment);
        //    its own try, so a failure above never keeps the screensaver from starting
        try {
            ContentResolver cr = sApp.getContentResolver();
            int so = Settings.Global.getInt(cr, STAY_ON_WHILE_PLUGGED_IN, 0);
            if (so != 0) {
                boolean ok = Settings.Global.putInt(cr, STAY_ON_WHILE_PLUGGED_IN, 0);
                Log.i(TAG, STAY_ON_WHILE_PLUGGED_IN + " " + so + " -> 0 (" + why + "; the idle time starts the screensaver): "
                        + ok);
            }
        } catch (Throwable t) {
            Log.w(TAG, STAY_ON_WHILE_PLUGGED_IN + " (" + why + "): " + t);
        }
    }

    // =================================================================== dreaming (main thread)

    private static void onDreamingStarted() {
        sDreamStartedAt = SystemClock.uptimeMillis();
        Ui.main().removeCallbacks(sTurnOff);
        long ms = sTurnOffMs;
        String comps = Settings.Secure.getString(sApp.getContentResolver(), SCREENSAVER_COMPONENTS);
        if (isIdle(comps)) {
            Log.i(TAG, "dreaming: blank standby dream (it enters standby itself)");
            return;
        }
        if (ms <= 0) {
            Log.i(TAG, "dreaming: turn off after = never");
            return;
        }
        Log.i(TAG, "dreaming: standby in " + ms / 60_000L + " min");
        Ui.main().postDelayed(sTurnOff, ms);
    }

    /**
     * Main thread, once per process after the prefs are loaded: a screensaver that was already running
     * when this process (re)started never sends ACTION_DREAMING_STARTED to it, so its "Standby after"
     * timer would never run: treat it as started now.
     */
    private static void checkAlreadyDreaming() {
        if (sDreamStartedAt >= 0) return;                       // the broadcast came first
        try {
            DreamManager dm = sApp.getSystemService(DreamManager.class);
            if (dm != null && dm.isDreaming()) {
                Log.i(TAG, "process start while a screensaver runs: turn-off timer armed from now");
                onDreamingStarted();
            }
        } catch (Throwable t) {
            Log.w(TAG, "isDreaming: " + t);
        }
    }

    private static void onDreamingStopped() {
        sDreamStartedAt = -1;
        Ui.main().removeCallbacks(sTurnOff);
    }

    private static void rearmIfDreaming() {
        if (sDreamStartedAt < 0) return;
        Ui.main().removeCallbacks(sTurnOff);
        long ms = sTurnOffMs;
        if (ms <= 0) return;
        long left = sDreamStartedAt + ms - SystemClock.uptimeMillis();
        Ui.main().postDelayed(sTurnOff, Math.max(0, left));
    }

    private static void onTurnOffTime() {
        sDreamStartedAt = -1;
        Log.i(TAG, "screensaver ran for " + sTurnOffMs / 60_000L + " min: standby");
        PowerActions.sleepNow("screensaver, standby after");
    }
}
