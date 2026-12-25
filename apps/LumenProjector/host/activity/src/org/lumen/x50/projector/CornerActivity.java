// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.lumen.menu.EdgeFrame;
import org.lumen.menu.FocusChart;
import org.lumen.menu.KeystoneStep;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.OkPress;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.panel.CornerView;
import org.lumen.projector.panel.FocusChartView;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.ui.TvFocus;

/**
 * Manual four-corner keystone, the stock newsettings KeyStoneWind (four-point mode), drawn by the shared
 * {@link CornerView} (the stock page: frame, centre circle, the chosen corner with the arrows of the directions the
 * vendor still accepts, the stock arrow probes Sequences.cornerCanMove); DPAD moves it
 * one step (Sequences.cornerMove: 16 read, move, 15 apply, 64 check), OK (released) goes to the next corner, BACK
 * closes (back into the menu when it was opened from there, EXTRA_FROM_MENU).
 * The step (org.lumen.menu.KeystoneStep): the stock one of the unit's feature.xml (6.0 / 3.375
 * unless the model sets user_manu_keystone_step_x / _y: the MIRA 4K y 3.0), or 1 whole output pixel on both axes while
 * pixel steps are on: hold OK switches them on and off (the held gear is the stock reset), the page shows which step
 * the arrows take. The page always opens in the stock step.
 * The corners are always read from the vendor first (nothing is overwritten without a key press).
 * Reset as stock KeyStoneWind.onKey: MENU released (the X50 remote sends it while the gear is held) or the held gear,
 * this tool screen's menu key (GeometryActivity, org.lumen.menu.KeyTools) = Sequences.cornerReset, then the focused corner
 * is probed again. A short gear shows or hides the test chart (never the quick menu over the corners).
 * Around the window the stock KeyStoneWind session ({@link GeometrySession}, KEYSTONE): shown = the stock game check
 * first (top game speed: the stock toast, the page closes, nothing sent), then 147(1) and the move auto keystone paused;
 * the first key that is not BACK = 185(true, 0); hidden = 185(false, 0), the move auto keystone back, 147(0).
 */
public final class CornerActivity extends GeometryActivity {
    public CornerActivity() { super(GeometryOwner.Tool.CORNERS); }

    /**
     * Opened from the menu's corner row: BACK reopens the menu on that row (stock KeyStoneWind is a window over the
     * still open newsettings menu, so its BACK, hideKstWind, lands in the menu again; t14 live: BACK went to Home).
     */
    static final String EXTRA_FROM_MENU = "org.lumen.x50.projector.extra.FROM_MENU";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-corner-hal"));
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Gmpf gmpf = new Gmpf();
    private final Hal hal = gmpf;
    private final GeometrySession session = new GeometrySession(gmpf, GeometrySession.Kind.KEYSTONE);
    private final Map<Way, Boolean> can = new EnumMap<>(Way.class);
    private final OkPress okPress = new OkPress();
    /** Main thread: the step of the arrows (stock until the unit's feature.xml is read, then its stock or pixel). */
    private KeystoneStep step = KeystoneStep.stock();
    private int corner;
    private boolean fromMenu;
    private CornerView view;
    private FocusChartView chart;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Unit.known()) {
            finish();
            return;
        }
        if (ModelMenu.lacks(Unit.model(), org.lumen.menu.FeatureId.KEYSTONE_MANUAL)) {
            finish();                    // a model without the four-corner row (G0153): no entry opens it
            return;
        }
        if (!EyeCover.allows(this, "four corners") || refused(this)) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        view = new CornerView(this);
        chart = new FocusChartView(this, FocusChart.geometry(MenuController.profile(this)));
        chart.setBackgroundColor(EdgeFrame.PAGE);
        chart.setVisibility(View.GONE);
        FrameLayout root = new FrameLayout(this);
        root.addView(chart, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        fromMenu = getIntent().getBooleanExtra(EXTRA_FROM_MENU, false);
        worker.execute(this::readStep);
        probe();
    }

    /** Worker: the stock step of this unit's feature.xml (stock KeyStoneManager reads it the same way), then a probe. */
    private void readStep() {
        String model = Unit.model();
        KeystoneStep s = KeystoneStep.of(RealCinema.featureXml(model));
        Log.i(Unit.TAG, "corner step " + s + " (" + model + " feature.xml)");
        main.post(() -> {
            if (step.pixel()) s.toggle();
            step = s;
            probe();
        });
    }

    /** Hold OK: pixel steps on / off; the arrows are probed again for the new step. */
    private void togglePixel() {
        boolean on = step.toggle();
        Log.i(Unit.TAG, "corner step " + step + (on ? " (pixel steps on)" : " (pixel steps off)"));
        probe();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i.getBooleanExtra(EXTRA_FROM_MENU, false)) fromMenu = true;
    }

    @Override protected void onStart() {
        super.onStart();
        worker.execute(() -> {
            try {
                if (GeometrySession.gameFast(gmpf)) {
                    main.post(() -> {
                        TvFocus.toast(this, R.string.game_fast_keystone, false);
                        back();
                    });
                    return;
                }
                session.open();
            } catch (Exception e) {
                Log.w(Unit.TAG, "corner session open: " + e);
            }
        });
    }

    @Override protected void onStop() {
        worker.execute(this::sessionClose);
        super.onStop();
    }

    @Override protected void onDestroy() {
        worker.execute(this::sessionClose);
        worker.shutdown();
        super.onDestroy();
    }

    private void sessionClose() {
        try {
            session.close();
        } catch (Exception e) {
            Log.w(Unit.TAG, "corner session close: " + e);
        }
        released();
    }

    /** Stock isFirst: the first key DOWN that is not BACK sends 185(true, 0), once per session. */
    private void sessionKey() {
        try {
            session.key();
        } catch (Exception e) {
            Log.w(Unit.TAG, "corner session key: " + e);
        }
    }

    /**
     * The remote's menu key (org.lumen.menu.KeyTools): a held gear is the stock MENU, the corner reset; a short gear
     * shows or hides the test chart (OK stays the stock next corner).
     */
    @Override
    public void onMenuKey(boolean held) {
        if (held) reset();
        else toggleChart();
    }

    /** The short gear: the test chart (the model's focus chart, FocusChart.geometry) under the corners, on / off. */
    private void toggleChart() {
        boolean on = chart.getVisibility() != View.VISIBLE;
        chart.setVisibility(on ? View.VISIBLE : View.GONE);
        view.setPage(!on);
        Log.i(FocusChart.TAG, "test chart " + (on ? "on" : "off") + " (corners)");
    }

    /** Stock setCorrectKeystoneReset + onKeyEnter(false): all corners back to the default, same corner focused. */
    private void reset() {
        if (!busy.compareAndSet(false, true)) return;
        worker.execute(this::sessionKey);
        worker.execute(() -> {
            try {
                Sequences.cornerReset(hal);
                Log.i(Unit.TAG, "corners reset");
            } catch (Exception ex) {
                Log.w(Unit.TAG, "corner reset: " + ex);
            } finally {
                busy.set(false);
            }
        });
        probe();
    }

    private void probe() {
        final int c = corner;
        final float sx = step.x(), sy = step.y();
        worker.execute(() -> {
            for (Way d : Way.values()) {
                boolean ok;
                try {
                    ok = Sequences.cornerCanMove(hal, c, d, sx, sy);
                } catch (Exception e) {
                    Log.w(Unit.TAG, "corner probe: " + e);
                    ok = false;
                }
                can.put(d, ok);
            }
            main.post(this::render);
        });
    }

    private void render() {
        view.setPixelSteps(step.pixel());
        view.show(corner, Boolean.TRUE.equals(can.get(Way.UP)), Boolean.TRUE.equals(can.get(Way.DOWN)),
                Boolean.TRUE.equals(can.get(Way.LEFT)), Boolean.TRUE.equals(can.get(Way.RIGHT)));
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code != KeyEvent.KEYCODE_BACK && !worker.isShutdown()) worker.execute(this::sessionKey);
        Way d = code == KeyEvent.KEYCODE_DPAD_UP ? Way.UP
                : code == KeyEvent.KEYCODE_DPAD_DOWN ? Way.DOWN
                : code == KeyEvent.KEYCODE_DPAD_LEFT ? Way.LEFT
                : code == KeyEvent.KEYCODE_DPAD_RIGHT ? Way.RIGHT : null;
        if (d != null) {
            if (!busy.compareAndSet(false, true)) return true;
            final int c = corner;
            final float sx = step.x(), sy = step.y();
            worker.execute(() -> {
                try {
                    if (Sequences.cornerMove(hal, c, d, sx, sy) == CornerResult.LIMIT) Log.i(Unit.TAG, "corner " + c + " " + d + ": limit");
                } catch (Exception ex) {
                    Log.w(Unit.TAG, "corner move: " + ex);
                } finally {
                    busy.set(false);
                }
            });
            probe();
            return true;
        }
        if (OkPress.isOk(code)) {                                   // hold OK: pixel steps on / off
            if (okPress.feed(e.getAction(), e.getRepeatCount(), e.getDownTime(), e.getEventTime(), e.isCanceled())
                    == OkPress.HOLD) togglePixel();
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) return true;
        return super.onKeyDown(code, e);
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (OkPress.isOk(code)) {                                   // OK released short: the next corner
            if (okPress.feed(e.getAction(), e.getRepeatCount(), e.getDownTime(), e.getEventTime(), e.isCanceled())
                    == OkPress.SHORT) {
                corner = Keystone.next(corner);
                probe();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {                         // stock KeyStoneWind: MENU at its UP
            reset();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BACK && !e.isCanceled()) {          // stock: BACK closes at its UP
            back();
            return true;
        }
        return super.onKeyUp(code, e);
    }

    /** Close; back into the menu on the corner row when it was opened from there, else to whatever was below. */
    private void back() {
        if (fromMenu) QuickPanel.show(this, MenuSpec.KEYSTONE);
        finish();
    }
}
