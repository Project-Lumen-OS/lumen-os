// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

import android.app.Activity;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * The module's screen (its Picture menu row opens it): one switch (1.4, off by default: on = FenceMan's highlight rule
 * with his values), what it needs (DBLE on, Dynamic laser off), then Rules and values, hidden until asked for: the two
 * model rules with their values (DBLE back on after, Dark scene below: his current defaults and ranges), FenceMan's two
 * scene rules (a bright scene gate with its level and measure, a hold at cuts with its frames; both off by default);
 * what it does, the credit. The column scrolls (a ScrollView: at 1920x1080 and 240 dpi the window is 720 dp high, the column is
 * taller, and D-pad focus on a lower row scrolls it into view). The look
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
        // 1.4: one switch to start (FenceMan's highlight rule with his values), everything else under Rules and values
        Switch on = new Switch(this);
        on.setText(R.string.clipguard_switch);
        on.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        on.setChecked(GuardService.on(this));
        boolean[] quiet = {false};                          // the switch shown again after a scene rule: no write
        on.setOnCheckedChangeListener((v, checked) -> { if (!quiet[0]) GuardService.switchTo(this, checked); });
        Runnable shown = () -> {
            quiet[0] = true;
            on.setChecked(GuardService.on(this));
            quiet[0] = false;
        };
        col.addView(on);
        TextView needs = new TextView(this);
        needs.setText(R.string.clipguard_needs);
        needs.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        needs.setPadding(0, pad / 2, 0, pad / 2);
        col.addView(needs);
        Button more = new Button(this);
        more.setText(R.string.clipguard_advanced);
        col.addView(more);
        LinearLayout adv = new LinearLayout(this);
        adv.setOrientation(LinearLayout.VERTICAL);
        adv.setVisibility(View.GONE);
        more.setOnClickListener(v -> adv.setVisibility(adv.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        col.addView(adv);
        RadioGroup g = new RadioGroup(this);
        SharedPreferences p = getSharedPreferences(GuardService.PREFS, MODE_PRIVATE);
        Guard.Mode rule = Guard.Mode.switched(true,
                Guard.Mode.of(p.getString(GuardService.RULE, GuardService.mode(this).token)));
        int[] labels = {R.string.clipguard_cut, R.string.clipguard_dark};
        Guard.Mode[] rules = {Guard.Mode.CUT, Guard.Mode.DARK};
        for (int i = 0; i < rules.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(i + 1);
            r.setText(labels[i]);
            r.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
            g.addView(r);
            if (rules[i] == rule) r.setChecked(true);
        }
        g.setOnCheckedChangeListener((group, id) -> GuardService.rule(this, rules[id - 1]));
        adv.addView(g);
        adv.addView(stepper(p, R.string.clipguard_back_frames, GuardService.BACK_FRAMES, Guard.BACK_FRAMES, Guard.BACK_MIN,
                Guard.BACK_MAX, 1, pad));
        adv.addView(stepper(p, R.string.clipguard_dark_below, GuardService.DARK_BELOW, Guard.DARK_BELOW, Guard.DARK_MIN,
                Guard.DARK_MAX, Guard.DARK_STEP, pad));
        CheckBox gate = new CheckBox(this);
        gate.setText(R.string.clipguard_gate);
        gate.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        gate.setChecked(p.getBoolean(GuardService.GATE, false));
        gate.setOnCheckedChangeListener((v, c) -> {
            p.edit().putBoolean(GuardService.GATE, c).apply();
            GuardService.apply(this);
            shown.run();
        });
        adv.addView(gate);
        adv.addView(stepper(p, R.string.clipguard_gate_level, GuardService.GATE_LEVEL, SceneRules.LEVEL, SceneRules.LEVEL_MIN,
                SceneRules.LEVEL_MAX, SceneRules.LEVEL_STEP, pad));
        RadioGroup measure = new RadioGroup(this);
        measure.setOrientation(LinearLayout.HORIZONTAL);
        measure.setPadding(pad, 0, 0, 0);
        int[] mLabels = {R.string.clipguard_measure_peak, R.string.clipguard_measure_apl};
        SceneRules.Measure nowM = SceneRules.Measure.of(p.getString(GuardService.GATE_MEASURE, SceneRules.Measure.PEAK.token));
        for (int i = 0; i < mLabels.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(100 + i);
            r.setText(mLabels[i]);
            r.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
            measure.addView(r);
            if (SceneRules.Measure.values()[i] == nowM) r.setChecked(true);
        }
        measure.setOnCheckedChangeListener((group, id) -> p.edit().putString(GuardService.GATE_MEASURE,
                SceneRules.Measure.values()[id - 100].token).apply());
        adv.addView(measure);
        CheckBox hold = new CheckBox(this);
        hold.setText(R.string.clipguard_hold);
        hold.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        hold.setChecked(p.getBoolean(GuardService.HOLD, false));
        hold.setOnCheckedChangeListener((v, c) -> {
            p.edit().putBoolean(GuardService.HOLD, c).apply();
            GuardService.apply(this);
            shown.run();
        });
        adv.addView(hold);
        adv.addView(stepper(p, R.string.clipguard_hold_frames, GuardService.HOLD_FRAMES, SceneRules.HOLD_FRAMES, SceneRules.HOLD_MIN,
                SceneRules.HOLD_MAX, 1, pad));
        TextView sceneHelp = new TextView(this);
        sceneHelp.setText(R.string.clipguard_scene_help);
        sceneHelp.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        sceneHelp.setPadding(pad, pad / 2, pad, 0);
        adv.addView(sceneHelp);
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
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(col);
        setContentView(scroll);
    }

    /** A value row for the remote: its label, the value, minus and plus (by {@code step} within min..max). */
    private LinearLayout stepper(SharedPreferences p, int label, String key, int none, int min, int max, int step, int pad) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(pad, 0, 0, 0);
        TextView name = new TextView(this);
        name.setText(label);
        name.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small);
        TextView value = new TextView(this);
        value.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        value.setPadding(pad / 2, 0, pad / 2, 0);
        value.setText(String.valueOf(p.getInt(key, none)));
        Button less = new Button(this), more = new Button(this);
        less.setText("\u2212");
        more.setText("+");
        android.view.View.OnClickListener by = v -> {
            int n = Math.max(min, Math.min(max, p.getInt(key, none) + (v == more ? step : -step)));
            p.edit().putInt(key, n).apply();
            value.setText(String.valueOf(n));
        };
        less.setOnClickListener(by);
        more.setOnClickListener(by);
        row.addView(name);
        row.addView(less);
        row.addView(value);
        row.addView(more);
        return row;
    }
}
