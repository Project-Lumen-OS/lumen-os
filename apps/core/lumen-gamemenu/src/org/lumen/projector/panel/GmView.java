// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.util.Log;
import android.view.View;

import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeColor;
import org.lumen.ui.theme.Ui;

/**
 * Draws the game menu on one canvas in 1920 x 1080 design units: the bottom shade, then its parts, the card of the device
 * ({@link GmStatusCard}), the dock with the presets ({@link GmDock}), the popup of a tile ({@link GmPopup}) and what stands over
 * them ({@link GmNotes}). GmMotion has the motion, GmIcons an icon with an animation of its own per tile, GmTexts the words. The console
 * turns, then sways: drawn in real time on the GPU by Gm3dView over the picture slot (GmStage). Its still picture (GmPicture)
 * holds the slot until then, and stays when the model is off or fails (Gm3dGate).
 */
final class GmView extends View implements Gm3dView.Listener {
    private static final String TAG = GameMenu.TAG;
    /** The game menu is always dark: the quick menu's dark colours, Boost yellow for speed. */
    private static final Palette DARK = Palette.of(true);
    static final int ACCENT = DARK.menuAccent, TILE = DARK.menuTile, TILE_HI = DARK.menuTileHi, PANEL = DARK.menuPanel,
            INK = DARK.menuInk, MUTE = DARK.menuMute, PERF = Theme.Color.BOOST_TEXT, PERF_DARK = Theme.Color.PERF_DARK;
    /** Fully see-through: the top of the bottom shade. */
    private static final int CLEAR = Palette.alpha(Theme.Color.BLACK, Theme.Alpha.TRANSPARENT);

    private final GmController ctl;
    private final GmMotion motion;
    private final GmIcons icons = new GmIcons(this);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final GmStatusCard status;
    private final GmDock dock;
    private final GmPopup popup;
    private final GmNotes notes;
    private Runnable exitEnd;
    private final GmPicture picture = new GmPicture(this);
    private String pictureTheme;
    /** The real-time controller over the picture slot (GmStage), null without it; the gate picks the model or the still picture. */
    private Gm3dView model;
    private final Gm3dGate gate = new Gm3dGate();
    private float modelShift = Float.NaN;

    GmView(Context c, GmController ctl) {
        super(c);
        this.ctl = ctl;
        setWillNotDraw(false);
        motion = new GmMotion(ctl.focusId(), SystemClock.uptimeMillis());
        status = new GmStatusCard(c, ctl, motion, icons);
        dock = new GmDock(c, ctl, motion, icons);
        popup = new GmPopup(c, ctl, motion, icons, dock);
        notes = new GmNotes(c, ctl, motion, icons);
    }

    /** Inter at a design size (px of the 1920 wide canvas) and weight. */
    static TextPaint paint(Context c, TextStyle s, @ThemeColor int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(Ui.font(c, s));
        p.setTextSize(s.size);
        p.setColor(color);
        p.setFontFeatureSettings("'cv11', 'ss03'");
        return p;
    }

    void attachModel(Gm3dView m) { model = m; }

    /** The view that fades: the stage (with the model in it) when there is one. */
    private View fadeTarget() {
        return getParent() instanceof GmStage ? (View) getParent() : this;
    }

    // ================================================================== lifecycle
    void enter() {
        motion.entered(SystemClock.uptimeMillis());
        View fade = fadeTarget();
        fade.setAlpha(0f);
        fade.animate().alpha(1f).setDuration(Theme.Motion.MS240).setInterpolator(Curves.EASE_OUT).start();
        if (!ctl.theme.equals(pictureTheme)) startPicture(ctl.theme);   // a first draw before enter() may have started it
        icons.start(ctl.focusId());
        invalidate();
    }

    void exit(Runnable end) {
        exitEnd = end;
        View fade = fadeTarget();
        fade.animate().cancel();
        fade.animate().alpha(0f).setDuration(Theme.Motion.MS200).setInterpolator(Curves.EASE_OUT).withEndAction(this::finishExit)
                .start();
        postDelayed(this::finishExit, 400);
    }

    /**
     * The card's picture for {@code theme}: a console turns on the GPU (Gm3dView) unless the gate leaves it with its still
     * picture (model off, no GPU drawing in this window, an earlier failure); a computer gets its icon.
     */
    private void startPicture(String theme) {
        pictureTheme = theme;
        picture.show(theme);
        if (!GmTheme.isConsole(theme)) gate.off();
        else if (model != null && gate.begin(theme, true, isHardwareAccelerated(), SystemClock.uptimeMillis())) {
            model.show(theme);
            return;
        }
        if (model != null) model.hide();
    }

    /** The still picture takes over from the model (it failed or missed its time). */
    private void toPicture(String why) {
        Log.i(TAG, "controller: still picture (" + why + ")");
        if (model != null) model.hide();
        if (picture.bitmap() == null) picture.show(pictureTheme);
        invalidate();
    }

    @Override public void onModelReady(String theme) {
        gate.ready(theme);
        if (gate.live()) picture.release();
        invalidate();
    }

    @Override public void onModelFailed(String theme, String why, boolean hard) {
        if (gate.failed(theme, hard)) toPicture(why);
    }

    private void finishExit() {
        Runnable e = exitEnd;
        exitEnd = null;
        if (e != null) e.run();
    }

    void release() {
        picture.release();
        if (model != null) model.release();
        icons.release();
    }

    void onFocusMoved(String from, String to) {
        motion.focusMoved(from, to, SystemClock.uptimeMillis());
        icons.rest(from);
        icons.start(to);
        invalidate();
    }

    /** The focused element changed without a key (a tile was hidden): move the focus look to it. */
    void syncFocus(String id) {
        String cur = motion.focused();
        if (cur == null || !cur.equals(id)) onFocusMoved(cur == null ? "none" : cur, id);
    }

    void onPopup() {
        motion.popup(SystemClock.uptimeMillis());
        invalidate();
    }

    /** The focused popup row moved from {@code from} to {@code to} (= ctl.prow). */
    void onPopupRow(int from, int to) {
        motion.rowMoved(from, SystemClock.uptimeMillis());
        invalidate();
    }

    @Override protected boolean verifyDrawable(Drawable who) {
        return icons.has(who) || super.verifyDrawable(who);
    }

    // ================================================================== draw
    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float k = getWidth() / 1920f;
        if (k <= 0) return;
        c.save();
        c.scale(k, k);
        if (ctl.overlays != null) ctl.overlays.drawUnderMenu(c);   // the game layers under the menu, as stock
        if (!ctl.theme.equals(pictureTheme)) startPicture(ctl.theme);
        if (gate.timedOut(now)) toPicture("no first frame in " + Gm3dGate.READY_MS + " ms");
        if (ctl.shifting) {
            notes.drawShift(c);
            if (ctl.toast != null && now < ctl.toastUntil) notes.drawToast(c);
            c.restore();
            return;
        }
        dock.place();
        drawShade(c);
        float rise = motion.toEnter(now);
        c.save();
        c.translate(0, -16 * rise);
        status.draw(c, model == null || gate.still() || gate.pending() ? picture : null, now);
        c.restore();
        c.save();
        c.translate(0, 24 * rise);
        if (ctl.popup == null) dock.drawPresets(c, now);
        dock.draw(c, now);
        c.restore();
        if (ctl.popup != null) popup.draw(c, now);
        if (ctl.first && ctl.popup == null) notes.drawHint(c);
        if (ctl.confirmOk != null) notes.drawConfirm(c);
        if (ctl.toast != null && now < ctl.toastUntil) notes.drawToast(c);
        c.restore();
        if (motion.running(now)) postInvalidateOnAnimation();
        else if (ctl.toast != null && now < ctl.toastUntil) postInvalidateDelayed(ctl.toastUntil - now + 10);
        if (allmLive()) postInvalidateDelayed(140);
        // the model draws itself, only the wait for its first frame is checked here
        if (gate.pending()) postInvalidateDelayed(50);
        placeModel(k, rise);
    }

    /** The model moves with the card (its rise on entry) and darkens under the question's shade. */
    private void placeModel(float k, float rise) {
        if (model == null) return;
        float shift = -16 * rise * k;
        if (shift != modelShift) {
            modelShift = shift;
            model.setTranslationY(shift);
        }
        model.dim(ctl.confirmOk != null);
    }

    private boolean allmLive() { return ctl.snap != null && Boolean.TRUE.equals(ctl.snap.allm); }

    private void drawShade(Canvas c) {
        fill.setShader(new LinearGradient(0, 1080, 0, 620, new int[] {Theme.Color.BLACK_SCRIM_GAME_SHADE_A, Theme.Color.BLACK_SCRIM_GAME_SHADE, CLEAR},
                new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 620, 1920, 1080, fill);
        fill.setShader(null);
    }
}
