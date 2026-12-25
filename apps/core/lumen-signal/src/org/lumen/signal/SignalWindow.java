// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static org.lumen.signal.OverlayWindow.HINT;
import static org.lumen.signal.OverlayWindow.LABEL;
import static org.lumen.signal.OverlayWindow.RADIUS;
import static org.lumen.signal.OverlayWindow.ROW_H;
import static org.lumen.signal.OverlayWindow.SECTION;
import static org.lumen.signal.OverlayWindow.SMALL;
import static org.lumen.signal.OverlayWindow.TITLE;
import static org.lumen.signal.OverlayWindow.VALUE;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.projector.R;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.TextStyle;

/**
 * What the signal panel shows in its overlay window (OverlayWindow: the window, its keys and the one key rule are
 * shared with the sensor card and the diagnostics sheet): the small card top right, or the full panel on the right
 * side (BACK closes or folds a panel opened by holding OK, OK switches the option row, up and down scroll a long
 * list). Places are SignalPlace's (title safe, below an app's header), sizes are design px at 1920x1080 scaled to the
 * screen, colours the shared Lumen 2.0 palette (SignalLook).
 */
final class SignalWindow {
    /** Type of the small card (design px): small and calm, 2026-11-18. */
    private static final TextStyle CARD_PORT = Theme.Text.MENU_CAPTION, CARD_BIG = Theme.Text.TITLE,
            CHIP = Theme.Text.MENU_CHIP, CARD_LINE = Theme.Text.MENU_VALUE,
            CARD_LABEL = Theme.Text.MENU_CAPTION;
    private static final int CHIP_H = 30, CARD_ROW_H = 28;

    private final Context c;
    private final OverlayWindow w;

    SignalWindow(Context c, OverlayWindow.Keys keys) {
        this.c = c;
        this.w = new OverlayWindow(c, "LumenSignal", 220, keys);
    }

    boolean shown() { return w.shown(); }

    /** BACK held on the small card: it takes the keys and {@code gone} runs on the press's release (CardKeys). */
    void takeKeys(Runnable gone) { w.takeKeys(gone); }

    /** The full panel has the keys: OK is the panel's (CardHold), else the focused window's. */
    boolean hasKeys() { return w.hasKeys(); }

    void hide() { w.hide(); }

    /**
     * Draws {@code s} in the look of {@code mode} (a new window when the look changes): {@code pinned} the pin mark on
     * the small card (the option keeps it on screen), {@code held} a full panel opened by holding OK (BACK folds it
     * back).
     */
    void show(PanelMode mode, SignalSheet s, boolean popupOn, boolean pinned, boolean held) {
        w.show(mode, () -> {
            SignalLook look = w.look();
            return mode == PanelMode.DETAIL ? sheet(s, look, popupOn, held) : card(s, look, pinned);
        }, () -> show(mode, s, popupOn, pinned, held));
    }

    // ------------------------------------------------------------------ the small card (design A1 / A3, smaller)

    private View card(SignalSheet s, SignalLook look, boolean pinned) {
        LinearLayout box = w.column(look);
        box.setPadding(w.d(Theme.Space.MENU_CARD_PAD_H), w.d(Theme.Space.MENU_CARD_PAD_V), w.d(Theme.Space.MENU_CARD_PAD_H), w.d(Theme.Space.MENU_CARD_PAD_V));
        LinearLayout top = w.iconLine(R.drawable.lumen_ic_hdmi, s.port, CARD_PORT, look.mute, look.mute);
        if (pinned) top.addView(w.icon(R.drawable.lumen_ic_pin, CARD_PORT.size + 4, look.mute));   // kept on screen
        box.addView(top);
        if (s.big != null) {
            TextView big = w.text(s.big, CARD_BIG, look.ink);
            big.setSingleLine(true);
            box.addView(big, w.margins(0, 10, 0, 12));
        }
        for (SignalSheet.Row r : s.cardRows) box.addView(cardRow(r, look), w.fill(0, 0));
        if (s.judder == Judder.JUDDER) box.addView(status(s, look), w.fill(12, 0));
        box.addView(w.cardHint(look), w.margins(0, 14, 0, 0));
        return box;
    }

    // ------------------------------------------------------------------ the full panel (design A2 / A4, smaller)

    private View sheet(SignalSheet s, SignalLook look, boolean popupOn, boolean held) {
        SignalText.Words t = SignalPanel.words(c);
        LinearLayout box = w.column(look);
        box.setPadding(w.d(Theme.Space.MENU_CARD_PAD_H_OVERLAY_SHEET), w.d(Theme.Space.MENU_CARD_PAD_V_OVERLAY_BOX), w.d(Theme.Space.MENU_CARD_PAD_H_OVERLAY_SHEET), w.d(Theme.Space.MENU_CARD_PAD_V_OVERLAY_SHEET));
        box.addView(w.text(t.get(SignalText.TITLE), TITLE, look.ink));
        box.addView(w.text(s.port, LABEL, look.mute), w.margins(0, 2, 0, 0));
        if (!s.chips.isEmpty()) box.addView(chips(s, look), w.fill(12, 0));
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        for (SignalSheet.Row r : s.rows) list.addView(r.section ? section(r, look) : row(r, look),
                r.section ? w.fill(14, 2) : w.fill(0, 0));
        box.addView(w.scroll(list), OverlayWindow.rest());
        box.addView(popupRow(t, look, popupOn), w.fill(12, 10));
        box.addView(held ? w.hints(look, new int[] {R.drawable.lumen_ic_arrow_back}, new String[] {t.get(SignalText.HINT_FOLD)})
                : w.hints(look, new int[] {R.drawable.lumen_ic_info, R.drawable.lumen_ic_arrow_back},
                        new String[] {t.get(SignalText.HINT_HIDE), t.get(SignalText.HINT_CLOSE)}));
        return box;
    }

    private View section(SignalSheet.Row r, SignalLook look) {
        int icon = SignalText.SEC_INPUT.equals(r.key) ? R.drawable.lumen_ic_input
                : SignalText.SEC_SOUND.equals(r.key) ? R.drawable.lumen_ic_volume : R.drawable.lumen_ic_keystone;
        LinearLayout l = w.iconLine(icon, r.label.toUpperCase(c.getResources().getConfiguration().getLocales().get(0)),
                SECTION, look.mute, look.mute);
        return l;
    }

    private View row(SignalSheet.Row r, SignalLook look) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(w.d(ROW_H));
        l.setPadding(0, w.d(Theme.Space.MENU_ROW_PAD_V), 0, w.d(Theme.Space.MENU_ROW_PAD_V));
        l.addView(w.text(r.label, LABEL, look.mute), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (r.small != null) l.addView(w.text(r.small, SMALL, look.mute), w.margins(8, 0, 8, 0));
        l.addView(w.text(r.value, VALUE, look.tone(r.tone)));
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(l);
        View line = new View(c);
        line.setBackgroundColor(look.line);
        wrap.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, w.d(1))));
        return wrap;
    }

    /** One line of the small card: the label left, quiet; the value right (the setting small before it). */
    private View cardRow(SignalSheet.Row r, SignalLook look) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(w.d(CARD_ROW_H));
        l.addView(w.text(r.label, CARD_LABEL, look.mute), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (r.small != null) l.addView(w.text(r.small, CARD_LABEL, look.mute), w.margins(8, 0, 10, 0));
        l.addView(w.text(r.value, CARD_LINE, look.tone(r.tone)));
        return l;
    }

    private View popupRow(SignalText.Words t, SignalLook look, boolean on) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPaddingRelative(w.d(Theme.Space.MENU_ROW_PAD_H_OVERLAY_POPUP_ROW_START), w.d(Theme.Space.MENU_ROW_PAD_V_OVERLAY), w.d(Theme.Space.MENU_ROW_PAD_H_OVERLAY_POPUP_ROW), w.d(Theme.Space.MENU_ROW_PAD_V_OVERLAY));
        l.setBackground(w.round(look.chip, 14));
        l.addView(w.text(t.get(SignalText.POPUP_ROW), OverlayWindow.LABEL, look.ink),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView key = w.text("OK", OverlayWindow.KEY, look.ink);
        key.setGravity(Gravity.CENTER);
        key.setBackground(w.round(look.key, 15));
        key.setPadding(w.d(Theme.Space.MENU_CHIP_PAD_H), 0, w.d(Theme.Space.MENU_CHIP_PAD_H), 0);
        l.addView(key, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, w.d(30)));
        ImageView sw = w.icon(on ? R.drawable.lumen_ic_toggle_on : R.drawable.lumen_ic_toggle_off, 36, on ? look.accent : look.mute);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w.d(36), w.d(36));
        lp.setMarginStart(w.d(Theme.Space.MENU_ICON_GAP_OVERLAY));
        l.addView(sw, lp);
        return l;
    }

    /** The badges, wrapped onto a second line when they do not fit (never cut). */
    private View chips(SignalSheet s, SignalLook look) {
        Flow l = new Flow(c, w.d(Theme.Space.MENU_ITEM_GAP_OVERLAY_CHIPS));
        for (SignalSheet.Chip ch : s.chips) {
            TextView t = w.text(ch.text, CHIP, ch.accent ? look.onAccent : look.chipInk);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(w.d(Theme.Space.MENU_CARD_PAD_H_OVERLAY_CHIPS), 0, w.d(Theme.Space.MENU_CARD_PAD_H_OVERLAY_CHIPS), 0);
            t.setBackground(w.round(ch.accent ? look.accent : look.chip, CHIP_H / 2));
            l.addView(t, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, w.d(CHIP_H)));
        }
        return l;
    }

    private View status(SignalSheet s, SignalLook look) {
        boolean ok = s.judder == Judder.SMOOTH;
        LinearLayout l = w.iconLine(ok ? R.drawable.lumen_ic_check_circle : R.drawable.lumen_ic_warning, s.verdict, CARD_LINE,
                look.ink, ok ? look.ok : look.warn);
        l.setGravity(ok ? Gravity.CENTER_VERTICAL : Gravity.TOP);
        l.setPadding(w.d(Theme.Space.MENU_CARD_PAD_H_OVERLAY_CHIPS), w.d(Theme.Space.MENU_CARD_PAD_V_OVERLAY_STATUS), w.d(Theme.Space.MENU_CARD_PAD_H_OVERLAY_CHIPS), w.d(Theme.Space.MENU_CARD_PAD_V_OVERLAY_STATUS));
        l.setBackground(w.round(ok ? look.okBg : look.warnBg, 12));
        return l;
    }

    /** Children in the reading direction, a new line when the next one does not fit; {@code gap} between them and the lines. */
    private static final class Flow extends ViewGroup {
        private final int gap;

        Flow(Context c, int gap) {
            super(c);
            this.gap = gap;
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int max = MeasureSpec.getSize(wSpec), x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                ch.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(ch.getLayoutParams().height, MeasureSpec.EXACTLY));
                if (x > 0 && x + ch.getMeasuredWidth() > max) {
                    x = 0;
                    y += line + gap;
                    line = 0;
                }
                x += ch.getMeasuredWidth() + gap;
                line = Math.max(line, ch.getMeasuredHeight());
            }
            setMeasuredDimension(max, y + line);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int max = r - l, x = 0, y = 0, line = 0;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                int w = ch.getMeasuredWidth(), h = ch.getMeasuredHeight();
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += line + gap;
                    line = 0;
                }
                int left = rtl ? max - x - w : x;
                ch.layout(left, y, left + w, y + h);
                x += w + gap;
                line = Math.max(line, h);
            }
        }
    }
}
