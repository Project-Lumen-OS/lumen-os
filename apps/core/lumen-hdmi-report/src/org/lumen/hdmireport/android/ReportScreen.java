// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport.android;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.TimeZone;

import org.lumen.hdmireport.HdmiReport;
import org.lumen.hdmireport.Texts;
import org.lumen.hdmireport.Upload;
import org.lumen.moduleapi.CoreClient;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.privacy.NoContact;
import org.lumen.qr.QrView;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;
import org.lumen.ui.theme.ThemeColor;

/**
 * "Send EDID and CEC logs for analysis" on the projector (the module's menu row): the user's description and Send on
 * top, then every value that goes, as {@link HdmiReport#lines} lists it from the very report Send sends (read from
 * Lumen Core when the screen opens; Send never reads again). Nothing leaves before the press. While "No contact with
 * Lumen servers" is on, Send is off and the reason shows. After the send: the report's code and a QR code of the bot
 * link (it carries the status token: only whoever holds it sees the status).
 */
public class ReportScreen extends Activity {
    private LinearLayout top, list;
    private Palette palette;
    private Texts texts;
    private EditText note;
    private Button send;
    private TextView state;
    private volatile HdmiReport report;
    private volatile boolean busy;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        palette = LumenTheme.palette(this);
        texts = HdmiReports.texts(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(palette.bg);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(Theme.Space.PAGE_PAD_H), px(Theme.Space.PAGE_PAD_V), px(Theme.Space.PAGE_PAD_H),
                px(Theme.Space.PAGE_PAD_V));
        scroll.addView(box);
        top = column(box);
        list = column(box);
        label(top, texts.get(Texts.TITLE), Theme.Text.HEADLINE, palette.text1);
        label(top, texts.get(Texts.INTRO), Theme.Text.BODY, palette.text2);
        note = new EditText(this);
        note.setHint(texts.get(Texts.NOTE_HINT));
        note.setFilters(new InputFilter[] {new InputFilter.LengthFilter(HdmiReport.MAX_NOTE)});
        Ui.text(note, Theme.Text.BODY, palette.text1);
        note.setHintTextColor(palette.text3);
        top.addView(note, wide());
        send = new Button(this);
        send.setText(texts.get(Texts.SEND));
        TvFocus.button(send);
        send.setEnabled(false);
        send.setOnClickListener(v -> send());
        top.addView(send, wrap());
        state = label(top, "", Theme.Text.BODY_STRONG, palette.text1);
        setContentView(scroll);
        note.requestFocus();
    }

    @Override protected void onStart() {
        super.onStart();
        if (report != null) return;                              // the report on screen is the one Send sends
        Thread t = new Thread(() -> {
            boolean cut = NoContact.on(this);
            HdmiReport r = cut ? null : HdmiReports.take(new ModuleLink(CoreClient.port(this)));
            runOnUiThread(() -> shown(r, cut));
        }, "lumen-hdmi-report");
        t.setDaemon(true);
        t.start();
    }

    private void shown(HdmiReport r, boolean cut) {
        if (isFinishing() || isDestroyed()) return;
        report = r;
        list.removeAllViews();
        if (cut || r == null) {
            state.setText(texts.get(Texts.NO_CONTACT));
            return;
        }
        for (HdmiReport.Line l : r.lines(TimeZone.getDefault())) {
            boolean raw = Texts.RAW.equals(l.key);
            TextView v = label(list, Texts.render(texts, l), raw ? Theme.Text.CAPTION : Theme.Text.BODY, raw ? palette.text2 : palette.text1);
            if (raw) v.setTypeface(Typeface.MONOSPACE); // theme: EDID bytes and CEC frames keep the fixed-width face
        }
        send.setEnabled(r.sendable());
        if (!r.sendable()) state.setText(texts.get(Texts.NOTHING));
    }

    private void send() {
        HdmiReport r = report;
        if (r == null || busy || !r.sendable()) return;
        busy = true;
        send.setEnabled(false);
        state.setText(texts.get(Texts.SENDING));
        String body = r.withNote(note.getText().toString()).json();
        Thread t = new Thread(() -> {
            Upload.Result res = null;
            String why = null;
            try {
                res = HdmiReports.send(this, body);
            } catch (Upload.Failure f) {
                why = f.why;
            }
            Upload.Result done = res;
            String failed = why;
            runOnUiThread(() -> sent(done, failed));
        }, "lumen-hdmi-report-send");
        t.setDaemon(true);
        t.start();
    }

    private void sent(Upload.Result res, String why) {
        if (isFinishing() || isDestroyed()) return;
        busy = false;
        if (res == null) {
            state.setText(Upload.Failure.NO_CONTACT.equals(why) ? texts.get(Texts.NO_CONTACT) : texts.get(Texts.FAILED, why));
            send.setEnabled(!Upload.Failure.NO_CONTACT.equals(why));
            return;
        }
        top.removeView(note);
        top.removeView(send);
        state.setText(texts.get(Texts.SENT, res.code));
        if (!res.link.isEmpty()) {
            label(top, texts.get(Texts.STATUS), Theme.Text.BODY, palette.text2);
            QrView qr = new QrView(this, res.link);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(Theme.Size.QR), px(Theme.Size.QR));
            lp.topMargin = px(Theme.Space.SECTION_GAP);
            top.addView(qr, lp);
            qr.setFocusable(true);
            qr.requestFocus();
        }
    }

    private LinearLayout column(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        parent.addView(c, wide());
        return c;
    }

    /** One line in a text role of a full screen page (it follows the user's text size). */
    private TextView label(LinearLayout into, String s, TextStyle role, @ThemeColor int color) {
        TextView v = Ui.label(this, s, role, color, Gravity.START);
        v.setPadding(0, px(Theme.Space.LIST_PAD), 0, 0);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        into.addView(v);
        return v;
    }

    private static LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams wrap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(Theme.Space.SECTION_GAP);
        return lp;
    }

    /** A theme size (design px) in real px: the screen sizes by the width, as every Lumen screen ({@link Ui#px}). */
    private int px(int design) {
        return Ui.px(this, design);
    }
}
