// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.lumen.menu.MenuProfile;
import org.lumen.menu.PowerItem;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.PagedPanel;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.RoundTile;
import org.lumen.projector.ui.RoundTilePanel;
import org.lumen.projector.ui.PanelTheme;

/**
 * The power menu of every projector (as the one of the stock), opened by the remote's power key
 * ({@link org.lumen.menu.PowerPress}): the {@link PowerItem}s this model has, in the stock order, as round tiles over the
 * dimmed picture ({@link RoundTilePanel}), in the window host of this projector (so a device's gate, e.g. the
 * eye protection cover of an activity host, holds for it too). As stock, the focus starts on Power off (on the timer while
 * one runs) and Power off counts 15 s down and powers off unless the focus leaves it; the power key again while the menu
 * is open is its Sleep at once ({@link #sleepNow}: stock sends the power key, the standby; Lumen's Power off would also
 * hold the HDMI-CEC wake off). The timer tile opens {@link SleepTimerPage} as a card, Back returns to the tiles;
 * {@link #showTimer} opens that card alone. A choice closes the card and says when the projector turns off.
 *
 * <p>A menu must never act unseen: while {@link Power#blocked} names a reason (a curtain over the picture) nothing is
 * shown and nothing acts. Main thread.
 */
public final class PowerMenu {
    /** What the tiles do on this projector. */
    public interface Power {
        /** Why the menu may not show or act now, null when it may. */
        String blocked();

        /** Sleep, Power off and Restart cover the menu themselves (a curtain): it is not closed first. */
        boolean covers();

        /** The stock Turn off screen: the light off, everything goes on. */
        void screenOff();

        /** What the stock power key does: the standby. */
        void sleep();

        /** Android's real power off ({@link Halt#powerOff}), never the power key's sleep. */
        void powerOff();

        void restart();
    }

    private static final String TAG = "PowerMenu";
    private static final long CARD_STAYS_MS = 30_000;

    private final Context app;
    private final PanelHost host;
    private final Power power;
    /** The tiles or their timer card on screen, null after neither. */
    private Panel open;

    public PowerMenu(Context c, PanelHost host, Power power) {
        this.app = c.getApplicationContext();
        this.host = host;
        this.power = power;
    }

    /** Opens it in place of the menu on screen; false when it may not show now. Nothing new while it is on screen. */
    public boolean show() {
        return isShowing() || tiles(false);
    }

    /** The sleep timer alone (Lumen Home's tile): Back closes it. */
    public boolean showTimer() {
        return SleepTimerPage.timer() != null && mayShow() && host.show(new TimerCard(false));
    }

    /**
     * The power key again while the menu is open: the Sleep item now, never Power off (PowerKeyChoice.shortPress(boolean));
     * false when it is not open.
     */
    public boolean sleepNow(String why) {
        if (!isShowing()) return false;
        Log.i(TAG, why + ": sleep");
        if (open instanceof RoundTilePanel) ((RoundTilePanel) open).stopCountdown(why);
        act(power::sleep);
        return true;
    }

    public boolean isShowing() {
        return open != null && open.isShowing() && host.current() == open;
    }

    private boolean mayShow() {
        String no = power.blocked();
        if (no != null) Log.i(TAG, "not shown: " + no);
        return no == null;
    }

    private boolean tiles(boolean fromTimer) {
        if (!mayShow()) return false;
        open = new Tiles(fromTimer);
        return host.show(open);
    }

    private void pick(PowerItem item) {
        switch (item) {
            case SCREEN_OFF: closeThen(power::screenOff); return;
            case SLEEP: act(power::sleep); return;
            case POWER_OFF: act(power::powerOff); return;
            case RESTART: act(power::restart); return;
            default:
                open = new TimerCard(true);
                host.show(open);
        }
    }

    private void act(Runnable r) {
        if (power.covers()) r.run();
        else closeThen(r);
    }

    /** Closes what is open and runs {@code r} once its exit animation ended. */
    private void closeThen(Runnable r) {
        host.dismiss(host.current());
        Ui.main().postDelayed(r, MenuController.AFTER_CLOSE_MS);
    }

    /** The round tiles of this model's items, in the stock order. */
    private final class Tiles extends RoundTilePanel {
        /** Back from the timer card: the focus returns to its tile, no 15 s power off. */
        private final boolean fromTimer;
        private RoundTile powerOff, timer;

        Tiles(boolean fromTimer) {
            this.fromTimer = fromTimer;
        }

        @Override protected String tag() { return TAG; }

        @Override protected void onAddTiles(Context ctx) {
            MenuProfile profile = MenuController.profile(ctx);
            for (PowerItem item : PowerItem.offered(profile::has)) {
                RoundTile t = addTile(ctx, PowerTiles.icon(item), ctx.getString(PowerTiles.label(item)), guarded(() -> pick(item)));
                if (item == PowerItem.POWER_OFF) powerOff = t;
                if (item == PowerItem.SLEEP_TIMER) timer = t;
            }
            if (timer != null && timerRunning()) {
                timer.value = ctx.getString(R.string.lumen_m_timer_left,
                        SleepTimerPage.duration(ctx, SleepTimerPage.minutesLeft(SleepTimerPage.timer())));
            }
        }

        @Override protected View initialTile() {
            return timer != null && (fromTimer || timerRunning()) ? timer : powerOff;
        }

        @Override protected RoundTile countdownTile() { return powerOff; }

        @Override protected boolean timerRunning() {
            SleepTimerPage.Timer t = SleepTimerPage.timer();
            return t != null && t.leftMs() > 0;
        }

        @Override protected String blockedReason() { return power.blocked(); }

        @Override protected void onCountdownEnd() { act(power::powerOff); }
    }

    /** The sleep timer as a card over the picture. */
    private final class TimerCard extends PagedPanel {
        private final boolean fromTiles;

        TimerCard(boolean fromTiles) {
            super(new SleepTimerPage(app, SleepTimerPage.timer(), PowerMenu.this::timerPicked));
            this.fromTiles = fromTiles;
        }

        @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context ctx) {
            WindowManager.LayoutParams lp = super.onCreateLayoutParams(ctx);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.width = PanelTheme.px(ctx, 640);
            lp.gravity = Gravity.CENTER;
            return lp;
        }

        @Override protected long autoHideMs() { return CARD_STAYS_MS; }

        @Override protected boolean onKeyEvent(KeyEvent ev) { return power.blocked() != null; }

        @Override protected boolean onBack() { return fromTiles && tiles(true); }
    }

    private void timerPicked() {
        SleepTimerPage.Timer t = SleepTimerPage.timer();
        host.dismiss(host.current());
        if (t.chosen() == 0) host.note(app.getString(R.string.lumen_sleep_timer_off));
        else host.note(app.getString(R.string.lumen_m_timer_started, SleepTimerPage.duration(app, t.chosen())),
                SleepTimerPage.endsAt(app, t));
    }
}
