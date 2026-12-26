// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.eye.EyeMaskView;
import org.lumen.ui.theme.Theme;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A black full-screen window of {@link Cover} with the eye protection window of Lumen OS on it (lumen-eye), without a key
 * hint: no key gives the picture back here. Back is swallowed; the window goes when {@link Cover} wants another one or none.
 * The two kinds differ only in what Android does with the app below, which their themes in the manifest say.
 */
abstract class CoverWindow extends Activity {
    /** main thread only: the newest window of each kind, from onCreate to onDestroy */
    private static final Map<CoverState, CoverWindow> LIVE = new EnumMap<>(CoverState.class);
    /** the kinds on screen as the wanted window: from onStart until it is told to go or stops */
    private static final Set<CoverState> VISIBLE = ConcurrentHashMap.newKeySet();

    private FrameLayout root;
    private String shown;
    private boolean started;

    abstract CoverState kind();

    /** The text of the window, null: black alone. */
    abstract String text();

    static boolean visible(CoverState kind) {
        return VISIBLE.contains(kind);
    }

    /**
     * Main thread: every window does what {@link Cover#wanted} says now. One that is not wanted goes, but not before the
     * wanted one is on screen, so that the picture does not show between the two.
     */
    static void settle() {
        CoverState wanted = Cover.wanted();
        CoverWindow it = LIVE.get(wanted);
        if (it != null) it.show();
        for (CoverWindow w : new ArrayList<>(LIVE.values())) {
            if (w != it && (wanted == CoverState.NONE || visible(wanted))) w.close();
        }
    }

    private void show() {
        String text = text();
        if (!Objects.equals(text, shown)) {
            shown = text;
            root.removeAllViews();
            if (text != null) root.addView(new EyeMaskView(this, getText(R.string.eye_title), text, null));
        }
        root.requestFocus();
        if (started && !isFinishing()) VISIBLE.add(kind());
    }

    private void close() {
        VISIBLE.remove(kind());
        if (!isFinishing()) finish();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        // while it is there the idle time brings no screensaver, which would lie over it
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(Theme.Color.BLACK);
        root.setFocusable(true);
        setContentView(root);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        LIVE.put(kind(), this);
        settle();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        settle();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        settle();
    }

    @Override protected void onResume() {
        super.onResume();
        settle();
    }

    /** Another size of the interface: the eye window is laid out for its width. */
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        shown = null;
        root.removeAllViews();
        settle();
    }

    @Override protected void onStop() {
        started = false;
        if (LIVE.get(kind()) == this) VISIBLE.remove(kind());
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (LIVE.get(kind()) == this) {
            LIVE.remove(kind());
            VISIBLE.remove(kind());
        }
        super.onDestroy();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) return true;
        return super.onKeyDown(code, e);
    }

    @Override public void onBackPressed() {
        // only Cover ends a window, never a key
    }
}
