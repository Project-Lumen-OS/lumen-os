// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.menu.OkPress;
import org.lumen.menu.EdgeFrame;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.MotorThread;
import org.lumen.projector.panel.EdgeFrameView;
import org.lumen.projector.panel.ShiftRangeView;
import org.lumen.icons.IconText;
import org.lumen.menu.FeatureId;
import org.lumen.ui.Inter;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The RS30's screen displacement page (menu row zoom.move, stock settings tree projection_screen > move_only,
 * newsettings OnlyDisplacementView): the arrows shift the picture, past its edge the pan-tilt head turns the projector
 * while the arrow is held (PanTiltMove, the stock PtzViewModel). The card shows where the picture stands in the panel and
 * which ways it can still go, read from the vendor when the page opens and after each move (ShiftRangeView over
 * PanTiltMove.spot); the head has no position, so its turning is a word, never a moved frame. BACK (its UP) closes;
 * closing, focus loss or no key repeat while the head turns stop it. All HAL work runs in key order on the thread
 * "lumen-move", a repeat only when no press waits there (RepeatGate); a plain activity, so the eye-protection cover stays
 * above. Opens only where ModelMenu names zoom.move. A Lumen tool screen (GeometryActivity): the gear stops the head and
 * opens nothing over the page.
 */
public final class MoveActivity extends GeometryActivity {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler H;
    private static final PanTiltGmpf HAL = new PanTiltGmpf();
    /** support_pantilt_type 1 on the RS30: the head pans and tilts (stock hides left / right only for type 3). */
    private static final PanTiltMove MOVE = new PanTiltMove(HAL, true);
    private static final RepeatGate REPEATS = new RepeatGate();
    /** Where BACK returns (the menu row's page), set by the menu just before it opens this screen. */
    static Runnable sBack;

    static {
        HandlerThread t = new HandlerThread("lumen-move");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static final MotorThread HEAD = new MotorThread(H, MOVE.head(), Unit.TAG, "pan-tilt head", () -> {
        MOVE.head().timeUp();
        look(0);
    });
    /** While an arrow steps the picture it is read once in this time. */
    private static final long LOOK_MS = 300;
    private static final Runnable LOOK = MoveActivity::readSpot;
    /** The page on screen, null = nobody looks and nothing is read. */
    private static volatile MoveActivity sWatching;
    /** The picture at the last read, a step since then that the vendor took, and the last arrow met the edge ("lumen-move"). */
    private static PictureSpot sSpot = PictureSpot.UNKNOWN;
    private static boolean sStepped, sEdge;

    public MoveActivity() { super(GeometryOwner.Tool.SHIFT); }

    private boolean closed;
    private TextView status;
    private ShiftRangeView range;
    private EdgeFrameView frame;
    private final OkPress okPress = new OkPress();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Unit.known() || !ModelMenu.of(Unit.model()).has(FeatureId.ZOOM_MOVE)
                || !EyeCover.allows(this, "screen displacement") || refused(this)) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        FrameLayout root = new FrameLayout(this);
        // the stock DigitalShiftOnlyViewNew edge (keystone_zoom_bk) on the black page: it marks where the picture ends, live (org.lumen.menu.EdgeFrame)
        frame = new EdgeFrameView(this, EdgeFrame.FRAME).withChart();
        root.addView(frame, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(Theme.Space.CARD_PAD_H_X50 / 2), dp(Theme.Space.CARD_PAD_V_X50_CARD / 2), dp(Theme.Space.CARD_PAD_H_X50 / 2),
                dp(Theme.Space.CARD_PAD_V_X50_CARD / 2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.Color.SHEET_1X);
        bg.setCornerRadius(dp(Theme.Radius.CARD_X50 / 2));
        card.setBackground(bg);
        card.addView(Ui.label(this, getString(R.string.lumen_m_zoom_move), Theme.Text.TITLE_X50, Theme.Color.WHITE, Gravity.CENTER));
        range = new ShiftRangeView(this);
        range.show(PictureSpot.UNKNOWN);
        card.addView(range);
        status = Ui.label(this, "", Theme.Text.BODY_STRONG, Theme.Color.WHITE, Gravity.CENTER);
        say(0);
        card.addView(status);
        TextView hint = Ui.label(this, getString(R.string.lumen_m_move_hint), Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        hint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        card.addView(hint);
        TextView chartHint = Ui.label(this, getString(R.string.lumen_focus_chart_hint), Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        chartHint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        card.addView(chartHint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(Theme.Space.EDGE / 2);
        root.addView(card, lp);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (closed) return;
        sWatching = this;
        HEAD.post("open", () -> {
            sSpot = PictureSpot.UNKNOWN;
            sStepped = sEdge = false;
            look(0);
            MOVE.open();
            Log.i(Unit.TAG, "screen displacement: open");
        });
    }

    @Override protected void onPause() {
        closeAll();
        super.onPause();
        if (!isFinishing()) finish();                                // never stays behind another window
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has) HEAD.post("focus loss", MOVE::stopHead);
    }

    /** The remote's menu key (org.lumen.menu.KeyTools): the head stops, and no menu opens over a page whose head may turn. */
    @Override public void onMenuKey(boolean held) { HEAD.post("gear", MOVE::stopHead); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.dispatchKeyEvent(e);
            case KeyEvent.KEYCODE_BACK:
                if (!down) back();                                   // stock: BACK at its UP
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (okPress.feed(e.getAction(), e.getRepeatCount(), e.getDownTime(), e.getEventTime(), e.isCanceled()) == OkPress.SHORT) frame.toggleChart();   // the test chart on / off
                return true;
            default:
        }
        if (PanTiltMove.direction(code) == 0) return true;
        if (!down) {                                                 // any UP, also a cancelled one
            HEAD.post("up " + code, () -> {
                look(0);
                MOVE.up(code);
            });
        } else if (REPEATS.offer(e.getRepeatCount())) {
            HEAD.post("key " + code, () -> press(code));
        }
        return true;
    }

    private void back() {
        final Runnable r = sBack;
        sBack = null;
        finish();
        if (r != null) MAIN.post(r);
    }

    // ------------------------------------------------------------------ HAL thread

    private static void press(int code) throws Exception {
        REPEATS.taken();
        PanTiltStep s = MOVE.down(code);
        if (s == PanTiltStep.HEAD) Log.i(Unit.TAG, "pan-tilt: head turns (key " + code + ")");
        if (s == PanTiltStep.SHIFTED) sStepped = true;
        sEdge = s == PanTiltStep.EDGE;
        if (MOVE.turning()) show(null, R.string.move_head);
        else if (!H.hasCallbacks(LOOK)) H.postDelayed(LOOK, LOOK_MS);
    }

    /** The picture is read in {@code after} ms, unless something asks anew before. */
    private static void look(long after) {
        H.removeCallbacks(LOOK);
        H.postDelayed(LOOK, after);
    }

    /** Where the picture stands now, and what became of the steps since the last look. */
    private static void readSpot() {
        if (sWatching == null || MOVE.turning()) return;
        PictureSpot now = MOVE.spot(HAL);
        boolean stood = sStepped && now.samePlace(sSpot);
        sStepped = false;
        sSpot = now;
        show(now, stood ? R.string.zs_refused : sEdge ? R.string.lumen_the_picture_is_at_the : 0);
    }

    /** The picture ({@code spot} null = as it is drawn) and the line under it, 0 = the arrows. */
    private static void show(PictureSpot spot, int text) {
        MoveActivity page = sWatching;
        MAIN.post(() -> {
            if (page == null || page.isFinishing()) return;
            if (spot != null) page.range.show(spot);
            page.say(text);
        });
    }

    private void say(int text) {
        if (text != 0) status.setText(text);
        // the four remote arrows as key icons of the shared icon set (apps/core/lumen-icons), not text glyphs
        else status.setText(IconText.keys(this, "" + IconText.LEFT + "  " + IconText.UP + "  " + IconText.DOWN + "  " + IconText.RIGHT));
    }

    private void closeAll() {
        if (closed) return;
        closed = true;
        if (sWatching == this) sWatching = null;
        H.post(() -> {
            HEAD.run("close", MOVE::close);
            released();
            Log.i(Unit.TAG, "screen displacement: closed");
        });
    }

    // ------------------------------------------------------------------ UI


    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
