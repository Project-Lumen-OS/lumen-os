// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.projector.R;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The hint window of the stock while it fits the picture to a screen ("move the projector so that the picture goes past the four edges, then
 * OK"), drawn by us: white, our words in 1920 x 1080 design units, no artwork of the vendor. It takes the keys while it is up, as the
 * stock on their way up ({@link AkSteps#fitKey}).
 */
public final class CurtainAlignView extends View {
    private static final float W = 1920f, H = 1080f;
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint desc = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint hint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final String sTitle, sDesc, sBtn1, sBtn2;
    private final Runnable goOn, cancel;
    private long lastKeyAt;

    /** {@code goOn}: OK, {@code cancel}: BACK; whoever shows the window takes it away. */
    public CurtainAlignView(Context c, Runnable goOn, Runnable cancel) {
        super(c);
        this.goOn = goOn;
        this.cancel = cancel;
        setFocusable(true);
        setFocusableInTouchMode(true);
        sTitle = c.getString(R.string.fit_guide_title);
        sDesc = c.getString(R.string.fit_guide_desc);
        sBtn1 = c.getString(R.string.fit_guide_btn1);
        sBtn2 = c.getString(R.string.fit_guide_btn2);
        title.setColor(Theme.Color.BLACK_INK_FIT_GUIDE);                       // stock black_90, 40
        title.setTextSize(Theme.Text.FIT_GUIDE.size);
        title.setTypeface(Ui.font(c, Theme.Text.FIT_GUIDE));
        title.setTextAlign(Paint.Align.CENTER);
        desc.setColor(Theme.Color.BLACK_MUTED_FIT_GUIDE_DESC);                        // stock black_50, 30
        desc.setTextSize(Theme.Text.FIT_GUIDE_TEXT.size);
        hint.setColor(Theme.Color.BLACK_MUTED_FIT_GUIDE_CARD);                        // stock black_40, 26
        hint.setTextSize(Theme.Text.FIT_GUIDE_HINT.size);
        line.setStyle(Paint.Style.STROKE);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return super.dispatchKeyEvent(e);
        }
        if (e.getAction() != KeyEvent.ACTION_UP) return true;         // stock acts on key up only
        long now = SystemClock.elapsedRealtime();
        int act = AkSteps.fitKey(code == KeyEvent.KEYCODE_DPAD_CENTER, code == KeyEvent.KEYCODE_BACK, now - lastKeyAt);
        lastKeyAt = now;
        if (act == AkSteps.FIT_CONTINUE) {
            goOn.run();
        } else if (act == AkSteps.FIT_CANCEL) {
            cancel.run();
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        int vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return;
        c.drawColor(Theme.Color.WHITE);
        c.save();
        c.scale(vw / W, vh / H);
        // a screen outline in the icon area (stock keystone_icon_curtain_align, 128 px high at y 360)
        line.setColor(Theme.Color.BLACK_HAIRLINE_FIT_GUIDE);
        line.setStrokeWidth(Theme.Stroke.W4);
        r.set(W / 2f - 100, 360, W / 2f + 100, 360 + 112);
        c.drawRoundRect(r, Theme.Radius.ROW_FIT_GUIDE, Theme.Radius.ROW_FIT_GUIDE, line);
        line.setStrokeWidth(Theme.Stroke.W2);
        r.set(W / 2f - 120, 352, W / 2f + 120, 360 + 120);
        c.drawRect(r, line);
        c.drawText(sTitle, W / 2f, 552 + 44, title);
        StaticLayout d = StaticLayout.Builder.obtain(sDesc, 0, sDesc.length(), desc, 1300)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build();
        c.save();
        c.translate(W / 2f - 650, 620);
        d.draw(c);
        c.restore();
        // bottom line at y 986: btn1, the OK key (36 x 36), btn2
        float w1 = hint.measureText(sBtn1), w2 = hint.measureText(sBtn2);
        float total = w1 + 8 + 36 + 8 + w2, x = W / 2f - total / 2f, base = 986 + 27;
        c.drawText(sBtn1, x, base, hint);
        x += w1 + 8;
        line.setColor(Theme.Color.BLACK_HAIRLINE_FIT_GUIDE);
        line.setStrokeWidth(Theme.Stroke.W2);
        c.drawCircle(x + 18, 986 + 18, 17, line);
        TextPaint ok = new TextPaint(hint);
        ok.setTextSize(Theme.Text.FIT_GUIDE_KEY.size);
        ok.setTextAlign(Paint.Align.CENTER);
        c.drawText("OK", x + 18, 986 + 23, ok);
        x += 36 + 8;
        c.drawText(sBtn2, x, base, hint);
        c.restore();
    }
}
