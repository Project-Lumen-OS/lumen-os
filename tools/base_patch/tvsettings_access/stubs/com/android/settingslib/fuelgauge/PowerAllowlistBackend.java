package com.android.settingslib.fuelgauge;

import android.content.Context;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class PowerAllowlistBackend {
    public static PowerAllowlistBackend getInstance(Context context) { return null; }
    public void addApp(String pkg) {}
    public void removeApp(String pkg) {}
    public boolean isAllowlisted(String pkg, int uid) { return false; }
    public boolean isSysAllowlisted(String pkg) { return false; }
    public void refreshList() {}
}
