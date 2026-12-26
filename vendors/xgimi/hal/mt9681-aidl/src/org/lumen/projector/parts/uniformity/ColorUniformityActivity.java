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

    private static final int LOADING = ColorUniformityView.LOADING, HINT = ColorUniformityView.HINT,
            GRID = ColorUniformityView.GRID, PANEL = ColorUniformityView.PANEL, ASK_SWITCH = ColorUniformityView.ASK_SWITCH,
            ASK_EXIT = ColorUniformityView.ASK_EXIT;
    private static final int ROW_MODE = 0, ROW_RESET = 4, ROWS = ColorUniformityView.ROWS;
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
                if (adjusted) show(HINT, 0);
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
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        int dx = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        int dy = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
        switch (view.state) {
            case HINT:
            case ASK_SWITCH:
            case ASK_EXIT:
                if (dx != 0) view.button = dx < 0 ? 0 : 1;
                else if (ok && repeat == 0) answer();
                break;
            case GRID:
                if (dx != 0 || dy != 0) editor.move(dx, dy);
                else if (ok && repeat == 0) {
                    H.post(() -> {
                        editor.openPanel();
                        MAIN.post(() -> show(PANEL, 0));
                    });
                    return;
                }
                break;
            case PANEL:
                if (dy != 0) view.panelRow = Math.max(0, Math.min(ROWS - 1, view.panelRow + dy));
                else if (dx != 0 && view.panelRow == ROW_MODE && repeat == 0) toggleMode();
                else if (dx != 0 && view.panelRow > ROW_MODE && view.panelRow < ROW_RESET) {
                    int ch = view.panelRow - 1;
                    H.post(() -> {
                        editor.adjust(ch, dx);
                        MAIN.post(view::invalidate);
                    });
                    return;
                } else if (ok && repeat == 0 && view.panelRow == ROW_RESET) {
                    hal(editor::resetCurrent);
                    return;
                }
                break;
            default:
                return;
        }
        view.invalidate();
    }

    private void back() {
        switch (view.state) {
            case PANEL: show(GRID, 0); break;
            case ASK_SWITCH: show(PANEL, view.panelRow); break;
            case ASK_EXIT: show(GRID, 0); break;
            case GRID: show(ASK_EXIT, 0); break;                        // stock: Confirm has the focus
            default: close();
        }
    }

    /** OK on a dialog button: 0 = the first button (Later / Confirm), 1 = the second (Restore / Cancel). */
    private void answer() {
        if (view.state == HINT) {
            if (view.button == 0) {
                close();
                return;
            }
            view.state = LOADING;
            H.post(() -> {
                try {
                    GeometrySequences.iChipReset(HAL);
                } catch (Exception e) {
                    Log.w(Unit.TAG, "colour uniformity keystone reset: " + e);
                }
                MAIN.post(this::open);
            });
        } else if (view.state == ASK_SWITCH) {
            if (view.button == 0) hal(() -> editor.switchMode(ColorUniformity.toggle(editor.mode)));
            else show(PANEL, view.panelRow);
        } else if (view.state == ASK_EXIT) {
            if (view.button == 0) close();
            else show(GRID, 0);
        }
    }

    private void toggleMode() {
        H.post(() -> {
            int r = editor.requestMode(ColorUniformity.toggle(editor.mode));
            MAIN.post(() -> {
                if (r == ColorUniformityEditor.CONFIRM) show(ASK_SWITCH, 0);
                else view.invalidate();
            });
        });
    }

    /** an editor step on the HAL thread, then the panel again */
    private void hal(Runnable r) {
        H.post(() -> {
            r.run();
            MAIN.post(() -> show(PANEL, view.panelRow));
        });
    }

    private void open() {
        view.state = LOADING;
        H.post(() -> {
            boolean ok = editor.open();
            MAIN.post(() -> {
                if (ok) {
                    show(GRID, 0);
                } else {
                    TvFocus.toast(this, R.string.unavailable, false);
                    close();
                }
            });
        });
    }

    private void show(int s, int focus) {
        if (s == PANEL) view.panelRow = focus;
        else view.button = focus;
        view.state = s;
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
