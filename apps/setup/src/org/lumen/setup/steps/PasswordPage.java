// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.R;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.ui.Field;
import org.lumen.setup.ui.Ring;
import org.lumen.setup.ui.Ui;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.theme.Theme;

import java.util.function.Consumer;

/** The page for the password of one network. The left column names the network and the rule (NetworkStep). */
final class PasswordPage {
    /** Design y of the field's caption. */
    private static final int TOP = 330 - 34 - Ring.INSET;

    final LinearLayout view;
    final Field field;
    private final NetworkStep step;
    private final int sec;
    private final Consumer<String> typed;
    private final TextView error;
    private final View errorRow;

    /** {@code error} null = none. After a wrong password {@code before} comes back selected, so typing replaces it. */
    PasswordPage(NetworkStep step, int sec, String errorText, String before, Consumer<String> typed, Runnable other) {
        this.step = step;
        this.sec = sec;
        this.typed = typed;
        LinearLayout v = view = Ui.vbox(step.ctx());
        v.setLayoutParams(Step.pageLp(TOP));
        TextView cap = Ui.text(step.ctx(), Theme.Text.CAPTION, Ui.TEXT3);
        cap.setText(step.s(R.string.net_password_hint));
        cap.setPaddingRelative(Ui.px(Theme.Space.INSET_SETUP_HEADER + Ring.INSET), 0, 0, Ui.px(Theme.Space.TEXT_GAP_SETUP_PASSWORD));
        v.addView(cap);
        field = new Field(step.ctx(), null, true);
        field.keepSelected(before);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.setMarginStart(-Ui.px(Ring.INSET));
        fl.setMarginEnd(-Ui.px(Ring.INSET));
        v.addView(field, fl);
        LinearLayout err = Ui.hbox(step.ctx());
        err.addView(new StateIcon(step.ctx(), R.drawable.lumen_ic_alert, Ui.ERROR), new LinearLayout.LayoutParams(Ui.px(30), Ui.px(30)));
        error = Ui.text(step.ctx(), Theme.Text.BODY_STRONG, Ui.ERROR);
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        el.setMarginStart(Ui.px(Theme.Space.ICON_GAP_SETUP_PASSWORD));
        err.addView(error, el);
        errorRow = err;
        v.addView(err, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP_SETUP_PASSWORD - Ring.INSET));
        say(errorText);
        LinearLayout rows = Ui.vbox(step.ctx());
        PaneRow show = Ui.row(step.ctx(), R.drawable.lumen_ic_visibility, step.s(R.string.net_show_password), null).withSwitch(false);
        show.setOnClickListener(x -> {
            show.setOn(!show.isOn());
            field.setPassword(true, show.isOn());
        });
        rows.addView(show, WifiList.rowLp());
        PaneRow connect = Ui.row(step.ctx(), R.drawable.lumen_ic_wifi, step.s(R.string.net_connect), null);
        connect.setOnClickListener(x -> submit());
        rows.addView(connect, WifiList.rowLp());
        PaneRow back = Ui.row(step.ctx(), R.drawable.lumen_ic_arrow_back, step.s(R.string.net_choose_other), null);
        back.setOnClickListener(x -> other.run());
        rows.addView(back, WifiList.rowLp());
        v.addView(rows, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP));
        field.setOnEditorActionListener((tv, action, ev) -> {
            boolean done = action == EditorInfo.IME_ACTION_DONE || action == EditorInfo.IME_ACTION_GO
                    || ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_UP;
            if (done) submit();
            return done;
        });
    }

    private void say(String text) {
        field.setError(text != null);
        errorRow.setVisibility(text == null ? View.GONE : View.VISIBLE);
        if (text != null) error.setText(text);
    }

    private void submit() {
        String pw = field.getText().toString();
        if (!WifiUtil.password(sec, pw)) {
            say(step.s(R.string.net_password_short));
            field.requestFocus();
            return;
        }
        field.hideIme();
        typed.accept(pw);
    }
}
