// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;

/** Host stub: what the keys package asks of a Context; KeysTest's FakeContext answers it. */
public class Context {
    public static final int MODE_PRIVATE = 0;

    public Context getApplicationContext() { return this; }

    public SharedPreferences getSharedPreferences(String name, int mode) { throw new UnsupportedOperationException(); }

    public PackageManager getPackageManager() { throw new UnsupportedOperationException(); }

    public String getPackageName() { return "org.lumen.projector"; }

    public String getString(int id) { throw new UnsupportedOperationException(); }

    public String getString(int id, Object... args) { return String.format(getString(id), args); }

    public Resources getResources() { throw new UnsupportedOperationException(); }

    public Drawable getDrawable(int id) { throw new UnsupportedOperationException(); }

    public AssetManager getAssets() { throw new UnsupportedOperationException(); }

    public <T> T getSystemService(Class<T> c) { return null; }

    public ContentResolver getContentResolver() { throw new UnsupportedOperationException(); }

    public void startActivity(Intent i) { throw new UnsupportedOperationException(); }

    public void sendBroadcast(Intent i) { throw new UnsupportedOperationException(); }
}
