// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

import android.app.Activity;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

/**
 * The module's screen (its Picture menu row opens it): Off (default), the two rules, what it does, the credit. The look
 * is the platform's own (text appearances and the dialog padding of the device theme): the Lumen theme library is not
 * GPL, so this GPL module links none of it.
 */
public final class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.dialogPreferredPadding, tv, true);
        int pad = TypedValue.complexToDimensionPixelSize(tv.data, getResources().getDisplayMetrics());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);
        col.setGravity(Gravity.TOP);
        TextView title = new TextView(this);
        title.setText(R.string.clipguard_row);
        title.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Large);
        col.addView(title);
        RadioGroup g = new RadioGroup(this);
        Guard.Mode now = GuardService.mode(this);
        int[] labels = {R.string.clipguard_off, R.string.clipguard_cut, R.string.clipguard_dark};
        Guard.Mode[] modes = Guard.Mode.values();
        for (int i = 0; i < modes.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(i + 1);
            r.setText(labels[i]);
            r.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
            g.addView(r);
            if (modes[i] == now) r.setChecked(true);
        }
        g.setOnCheckedChangeListener((group, id) -> {
            getSharedPreferences(GuardService.PREFS, MODE_PRIVATE).edit().putString(GuardService.MODE, modes[id - 1].token).apply();
            GuardService.apply(this);
        });
        col.addView(g);
        TextView help = new TextView(this);
        help.setText(R.string.clipguard_help);
        help.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        help.setPadding(pad, pad, pad, pad);
        col.addView(help);
        TextView note = new TextView(this);
        note.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        note.setPadding(pad, pad, pad, pad);
        col.addView(note);
        new Thread(() -> {
            boolean ok = new CoreLink(this).available();
            runOnUiThread(() -> note.setText(ok ? "" : getString(R.string.clipguard_unavailable)));
        }, "LumenClipGuardCheck").start();
        TextView credit = new TextView(this);
        credit.setText(R.string.clipguard_credit);
        credit.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        credit.setPadding(pad, pad, pad, pad);
        col.addView(credit);
        setContentView(col);
    }
}
