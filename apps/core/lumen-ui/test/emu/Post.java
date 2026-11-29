// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.toastcheck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import org.lumen.ui.TvFocus;

/**
 * Emulator check of lumen-ui notices (never shipped): the app has no activity, as the projector app's overlay panels.
 * A broadcast opens a focusable overlay "panel" window and posts a notice from it, as the wall colour flow does:
 * how=new goes through TvFocus.toast (the card window for an app that is not the system uid), how=old posts the
 * custom-view toast the old TvFocus.toast posted (the system drops it: "Blocking custom toast"). how=close removes the
 * panel. how=locale sets the system language as the TV settings do (LocalePicker.updateLocales; needs
 * CHANGE_CONFIGURATION granted, WRITE_SETTINGS allowed and the hidden API policy off). The text is the wall colour
 * distance message in the system language.
 *   am broadcast -n org.lumen.toastcheck/.Post --es how new|old|close [--ez long false] [--ez panel false]
 *   am broadcast -n org.lumen.toastcheck/.Post --es how locale --es l ar-EG
 */
public final class Post extends BroadcastReceiver {
    private static final String TAG = "ToastCheck";
    private static View panel;

    @Override public void onReceive(Context c, Intent i) {
        Context app = c.getApplicationContext();
        String how = String.valueOf(i.getStringExtra("how"));
        if ("locale".equals(how)) {
            String tag = i.getStringExtra("l");
            try {
                Class.forName("com.android.internal.app.LocalePicker").getMethod("updateLocales", android.os.LocaleList.class)
                        .invoke(null, android.os.LocaleList.forLanguageTags(tag));
                Log.i(TAG, "system locale " + tag);
            } catch (Throwable t) {
                Log.e(TAG, "system locale " + tag, t);
            }
            return;
        }
        WindowManager wm = app.getSystemService(WindowManager.class);
        if (panel != null) {
            try { wm.removeViewImmediate(panel); } catch (Throwable ignored) { }
            panel = null;
        }
        if ("close".equals(how)) return;
        if (i.getBooleanExtra("panel", true)) {
            TextView p = new TextView(app);
            p.setText("Panel");
            p.setTextColor(Color.WHITE);
            p.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            p.setGravity(Gravity.CENTER);
            p.setBackgroundColor(0xEE20242C);
            p.setFocusable(true);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(dp(app, 360), dp(app, 260),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = dp(app, 40);
            lp.y = dp(app, 40);
            lp.setTitle("ToastCheckPanel");
            wm.addView(p, lp);
            p.requestFocus();
            panel = p;
        }
        CharSequence text = app.getString(R.string.lumen_wallcolor_fail_distance);
        boolean longer = i.getBooleanExtra("long", true);
        if ("old".equals(how)) old(app, text, longer);
        else TvFocus.toast(app, text, longer);
        Log.i(TAG, "posted how=" + how + " long=" + longer + " canDrawOverlays="
                + android.provider.Settings.canDrawOverlays(app) + " uid=" + android.os.Process.myUid());
    }

    /** The custom-view toast exactly as TvFocus.toast posted it before the card (lumen-ui at 56911bfe6). */
    private static void old(Context app, CharSequence text, boolean longer) {
        TextView t = new TextView(app);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        int h = dp(app, 24), v = dp(app, 12);
        t.setPadding(h, v, h, v);
        t.setBackground(TvFocus.card(TvFocus.PANEL, dp(app, 24), dp(app, 2), TvFocus.IDLE));
        android.widget.Toast n = new android.widget.Toast(app);
        n.setView(t);
        n.setDuration(longer ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT);
        n.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(app, 48));
        n.show();
    }

    private static int dp(Context c, int x) { return Math.round(x * c.getResources().getDisplayMetrics().density); }
}
