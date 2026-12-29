// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * Copyright (C) 2026 Z9X project.
 */
package org.lumen.tvinput;

import android.content.Context;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * What the HDMI viewer says over the picture, and in its place: the banner at the top start and the state card in the middle (both
 * {@link BrandCard}). It draws what {@link PassthroughActivity} has found out and decides nothing about the input. Main thread.
 */
final class ViewerCards {
    private static final String TAG = "LumenHdmiViewer";
    private static final long BANNER_MS = 3000;
    private static final long BANNER_FADE_MS = Theme.Motion.MS400;

    private final Context c;
    private final Handler main;
    private final BrandCard status, banner;
    /** Title, kind and accent the banner last showed: a device update shows it again only when they change. */
    private String bannerKey;

    private final Runnable bannerGone;
    /** One short fade, then GONE (a new banner cancels the fade before its end action runs). */
    private final Runnable hideBanner;

    ViewerCards(FrameLayout root, Handler main) {
        this.c = root.getContext();
        this.main = main;
        status = new BrandCard(c, BrandCard.STATE_TITLE);
        root.addView(status, wrapped(Gravity.CENTER));
        banner = new BrandCard(c, BrandCard.BANNER_TITLE);
        root.addView(banner, wrapped(Gravity.TOP | Gravity.START));
        bannerGone = Safe.wrap(TAG, "bannerGone", () -> banner.setVisibility(View.GONE));
        hideBanner = Safe.wrap(TAG, "hideBanner", () -> {
            if (banner.getVisibility() != View.VISIBLE) return;
            banner.animate().alpha(0f).setDuration(BANNER_FADE_MS).withLayer().withEndAction(bannerGone).start();
        });
        size();
    }

    private static FrameLayout.LayoutParams wrapped(int gravity) {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
    }

    /** Theme sizes of both cards (they are px once set). */
    void size() {
        status.size();
        banner.size();
        FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) banner.getLayoutParams();
        bl.setMargins(0, Ui.px(c, Theme.Space.EDGE_INPUT_SIZE_OVERLAYS), 0, 0);
        bl.setMarginStart(Ui.px(c, Theme.Space.EDGE_INPUT_SIZE_OVERLAYS_START));
        banner.setLayoutParams(bl);
    }

    /** The picture is there: no state card. */
    void picture() { status.setVisibility(View.GONE); }

    /**
     * Why there is no picture. {@code error}: a session error's text, 0 = none; {@code waking}: Lumen has just woken the device;
     * {@code canWake}: OK would; {@code goesHome}: the viewer returns to the home screen soon. Idempotent: BrandCard only changes when
     * its content does.
     */
    void state(PortState.Snapshot s, String port, int error, boolean waking, boolean canWake, boolean goesHome) {
        String where = s.title != null ? s.title + " · " + port : port;
        int kind = kind(s), accent = accent(s);
        String title, line;
        if (error != 0) {
            title = c.getString(error);
            line = where;
        } else if (waking && s.state != PortState.DISCONNECTED) {
            title = s.title != null ? s.title : port;
            line = c.getString(R.string.state_waking);
        } else if (s.state == PortState.ASLEEP) {
            title = s.title != null ? c.getString(R.string.state_asleep, s.title) : c.getString(R.string.state_asleep_device);
            line = canWake ? c.getString(R.string.state_press_ok_wake) : port;
        } else if (s.state == PortState.NO_SIGNAL) {
            title = c.getString(R.string.status_no_signal);
            line = where;
        } else if (s.state == PortState.DISCONNECTED) {
            title = c.getString(R.string.status_device_disconnected);
            line = goesHome ? port + " · " + c.getString(R.string.status_returning_home) : port;
            kind = Brands.KIND_OTHER;
            accent = Brands.ACCENT_NEUTRAL;
        } else {
            title = c.getString(R.string.status_connecting);
            line = where;
        }
        status.set(title, line, kind, accent);
        status.setVisibility(View.VISIBLE);
    }

    /** Which input this is, for {@value #BANNER_MS} ms. {@code always} false: only when its title, kind or accent differ from what it last showed. */
    void banner(PortState.Snapshot s, String port, boolean always) {
        String word = c.getString(s.state == PortState.ON || s.state == PortState.NO_SIGNAL ? R.string.state_connected
                : s.state == PortState.ASLEEP ? R.string.state_standby : R.string.state_disconnected);
        String title = s.title;
        String line;
        if (title == null) {
            title = port;
            line = word;
        } else {
            line = s.state == PortState.ON ? port : port + " · " + word;
        }
        String key = title + "|" + kind(s) + "|" + accent(s);
        if (!always && key.equals(bannerKey)) return;
        bannerKey = key;
        banner.set(title, line, kind(s), accent(s));
        banner.animate().cancel();
        banner.setAlpha(1f);
        banner.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideBanner);
        main.postDelayed(hideBanner, BANNER_MS);
    }

    /** The viewer leaves the screen. */
    void hideBanner() {
        main.removeCallbacks(hideBanner);
        banner.animate().cancel();
        banner.setVisibility(View.GONE);
    }

    private static int kind(PortState.Snapshot s) { return s.brand != null ? s.brand.kind : Brands.KIND_OTHER; }

    private static int accent(PortState.Snapshot s) { return s.brand != null ? s.brand.accent : Brands.ACCENT_NEUTRAL; }
}
