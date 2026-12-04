package com.android.tv.settings.widget;

import android.content.Context;

import androidx.preference.SwitchPreference;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class SwitchWithSoundPreference extends SwitchPreference {
    public SwitchWithSoundPreference(Context context) { super(context); }
}
