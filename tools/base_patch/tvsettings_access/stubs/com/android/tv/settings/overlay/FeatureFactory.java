package com.android.tv.settings.overlay;

import com.android.tv.settings.SettingsFragmentProvider;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public interface FeatureFactory {
    SettingsFragmentProvider getSettingsFragmentProvider();
}
