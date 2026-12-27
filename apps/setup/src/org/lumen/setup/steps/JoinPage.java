// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.R;
import org.lumen.setup.net.WifiAttempt;
import org.lumen.setup.ui.Ui;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;

/** The page of a network that is being joined: its name, how far it is, and what the user can do. */
final class JoinPage {
    interface Actions {
        void login();

        void withoutInternet();

        void again(WifiAttempt a);

        void other();
    }

    final LinearLayout view;
    private final NetworkStep step;
    private final Actions act;
    private final StateIcon icon;
    private final TextView text;
    private final LinearLayout buttons;
    /** Holds the focus while there is nothing to do but to wait. */
    private PillButton cancel;

    JoinPage(NetworkStep step, WifiAttempt a, Actions act) {
        this.step = step;
        this.act = act;
        LinearLayout v = view = Ui.vbox(step.ctx());
        TextView title = Ui.text(step.ctx(), Theme.Text.BODY_STRONG, Ui.TEXT);
        title.setText(a.ssid);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        v.addView(title);
        LinearLayout row = Ui.hbox(step.ctx());
        icon = new StateIcon(step.ctx(), R.drawable.lumen_ic_progress, Ui.TEXT);
        row.addView(icon, new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40)));
        text = Ui.text(step.ctx(), Theme.Text.BODY_STRONG, Ui.TEXT);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Ui.px(Theme.Space.ICON_GAP));
        row.addView(text, tl);
        v.addView(row, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_FAILED_TOP));
        buttons = Ui.hbox(step.ctx());
        v.addView(buttons, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP));
        phase(a);
    }

    View focus() { return buttons.getChildAt(0); }

    void phase(WifiAttempt a) {
        switch (a.phase()) {
            case CAPTIVE:
                say(R.drawable.lumen_ic_alert, Ui.ERROR, R.string.net_captive);
                choice(R.string.net_captive_open, act::login);
                return;
            case NO_INTERNET:
                say(R.drawable.lumen_ic_alert, Ui.ERROR, R.string.net_no_internet);
                choice(R.string.action_continue, act::withoutInternet);
                return;
            default:
                say(R.drawable.lumen_ic_progress, Ui.TEXT, a.phase() == WifiAttempt.Phase.CHECKING ? R.string.net_checking : R.string.net_connecting);
                if (cancel != null && cancel.getParent() == buttons) return;
                buttons.removeAllViews();
                cancel = Ui.button(step.ctx(), step.s(R.string.action_cancel), false);
                cancel.setOnClickListener(x -> act.other());
                buttons.addView(cancel);
                cancel.requestFocus();
        }
    }

    void joined() {
        say(R.drawable.lumen_ic_check_circle, Ui.OK, R.string.net_ok);
        buttons.removeAllViews();
    }

    void failed(WifiAttempt a) {
        say(R.drawable.lumen_ic_alert, Ui.ERROR, R.string.net_cant_connect);
        choice(R.string.net_try_again, () -> act.again(a));
    }

    private void say(int image, int colour, int words) {
        icon.show(image, colour);
        text.setTextColor(colour);
        text.setText(step.s(words));
    }

    /** One way on, and another network. */
    private void choice(int label, Runnable go) {
        buttons.removeAllViews();
        PillButton on = Ui.button(step.ctx(), step.s(label), true);
        on.setOnClickListener(x -> go.run());
        buttons.addView(on);
        PillButton other = Ui.button(step.ctx(), step.s(R.string.net_choose_other), false);
        other.setOnClickListener(x -> act.other());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(Ui.px(Theme.Space.ITEM_GAP));
        buttons.addView(other, lp);
        on.requestFocus();
    }
}
