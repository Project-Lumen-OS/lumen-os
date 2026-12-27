// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.uniformity;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.projector.R;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.model.Unit;
import org.lumen.projector.parts.uniformity.ColorUniformityView.Shown;
import org.lumen.projector.ui.ToolActivity;
import org.lumen.ui.TvFocus;

/**
 * The stock colour uniformity adjustment (keystone page color_uniformity_adjustment: KeyStoneViewModel postAction,
 * ColorUniformityDialog / View / GridView and the color_uniformity_param_dialog float page), from the menu's row:
 *  - on a corrected picture (ColorUniformityEditor.keystoneAdjusted) the stock note comes first: Later closes, Restore
 *    sends the keystone chip reset (setIChipReset = GeometrySequences.iChipReset) and opens the editor;
 *  - a white full-screen grid (4 x 3 or 12 x 9), the chosen cell marked by black corners and a cross, arrows move
 *    around it, OK opens the panel, BACK asks before it closes;
 *  - the panel (at the bottom, at the top when the cell is under it): block size (left / right toggles, asks first
 *    when the mode has data), R, G and B (left / right one step, saved at once), reset current settings (OK).
 * The state and every vendor call are ColorUniformityEditor's, run on its own HAL thread, the drawing
 * ColorUniformityView's.
 */
public final class ColorUniformityActivity extends ToolActivity {
    /** The menu's row to go back to (MenuHost.AndroidSide.open), run once when the editor closes. */
    static Runnable sBack;

    private static final int ROW_MODE = ColorUniformityView.ROW_MODE, ROW_RESET = ColorUniformityView.ROW_RESET, ROWS = ColorUniformityView.ROWS;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler H;

    static {
        HandlerThread t = new HandlerThread("lumen-color-uniformity-hal");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static final UniformityGmpf HAL = new UniformityGmpf();

    private final ColorUniformityEditor editor = new ColorUniformityEditor(HAL);
    private boolean closed;
    private ColorUniformityView view;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Unit.known() || !EyeCover.allows(this, "colour uniformity")) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // the note shows over the menu
        view = new ColorUniformityView(this, editor);
        setContentView(view);
        H.post(() -> {
            boolean adjusted = ColorUniformityEditor.keystoneAdjusted(HAL);
            MAIN.post(() -> {
                if (adjusted) show(Shown.HINT, 0);
                else open();
            });
        });
    }

    @Override protected void onPause() {
        super.onPause();
        if (!isFinishing()) close();                                   // never stays behind another window
    }

    @Override public void onMenuKey(boolean held) { }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.dispatchKeyEvent(e);
            case KeyEvent.KEYCODE_BACK:
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) back();
                return true;
            default:
                if (e.getAction() == KeyEvent.ACTION_DOWN) key(code, e.getRepeatCount());
                return true;
        }
    }

    private void key(int code, int repeat) {
        boolean first = repeat == 0, ok = first && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER);
        int dx = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        int dy = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
        switch (view.shown) {
            case LOADING -> { }
            case HINT, ASK_SWITCH, ASK_EXIT -> {
                if (dx != 0) view.button = dx < 0 ? 0 : 1;
                else if (ok) answer(view.button == 0);
            }
            case GRID -> {
                if (ok) {
                    view.panelRow = ROW_MODE;
                    hal(editor::openPanel);
                } else {
                    editor.move(dx, dy);
                }
            }
            case PANEL -> {
                if (dy != 0) view.panelRow = Math.max(0, Math.min(ROWS - 1, view.panelRow + dy));
                else panelKey(dx, ok, first);
            }
        }
        view.invalidate();
    }

    /** LEFT, RIGHT or OK on the focused row of the panel. */
    private void panelKey(int dx, boolean ok, boolean first) {
        int row = view.panelRow;
        if (row == ROW_RESET) {
            if (ok) hal(editor::resetCurrent);
        } else if (row == ROW_MODE) {
            if (dx != 0 && first) toggleMode();
        } else if (dx != 0) {
            H.post(() -> {
                editor.adjust(row - 1, dx);                             // red, green, blue
                MAIN.post(view::invalidate);
            });
        }
    }

    private void back() {
        switch (view.shown) {
            case LOADING, HINT -> close();
            case GRID -> show(Shown.ASK_EXIT, 0);                       // stock: Confirm has the focus
            case PANEL, ASK_EXIT -> show(Shown.GRID, 0);
            case ASK_SWITCH -> show(Shown.PANEL, view.panelRow);
        }
    }

    /** OK on a button of a question: the first one is Later or Confirm, the second Restore or Cancel. */
    private void answer(boolean first) {
        switch (view.shown) {
            case HINT -> {
                if (first) close();
                else restore();
            }
            case ASK_SWITCH -> {
                if (first) hal(() -> editor.switchMode(ColorUniformity.toggle(editor.mode)));
                else back();
            }
            case ASK_EXIT -> {
                if (first) close();
                else back();
            }
            default -> { }
        }
    }

    private void restore() {
        view.shown = Shown.LOADING;
        H.post(() -> {
            try {
                GeometrySequences.iChipReset(HAL);
            } catch (Exception e) {
                Log.w(Unit.TAG, "colour uniformity keystone reset: " + e);
            }
            MAIN.post(this::open);
        });
    }

    private void toggleMode() {
        H.post(() -> {
            int r = editor.requestMode(ColorUniformity.toggle(editor.mode));
            MAIN.post(() -> {
                if (r == ColorUniformityEditor.CONFIRM) show(Shown.ASK_SWITCH, 0);
                else view.invalidate();
            });
        });
    }

    /** An editor step on the HAL thread, then the panel with the row that is focused by then. */
    private void hal(Runnable step) {
        H.post(() -> {
            step.run();
            MAIN.post(() -> show(Shown.PANEL, view.panelRow));
        });
    }

    private void open() {
        view.shown = Shown.LOADING;
        H.post(() -> {
            boolean ok = editor.open();
            MAIN.post(() -> {
                if (ok) {
                    show(Shown.GRID, 0);
                } else {
                    TvFocus.toast(this, R.string.unavailable, false);
                    close();
                }
            });
        });
    }

    private void show(Shown what, int focus) {
        if (what == Shown.PANEL) view.panelRow = focus;
        else view.button = focus;
        view.shown = what;
        view.invalidate();
    }

    private void close() {
        if (closed) return;
        closed = true;
        Runnable r = sBack;
        sBack = null;
        finish();
        if (r != null) MAIN.post(r);
    }
}
