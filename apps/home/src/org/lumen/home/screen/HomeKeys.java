// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.home.model.FocusMap;
import org.lumen.home.model.KeyPress;
import org.lumen.home.ui.ContextPanel;
import org.lumen.home.ui.DetailsView;
import org.lumen.home.ui.SourceMenu;
import org.lumen.home.ui.Theme;
import org.lumen.ui.KeySound;
import org.lumen.ui.theme.Theme.Motion;

/**
 * The remote in front of Home: what is on top takes the key (the side panel, the film card, the source list, else the
 * page), OK acts when it comes up, a held OK opens the menu, a release acts only where its press went down
 * ({@link KeyPress}), and a held arrow goes at the pace of the animations.
 */
public final class HomeKeys {
    /** What the keys do on the page itself. */
    public interface Page {
        /** OK on what has the focus. */
        void open();

        /** A held OK or MENU. */
        void menu();

        /** The input key. */
        void sources();

        /** An arrow or BACK: a direction of {@link FocusMap}, with the key it came from. */
        void go(int dir, int key);
    }

    private static final long HOLD_MS = 600;
    /**
     * Settings.Secure of lumen-remote KeyHook.OK_HOLD: 1 while a developer card (signal, sensors) is on screen. Then a
     * held OK belongs to the card (it opens its full panel), never to Home's tile menu.
     */
    private static final String CARD_OK_HOLD = "lumen_card_ok_hold";

    private final View mWindow;
    private final Handler mMain;
    private final ContextPanel mPanel;
    private final DetailsView mDetails;
    private final SourceMenu mSources;
    private final Page mPage;
    private final KeyPress mPress = new KeyPress();
    private boolean mOkDown, mOkHeld;
    private int mOks;
    private long mLastArrow;
    private final Runnable mHold = this::hold;

    /** {@code window}: the view of Home's window, which plays the sounds and knows the reading direction. */
    public HomeKeys(View window, Handler main, ContextPanel panel, DetailsView details, SourceMenu sources, Page page) {
        mWindow = window;
        mMain = main;
        mPanel = panel;
        mDetails = details;
        mSources = sources;
        mPage = page;
    }

    /** What takes the keys now: a layer of {@link KeyPress}. */
    public int layer() {
        if (mPanel.isOpen()) return KeyPress.PANEL;
        if (mDetails.isOpen()) return KeyPress.DETAILS;
        if (mSources.isOpen()) return KeyPress.SOURCE;
        return KeyPress.HOME;
    }

    /** OK presses that went down in Home's window (dump: a press that went down elsewhere is not counted). */
    public int oks() {
        return mOks;
    }

    /** One event; false when it is for the window's own views. */
    public boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (actsOnRelease(code) && !mine(e, code, down)) return true;
        int dir = direction(code);
        switch (layer()) {
            case KeyPress.PANEL:
                // the panel's own text field (a folder name) takes OK and typing itself, everything else is the panel's
                return mPanel.onKey(code, e);
            case KeyPress.DETAILS:
                if (down && (dir == FocusMap.LEFT || dir == FocusMap.RIGHT)) mDetails.key(dir == FocusMap.RIGHT);
                else if (!down && ok(code)) {
                    KeySound.click(mWindow);
                    mDetails.act();
                } else if (!down && dir == FocusMap.BACK) mDetails.close();
                return true;
            case KeyPress.SOURCE:
                if (down && (dir == FocusMap.UP || dir == FocusMap.DOWN)) mSources.key(dir == FocusMap.UP ? 0 : 1);
                else if (!down && ok(code)) {
                    KeySound.click(mWindow);
                    mSources.pick();
                } else if (!down && (dir == FocusMap.BACK || dir == FocusMap.LEFT)) mSources.close();
                return true;
            default:
                return page(e, code, dir, down);
        }
    }

    /**
     * A release acts only on the layer that saw its press go down: not after a panel row that closed the panel (a confirm, a
     * folder name, Move), nor in a Home built anew, nor after another window took the press and closed.
     */
    private boolean mine(KeyEvent e, int code, boolean down) {
        if (down && e.getRepeatCount() == 0) {
            mPress.down(code, e.getDownTime(), layer());
            if (ok(code)) mOks++;
            return true;
        }
        if (down) return mPress.held(code, e.getDownTime());   // else held since another window
        if (mPress.upActs(code, e.getDownTime(), layer())) return true;
        if (ok(code)) release();
        return false;
    }

    private boolean page(KeyEvent e, int code, int dir, boolean down) {
        if (code == KeyEvent.KEYCODE_TV_INPUT) {
            if (!down) mPage.sources();
            return true;
        }
        if (ok(code)) {
            if (down && e.getRepeatCount() == 0) {
                mOkDown = true;
                mOkHeld = false;
                mMain.postDelayed(mHold, HOLD_MS);
            } else if (!down) {
                boolean held = mOkHeld;
                release();
                if (!held && !e.isCanceled()) {             // cancelled: a window above took the press
                    KeySound.click(mWindow);
                    mPage.open();
                }
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            if (!down) mPage.menu();
            return true;
        }
        if (dir < 0) return false;
        if (dir == FocusMap.BACK ? down : !down) return true; // BACK acts on release, arrows on press
        long now = SystemClock.uptimeMillis();
        if (e.getRepeatCount() > 0 && now - mLastArrow < Motion.KEY_REPEAT) return true;
        mLastArrow = now;
        mPage.go(dir, code);
        return true;
    }

    private void hold() {
        if (!mOkDown || mOkHeld) return;
        mOkHeld = true;
        if (!cardHoldsOk()) mPage.menu();
    }

    /** The OK press is over: no held OK and no menu still to come. */
    public void release() {
        mMain.removeCallbacks(mHold);
        mOkDown = false;
        mOkHeld = false;
    }

    private boolean cardHoldsOk() {
        try {
            return Settings.Secure.getInt(mWindow.getContext().getContentResolver(), CARD_OK_HOLD, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ which key is what

    /** OK of a remote, Enter of a keyboard, A of a gamepad. */
    public static boolean ok(int key) {
        return KeySound.isOk(key) || key == KeyEvent.KEYCODE_BUTTON_A;
    }

    /** Keys that act when they come up: their release needs a press that this window saw. */
    private static boolean actsOnRelease(int key) {
        return ok(key) || key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE || key == KeyEvent.KEYCODE_MENU
                || key == KeyEvent.KEYCODE_TV_INPUT;
    }

    /** The {@link FocusMap} direction of a key, -1 for none; FocusMap moves in reading order, so LEFT and RIGHT swap in a right-to-left layout. */
    private int direction(int key) {
        boolean rtl = Theme.rtl(mWindow);
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP: return FocusMap.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return FocusMap.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return rtl ? FocusMap.RIGHT : FocusMap.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return rtl ? FocusMap.LEFT : FocusMap.RIGHT;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE: return FocusMap.BACK;
            default: return -1;
        }
    }
}
