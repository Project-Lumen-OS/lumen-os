package com.android.settingslib;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class RestrictedLockUtils {
    public static class EnforcedAdmin {
    }
}
