// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.menu.MenuRequest;
import org.lumen.projector.R;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.projector.video.VideoFormatRules.Badge;
import org.lumen.projector.video.VideoFormatRules.Format;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Ui;

/**
 * The two stock cards of a video format start, drawn by us in the app's card style (the notification capsule of
 * {@link PanelTheme}: its fill, radius, stroke and margin, Inter); every colour, size, gap and text role comes from the
 * theme ({@code PanelTheme.VIDEO_*}, in 1920 x 1080 design pixels), the windows from OverlayHost (lumen-ui Overlays: no
 * blur, no dim, the video stays on its own plane). Main thread only.
 * <ul>
 * <li>The screen tip (stock GlobalNoticeDialog of VideoCurtainGuideHelper): title, text and the OK line, top right,
 * {@link VideoFormatRules#TIP_MS}, and above them the name of the format, which the stock leaves out: its six tips have the
 * same words, and that of HDR10+ comes in the place of that of HDR10. It takes the keys while it shows: BACK closes it, OK
 * closes it and opens the screen page of the format (Dolby Vision: picture.dv_screen, stock page3_custom
 * picture_dolby_curtain; the others picture.hdr, stock page_float_custom picture_hdr_enhancement), other keys do nothing, as
 * stock.</li>
 * <li>The logos (stock VideoLogoWindow: top right, 246 x 64, right margin 96, {@link VideoFormatRules#BADGE_MS}): a
 * video slot (Dolby Vision, HDR10+, HDR10, HLG) and an audio slot (Dolby Audio, Dolby Atmos), each with its own timer; never takes keys. The tip
 * names the format in the same corner, so no mark of the picture stands with it.</li>
 * </ul>
 */
final class VideoCards {
    private static final String TAG = "LumenVideoFormat";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static View sTip;
    private static Runnable sTipOff;
    private static LinearLayout sLogos;
    private static TextView sVideo, sAudio;
    private static final Runnable VIDEO_OFF = () -> slotOff(true);
    private static final Runnable AUDIO_OFF = () -> slotOff(false);

    private VideoCards() {}

    /** The menu place OK opens for {@code f}. */
    static String place(Format f) {
        return MenuRequest.ROW_PAGE + (f == Format.DOLBY_VISION ? "picture.dv_screen" : "picture.hdr");
    }

    /** The format as the picture page of the menu names it. */
    private static int name(Format f) {
        switch (f) {
            case HDR10: return R.string.lumen_m_fmt_hdr10;
            case IMAX_ENHANCED: return R.string.lumen_m_pm_imax;
            case DOLBY_VISION: return R.string.lumen_m_fmt_dolby;
            case HLG: return R.string.lumen_m_fmt_hlg;
            case HDR10_PLUS: return R.string.lumen_m_fmt_hdr10_plus;
            default: return R.string.lumen_m_fmt_vivid;
        }
    }

    private static GradientDrawable capsule(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(PanelTheme.NOTIFY_BG);
        g.setCornerRadius(Ui.pxf(c, PanelTheme.NOTIFY_RADIUS));
        g.setStroke(Math.max(1, Ui.px(c, PanelTheme.STROKE)), PanelTheme.NOTIFY_STROKE);
        return g;
    }

    /** A line of a card: a text role (size and Inter weight in real px) and a colour of the theme. */
    private static TextView text(Context c, CharSequence s, TextStyle role, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        Ui.text(t, role, color);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    // ================================================================== the screen tip

    static void tip(Context app, Format f) {
        closeTip(app);
        LinearLayout card = new LinearLayout(app) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                int k = e.getKeyCode();
                if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
                if (k == KeyEvent.KEYCODE_BACK) {
                    closeTip(app);
                } else if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                    closeTip(app);
                    open(app, f);
                }
                return true;
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(capsule(app));
        int ph = Ui.px(app, PanelTheme.VIDEO_TIP_PAD_H), pv = Ui.px(app, PanelTheme.VIDEO_TIP_PAD_V);
        card.setPadding(ph, pv, ph, pv);
        card.addView(text(app, app.getString(name(f)), PanelTheme.VIDEO_TIP_TEXT, PanelTheme.NOTIFY_DESC));
        card.addView(text(app, app.getString(R.string.video_tip_title), PanelTheme.VIDEO_TIP_TITLE, PanelTheme.TEXT));
        TextView desc = text(app, app.getString(R.string.video_tip_desc), PanelTheme.VIDEO_TIP_TEXT, PanelTheme.NOTIFY_DESC);
        desc.setPadding(0, Ui.px(app, PanelTheme.VIDEO_TIP_TEXT_GAP), 0, 0);
        card.addView(desc);
        TextView action = text(app, org.lumen.icons.IconText.keys(app, app.getString(R.string.video_tip_action)),
                PanelTheme.VIDEO_TIP_ACTION, PanelTheme.TEXT);
        action.setPadding(0, Ui.px(app, PanelTheme.VIDEO_TIP_ACTION_GAP), 0, 0);
        card.addView(action);
        card.setFocusable(true);
        WindowManager.LayoutParams lp = OverlayHost.params(Ui.px(app, PanelTheme.VIDEO_TIP_W),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.x = Ui.px(app, PanelTheme.NOTIFY_MARGIN);
        lp.y = Ui.px(app, PanelTheme.NOTIFY_MARGIN);
        lp.setTitle("LumenVideoTip");
        if (!OverlayHost.get(app).addStatic(card, lp)) {
            Log.w(TAG, "screen tip " + f + ": window could not be added");
            return;
        }
        card.requestFocus();
        sTip = card;
        MAIN.removeCallbacks(VIDEO_OFF);
        slotOff(true);
        sTipOff = () -> closeTip(app);
        MAIN.postDelayed(sTipOff, VideoFormatRules.TIP_MS);
    }

    private static void closeTip(Context app) {
        if (sTipOff != null) MAIN.removeCallbacks(sTipOff);
        sTipOff = null;
        if (sTip != null) OverlayHost.get(app).removeStatic(sTip);
        sTip = null;
    }

    private static void open(Context app, Format f) {
        try {
            ProjectorMenu.get(app).show(place(f));
        } catch (Throwable t) {
            Log.w(TAG, "screen page of " + f + ": " + t);
        }
    }

    // ================================================================== the logos

    private static int name(Badge b) {
        switch (b) {
            case DOLBY_VISION: return name(Format.DOLBY_VISION);
            case HDR10_PLUS: return name(Format.HDR10_PLUS);
            case HDR10: return name(Format.HDR10);
            case HLG: return name(Format.HLG);
            case DOLBY_AUDIO: return R.string.video_badge_dolby_audio;
            default: return R.string.video_badge_dolby_atmos;
        }
    }

    private static TextView slot(Context c) {
        TextView t = text(c, "", PanelTheme.VIDEO_LOGO_TEXT, PanelTheme.TEXT);
        // the alignment of text() leads over the gravity: with it the name began on the round end of the capsule
        t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        t.setGravity(Gravity.CENTER);
        t.setBackground(capsule(c));
        t.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(c, PanelTheme.VIDEO_LOGO_W), Ui.px(c, PanelTheme.VIDEO_LOGO_H)));
        t.setVisibility(View.GONE);
        return t;
    }

    static void badge(Context app, Badge b) {
        if (b.picture && sTip != null) return;
        if (sLogos == null) {
            LinearLayout row = new LinearLayout(app);
            row.setOrientation(LinearLayout.HORIZONTAL);
            sVideo = slot(app);
            sAudio = slot(app);
            row.addView(sVideo);
            View gap = new View(app);
            gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(app, PanelTheme.VIDEO_LOGO_GAP), 1));
            row.addView(gap);
            row.addView(sAudio);
            WindowManager.LayoutParams lp = OverlayHost.passive(app, ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            lp.x = Ui.px(app, PanelTheme.VIDEO_LOGO_EDGE);
            lp.y = Ui.px(app, PanelTheme.NOTIFY_MARGIN);
            lp.setTitle("LumenVideoLogo");
            if (!OverlayHost.get(app).addStatic(row, lp)) {
                Log.w(TAG, "logo " + b + ": window could not be added");
                sVideo = sAudio = null;
                return;
            }
            sLogos = row;
        }
        TextView t = b.picture ? sVideo : sAudio;
        String name = app.getString(name(b));
        t.setText(name);
        t.setSingleLine(true);
        // the name on the capsule's straight part, never over its round ends (VideoFormatRules.logoWidth)
        ViewGroup.LayoutParams slot = t.getLayoutParams();
        slot.width = VideoFormatRules.logoWidth(t.getPaint().measureText(name), Ui.pxf(app, PanelTheme.VIDEO_LOGO_W),
                Ui.pxf(app, PanelTheme.VIDEO_LOGO_H));
        t.setLayoutParams(slot);
        t.setVisibility(View.VISIBLE);
        Runnable off = b.picture ? VIDEO_OFF : AUDIO_OFF;
        MAIN.removeCallbacks(off);
        MAIN.postDelayed(off, VideoFormatRules.BADGE_MS);
        Log.i(TAG, "logo " + b);
    }

    /** Stock DolbyLogoWindow.cancel: the logo window goes. */
    static void hideBadges(Context app) {
        MAIN.removeCallbacks(VIDEO_OFF);
        MAIN.removeCallbacks(AUDIO_OFF);
        if (sLogos != null) OverlayHost.get(app).removeStatic(sLogos);
        sLogos = null;
        sVideo = sAudio = null;
    }

    private static void slotOff(boolean video) {
        TextView t = video ? sVideo : sAudio;
        if (t == null) return;
        t.setVisibility(View.GONE);
        if (sVideo.getVisibility() != View.VISIBLE && sAudio.getVisibility() != View.VISIBLE) hideBadges(t.getContext());
    }
}
