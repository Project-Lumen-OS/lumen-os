// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.projector.R;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.model.Unit;
import org.lumen.projector.ui.ToolActivity;
import org.lumen.ui.Inter;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The stock subtitle mask editor of the dynamic black page (XGIMI v1.3.38: PictureManager.dynamicBlackCalibration,
 * DynamicBlackSubtitleRegionDialog, SubtitleRegionAdjustComponent), from the menu's subtitle top / bottom rows. The
 * first time per region a card explains the keys (stock dynamic_back_REGION preference, its Start button), then the
 * mask is drawn over the picture: the saved one (234), else the stock default. Arrows resize or move it
 * ({@link SubtitleMask}), OK switches between resize and move, every change is saved (233) after 100 ms of quiet,
 * BACK (and the gear) closes it from every state, the last change saved. As stock, the menu is not seen while the
 * editor is up (hidesMenu) and is back on the same page and row after it. The key rules and the arithmetic are
 * SubtitleMask's, the calls go through DarkSceneGmpf behind the firmware guard.
 */
public final class SubtitleMaskActivity extends ToolActivity {
    static final String EXTRA_REGION = "region";
    /** The menu's row to go back to (MenuHost.AndroidSide.open), run once when the page closes with BACK. */
    static Runnable sBack;

    private static final String PREFS = "subtitle_mask", INTRO = "intro_";
    private static final long SAVE_QUIET_MS = 100;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler H;

    static {
        HandlerThread t = new HandlerThread("lumen-subtitle-mask-hal");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static final DarkSceneGmpf HAL = new DarkSceneGmpf();

    private int region;
    private int[] rect;
    private boolean move, intro, ready;
    private MaskView view;
    private final Runnable save = this::saveNow;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        region = getIntent().getIntExtra(EXTRA_REGION, -1);
        if (!Unit.known() || (region != SubtitleMask.TOP && region != SubtitleMask.BOTTOM)
                || !EyeCover.allows(this, "subtitle mask")) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        intro = prefs(this).getBoolean(INTRO + region, true);
        rect = SubtitleMask.defaults(region);
        view = new MaskView(this);
        setContentView(view);
        H.post(this::load);
    }

    @Override protected void onPause() {
        super.onPause();
        if (!isFinishing()) finish();                                // never stays behind another window
    }

    /** The gear closes the editor as BACK does (saved, back on the page): it never stays on a key it ignores. */
    @Override public void onMenuKey(boolean held) { back(); }

    /** Stock hides its settings menu while the editor is up (PictureManager.dynamicBlackCalibration). */
    @Override public boolean hidesMenu() { return true; }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        switch (SubtitleMask.route(code, e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount(), intro, ready)) {
            case EXIT:
                back();
                return true;
            case START:                                              // stock Start: the card never comes again
                intro = false;
                prefs(this).edit().putBoolean(INTRO + region, false).apply();
                view.invalidate();
                return true;
            case TOGGLE:
                move = !move;
                view.invalidate();
                return true;
            case STEP:
                rect = move ? SubtitleMask.move(region, rect, code) : SubtitleMask.scale(region, rect, code);
                view.invalidate();
                H.removeCallbacks(save);
                H.postDelayed(save, SAVE_QUIET_MS);
                return true;
            case NONE:
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void back() {
        if (isFinishing()) return;
        final Runnable r = sBack;
        sBack = null;
        H.removeCallbacks(save);
        final int[] last = rect;
        if (ready && !intro) H.post(() -> send(last));                 // the last change, as stock saves each one
        finish();
        if (r != null) MAIN.post(r);
    }

    // ------------------------------------------------------------------ HAL thread

    private void load() {
        int[] saved = null;
        try {
            saved = HAL.subtitleMask(region);
        } catch (Exception e) {
            Log.w(Unit.TAG, "subtitle mask read: " + e);
            MAIN.post(() -> {
                TvFocus.toast(this, R.string.unavailable, false);
                back();
            });
            return;
        }
        final int[] start = SubtitleMask.constrained(region, saved != null ? saved : SubtitleMask.defaults(region));
        MAIN.post(() -> {
            rect = start;
            ready = true;
            view.invalidate();
        });
    }

    private void saveNow() {
        send(rect);
    }

    private void send(int[] r) {
        String fault = "not saved";
        try {
            if (HAL.subtitleMaskSet(region, r)) return;
        } catch (Exception e) {
            fault = e.toString();
        }
        Log.w(Unit.TAG, "subtitle mask " + region + ": " + fault);
        MAIN.post(() -> TvFocus.toast(this, R.string.unavailable, false));
    }

    // ------------------------------------------------------------------ UI

    /** The mask over the picture (stock drawRegion, drawRectangleHandles, drawTabs), or the first-time card. */
    private final class MaskView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(), active = new Paint(),
                handle = new Paint(), tab = new Paint(Paint.ANTI_ALIAS_FLAG), tabOn = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), textOn = new Paint(Paint.ANTI_ALIAS_FLAG);

        MaskView(Context c) {
            super(c);
            fill.setColor(Theme.Color.BLACK_SCRIM);
            line.setColor(Theme.Color.WHITE);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Theme.Stroke.W2);
            line.setPathEffect(new DashPathEffect(new float[]{4f, 4f}, 0f));
            active.set(line);
            active.setColor(Theme.Color.LUMEN_BLUE);
            handle.setColor(Theme.Color.WHITE);
            handle.setStrokeWidth(Theme.Stroke.W4);
            handle.setStyle(Paint.Style.STROKE);
            tab.setColor(Theme.Color.SHEET_1X);
            tabOn.setColor(Theme.Color.LUMEN_BLUE);
            text.setColor(Theme.Color.WHITE_MUTED_MT9681_MASK);
            Ui.style(c, text, Theme.Text.CAPTION);
            text.setTextAlign(Paint.Align.CENTER);
            textOn.set(text);
            textOn.setColor(Theme.Color.WHITE);
            textOn.setTypeface(Ui.font(c, Theme.Text.CHIP));
        }

        @Override protected void onDraw(Canvas c) {
            float sx = getWidth() / (float) SubtitleMask.WIDTH, sy = getHeight() / (float) SubtitleMask.HEIGHT;
            RectF r = new RectF(rect[0] * sx, rect[1] * sy, rect[2] * sx, rect[3] * sy);
            if (intro) {
                drawIntro(c, r);
                return;
            }
            c.drawRect(r, fill);
            boolean top = region == SubtitleMask.TOP;
            // resize: the inner edges the arrows move are drawn in the accent colour (stock activePaint)
            c.drawLine(r.left, r.top, r.right, r.top, !move && !top ? active : line);
            c.drawLine(r.left, r.bottom, r.right, r.bottom, !move && top ? active : line);
            c.drawLine(r.left, r.top, r.left, r.bottom, !move && top ? active : line);
            c.drawLine(r.right, r.top, r.right, r.bottom, !move && !top ? active : line);
            float k = 16f;
            c.drawLine(r.left, r.top, r.left + k, r.top, handle);
            c.drawLine(r.left, r.top, r.left, r.top + k, handle);
            c.drawLine(r.right - k, r.top, r.right, r.top, handle);
            c.drawLine(r.right, r.top, r.right, r.top + k, handle);
            c.drawLine(r.left, r.bottom, r.left + k, r.bottom, handle);
            c.drawLine(r.left, r.bottom - k, r.left, r.bottom, handle);
            c.drawLine(r.right - k, r.bottom, r.right, r.bottom, handle);
            c.drawLine(r.right, r.bottom - k, r.right, r.bottom, handle);
            drawTabs(c, r, top);
        }

        /** Resize | Move under the top mask, above the bottom one (stock drawTabs), the current one lit. */
        private void drawTabs(Canvas c, RectF r, boolean top) {
            String a = getString(R.string.db_mask_scale), b = getString(R.string.db_mask_move);
            float wa = text.measureText(a) + 88f, wb = text.measureText(b) + 88f, w = 24f + wa + wb + 4f, h = 80f;
            float x = Math.max(8f, Math.min(r.centerX() - w / 2f, getWidth() - w - 8f));
            float y = Math.max(8f, Math.min(top ? r.bottom + 40f : r.top - h - 40f, getHeight() - h - 8f));
            RectF box = new RectF(x, y, x + w, y + h);
            c.drawRoundRect(box, Theme.Radius.CHIP_MT9681_TABS, Theme.Radius.CHIP_MT9681_TABS, tab);
            RectF ra = new RectF(box.left + 12f, box.top + 12f, box.left + 12f + wa, box.top + 68f);
            RectF rb = new RectF(ra.right + 4f, ra.top, ra.right + 4f + wb, ra.bottom);
            c.drawRoundRect(move ? rb : ra, Theme.Radius.CHIP, Theme.Radius.CHIP, tabOn);
            float base = ra.centerY() - (text.ascent() + text.descent()) / 2f;
            c.drawText(a, ra.centerX(), base, move ? text : textOn);
            c.drawText(b, rb.centerX(), base, move ? textOn : text);
        }

        /** The stock first-time card: title, the mask's place, the keys, Start (OK). */
        private void drawIntro(Canvas c, RectF mask) {
            float w = 760f, h = 470f, x = (getWidth() - w) / 2f, y = (getHeight() - h) / 2f;
            c.drawRoundRect(new RectF(x, y, x + w, y + h), Theme.Radius.PANEL, Theme.Radius.PANEL, tab);
            c.drawText(getString(R.string.db_mask_title), x + w / 2f, y + 70f, textOn);
            RectF screen = new RectF(x + 230f, y + 100f, x + w - 230f, y + 100f + 169f);
            c.drawRect(screen, line);
            float s = screen.width() / SubtitleMask.WIDTH;
            RectF m = new RectF(screen.left + rect[0] * s, screen.top + rect[1] * s, screen.left + rect[2] * s,
                    screen.top + rect[3] * s);
            c.drawRect(m, fill);
            c.drawRect(m, active);
            String[] lines = getString(R.string.db_mask_desc).split("\n");
            float ty = screen.bottom + 50f;
            for (String l : lines) {
                c.drawText(l, x + w / 2f, ty, text);
                ty += 34f;
            }
            RectF start = new RectF(x + w / 2f - 120f, y + h - 86f, x + w / 2f + 120f, y + h - 30f);
            c.drawRoundRect(start, Theme.Radius.CHIP_MT9681_INTRO, Theme.Radius.CHIP_MT9681_INTRO, tabOn);
            c.drawText(getString(R.string.db_mask_start), start.centerX(),
                    start.centerY() - (textOn.ascent() + textOn.descent()) / 2f, textOn);
        }
    }
}
