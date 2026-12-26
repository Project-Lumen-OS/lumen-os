// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.GearPress;
import org.lumen.menu.LampOff;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.projector.dream.DreamSettings;
import org.lumen.projector.eye.EyeCardActivity;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.FocusPanel;
import org.lumen.projector.geometry.Focuser;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.power.Mt9681LampOff;
import org.lumen.projector.power.PowerKey;
import org.lumen.ui.TvFocus;
import org.lumen.voice.MicKey;

/**
 * The keys of the remotes on the MT9681 family. The eye protection is another app here, and its black cover an activity: while
 * it is in front, or nobody can say what is ({@link EyeCover}), no key opens anything, but the gear its card
 * ({@link EyeCardActivity}). A press that woke the projector does no more, but for the microphone key, which opens the search without
 * the voice.
 */
public final class Mt9681Keys implements KeyActions {
    /** The stock tells a held gear when it goes up. */
    private static final long GEAR_HOLD_MS = 800;
    /** The gear over the cover: one hold that the remote reports twice must not close the card again. */
    private final GearPress coverGear = new GearPress(GEAR_HOLD_MS);

    /** Posts; the stop goes out only while the lens may move. */
    @Override public void motorStop(Context c) { Focuser.stop(); }

    @Override public LampOff lampOff(Context c) { return Mt9681LampOff.get(c); }

    @Override public boolean power(Context c, KeyEvent ev, boolean beganAsleep) {
        if (!beganAsleep) HdmiWake.onUserKey();
        if (ev.getKeyCode() != KeyEvent.KEYCODE_STB_POWER) return beganAsleep && ev.getKeyCode() != KeyEvent.KEYCODE_SEARCH;
        PowerKey.on(c, ev, beganAsleep);
        return true;
    }

    /** An UP still stops the lens that its DOWN moved before the cover came. */
    @Override public boolean eyeKey(Context c, KeyEvent ev) {
        EyeCover.Front front = EyeCover.front(c);
        if (front == EyeCover.Front.OPEN) return false;
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        switch (ev.getKeyCode()) {
            case KeyEvent.KEYCODE_SETTINGS:
                card(c, front, down ? coverGear.down(ev.getRepeatCount(), ev.getDownTime()) : coverGear.up(ev.getDownTime(), ev.getEventTime(), ev.isCanceled()));
                return true;
            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU:
                card(c, front, coverGear.hold(first, !down && !ev.isCanceled(), ev.getEventTime()));
                return true;
            case KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD:
            case KeyEvent.KEYCODE_MEDIA_STEP_FORWARD:
                if (!down) Focuser.stop();
                break;
            default:
        }
        if (first) Log.i(Unit.TAG, "key " + ev.getKeyCode() + " ignored, front " + front);
        return true;
    }

    private static void card(Context c, EyeCover.Front front, GearPress.Press press) {
        if (press != GearPress.Press.NONE && front == EyeCover.Front.COVER) EyeCardActivity.toggle(c);
    }

    /** The user's own switch: Android's stays on (dream.IdleOwner). */
    @Override public boolean screensaver(Context c) { return DreamSettings.isEnabled(c); }

    @Override public void mic(Context c, KeyEvent ev, boolean beganAsleep, boolean setupDone) { MicKey.key(c, ev, beganAsleep, setupDone); }

    /** While the manual focus is on screen the key only closes it, as the stock FocusAdjust does. */
    @Override public void focusKey(Context c) {
        if (!GeometryOwner.keystoneRuns() && !FocusPanel.closeOnFocusKey()) autoFocus(c, true);
    }

    @Override public void autofocus(Context c) { autoFocus(c, true); }

    /** The menu's row, with its checks and its question; a refusal says its reason. */
    @Override public void keystone(Context c) {
        ProjectorMenu.store(c).run(FeatureId.KEYSTONE_AK_NOW, FeatureStore.Origin.KEY, a -> {
            if (!a.done()) MenuHost.host(c).toast(text(c, a.note));
        });
    }

    private static int text(Context c, Note why) {
        int id = why == null || why.res == null ? 0 : c.getResources().getIdentifier(why.res, "string", c.getPackageName());
        return id != 0 ? id : R.string.lumen_m_toast_failed;
    }

    /** An auto keystone, also the vendor's own, runs the focus motor by itself, and its camera measures the pattern: no page and no note then. */
    @Override public boolean focusStepRefused(Context c, boolean say) { return GeometryOwner.keystoneRuns(); }

    @Override public void manualFocus(Context c) { if (!GeometryOwner.keystoneRuns()) FocusPanel.open(c, null); }

    /** Through the page of the manual focus, as the stock FocusAdjust: it opens if it has to, and the lens moves while the key is held. */
    @Override public void focusStep(Context c, int way, boolean first) {
        if (!first) Focuser.feed();
        else if (FocusPanel.open(c, null)) Focuser.press(way == 1 ? GeometryHal.FOCUS_NEAR : GeometryHal.FOCUS_FAR);
    }

    /** The stock's apps are Chinese services: all apps. */
    @Override public void appSlot(Context c, int slot) { c.startActivity(new Intent(Intent.ACTION_ALL_APPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }

    /** Stock com.xgimi.soundermodeservice makes the projector a Bluetooth speaker: not ported, so nothing is sent. */
    @Override public void speaker(Context c) { TvFocus.toast(c, R.string.unavailable, false); }

    @Override public long gearHoldMs() { return GEAR_HOLD_MS; }

    /**
     * Auto focus as the stock remote key: sendFocusStatus(44) on the focus thread, after a stop of a lens that a held focus key may
     * still move (Focuser keeps the order). False, and nothing is sent: an auto keystone or a lens move without a page has the
     * motors and focuses by itself; no note over the pattern that the projector measures. {@code notice}: the note first.
     */
    public static boolean autoFocus(Context c, boolean notice) {
        GeometryOwner.Refusal why = GeometryOwner.refusal();
        if (why != null) {
            Log.i(Unit.TAG, "auto focus ignored: " + why);
            return false;
        }
        if (notice) focusNotice(c);
        Focuser.stop();
        Focuser.run("auto", () -> GeometrySequences.autoFocus(new GeometryGmpf()));
        return true;
    }

    /**
     * On the models whose projector draws its own autofocus tips (stock Autofocus.ini noPicAFUIType 1: the X50 and TITAN lines,
     * focus event 336) the stock pill at once, which the projector's 336 then keep or take away (AfTipsOverlay): stock SystemUI
     * shows nothing of its own there, and a short card under the pill read as a second bar. Every other model has the short note;
     * the projector shows its autofocus card on its own events.
     */
    private static void focusNotice(Context c) {
        if (ModelMenu.of(Unit.model()).afTips()) AfTipsOverlay.started(c);
        else TvFocus.toast(c, R.string.focusing, false);
    }
}
