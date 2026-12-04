package com.android.tv.settings.accessibility;

import com.android.tv.settings.SettingsPreferenceFragment;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class AccessibilityFragment extends SettingsPreferenceFragment {
    @Override public void onCreatePreferences(android.os.Bundle b, String rootKey) {}
}
