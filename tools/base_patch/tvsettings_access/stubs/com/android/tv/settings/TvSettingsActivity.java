package com.android.tv.settings;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public abstract class TvSettingsActivity extends FragmentActivity {
    protected abstract Fragment createSettingsFragment();
}
