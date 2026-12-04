package com.android.tv.settings.accessibility;

import android.os.Bundle;

import com.android.tv.settings.SettingsPreferenceFragment;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class AccessibilityServiceFragment extends SettingsPreferenceFragment {
    public static void prepareArgs(Bundle args, String packageName, String serviceName, String activityName, String label) {}
    @Override public void onCreatePreferences(Bundle b, String rootKey) {}
}
