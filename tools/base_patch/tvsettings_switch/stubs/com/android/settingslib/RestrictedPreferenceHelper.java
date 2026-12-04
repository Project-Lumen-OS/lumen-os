package com.android.settingslib;

import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class RestrictedPreferenceHelper {
    public RestrictedPreferenceHelper(Context context, Preference preference, AttributeSet attrs) {}
    public void onBindViewHolder(PreferenceViewHolder holder) {}
    public boolean performClick() { return false; }
    public void useAdminDisabledSummary(boolean useSummary) {}
    public void onAttachedToHierarchy() {}
    public boolean setDisabledByAdmin(RestrictedLockUtils.EnforcedAdmin admin) { return false; }
    public boolean setDisabledByEcm(Intent disabledIntent) { return false; }
    public boolean isDisabledByAdmin() { return false; }
    public boolean isDisabledByEcm() { return false; }
}
