package com.android.tv.settings.device.apps.specialaccess;

import com.android.tv.settings.SettingsPreferenceFragment;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class HighPower extends SettingsPreferenceFragment {
    @Override public void onCreatePreferences(android.os.Bundle b, String rootKey) {}
}
