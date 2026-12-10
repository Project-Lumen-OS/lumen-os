// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.lumen.icons.IconSpan;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Overlays;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The window of {@link PlugTip}, as the stock HDMITipWindowManager adds it: a full screen transparent app overlay
 * (TYPE_APPLICATION_OVERLAY) with the tip at the bottom centre (stock dialog_hdmi_tip_v2: bottom | centre, a toast
 * frame, white text, the Back key drawn where the text has '@'). While the tip is up the window takes the keys
 * (stock FLAG_ALT_FOCUSABLE_IM, focusable); the cancel card's window does not (stock FLAG_NOT_FOCUSABLE), so the keys go
 * back to the screen below. Before the tip, the open Lumen menus close (stock MiddleWareUtils.sendXgimiMenuHide: the
 * XGIMI menus' com.xgimi.menu.mutex; Lumen's panels close on ACTION_CLOSE_SYSTEM_DIALOGS). Look: the theme of the
 * viewer's cards (BrandCard). Main thread.
 */
final class PlugTipWindow implements PlugTip.Out {
    private static final String TAG = "LumenPlugTip";
    static final String TITLE = "LumenPlugTip";
    /** The reason of our own close-system-dialogs broadcast (the tip itself only reacts to HOME and recent apps). */
    static final String REASON_MENU_HIDE = "lumen_plug_tip";
    private static final TextStyle TEXT = Theme.Text.BODY_STRONG;
    /** Widest text line (design px): a long custom input name wraps. */
    private static final int TEXT_MAX_W = 1440;
    /**
     * The Back arrow's inset in its key box (fraction per side): IconSpan.key sizes its box for the key arrows, which
     * fill about 0.4 of it; the full Material arrow would cover the spaces around it, so it is drawn at 0.6.
     */
    private static final float BACK_KEY_INSET = 0.2f;   // theme: icon geometry, the Material arrow against the key box

    private static PlugTipWindow sInstance;

    private final Context mApp;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final PlugTip mTip = new PlugTip(this);
    private final Runnable mTimer = () -> Safe.run(TAG, "timer", mTip::onTimer);
    private Switcher mSwitcher;
    private Root mRoot;
    private TextView mText;
    private WindowManager.LayoutParams mLp;
    private boolean mAdded;
    private BroadcastReceiver mClose;

    /** Opens the input when the tip's time is up (HdmiWatcher: every switch rule again). */
    interface Switcher {
        void switchTo(String inputId);
    }

    private PlugTipWindow(Context app) {
        mApp = app.getApplicationContext();
    }

    static PlugTipWindow get(Context c) {
        if (sInstance == null) sInstance = new PlugTipWindow(c);
        return sInstance;
    }

    PlugTip tip() { return mTip; }

    /** The plug of {@code inputId} may switch: the tip, then {@code s} 3 s later unless cancelled. */
    void show(String inputId, Switcher s) {
        mSwitcher = s;
        hideMenus();
        mTip.show(inputId, HdmiInputs.labelOf(mApp, inputId));
    }

    // ------------------------------------------------------------------ PlugTip.Out

    @Override
    public void tip(String name) {
        ensureViews();
        String raw = mApp.getString(R.string.plug_tip_switch, name);
        mText.setText(withBackKey(raw));
        mLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        attach();
        mRoot.requestFocus();
        mText.announceForAccessibility(mText.getText());
    }

    @Override
    public void cancelled() {
        ensureViews();
        mText.setText(R.string.plug_tip_cancelled);
        mLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        attach();
    }

    @Override
    public void hide() {
        if (mAdded) {
            try {
                mApp.getSystemService(WindowManager.class).removeView(mRoot);
            } catch (Throwable t) {
                Log.w(TAG, "remove: " + t);
            }
            mAdded = false;
        }
        unregisterClose();
    }

    @Override
    public void post(long ms) {
        mMain.removeCallbacks(mTimer);
        mMain.postDelayed(mTimer, ms);
    }

    @Override
    public void unpost() {
        mMain.removeCallbacks(mTimer);
    }

    @Override
    public void switchTo(String inputId) {
        Switcher s = mSwitcher;
        if (s != null) s.switchTo(inputId);
    }

    @Override
    public void log(String line) {
        Log.i(TAG, line);
    }

    // ------------------------------------------------------------------ window

    /** The full screen root: Back goes to the tip, every other key is left unhandled (stock HDMITipView). */
    private final class Root extends FrameLayout {
        Root(Context c) {
            super(c);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            boolean[] used = {false};
            Safe.run(TAG, "key", () -> used[0] = mTip.onKey(e.getKeyCode(),
                    e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount()));
            return used[0] || super.dispatchKeyEvent(e);
        }
    }

    private void ensureViews() {
        if (mRoot != null) return;
        Context c = mApp;
        mRoot = new Root(c);
        mText = new TextView(c);
        Ui.textSp(mText, TEXT, Theme.Color.WHITE);
        mText.setGravity(Gravity.CENTER);
        mText.setMaxWidth(Ui.px(c, TEXT_MAX_W));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Palette.alpha(LumenTheme.DARK.bg, Theme.Alpha.CARD_OVER_VIDEO_INPUT));
        bg.setCornerRadius(Ui.pxf(c, Theme.Radius.CARD_INPUT));
        mText.setBackground(bg);
        int h = Ui.px(c, Theme.Space.PAGE_PAD_H_INPUT), v = Ui.px(c, Theme.Space.PAGE_PAD_V_INPUT);
        mText.setPaddingRelative(h, v, h, v);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tl.bottomMargin = Ui.px(c, Theme.Space.TEXT_GAP_INPUT);
        mRoot.addView(mText, tl);
        mLp = Overlays.panel(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        mLp.gravity = Gravity.CENTER;
        mLp.windowAnimations = android.R.style.Animation_Toast;
        mLp.setTitle(TITLE);
    }

    private void attach() {
        WindowManager wm = mApp.getSystemService(WindowManager.class);
        try {
            if (mAdded) {
                wm.updateViewLayout(mRoot, mLp);
            } else {
                wm.addView(mRoot, mLp);
                mAdded = true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "window: " + t);
        }
        registerClose();
    }

    /** The stock text with the Back key drawn at its '@' (the strings keep the '@', every language). */
    private CharSequence withBackKey(String raw) {
        int at = raw.indexOf('@');
        if (at < 0) return raw;
        SpannableString s = new SpannableString(raw);
        s.setSpan(IconSpan.key(new InsetDrawable(mApp.getDrawable(R.drawable.lumen_ic_arrow_back), BACK_KEY_INSET)),
                at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    // ------------------------------------------------------------------ HOME / recent apps, menus

    private void registerClose() {
        if (mClose != null) return;
        mClose = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                Safe.run(TAG, "close system dialogs",
                        () -> mTip.onCloseSystemDialogs(intent == null ? null : intent.getStringExtra("reason")));
            }
        };
        try {
            mApp.registerReceiver(mClose, new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS), null, mMain,
                    Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "close receiver: " + t);
            mClose = null;
        }
    }

    private void unregisterClose() {
        BroadcastReceiver r = mClose;
        mClose = null;
        if (r == null) return;
        try {
            mApp.unregisterReceiver(r);
        } catch (Throwable t) {
            Log.w(TAG, "close receiver off: " + t);
        }
    }

    /** Stock sendXgimiMenuHide before the tip: the Lumen menus and panels close. */
    private void hideMenus() {
        try {
            mApp.sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).putExtra("reason", REASON_MENU_HIDE));
        } catch (Throwable t) {
            Log.w(TAG, "menu hide: " + t);
        }
    }
}
