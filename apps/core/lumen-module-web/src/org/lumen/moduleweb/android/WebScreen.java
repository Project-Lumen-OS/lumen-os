// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleweb.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import org.lumen.moduleapi.CoreClient;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.qr.QrView;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The short screen of a module with a web page, for the remote: what the projector offers the module (its status
 * lines, read from Lumen Core), the page's address and pairing code with a QR code that opens and pairs it on a phone,
 * and the module's credits. Everything else is done on the page. The address and code texts are this module's
 * ({@code lumen_web_open}, {@code lumen_web_code}, res/values*), the hint how to turn the page on is the module's own
 * ({@code web_off}: it names the module's row); both are looked up by name in the app the module is built into.
 */
public abstract class WebScreen extends Activity {
    private LinearLayout box;
    private Palette palette;

    /** The screen's title. */
    protected abstract String title();

    /** The status lines (off the main thread: they ask Lumen Core). */
    protected abstract List<String> status(ModuleLink core);

    /** Who made the tool, shown at the bottom. */
    protected abstract String credits();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        palette = LumenTheme.palette(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(true);
        scroll.setBackgroundColor(palette.bg);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(Theme.Space.PAGE_PAD_H), px(Theme.Space.PAGE_PAD_V), px(Theme.Space.PAGE_PAD_H),
                px(Theme.Space.PAGE_PAD_V));
        scroll.addView(box);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        show(null, null);
        Thread t = new Thread(() -> {
            List<String> lines = status(new ModuleLink(CoreClient.port(this)));
            String[] page = WebService.page();
            runOnUiThread(() -> show(lines, page));
        }, "lumen-web-screen");
        t.setDaemon(true);
        t.start();
    }

    private void show(List<String> lines, String[] page) {
        box.removeAllViews();
        text(title(), Theme.Text.HEADLINE, palette.text1);
        if (lines != null) for (String l : lines) text(l, Theme.Text.BODY, palette.text2);
        if (page != null) {
            text(string("lumen_web_open"), Theme.Text.SECTION, palette.text1);
            text(page[0], Theme.Text.BODY_STRONG, palette.text1);
            text(string("lumen_web_code", page[1]), Theme.Text.BODY_STRONG, palette.text1);
            QrView qr = new QrView(this, page[0] + "#pair=" + page[1]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(Theme.Size.QR), px(Theme.Size.QR));
            lp.topMargin = px(Theme.Space.SECTION_GAP);
            box.addView(qr, lp);
        } else if (lines != null) {
            text(string("web_off"), Theme.Text.BODY, palette.text2);
        }
        text(credits(), Theme.Text.CAPTION, palette.text3);
    }

    /** One line of the screen in a text role of a full screen page (it follows the user's text size). */
    private void text(String s, TextStyle role, int color) {
        if (s == null || s.isEmpty()) return;
        TextView v = Ui.label(this, s, role, color, Gravity.START);
        v.setPadding(0, px(Theme.Space.LIST_PAD), 0, 0);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        box.addView(v);
    }

    /** A string of the module by name (its own translations), "" when the module has none. */
    protected final String string(String name, Object... args) {
        int id = getResources().getIdentifier(name, "string", getPackageName());
        return id == 0 ? "" : getString(id, args);
    }

    /** A theme size (design px) in real px: the screen sizes by the width, as every Lumen screen ({@link Ui#px}). */
    private int px(int design) {
        return Ui.px(this, design);
    }
}
