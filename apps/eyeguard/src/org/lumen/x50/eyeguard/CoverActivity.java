// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The cover of {@link Cover}: a black full-screen window. A blank notice puts one card in its middle
 * ({@link CoverCard}): the title and the notice text once, no button. Back is swallowed; only {@link Cover#hide}
 * closes the cover. visible = between onStart and onStop.
 */
public final class CoverActivity extends Activity {
    private static volatile boolean sVisible;
    /** main thread only */
    private static CoverActivity sShown;
    private static String sText;

    private FrameLayout root;
    private LinearLayout card;
    private TextView body;

    static boolean visible() {
        return sVisible;
    }

    /** Main thread: the card on the cover (text null: none). */
    static void say(String text) {
        sText = text;
        if (sShown != null) sShown.refresh();
    }

    /** Main thread: close the cover if it is up. */
    static void close() {
        if (sShown != null && !sShown.isFinishing()) sShown.finish();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        root = new FrameLayout(this);
        root.setBackgroundColor(Theme.Color.BLACK);
        root.setFocusable(true);

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(Theme.Space.CARD_PAD_H_EYE / 2);
        card.setPadding(pad, dp(Theme.Space.CARD_PAD_V_EYE / 2), pad, dp(Theme.Space.CARD_PAD_V_EYE / 2));
        card.setBackground(TvFocus.card(TvFocus.PANEL, dp(Theme.Radius.PANEL_EYE / 2), 0));

        TextView title = new TextView(this);
        title.setText(R.string.eye_title);
        title.setTextColor(TvFocus.TITLE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(this, Theme.Text.TITLE_EYE_COVER.size));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); // theme: the app ships no Inter
        card.addView(title);

        body = new TextView(this);
        body.setTextColor(TvFocus.BODY);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(this, Theme.Text.BODY.size));
        body.setLineSpacing(0, Theme.Text.BODY.lineSpacing());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(Theme.Space.TEXT_GAP_EYE / 2);
        card.addView(body, blp);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        root.addView(card, new FrameLayout.LayoutParams(Math.round(dm.widthPixels * 0.5f),
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
        sShown = this;
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        refresh();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onStart() {
        super.onStart();
        sVisible = true;
    }

    @Override protected void onStop() {
        sVisible = false;
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (sShown == this) {
            sShown = null;
            sVisible = false;
        }
        super.onDestroy();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) return true;
        return super.onKeyDown(code, e);
    }

    @Override public void onBackPressed() {
        // the blank ends only when human detection is armed again (Guard), never by a key
    }

    /** Main thread: card and text from the static state. */
    private void refresh() {
        if (card == null) return;
        boolean show = CoverCard.card(sText);
        card.setVisibility(show ? View.VISIBLE : View.GONE);
        body.setText(show ? sText : "");
        root.requestFocus();
    }

    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
