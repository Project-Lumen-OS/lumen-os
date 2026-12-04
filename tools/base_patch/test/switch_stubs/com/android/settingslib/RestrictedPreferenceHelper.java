// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.android.settingslib;

import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class RestrictedPreferenceHelper {
    public boolean admin;
    public RestrictedPreferenceHelper(Context context, Preference preference, AttributeSet attrs) {}
    public void onBindViewHolder(PreferenceViewHolder holder) {}
    public boolean performClick() { return admin; }
    public void useAdminDisabledSummary(boolean useSummary) {}
    public void onAttachedToHierarchy() {}
    public boolean setDisabledByAdmin(RestrictedLockUtils.EnforcedAdmin a) { boolean c = admin != (a != null); admin = a != null; return c; }
    public boolean setDisabledByEcm(Intent disabledIntent) { return false; }
    public boolean isDisabledByAdmin() { return admin; }
    public boolean isDisabledByEcm() { return false; }
}
