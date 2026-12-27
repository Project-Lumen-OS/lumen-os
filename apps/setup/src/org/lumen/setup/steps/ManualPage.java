// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.setup.R;
import org.lumen.setup.net.WifiAttempt;
import org.lumen.setup.net.WifiUtil;
import org.lumen.setup.ui.Field;
import org.lumen.setup.ui.Ui;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;

/** The page for a network that no scan finds: its name, its security and the password. */
final class ManualPage {
    interface Typed { void network(String ssid, int sec, String password); }

    final LinearLayout view;
    final Field name;
    private final NetworkStep step;
    private final Field password;
    private final TextView error;
    private final Typed typed;
    private int sec;

    ManualPage(NetworkStep step, int security, Typed typed, Runnable cancel) {
        this.step = step;
        this.typed = typed;
        this.sec = security;
        LinearLayout v = view = Ui.vbox(step.ctx());
        TextView t = Ui.text(step.ctx(), Theme.Text.BODY, Ui.TEXT);
        t.setText(step.s(R.string.net_add_manual));
        v.addView(t);
        name = new Field(step.ctx(), step.s(R.string.net_ssid_hint), false);
        v.addView(name, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP_SETUP_LIST));
        PaneRow kind = Ui.row(step.ctx(), 0, step.s(R.string.net_security), null);
        password = new Field(step.ctx(), step.s(R.string.net_password_hint), true);
        Runnable bind = () -> {
            kind.setSecond(step.s(sec == WifiUtil.SEC_OPEN ? R.string.net_security_none : R.string.net_security_wpa));
            password.setVisibility(sec == WifiUtil.SEC_OPEN ? View.GONE : View.VISIBLE);
        };
        kind.setOnClickListener(x -> {
            sec = sec == WifiUtil.SEC_OPEN ? WifiUtil.SEC_PSK : WifiUtil.SEC_OPEN;
            bind.run();
        });
        bind.run();
        v.addView(kind, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_MANUAL));
        v.addView(password, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP));
        error = Ui.text(step.ctx(), Theme.Text.BODY, Ui.ERROR);
        error.setVisibility(View.GONE);
        v.addView(error, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TEXT_GAP_SETUP_LIST));
        LinearLayout btns = Ui.hbox(step.ctx());
        PillButton connect = Ui.button(step.ctx(), step.s(R.string.net_connect), true);
        connect.setOnClickListener(x -> submit());
        PillButton no = Ui.button(step.ctx(), step.s(R.string.action_cancel), false);
        no.setOnClickListener(x -> cancel.run());
        btns.addView(connect);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(Ui.px(Theme.Space.ITEM_GAP_SETUP_MANUAL));
        btns.addView(no, cl);
        v.addView(btns, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_FAILED));
        name.setOnEditorActionListener((tv, id, ev) -> {
            name.hideIme();
            if (sec != WifiUtil.SEC_OPEN) password.requestFocus();
            return true;
        });
        password.setOnEditorActionListener((tv, id, ev) -> {
            password.hideIme();
            submit();
            return true;
        });
    }

    /** This network was tried with a wrong password: both stand here again, the password selected. */
    void wrongPassword(WifiAttempt a) {
        name.setText(a.ssid);
        say(R.string.net_wrong_password);
        password.keepSelected(a.password);
        password.setError(true);
        password.requestFocus();
    }

    private void say(int text) {
        error.setText(step.s(text));
        error.setVisibility(View.VISIBLE);
    }

    private void submit() {
        String ssid = name.getText().toString().trim();
        if (ssid.isEmpty() || ssid.length() > 32) {
            say(R.string.net_ssid_hint);
            name.requestFocus();
            return;
        }
        String pw = sec == WifiUtil.SEC_OPEN ? null : password.getText().toString();
        if (pw != null && !WifiUtil.password(sec, pw)) {
            say(R.string.net_password_short);
            password.requestFocus();
            return;
        }
        name.hideIme();
        typed.network(ssid, sec, pw);
    }
}
