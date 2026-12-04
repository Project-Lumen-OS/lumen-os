package com.android.tv.settings;

import android.os.Bundle;

import androidx.fragment.app.Fragment;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public interface SettingsFragmentProvider {
    Fragment newSettingsFragment(String className, Bundle arguments);
}
