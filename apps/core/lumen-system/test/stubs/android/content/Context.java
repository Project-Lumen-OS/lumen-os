// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

/** Host stub: only what ColourVision, ScreensaverDreams and LegacyPrefs touch. */
public class Context {
    private final ContentResolver resolver = new ContentResolver();
    private final android.content.pm.PackageManager pm = new android.content.pm.PackageManager();
    /** Null: the service is not there (getSystemService answers null). */
    public static android.app.DreamManager DREAMS = new android.app.DreamManager();

    public ContentResolver getContentResolver() { return resolver; }

    public android.content.pm.PackageManager getPackageManager() { return pm; }

    public java.io.File getDataDir() { return null; }

    public Context createDeviceProtectedStorageContext() { return this; }

    @SuppressWarnings("unchecked")
    public <T> T getSystemService(Class<T> c) { return c == android.app.DreamManager.class ? (T) DREAMS : null; }
}
