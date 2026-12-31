// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.function.Consumer;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.ui.theme.Ui;

/**
 * Lumen Core's overlay windows over the picture (Core API level 9): the
 * picture HUD's line at the top edge and ONE module card (top right, another corner or a strip at the bottom: the card's
 * {@code place}), each a passive window of this app's
 * {@link OverlayHost} (never focusable or touchable, translucent, on the UI plane: the video keeps its own plane; no
 * blur, no dim). A module never adds a window: it hands Core a declarative card (Core's OverlayCap checks it) and this
 * class draws it in the theme's notice look (title, caption lines, an alpha8 image tinted with a theme role, bars with
 * markers, a polyline, a grid). Both windows exist only while they show something.
 *
 * <p>Hidden (removed, never queued) while a panel or a tool screen of this app is in front ({@link OverlayHost#covered}),
 * a notice card is up, the screen saver runs or the screen is off; {@link #watch} hears why ("menu", "screen", "" =
 * nothing hides), so Core keeps a card and draws it again when the cover goes. No menu screenshot or menu test render
 * ever shows an overlay. Main thread.
 */
final class CoreOverlay {
    private static final String TAG = "LumenCoreOverlay";
    /** A card's chart without an image of its own: the card image's limit wide, half of it high (design px). */
    private static final int CHART_W = CoreProtocol.CARD_IMG, CHART_H = CoreProtocol.CARD_IMG / 2;   // theme: API limit
    /** The IRE grid's lines: 0, 50 and 100 % of the chart's height. */
    private static final float[] IRE = {0f, 0.5f, 1f};                                                // theme: grid data
    /** The vectorscope grid's ring: 75 % saturation of the chart's half height (the targets' ring). */
    private static final float RING = 0.75f;                                                          // theme: grid data
    private static CoreOverlay sInstance;

    private final Context app;
    private final OverlayHost host;
    private Consumer<String> watcher = by -> { };
    private boolean screenOff, dreaming;
    private String by = "";
    private LineView lineView;
    private CardView cardView;
    private WindowManager.LayoutParams lineLp, cardLp;
    private boolean lineAdded, cardAdded;

    public static synchronized CoreOverlay get(Context c) {
        if (sInstance == null) sInstance = new CoreOverlay(c.getApplicationContext());
        return sInstance;
    }

    private CoreOverlay(Context app) {
        this.app = app;
        this.host = OverlayHost.get(app);
        host.watchFront(this::front);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_DREAMING_STARTED);
        f.addAction(Intent.ACTION_DREAMING_STOPPED);
        try {
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    String a = i.getAction();
                    if (Intent.ACTION_SCREEN_OFF.equals(a)) screenOff = true;
                    else if (Intent.ACTION_SCREEN_ON.equals(a)) screenOff = false;
                    else if (Intent.ACTION_DREAMING_STARTED.equals(a)) dreaming = true;
                    else if (Intent.ACTION_DREAMING_STOPPED.equals(a)) dreaming = false;
                    front();
                }
            }, f, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "screen receiver: " + t);
        }
    }

    /** Core hears why its overlays are hidden ("menu", "screen", "" none): now and at every change. Main thread. */
    public void watch(Consumer<String> w) {
        watcher = w;
        by = coveredBy();
        w.accept(by);
    }

    /** Why the overlays are hidden now: "screen" (off, screen saver), "menu" (a panel, a tool screen, a notice), "". */
    String coveredBy() {
        if (screenOff || dreaming) return CoreProtocol.HIDDEN_SCREEN;
        if (host.covered() || Notify.onScreen()) return CoreProtocol.HIDDEN_MENU;
        return "";
    }

    /** Something came in front or went (OverlayHost, Notify, the screen): hide at once, tell Core. */
    private void front() {
        String now = coveredBy();
        if (now.equals(by)) return;
        by = now;
        if (!now.isEmpty()) {
            line(null);
            card(null);
        }
        watcher.accept(now);
    }

    // ================================================================== the HUD line
    /** The picture HUD's line ({@code null}: none, its window goes). Main thread. */
    public void line(String text) {
        if (text == null || text.isEmpty() || !by.isEmpty()) {
            if (lineAdded) host.removeStatic(lineView);
            lineAdded = false;
            return;
        }
        if (lineView == null) {
            lineView = new LineView(app);
            lineLp = OverlayHost.passive(app, ViewGroup.LayoutParams.MATCH_PARENT, lineView.height(),
                    Gravity.TOP | Gravity.START);
            lineLp.setTitle("LumenHud");
        }
        lineView.set(text);
        if (!lineAdded) lineAdded = host.addStatic(lineView, lineLp);
    }

    // ================================================================== the module card
    /** A module's card as Core checked it ({@code null}: none, its window goes). Main thread. */
    public void card(Map<String, Object> spec) {
        if (spec == null || !by.isEmpty()) {
            if (cardAdded) host.removeStatic(cardView);
            cardAdded = false;
            return;
        }
        try {
            if (cardView == null) {
                cardView = new CardView(app);
                cardLp = OverlayHost.passive(app, 1, 1, Gravity.TOP | Gravity.END);
                cardLp.setTitle("LumenCard");
                int m = PanelTheme.px(app, PanelTheme.NOTIFY_MARGIN);
                cardLp.x = m;
                cardLp.y = m;
            }
            Object at = spec.get(CoreProtocol.KEY_PLACE);
            String place = at instanceof String ? (String) at : CoreProtocol.PLACE_TR;
            int m = PanelTheme.px(app, PanelTheme.NOTIFY_MARGIN);
            int strip = CoreProtocol.PLACE_BOTTOM.equals(place) ? app.getResources().getDisplayMetrics().widthPixels - 2 * m : 0;
            cardView.set(spec, strip, cardAdded);
            int g = gravity(place);
            boolean resized = cardLp.width != cardView.w || cardLp.height != cardView.h || cardLp.gravity != g;
            cardLp.gravity = g;
            cardLp.x = strip > 0 ? 0 : m;                       // a centred strip has no side offset
            cardLp.width = cardView.w;
            cardLp.height = cardView.h;
            if (!cardAdded) cardAdded = host.addStatic(cardView, cardLp);
            else if (resized) host.updateStatic(cardView, cardLp);
            cardView.invalidate();
        } catch (RuntimeException e) {
            Log.w(TAG, "card: " + e);
        }
    }

    /** The window gravity of a card's place (CoreProtocol PLACE_*); an unknown place is the top right. */
    static int gravity(String place) {
        if (CoreProtocol.PLACE_TL.equals(place)) return Gravity.TOP | Gravity.START;
        if (CoreProtocol.PLACE_BR.equals(place)) return Gravity.BOTTOM | Gravity.END;
        if (CoreProtocol.PLACE_BL.equals(place)) return Gravity.BOTTOM | Gravity.START;
        if (CoreProtocol.PLACE_BOTTOM.equals(place)) return Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        return Gravity.TOP | Gravity.END;
    }

    /** A theme role of a card's ink (CoreProtocol INK_*); the accent by default. */
    static int ink(Object role) {
        if (CoreProtocol.INK_ON_SURFACE.equals(role)) return PanelTheme.TEXT;
        if (CoreProtocol.INK_MUTED.equals(role)) return PanelTheme.TEXT_DIM;
        if (CoreProtocol.INK_WARNING.equals(role)) return org.lumen.ui.theme.Theme.Color.UPDATE_WARN;
        return PanelTheme.ACCENT;
    }

    /** The line: one caption on the notice capsule, centred at the top edge. */
    private static final class LineView extends View {
        private final Paint bg = PanelTheme.fill(PanelTheme.NOTIFY_BG);
        private final TextPaint text;
        private final RectF r = new RectF();
        private final float padH, padV, radius, margin;
        private String line = "";

        LineView(Context c) {
            super(c);
            text = PanelTheme.text(c, PanelTheme.NOTIFY_DESC_TEXT, PanelTheme.TEXT);
            padH = PanelTheme.pxf(c, PanelTheme.VIDEO_TIP_PAD_H);
            padV = PanelTheme.pxf(c, PanelTheme.VIDEO_TIP_PAD_V);
            radius = PanelTheme.pxf(c, PanelTheme.NOTIFY_RADIUS);
            margin = PanelTheme.pxf(c, PanelTheme.NOTIFY_MARGIN);
        }

        int height() {
            Paint.FontMetrics fm = text.getFontMetrics();
            return (int) Math.ceil(margin + padV * 2 + fm.descent - fm.ascent);
        }

        void set(String s) {
            if (s.equals(line)) return;
            line = s;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float avail = getWidth() - 2 * (margin + padH);
            CharSequence t = TextUtils.ellipsize(line, text, Math.max(0, avail), TextUtils.TruncateAt.END);
            float w = text.measureText(t, 0, t.length()) + 2 * padH;
            Paint.FontMetrics fm = text.getFontMetrics();
            float h = padV * 2 + fm.descent - fm.ascent;
            float x = (getWidth() - w) / 2;
            r.set(x, margin, x + w, margin + h);
            c.drawRoundRect(r, radius, radius, bg);
            c.drawText(t, 0, t.length(), x + padH, margin + padV - fm.ascent, text);
        }
    }

    /** One module card: title, lines, then the chart (image, bars, marks, curve, grid). */
    private static final class CardView extends View {
        private final Paint bg = PanelTheme.fill(PanelTheme.NOTIFY_BG);
        private final Paint stroke, grid, inkFill, inkLine, markLine;
        private final TextPaint title, body, mark;
        private final RectF r = new RectF();
        private final Rect src = new Rect();
        private final RectF chart = new RectF();
        private final Path path = new Path();
        private final float padH, padV, gap, radius, maxW, maxH;
        private Map<String, Object> spec;
        private Bitmap img;
        int w = 1, h = 1;

        CardView(Context c) {
            super(c);
            stroke = PanelTheme.stroke(c, PanelTheme.NOTIFY_STROKE, PanelTheme.STROKE);
            grid = PanelTheme.stroke(c, PanelTheme.TEXT_FAINT, PanelTheme.STROKE);
            inkFill = PanelTheme.fill(PanelTheme.ACCENT);
            inkLine = PanelTheme.stroke(c, PanelTheme.ACCENT, PanelTheme.STROKE);
            markLine = PanelTheme.stroke(c, PanelTheme.TEXT, PanelTheme.STROKE);
            title = PanelTheme.text(c, PanelTheme.NOTIFY_TITLE_TEXT, PanelTheme.TEXT);
            body = PanelTheme.text(c, PanelTheme.NOTIFY_DESC_TEXT, PanelTheme.TEXT_DIM);
            mark = PanelTheme.text(c, PanelTheme.NOTIFY_DESC_TEXT, PanelTheme.TEXT);
            for (TextPaint p : new TextPaint[] {title, body, mark}) p.setFontFeatureSettings("tnum");     // a 1 as wide as a 4: the line stays where it is when its number changes
            padH = PanelTheme.pxf(c, PanelTheme.VIDEO_TIP_PAD_H);
            padV = PanelTheme.pxf(c, PanelTheme.VIDEO_TIP_PAD_V);
            gap = PanelTheme.pxf(c, PanelTheme.VIDEO_TIP_TEXT_GAP);
            radius = PanelTheme.pxf(c, PanelTheme.NOTIFY_RADIUS);
            maxW = Ui.boxDp(c, CoreProtocol.CARD_MAX_W_DP);          // dp of the 960 x 540 box, or six lines of 48 characters would be cut
            maxH = Ui.boxDp(c, CoreProtocol.CARD_MAX_H_DP);
        }

        /**
         * Takes a card and sizes it: the chart scaled down to fit (never up), the card within its limit, or exactly
         * {@code strip} px wide (the bottom strip; 0: a corner card). A card that is on the screen already ({@code stays}) gets
         * wider at once, but narrower only by more than its side margin: a number with one digit less, now and then, would move all of
         * its text to the side, and have the window laid out anew each time.
         */
        void set(Map<String, Object> s, int strip, boolean stays) {
            spec = s;
            int iw = num(CoreProtocol.KEY_IMG_W), ih = num(CoreProtocol.KEY_IMG_H);
            byte[] px = s.get(CoreProtocol.KEY_IMG) instanceof byte[] ? (byte[]) s.get(CoreProtocol.KEY_IMG) : null;
            img = px == null ? null : alpha8(img, px, iw, ih);
            boolean charted = img != null || s.get(CoreProtocol.KEY_BARS) instanceof int[] || s.get(CoreProtocol.KEY_CURVE) instanceof int[];
            float cw = charted ? PanelTheme.pxf(getContext(), img != null ? iw : CHART_W) : 0;
            float ch = charted ? PanelTheme.pxf(getContext(), img != null ? ih : CHART_H) : 0;
            float textW = 0, textH = 0;
            String t = str(CoreProtocol.KEY_TITLE);
            if (t != null) {
                textW = title.measureText(t);
                textH += lineH(title) + gap;
            }
            for (String l : lines()) {
                textW = Math.max(textW, body.measureText(l));
                textH += lineH(body);
            }
            float limitW = strip > 0 ? strip : maxW;
            float roomW = limitW - 2 * padH, roomH = maxH - 2 * padV - textH - (charted ? gap : 0);
            if (charted) {
                float k = Math.min(1f, Math.min(roomW / cw, Math.max(0f, roomH) / ch));
                cw *= k;
                ch *= k;
            }
            int fits = strip > 0 ? strip : (int) Math.ceil(Math.min(maxW, Math.max(cw, textW) + 2 * padH));
            if (!stays || strip > 0 || fits > w || w - fits > padH) w = fits;
            h = (int) Math.ceil(Math.min(maxH, 2 * padV + textH + (charted ? gap + ch : 0)));
            chart.set(padH, h - padV - ch, padH + cw, h - padV);
            int ink = ink(s.get(CoreProtocol.KEY_IMG_INK));
            inkFill.setColor(ink);
            inkLine.setColor(ink);
        }

        @Override protected void onDraw(Canvas c) {
            Map<String, Object> s = spec;
            if (s == null) return;
            r.set(0, 0, w, h);
            c.drawRoundRect(r, radius, radius, bg);
            c.drawRoundRect(r, radius, radius, stroke);
            float y = padV, room = w - 2 * padH;
            String t = str(CoreProtocol.KEY_TITLE);
            if (t != null) {
                y = text(c, title, t, y, room) + gap;
            }
            for (String l : lines()) y = text(c, body, l, y, room);
            if (chart.height() <= 0) return;
            grid(c, str(CoreProtocol.KEY_GRID));
            if (img != null) {
                src.set(0, 0, img.getWidth(), img.getHeight());
                c.drawBitmap(img, src, chart, inkFill);
            }
            int[] bars = s.get(CoreProtocol.KEY_BARS) instanceof int[] ? (int[]) s.get(CoreProtocol.KEY_BARS) : null;
            int barsMax = num(CoreProtocol.KEY_BARS_MAX);
            if (bars != null && bars.length > 0 && barsMax > 0) {
                float bw = chart.width() / bars.length;
                for (int i = 0; i < bars.length; i++) {
                    float v = Math.max(0f, Math.min(1f, bars[i] / (float) barsMax));
                    c.drawRect(chart.left + i * bw, chart.bottom - v * chart.height(), chart.left + (i + 1) * bw, chart.bottom, inkFill);
                }
            }
            float xs = chart.width() / Math.max(1, bars != null ? bars.length : img != null ? img.getWidth() : CHART_W);
            float ys = chart.height() / Math.max(1, img != null ? img.getHeight() : CHART_H);
            int[] curve = s.get(CoreProtocol.KEY_CURVE) instanceof int[] ? (int[]) s.get(CoreProtocol.KEY_CURVE) : null;
            if (curve != null && curve.length >= 4) {
                path.reset();
                path.moveTo(chart.left + curve[0] * xs, chart.top + curve[1] * ys);
                for (int i = 2; i + 1 < curve.length; i += 2) path.lineTo(chart.left + curve[i] * xs, chart.top + curve[i + 1] * ys);
                c.drawPath(path, inkLine);
            }
            int[] marks = s.get(CoreProtocol.KEY_MARKS) instanceof int[] ? (int[]) s.get(CoreProtocol.KEY_MARKS) : null;
            String[] labels = s.get(CoreProtocol.KEY_MARK_LABELS) instanceof String[] ? (String[]) s.get(CoreProtocol.KEY_MARK_LABELS) : null;
            if (marks != null) {
                for (int i = 0; i < marks.length; i++) {
                    float x = chart.left + (marks[i] + (bars != null ? 0.5f : 0f)) * xs;   // a bar's mark at its middle
                    c.drawLine(x, chart.top, x, chart.bottom, markLine);
                    if (labels != null && i < labels.length && labels[i] != null) {
                        c.drawText(labels[i], x + gap, chart.top - mark.getFontMetrics().ascent, mark);
                    }
                }
            }
        }

        /** The grid behind the chart: IRE 0 / 50 / 100 lines or the vectorscope's ring and cross. */
        private void grid(Canvas c, String g) {
            if (CoreProtocol.GRID_IRE.equals(g)) {
                for (float f : IRE) {
                    float y = chart.bottom - f * chart.height();
                    c.drawLine(chart.left, y, chart.right, y, grid);
                }
            } else if (CoreProtocol.GRID_VECTOR.equals(g)) {
                float cx = chart.centerX(), cy = chart.centerY(), rr = Math.min(chart.width(), chart.height()) / 2;
                c.drawCircle(cx, cy, rr * RING, grid);
                c.drawLine(cx - rr, cy, cx + rr, cy, grid);
                c.drawLine(cx, cy - rr, cx, cy + rr, grid);
            }
        }

        private float text(Canvas c, TextPaint p, String s, float y, float room) {
            CharSequence t = TextUtils.ellipsize(s, p, Math.max(0, room), TextUtils.TruncateAt.END);
            c.drawText(t, 0, t.length(), padH, y - p.getFontMetrics().ascent, p);
            return y + lineH(p);
        }

        private static float lineH(TextPaint p) {
            Paint.FontMetrics fm = p.getFontMetrics();
            return fm.descent - fm.ascent;
        }

        private String[] lines() {
            Object v = spec == null ? null : spec.get(CoreProtocol.KEY_TEXT);
            return v instanceof String[] ? (String[]) v : new String[0];
        }

        private String str(String k) {
            Object v = spec == null ? null : spec.get(k);
            return v instanceof String ? (String) v : null;
        }

        private int num(String k) {
            Object v = spec == null ? null : spec.get(k);
            return v instanceof Integer ? (Integer) v : -1;
        }

        /** The card's alpha8 pixels as a bitmap (the last one reused when the size is the same). */
        private static Bitmap alpha8(Bitmap old, byte[] px, int w, int h) {
            if (w <= 0 || h <= 0 || px.length != w * h) return null;
            Bitmap b = old != null && old.getWidth() == w && old.getHeight() == h ? old : Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            int row = b.getRowBytes();
            byte[] buf = px;
            if (row != w) {                                    // a padded row: copy row by row
                buf = new byte[row * h];
                for (int y = 0; y < h; y++) System.arraycopy(px, y * w, buf, y * row, w);
            }
            b.copyPixelsFromBuffer(ByteBuffer.wrap(buf));
            return b;
        }
    }
}
