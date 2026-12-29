// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.text.format.DateFormat;

import java.util.Date;

import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;

/**
 * The sleep timer of every projector, one page for the menu's Sleep timer row and the power menu's timer: when the
 * projector turns off, Off, the presets (the running one marked) and a time of one's own (LEFT and RIGHT change it in
 * steps of 5 minutes, of 15 when held, OK starts it; in a menu whose arrows wait for OK the first OK takes the row and
 * the next one starts it). The timer itself is the app's ({@link Timer}). Main thread.
 */
public final class SleepTimerPage extends Page {
    /** The app's sleep timer (core power/SleepTimer). Main thread. */
    public interface Timer {
        /** The time left in ms, 0 when no timer runs. */
        long leftMs();

        /** The minutes the running timer was set to, 0 when none runs. */
        int chosen();

        /** A new timer; one that runs is gone. */
        void start(int minutes);

        void stop();

        /** The time of one's own that was started last, in minutes. */
        int custom();

        void saveCustom(int minutes);

        /** What the projector does when the time is up (string resource), 0 where the page says nothing about it. */
        int hint();

        /** The timer alone over the picture, without the menu. */
        void show();
    }

    static final int[] PRESETS = {15, 30, 60, 90, 120};
    public static final int CUSTOM_MIN = 5, CUSTOM_MAX = 240;
    private static final int STEP = 5, STEPS_HELD = 3;
    /** Repeats of a held arrow before it takes the long steps. */
    private static final int HELD_AFTER = 6;

    private static Timer sTimer;

    /** App start: the timer behind every page. */
    public static void install(Timer t) { sTimer = t; }

    /** The app's timer, null in an app without one. */
    public static Timer timer() { return sTimer; }

    private final Context app;
    private final Timer timer;
    private final Runnable picked;
    private final TextRow when;
    private final CheckRow off;
    private final CheckRow[] presets = new CheckRow[PRESETS.length];

    /** {@code picked} runs after a choice (the power menu closes then), null: the page stays and marks it. */
    SleepTimerPage(Context app, Timer timer, Runnable picked) {
        super(app.getString(FeatureId.SETTINGS_SLEEP_TIMER.title));
        this.app = app;
        this.timer = timer;
        this.picked = picked;
        when = add(new TextRow(app, ""));
        off = add(new CheckRow(app, app.getString(R.string.lumen_m_panel_off), false, () -> pick(0)));
        for (int i = 0; i < PRESETS.length; i++) {
            final int minutes = PRESETS[i];
            presets[i] = add(new CheckRow(app, duration(app, minutes), false, () -> pick(minutes)));
        }
        add(new CustomRow());
        setOnShown(this::show);
        show();
    }

    /** "15 min", "1 h", "1 h 30 min". */
    public static String duration(Context c, int minutes) {
        int h = minutes / 60, m = minutes % 60;
        if (h == 0) return c.getString(R.string.lumen_1_d_min, m);
        return m == 0 ? c.getString(R.string.lumen_1_d_h, h) : c.getString(R.string.lumen_m_timer_hours_min, h, m);
    }

    /** The time left in whole minutes, rounded up. */
    static int minutesLeft(Timer t) { return (int) ((t.leftMs() + 59_999) / 60_000); }

    /** "Turns off at 23:15", in the clock the user has set. */
    public static String endsAt(Context c, Timer t) {
        return c.getString(R.string.lumen_m_timer_ends,
                DateFormat.getTimeFormat(c).format(new Date(System.currentTimeMillis() + t.leftMs())));
    }

    private void pick(int minutes) {
        if (minutes == 0) timer.stop();
        else timer.start(minutes);
        show();
        if (picked != null) picked.run();
    }

    private void show() {
        int chosen = timer.chosen(), hint = timer.hint();
        when.setText(chosen > 0 ? endsAt(app, timer) : hint == 0 ? "" : app.getString(hint));
        off.setChecked(chosen == 0);
        for (int i = 0; i < PRESETS.length; i++) presets[i].setChecked(PRESETS[i] == chosen);
    }

    /** "Custom    ‹ 45 min ›". The shared choice row: the menu keeps LEFT and RIGHT for a choice and leads them past every other row. */
    private final class CustomRow extends ChoiceRow {
        CustomRow() {
            super(app, app.getString(R.string.lumen_m_timer_custom), times(app), null);
            setSelected((Math.max(CUSTOM_MIN, Math.min(CUSTOM_MAX, timer.custom())) - CUSTOM_MIN) / STEP);
        }

        @Override protected boolean onStep(int dir, int repeatCount) {
            int steps = repeatCount > HELD_AFTER ? STEPS_HELD : 1;
            setSelected(Math.max(0, Math.min(getOptionCount() - 1, getSelected() + dir * steps)));
            return true;                                                     // the arrows never leave the row sideways
        }

        @Override protected boolean onActivate() {
            int minutes = CUSTOM_MIN + getSelected() * STEP;
            timer.saveCustom(minutes);
            pick(minutes);
            return true;
        }
    }

    /** Every time of one's own, from the shortest to the longest. */
    private static CharSequence[] times(Context c) {
        CharSequence[] out = new CharSequence[(CUSTOM_MAX - CUSTOM_MIN) / STEP + 1];
        for (int i = 0; i < out.length; i++) out[i] = duration(c, CUSTOM_MIN + i * STEP);
        return out;
    }
}
