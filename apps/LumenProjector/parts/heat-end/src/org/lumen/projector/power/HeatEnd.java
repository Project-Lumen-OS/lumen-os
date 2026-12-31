// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Family;
import org.lumen.projector.Marks;
import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.BootMark;
import org.lumen.projector.panel.Halt;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.PanelHost;

/**
 * The one end of a projector that is too hot, whose fan has stopped or whose temperature nobody knows, on every projector: the warning with its seconds, the power off, and
 * the word at the next start why it was off. It guards nothing and knows no temperature. Whether the end is due says the guard of the family: the service of the vendor,
 * which tells it by an event ({@link #in}: the seconds run here), or one of Lumen where the guard of the stock was an app, which counts by itself ({@link #warn},
 * {@link #calm}, {@link #now}).
 *
 * <p>The end depends on nothing that the user sees. Its clock is a thread of its own, so it comes over a film, an input, 3D, a screensaver and the first setup, also when no window can
 * be shown or the main thread hangs. An app that starts again meanwhile goes on with the time of before. The projector does not sleep any more once the seconds run: a sleep is
 * the power off ({@link SleepRule}), as in the stock of XGIMI. Android is asked again until it is off.
 *
 * <p>There is no window where it would light the lamp (in a standby and with the light off) or lie on the cover for somebody's eyes. The projector turns off at the same second, and a
 * picture that comes back before it has the warning.
 *
 * <p>Where the stocks say nothing, Lumen takes the safe side:
 * <ul>
 * <li>Nothing calls off the end that the vendor asked for, neither a key nor a projector that has cooled down. In the stock of XGIMI nothing does either.
 * <li>A second fault only brings the end nearer. That stock has a window and a countdown for each, and the shortest one ends it.
 * <li>It is Android's real power off, and this class sends the vendor nothing. The stock of XGIMI switches the light off right before it. Here the light goes with the vendor's stop in
 *     the power off ({@link VendorHalt}), or with the power where nobody has read that stop. A guard of Lumen has the light off before it asks for the end.
 * <li>The next start names the reason for all three faults. The stock of JMGO is silent about a fan, the one of XGIMI about all of them, and whoever was not there for the warning has to learn of it.
 * </ul>
 */
public final class HeatEnd {
    /** The stock asks Android again after this, five times. Here it goes on until the projector is off. */
    static final long AGAIN_MS = 10_000;
    private static final int LOGGED_TRIES = 6;
    private static final long TICK_MS = 1_000;
    /** The word of the next start comes again after this until the user has read it, so often. */
    private static final long CARD_AGAIN_MS = 5_000;
    private static final int CARD_TRIES = 24;

    private static final String PREFS = "heat_end", BOOT = "boot", WHY = "why", AT = "at", ASKED = "asked";

    private static HeatEnd sEnd;

    private final Context app;
    private final String boot;
    private final SharedPreferences prefs;
    private final HeatLog log;
    private final SafeHandler clock = SafeHandler.newThread("lumen-heat");
    private final Runnable over = this::over;
    private final Runnable keep = this::keepShown;
    private final PowerManager.WakeLock awake;

    /** On the clock: the fault whose seconds run, and when they are over, in the time since the start of the projector. */
    private HeatFault due;
    private long at;
    /** On the clock: Android has been asked for the power off. */
    private boolean asked;
    /** Main thread: what the window says, null for no window. */
    private HeatFault shown;
    private long shownAt;
    private Runnable button;
    private HeatNotice notice;
    /** Main thread: why the projector was off before this start, null once the user has read it, and how often he is still told. */
    private HeatFault before;
    private int tries;
    private final Runnable card = this::card;

    /** The start of the process, before the guard: an end that was on its way when the last one died goes on. */
    public static synchronized HeatEnd get(Context c) {
        if (sEnd == null) {
            sEnd = new HeatEnd(c.getApplicationContext(), BootMark.bootId());
            sEnd.goOn();
        }
        return sEnd;
    }

    HeatEnd(Context app, String boot) {
        this.app = app;
        this.boot = boot;
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        log = new HeatLog(prefs);
        awake = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:heat");
        awake.setReferenceCounted(false);
    }

    HeatLog log() { return log; }

    // ================================================================== what a guard says, on any thread

    /** The vendor has said it: the projector turns off in {@code seconds}, whatever comes. It may say it again and again. */
    public void in(HeatFault why, int seconds) {
        long end = SystemClock.elapsedRealtime() + seconds * 1000L;
        clock.post(() -> begin(why, end));
    }

    /** A guard of Lumen counts down by itself: only the window. {@code button}: its own way to the end, which may have something to do before {@link #now}. */
    public void warn(HeatFault why, int seconds, Runnable button) {
        long end = SystemClock.elapsedRealtime() + seconds * 1000L;
        Ui.main().post(() -> show(why, end, button));
    }

    /** That guard has nothing to warn of any more. */
    public void calm() { Ui.main().post(this::hide); }

    /** The power off now, however often it is said. */
    public void now(HeatFault why) { clock.post(() -> end(why)); }

    // ================================================================== the end, on the clock

    void goOn() {
        HeatFault why = fault();
        if (boot.isEmpty() || why == null || !boot.equals(prefs.getString(BOOT, null))) return;
        long end = prefs.getLong(AT, 0);
        log.add("the app has started again in the middle of the end: " + why);
        if (prefs.getBoolean(ASKED, false)) now(why);
        else clock.post(() -> begin(why, end));
    }

    private void begin(HeatFault why, long end) {
        if (asked || due != null && end >= at) return;
        due = why;
        at = end;
        long left = Math.max(0, end - SystemClock.elapsedRealtime());
        clock.removeCallbacks(over);
        clock.postDelayed(over, left);
        awake.acquire(left + AGAIN_MS);
        SleepRule.noMoreSleep("the end for the heat: " + why);
        mark(why, false);
        log.add(why + ": the projector turns off in " + (left + 999) / 1000 + " s");
        Ui.main().post(() -> show(why, end, () -> now(why)));
    }

    private void over() {
        if (due != null) end(due);
    }

    private void end(HeatFault why) {
        if (asked) return;
        asked = true;
        clock.removeCallbacks(over);
        SleepRule.noMoreSleep("the end for the heat: " + why);
        mark(why, true);
        ask(why, 1);
        log.add(why + ": the projector turns off now");
        Ui.main().post(() -> shown = null);                          // the window stays until the picture goes, and does not come back over the curtain
    }

    /** First as every power off, with the curtain and the marks of the family. That way needs the main thread and waits for an action that is under way, so the next times go to Android alone. */
    private void ask(HeatFault why, int time) {
        clock.postDelayed(() -> ask(why, time + 1), AGAIN_MS);
        awake.acquire(2 * AGAIN_MS);
        String reason = "heat: " + why + ", try " + time;
        if (time > 1 && time <= LOGGED_TRIES) log.add("still on, Android is asked again");
        if (time == 1 && PowerActions.path() != null) {
            Ui.main().post(() -> PowerActions.powerOff(reason));
            return;
        }
        try {
            Halt.powerOff(app, reason);
        } catch (RuntimeException e) {
            Log.e(HeatLog.TAG, "Android does not turn the projector off", e);
        }
    }

    // ================================================================== what outlives the process

    /** Nobody waits for the disk: without the mark a process that starts again hears the vendor again, and the next start only says nothing. */
    private void mark(HeatFault why, boolean askedNow) {
        long end = at;
        Marks.keepThen(prefs, e -> e.putString(BOOT, boot).putString(WHY, why.name()).putLong(AT, end).putBoolean(ASKED, askedNow), kept -> { }, BOOT, WHY, AT, ASKED);
    }

    private HeatFault fault() {
        String why = prefs.getString(WHY, null);
        for (HeatFault f : HeatFault.values()) if (f.name().equals(why)) return f;
        return null;
    }

    private boolean ofThisBoot() { return boot.equals(prefs.getString(BOOT, null)); }

    /** The start is complete: the user reads why the projector turned itself off before it. An end that he was quicker than, by the key or the plug, is no news. */
    public void bootCompleted() {
        Ui.main().post(() -> {
            HeatFault why = fault();
            if (boot.isEmpty() || why == null || ofThisBoot()) return;
            if (!prefs.getBoolean(ASKED, false)) {
                told();
                return;
            }
            before = why;
            tries = CARD_TRIES;
            card();
        });
    }

    /** It waits for a picture, and for whatever the user has open. What he has not read in this start is told in the next one. */
    private void card() {
        if (before == null || ofThisBoot()) return;
        int text = before == HeatFault.HOT ? R.string.heat_was_off_text : before == HeatFault.FAN ? R.string.heat_was_off_fan : R.string.heat_was_off_unread;
        PanelHost windows = windows();
        if (windows == null || windows.current() != null || !lit() || PowerActions.covered() || Family.eyeCovered(app)
                || !windows.show(new HeatWord(app, app.getString(text), this::told, this::again))) again();
    }

    private void again() {
        if (before == null || tries-- <= 0) return;
        Ui.main().removeCallbacks(card);
        Ui.main().postDelayed(card, CARD_AGAIN_MS);
    }

    private void told() {
        before = null;
        if (!ofThisBoot()) Marks.paid(prefs, e -> e.remove(BOOT).remove(WHY).remove(AT).remove(ASKED));
    }

    // ================================================================== the window, on the main thread

    /** The windows of the family, null while its power module has not started. */
    private PanelHost windows() {
        SleepPath path = PowerActions.path();
        return path == null ? null : path.host(app);
    }

    /** There is a picture. Without one nobody reads a window, and it may light the lamp: a standby takes another window for the user who is back. Not without a path. */
    private boolean lit() { return !PowerActions.path().dark(app) && !ScreenState.now(app).isOff(); }

    private void show(HeatFault why, long end, Runnable now) {
        hide();
        shown = why;
        shownAt = end;
        button = now;
        keepShown();
    }

    private void hide() {
        shown = null;
        Ui.main().removeCallbacks(keep);
        PanelHost windows = windows();
        if (notice != null && windows != null) windows.dismiss(notice);
        notice = null;
    }

    /** HOME, another panel or a new screen closes it, and it is back within a second, as the one of the stock stays above all of them. Only the power menu stays: there he turns it off himself. */
    private void keepShown() {
        if (shown == null) return;
        Ui.main().postDelayed(keep, TICK_MS);
        PanelHost windows = windows();
        if (windows == null || notice != null && (notice.isShowing() || PowerKey.menuOpen()) || !lit()) return;
        if (!(windows instanceof OverlayPanelHost)) Ui.wakeFromDream(app);      // a screensaver lies over an activity, and under an overlay
        if (Family.eyeCovered(app)) return;                                     // it would lie on the cover for somebody's eyes, and take the keys that give the picture back
        HeatFault why = shown;
        int title = why == HeatFault.HOT ? R.string.heat_off : why == HeatFault.FAN ? R.string.heat_fan : R.string.heat_unread;
        int text = why == HeatFault.HOT ? R.string.heat_off_text : R.string.heat_fan_text;
        notice = new HeatNotice(app, app.getString(title), left -> app.getString(text, left), shownAt, button);
        if (!windows.show(notice)) Log.i(HeatLog.TAG, "the warning cannot be shown now, the end comes without it");
    }
}
