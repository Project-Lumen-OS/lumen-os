package com.android.tv.settings;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image. The ids the fix uses, the values of the base APK (aapt2 dump
 * resources): javac writes them into the code, so test/base_patch_test.py proves they equal the base APK's.
 */
public final class R {
    public static final class string {
        public static final int high_power_apps = 0x7f1103b5;
        public static final int high_power_off = 0x7f1103b8;
        public static final int high_power_on = 0x7f1103b9;
        public static final int high_power_system = 0x7f1103ba;
    }
}
