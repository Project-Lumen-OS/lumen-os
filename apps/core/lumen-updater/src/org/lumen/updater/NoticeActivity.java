// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.privacy.StatisticsConsent;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Space;

/**
 * The one-time statistics notice (Notice): a small card over the home screen with what is sent and two buttons.
 * "OK" has the focus and is also BACK (statistics stay on); "Turn off" turns the shared switch off. Shown once:
 * the choice counts as seen as soon as the card is up, whatever happens next. When it closes, the first send goes
 * right away (Stats.maybeSend checks the switch, so nothing goes after Turn off).
 */
public final class NoticeActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store st = Store.get(this);
        st.setStatsSeen(true);
        st.setNoticeDue(false);

        Ui.init(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.Color.BLACK_SCRIM_UPDATER);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(this, Space.CARD_PAD_H_UPDATER_A);
        card.setPadding(p, Ui.px(this, Space.CARD_PAD_V_UPDATER), p, Ui.px(this, Space.CARD_PAD_V_UPDATER));
        card.setBackground(Ui.round(Ui.SURFACE, Ui.px(this, Theme.Radius.CARD_UPDATER_CARD_A)));

        card.addView(Ui.brand(this), Ui.margins(Ui.wrap(), 0, 0, 0, Ui.px(this, Space.TEXT_GAP_UPDATER_BODY)));
        card.addView(Ui.text(this, getString(R.string.notice_title), Ui.NOTICE_TITLE, Ui.TEXT),
                Ui.margins(Ui.match(), 0, 0, 0, Ui.px(this, Space.SECTION_GAP_UPDATER_MAIN)));
        card.addView(Ui.text(this, getString(R.string.notice_body), Ui.BODY, Ui.TEXT),
                Ui.margins(Ui.match(), 0, 0, 0, Ui.px(this, Space.SECTION_GAP_UPDATER_PROBLEM)));
        card.addView(Ui.text(this, getString(R.string.notice_where, getString(R.string.app_name)), Ui.HINT, Ui.DIM),
                Ui.margins(Ui.match(), 0, 0, 0, Ui.px(this, Space.SECTION_GAP_UPDATER_BOTTOM)));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        TextView ok = Ui.button(this, getString(R.string.notice_ok), PillButton.Role.PRIMARY, 0, v -> finish());
        TextView off = Ui.button(this, getString(R.string.notice_off), PillButton.Role.SECONDARY, 0, v -> {
            if (StatisticsConsent.set(this, false)) finish();
        });
        buttons.addView(ok, Ui.margins(Ui.wrap(), 0, 0, Ui.px(this, Space.ITEM_GAP_UPDATER_BUTTON), 0));
        buttons.addView(off, Ui.wrap());
        card.addView(buttons, Ui.wrap());
        card.setClipChildren(false);
        card.setClipToPadding(false);

        int w = Math.min(Ui.px(this, Theme.Size.UPDATE_NOTICE_W), getResources().getDisplayMetrics().widthPixels - Ui.px(this, Space.EDGE));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(card, lp);
        setContentView(root);
        ok.setFocusableInTouchMode(true);   // focused from the start even in touch mode: OK on the remote = OK
        ok.post(ok::requestFocus);
    }

    /** BACK is OK: statistics stay on. */
    @Override
    public void onBackPressed() {
        finish();
    }

    /** The card is answered (OK, BACK, Turn off, or HOME): the first send goes now, not at the next daily check. */
    @Override
    protected void onDestroy() {
        super.onDestroy();
        Stats.maybeSend(getApplicationContext());
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) finish();   // HOME or another app in front: the notice does not come back
    }
}
