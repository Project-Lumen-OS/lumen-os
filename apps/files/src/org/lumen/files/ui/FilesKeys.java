// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.app.Activity;
import android.os.SystemClock;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.EditText;

import org.lumen.ui.page.Ask;

/**
 * The remote in front of Files: a held OK opens the panel of a row, the arrows stay inside a window or panel that is up, and
 * between the strip and the list they go to the card of the place and to the first row. Everything else is Android's own way
 * through the views.
 */
final class FilesKeys {
    /** What the keys do. */
    interface Acts {
        /** A held OK or MENU on a row; {@code row} is what it stands for. */
        void menu(Object row);

        void back();
    }

    private static final long HOLD_MS = ViewConfiguration.getLongPressTimeout();

    private final Activity mScreen;
    private final Sheet mSheet;
    private final Ask mCard;
    private final PlacesStrip mStrip;
    private final FileList mList;
    private final Acts mActs;
    private long mOkAt;
    private boolean mOkHeld;

    FilesKeys(Activity screen, Sheet sheet, Ask card, PlacesStrip strip, FileList list, Acts acts) {
        mScreen = screen;
        mSheet = sheet;
        mCard = card;
        mStrip = strip;
        mList = list;
        mActs = acts;
    }

    /** One event; false when it is for the views. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        if (mCard.shown()) {
            if (k != KeyEvent.KEYCODE_BACK) return trap(e, mCard);
            mCard.dispatchKeyEvent(e);
            if (!mCard.shown()) refocus();
            return true;
        }
        if (mSheet.shown()) {
            if (k != KeyEvent.KEYCODE_BACK) return trap(e, mSheet);
            if (press) {
                mSheet.hide();
                refocus();
            }
            return true;
        }
        View f = mScreen.getCurrentFocus();
        if (f != null) mList.passed(f);
        Object row = f == null ? null : f.getTag();
        if ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) && row != null) {
            ok(e, f, row);
            return true;
        }
        if (k == KeyEvent.KEYCODE_MENU && press) {
            if (row != null) mActs.menu(row);
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            if (press) mActs.back();
            return true;
        }
        return e.getAction() == KeyEvent.ACTION_DOWN && f != null && arrow(k, f);
    }

    /** OK on a row opens it when it comes up, unless it was held. */
    private void ok(KeyEvent e, View f, Object row) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) {
            if (!mOkHeld) f.performClick();
            mOkHeld = false;
        } else if (e.getRepeatCount() == 0) {
            mOkAt = SystemClock.uptimeMillis();
            mOkHeld = false;
        } else if (!mOkHeld && SystemClock.uptimeMillis() - mOkAt >= HOLD_MS) {
            mOkHeld = true;
            mActs.menu(row);
        }
    }

    /** From the strip down to the first row, from the first row up to the card of the place; a row has nothing beside it. */
    private boolean arrow(int k, View f) {
        View to = null;
        if (k == KeyEvent.KEYCODE_DPAD_DOWN && Views.inside(f, mStrip.view)) to = mList.first();
        else if (k == KeyEvent.KEYCODE_DPAD_UP && mList.contains(f) && mList.isFirst(f)) to = mStrip.active();
        if (to != null) {
            to.requestFocus();
            return true;
        }
        return (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) && mList.contains(f);
    }

    /**
     * While a window or the actions panel is up the arrows stay inside it: the next view is looked for in the panel
     * only, nothing there means the key does nothing (Android would move on to the rows behind it). Left and right in
     * a text field move its cursor.
     */
    private boolean trap(KeyEvent e, ViewGroup panel) {
        int dir;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP: dir = View.FOCUS_UP; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dir = View.FOCUS_DOWN; break;
            case KeyEvent.KEYCODE_DPAD_LEFT: dir = View.FOCUS_LEFT; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dir = View.FOCUS_RIGHT; break;
            default: return false;
        }
        View f = mScreen.getCurrentFocus();
        if (f instanceof EditText && (dir == View.FOCUS_LEFT || dir == View.FOCUS_RIGHT)) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        boolean in = f != null && Views.inside(f, panel);
        View next = FocusFinder.getInstance().findNextFocus(panel, in ? f : null, in ? dir : View.FOCUS_DOWN);
        if (next != null) next.requestFocus(in ? dir : View.FOCUS_DOWN);
        return true;
    }

    /** A window or panel is gone: the focus is back on the page. */
    private void refocus() {
        View f = mScreen.getCurrentFocus();
        if (f == null || !f.isShown() || mCard.owns(f) || mSheet.owns(f)) focusRows();
    }

    /** The first row takes the focus, or the card of the place when there is none. */
    void focusRows() {
        focus(mList.first());
    }

    /** The row that had the focus last takes it back. */
    void focusLastRow() {
        focus(mList.back());
        mList.release();
    }

    private void focus(View row) {
        View v = row != null ? row : mStrip.active();
        if (v != null) v.requestFocus();
    }
}
