// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The module's screen (its "File access" row on the Sound page): asks Android for the permission to read the films on
 * this device and on USB (the film Kodi plays), says whether it is given, and how to let Kodi tell SoundInfo what it
 * plays. A settings screen, never shown over playback (the card over the film is Core's overlay).
 */
public final class SettingsActivity extends Activity {
    static final String[] MEDIA = {"android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO"};
    private static final int ASK = 1;
    private TextView state;

    /** The platform's dialog padding in pixels (the module keeps the device theme's own spacing). */
    private static int px(android.util.TypedValue tv, android.content.res.Resources r) {
        return tv.type == android.util.TypedValue.TYPE_DIMENSION
                ? android.util.TypedValue.complexToDimensionPixelSize(tv.data, r.getDisplayMetrics()) : 0;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.dialogPreferredPadding, tv, true);
        int pad = px(tv, getResources());
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(this);
        title.setText(R.string.soundinfo_access);
        title.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Large);
        root.addView(title);
        state = new TextView(this);
        state.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        state.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(state);
        TextView kodi = new TextView(this);
        kodi.setText(R.string.soundinfo_kodi_hint);
        root.addView(kodi);
        TextView what = new TextView(this);
        what.setText(R.string.soundinfo_what);
        what.setPadding(0, pad / 2, 0, 0);
        root.addView(what);
        root.setGravity(Gravity.TOP);
        setContentView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (!granted()) requestPermissions(MEDIA, ASK);
        show();
    }

    private boolean granted() {
        for (String p : MEDIA) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    private void show() {
        state.setText(granted() ? R.string.soundinfo_access_on : R.string.soundinfo_access_off);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        show();
    }
}
