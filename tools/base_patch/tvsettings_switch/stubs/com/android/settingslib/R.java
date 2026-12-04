package com.android.settingslib;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public final class R {
    public static final class styleable {
        public static int[] RestrictedSwitchPreference;
        public static int RestrictedSwitchPreference_useAdditionalSummary;
        public static int RestrictedSwitchPreference_restrictedSwitchSummary;
    }
    public static final class layout {
        public static int restricted_switch_preference;
    }
    public static final class id {
        public static int additional_summary;
    }
}
