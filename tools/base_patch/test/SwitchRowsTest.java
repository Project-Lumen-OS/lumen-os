// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.android.settingslib;

import android.R;
import android.content.Context;
import android.view.View;
import android.widget.Checkable;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import androidx.preference.PreferenceViewHolder;

/**
 * The switch a TvSettings row draws (tools/base_patch/tvsettings_switch): a RestrictedSwitchPreference bound to the
 * row layouts it meets, then what the user sees after the steps of each case. TvSettings' leanback switch row carries
 * its switch as android:id/switch_widget, androidx's SwitchPreferenceCompat draws only its own switchWidget id.
 * Prints one line per case; run.sh compares the LineageOS 21 class and the fix with expected_switch_*.txt.
 */
public final class SwitchRowsTest {
    static final int COMPAT = androidx.preference.R.id.switchWidget;

    static final class Row {
        final LinearLayout root = new LinearLayout(1);
        final TextView summary = new TextView(R.id.summary);
        View android;
        Switch compat;

        Row(boolean androidSwitch, boolean compatSwitch, boolean plainView) {
            root.add(new ImageView(R.id.icon)).add(summary);
            if (androidSwitch) root.add(android = plainView ? new View(R.id.switch_widget) : new Switch(R.id.switch_widget));
            if (compatSwitch) root.add(compat = new Switch(COMPAT));
        }

        String seen() {
            String a = android == null ? "none" : android instanceof Checkable ? (((Checkable) android).isChecked() ? "ON" : "off") : "plain";
            String c = compat == null ? "none" : compat.isChecked() ? "ON" : "off";
            return "switch=" + a + " compat=" + c + " filtered=" + (root.filterTouches ? "yes" : "no")
                    + " summary=" + (summary.text == null ? "-" : summary.text);
        }
    }

    static void bind(RestrictedSwitchPreference p, Row r) {
        p.onBindViewHolder(new PreferenceViewHolder(r.root));
    }

    public static void main(String[] a) {
        Context c = new Context();
        Row r = new Row(true, false, false);
        RestrictedSwitchPreference p = new RestrictedSwitchPreference(c);
        p.setChecked(true);
        bind(p, r);
        System.out.println("leanback row, setting on: " + r.seen());

        r = new Row(true, false, false);
        p = new RestrictedSwitchPreference(c);
        bind(p, r);
        System.out.println("leanback row, setting off: " + r.seen());

        // Accessibility > a service > Enable: the page binds the switch off, the OK of the dialog turns the setting on
        // (onAccessibilityServiceConfirmed: setChecked(true)), the page binds the row again
        r = new Row(true, false, false);
        p = new RestrictedSwitchPreference(c);
        bind(p, r);
        p.setChecked(true);
        bind(p, r);
        System.out.println("Enable, then OK in the dialog: " + r.seen());
        p.setChecked(false);
        bind(p, r);
        System.out.println("Disable, then OK in the dialog: " + r.seen());

        r = new Row(false, true, false);
        p = new RestrictedSwitchPreference(c);
        p.setChecked(true);
        bind(p, r);
        System.out.println("androidx switch row, setting on: " + r.seen());

        r = new Row(true, true, false);
        p = new RestrictedSwitchPreference(c);
        p.setChecked(true);
        bind(p, r);
        System.out.println("row with both switches, setting on: " + r.seen());

        r = new Row(true, false, true);
        p = new RestrictedSwitchPreference(c);
        p.setChecked(true);
        bind(p, r);
        System.out.println("plain view as switch_widget: " + r.seen());

        r = new Row(true, false, false);
        p = new RestrictedSwitchPreference(c);
        p.setChecked(true);
        p.setDisabledByAdmin(new RestrictedLockUtils.EnforcedAdmin());
        bind(p, r);
        System.out.println("disabled by an admin, setting on: " + r.seen());
    }
}
