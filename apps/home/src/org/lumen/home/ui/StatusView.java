// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.home.R;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Elevation;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;
import org.lumen.ui.theme.Theme.Text;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * The Витрина's corner: the update chip while an update waits ({@link UpdateChip}), the network mark, the battery of a
 * projector that has one ({@link BatteryIcon} and its figure, never made on the others), weather (icon
 * 32, 26/500) and the clock (34/600, tabular digits), right aligned on the margin at y 56. White with a soft shadow
 * over art, the theme's ink on the bare field.
 */
public class StatusView extends LinearLayout {
    private final ImageView mWxIcon, mNet, mVpn;
    private final TextView mWx, mClock;
    private final UpdateChip mUpdate;
    private ImageView mBatteryIcon;
    private TextView mBattery;
    /** This little is left, on the battery alone: its mark stands out of the others. */
    private static final int BATTERY_LOW = 20;
    private boolean mBatteryLow;
    private boolean mOnArt = true;

    public StatusView(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        setClipChildren(false);    // the focused update chip grows and casts its shadow past the corner's box
        setClipToPadding(false);
        mUpdate = new UpdateChip(c);
        LayoutParams up = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
        up.setMarginEnd(Theme.px(Space.ITEM_GAP_HOME_STATUS_GAP));
        addView(mUpdate, up);
        // the network mark (4PDA 2026-11-22): Wi-Fi bars, the cable or crossed Wi-Fi, a key beside it while a VPN is on
        mNet = new ImageView(c);
        addView(mNet, new LayoutParams(Theme.px(30), Theme.px(30)));
        mVpn = new ImageView(c);
        mVpn.setImageResource(org.lumen.icons.R.drawable.lumen_ic_vpn);
        mVpn.setVisibility(GONE);
        LayoutParams vp = new LayoutParams(Theme.px(24), Theme.px(24));
        vp.setMarginStart(Theme.px(Space.ITEM_GAP_HOME_STATUS));
        addView(mVpn, vp);
        View gap = new View(c);
        addView(gap, new LayoutParams(Theme.px(24), 1));
        mNet.setVisibility(GONE);
        mWxIcon = new ImageView(c);
        addView(mWxIcon, new LayoutParams(Theme.px(32), Theme.px(32)));
        mWx = new TextView(c);
        LayoutParams wp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        wp.setMarginStart(Theme.px(Space.ICON_GAP_HOME_STATUS));
        wp.setMarginEnd(Theme.px(Space.ITEM_GAP_HOME_STATUS_GAP));
        addView(mWx, wp);
        mClock = new TextView(c);
        addView(mClock);
        restyle();
    }

    public void setInk(boolean onArt) {
        if (onArt == mOnArt) return;
        mOnArt = onArt;
        restyle();
        mUpdate.setInk(onArt);
    }

    /** The update chip (hidden until Home shows an offer). */
    public UpdateChip update() {
        return mUpdate;
    }

    public void restyle() {
        int t1 = mOnArt ? Theme.WHITE : Theme.TEXT1, t2 = mOnArt ? Color.WHITE_MUTED_HOME_C : Theme.TEXT2;
        Theme.text(mWx, Text.CAPTION, t2);
        mWx.setFontFeatureSettings("tnum");
        Theme.text(mClock, Text.VALUE_HOME_CLOCK, t1);
        mClock.setFontFeatureSettings("tnum");
        // digits only: laid out left to right in every language (in Arabic the right to left paragraph with the
        // clock's negative tracking measured it short and cut its last digit, 14:0)
        mClock.setTextDirection(View.TEXT_DIRECTION_LTR);
        if (mBattery != null) {
            int ink = mBatteryLow ? t1 : t2;
            Theme.text(mBattery, Text.CAPTION, ink);
            mBattery.setFontFeatureSettings("tnum");
            mBatteryIcon.setColorFilter(ink);
        }
        mWxIcon.setColorFilter(t2);
        mNet.setColorFilter(t2);
        mVpn.setColorFilter(t2);
        float r = mOnArt ? Theme.pxf(Elevation.E5) : 0;
        mWx.setShadowLayer(r, 0, mOnArt ? Theme.pxf(1) : 0, mOnArt ? Color.BLACK_SHADOW_HOME_CLOCK : 0);
        mClock.setShadowLayer(r, 0, mOnArt ? Theme.pxf(1) : 0, mOnArt ? Color.BLACK_SHADOW_HOME_CLOCK : 0);
        if (mBattery != null) mBattery.setShadowLayer(r, 0, mOnArt ? Theme.pxf(1) : 0, mOnArt ? Color.BLACK_SHADOW_HOME_CLOCK : 0);
        if (mUpdate != null) mUpdate.restyle();
    }

    /** The network mark: {@link org.lumen.home.model.NetIcon} icon, and the VPN key beside it. */
    public void setNet(int icon, boolean vpn) {
        mNetIcon = icon;
        mVpnOn = vpn;
        int res;
        switch (icon) {
            case org.lumen.home.model.NetIcon.ETHERNET: res = org.lumen.icons.R.drawable.lumen_ic_lan; break;
            case org.lumen.home.model.NetIcon.WIFI_1: res = org.lumen.icons.R.drawable.lumen_ic_wifi_1; break;
            case org.lumen.home.model.NetIcon.WIFI_2: res = org.lumen.icons.R.drawable.lumen_ic_wifi_2; break;
            case org.lumen.home.model.NetIcon.WIFI_3: res = org.lumen.icons.R.drawable.lumen_ic_wifi_3; break;
            case org.lumen.home.model.NetIcon.WIFI_4: res = org.lumen.icons.R.drawable.lumen_ic_wifi_4; break;
            default: res = org.lumen.icons.R.drawable.lumen_ic_wifi_off;
        }
        mNet.setImageResource(res);
        mNet.setVisibility(VISIBLE);
        mVpn.setVisibility(vpn ? VISIBLE : GONE);
    }

    /** The internal battery behind the network mark, null: none, or it could not be read. */
    public void setBattery(ProjectorBridge.Battery b) {
        if (b == null && mBattery == null) return;
        if (mBattery == null) {
            int at = indexOfChild(mVpn) + 1;
            mBatteryIcon = new ImageView(getContext());
            LayoutParams ip = new LayoutParams(Theme.px(30), Theme.px(30));
            ip.setMarginStart(Theme.px(Space.ITEM_GAP_HOME_STATUS_GAP));
            addView(mBatteryIcon, at, ip);
            mBattery = new TextView(getContext());
            LayoutParams tp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            tp.setMarginStart(Theme.px(Space.ICON_GAP_HOME_STATUS));
            addView(mBattery, at + 1, tp);
        }
        mBatteryIcon.setVisibility(b == null ? GONE : VISIBLE);
        mBattery.setVisibility(b == null ? GONE : VISIBLE);
        if (b == null) return;
        String figure = NumberFormat.getPercentInstance(Locale.getDefault()).format(b.level / 100.0);
        mBattery.setText(figure);
        mBattery.setContentDescription(getContext().getString(!b.adapter ? R.string.battery_level
                : b.charging ? R.string.battery_charging : R.string.battery_plugged, figure));
        mBatteryIcon.setImageDrawable(new BatteryIcon(b.level, b.adapter));
        mBatteryLow = !b.adapter && b.level <= BATTERY_LOW;
        restyle();
    }

    private boolean mTimeShown = true, mWxOn, mVpnOn;
    private int mNetIcon = -1;

    /** The corner for {@code dumpsys activity} (test/ui): the network mark (NetIcon, -1 never set), VPN key, clock. */
    public String state() {
        return "net=" + mNetIcon + " vpn=" + mVpnOn
                + (mBattery == null || mBattery.getVisibility() != VISIBLE ? "" : " battery=" + mBattery.getText()) + " clock=" + mTimeShown + " update="
                + (mUpdate.getVisibility() == VISIBLE ? mUpdate.getText() : "-");
    }

    /** The weather and the clock of the corner (hidden while the big clock shows them); the network mark always stays. */
    public void setTimeShown(boolean shown) {
        mTimeShown = shown;
        mClock.setVisibility(shown ? VISIBLE : GONE);
        showWeather();
    }

    private void showWeather() {
        int v = mTimeShown && mWxOn ? VISIBLE : GONE;
        mWxIcon.setVisibility(v);
        mWx.setVisibility(v);
    }

    public void setClock(String s) {
        mClock.setText(s);
    }

    /** Weather icon and temperature; none (0, null) hides both. */
    public void setWeather(int icon, String temp) {
        boolean on = icon != 0 && temp != null;
        mWxOn = on;
        showWeather();
        if (!on) return;
        mWxIcon.setImageResource(icon);
        mWx.setText(temp);
    }
}
