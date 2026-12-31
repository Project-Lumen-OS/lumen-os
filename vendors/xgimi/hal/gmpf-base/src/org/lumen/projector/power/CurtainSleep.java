// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.app.DreamManager;
import android.content.Context;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.projector.R;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.PanelHost;
import org.lumen.ui.theme.Theme;

/**
 * The {@link SleepPath} of the families with overlay windows and a lamp-only standby: the wake curtain ({@link WakeCurtain})
 * over every power action and every wake, and a sleep timer that fades out ({@link TimerFade}). The families add how they
 * sleep and what a key, a vendor event and a shutdown mean during their standby ({@link PowerUi} asks). Main thread.
 */
public abstract class CurtainSleep implements SleepPath {
    static final long FADE_SLEEP_MS = Theme.Motion.MS400, FADE_HALT_MS = Theme.Motion.MS450;

    private final TimerStyle timer = new TimerStyle(R.string.lumen_m_timer_hint_fade, new TimerFade(this), TimerStyle.Notice.ONE_MINUTE);

    /** Every global key first: true when the standby (or the press that ends it) takes it. */
    protected abstract boolean standbyKey(Context c, KeyEvent ev);

    /** A focus event of the vendor: true when it came during the standby, which deals with it. */
    protected boolean standbyEvent(int type) { return false; }

    /** Android shuts down: true during the standby (the light is off, no curtain is needed). */
    protected abstract boolean standbyAtShutdown(Context c);

    /** The lamp steps down to {@code level} within {@code ms} with the timer's fade, where the family can. */
    protected void dim(Context app, int level, long ms) { }

    /** The user's lamp level back. */
    protected void undim() { }

    @Override public final PanelHost host(Context app) { return OverlayPanelHost.get(app); }

    @Override public final TimerStyle timer() { return timer; }

    @Override public final boolean curtain() { return true; }

    /** A light that is off stays off until the power goes: the window of a standby or of a page would light it as it closes. */
    @Override public final boolean darken(Context app, boolean halt, Runnable then) {
        if (halt && dark(app)) return false;
        OverlayHost.get(app).dismissAll(false);
        return WakeCurtain.fadeToBlack(app, halt ? FADE_HALT_MS : FADE_SLEEP_MS, halt, false, then);
    }

    @Override public final void lighten() { WakeCurtain.fastReveal(); }

    @Override public final String uncover() {
        if (!WakeCurtain.isShowing() || WakeCurtain.isFadingToBlack() || SleepTimer.isEnding()) return null;
        WakeCurtain.fastReveal();
        return "the curtain was up: lifted, press again";
    }

    @Override public final boolean covered() { return WakeCurtain.isShowing(); }

    @Override public final String blocked() { return WakeCurtain.isShowing() ? "a curtain is up" : null; }

    /** The curtain lies above the menu, also while it fades out: the press that lifts it opens nothing. */
    @Override public String menuRefused(Context app) {
        if (AkOverlay.isActive()) return "auto keystone runs";
        SleepTimer.keepWatching("power key");
        if (WakeCurtain.isShowing()) {
            if (!WakeCurtain.isFadingToBlack()) WakeCurtain.fastReveal();
            return "the curtain was up: lifted, press again";
        }
        try {
            DreamManager dm = app.getSystemService(DreamManager.class);
            if (dm != null && dm.isDreaming()) dm.stopDream();              // the menu must not lie under a screensaver
        } catch (Throwable t) {
            Log.w("LumenPower", "stopDream: " + t);
        }
        return null;
    }
}
