// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.TvFocus;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The dialog for a cover that could not be put up ({@link GuardNotice#FAILED}; blank notices live on the cover,
 * {@link CoverActivity}): title, text, one OK button with the focus. Every colour is set here (dark card, light text,
 * the shared button), none comes from the DeviceDefault theme (t13 live: its button was a light fill with an invisible white
 * label). OK / Enter / Back close it from anywhere in the window (a remote press must never depend on where the focus
 * landed).
 */
public final class NoticeActivity extends Activity {
    /** the dialog on screen (main thread only) */
    private static NoticeActivity sShown;

    /** Main thread: close the dialog if it is on screen. */
    static void dismiss() {
        if (sShown != null && !sShown.isFinishing()) sShown.finish();
    }

    @Override protected void onDestroy() {
        if (sShown == this) sShown = null;
        super.onDestroy();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setFinishOnTouchOutside(false);
        int pad = dp(Theme.Space.CARD_PAD_H / 2);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, dp(Theme.Space.PAGE_PAD_V / 2));
        col.setBackground(TvFocus.card(TvFocus.PANEL, dp(Theme.Radius.PANEL_EYE / 2), 0));
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.Color.BLACK_TRANSPARENT));

        TextView title = new TextView(this);
        title.setText(R.string.eye_title);
        title.setTextColor(TvFocus.TITLE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(this, Theme.Text.TITLE_EYE_NOTICE.size));
        title.setTypeface(Ui.font(this, Theme.Text.TITLE_EYE_NOTICE));
        col.addView(title);

        TextView body = new TextView(this);
        body.setText(R.string.eye_failed);
        body.setTextColor(TvFocus.BODY);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(this, Theme.Text.BODY.size));
        body.setLineSpacing(0, Theme.Text.BODY.lineSpacing());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(Theme.Space.TEXT_GAP_EYE / 2);
        col.addView(body, blp);

        PillButton ok = new PillButton(this, LumenTheme.DARK, getText(R.string.eye_ok), PillButton.Role.PRIMARY, PillButton.PAGE);
        ok.setFocusableInTouchMode(true);         // it holds the focus however the window starts
        ok.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(Theme.Space.SECTION_GAP_EYE / 2);
        olp.gravity = Gravity.END;
        col.addView(ok, olp);

        col.setClipChildren(false);
        col.setClipToPadding(false);
        setContentView(col);
        sShown = this;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        getWindow().setLayout(Math.round(dm.widthPixels * 0.55f), ViewGroup.LayoutParams.WRAP_CONTENT);
        ok.requestFocus();
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            finish();
            return true;
        }
        return super.onKeyUp(code, e);
    }

    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
