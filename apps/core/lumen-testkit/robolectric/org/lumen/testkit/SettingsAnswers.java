// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.Settings;

import org.robolectric.Robolectric;

/**
 * Android's provider behind Settings.Secure, for code that asks it for a cursor. Robolectric keeps the settings themselves and has no
 * provider, so without {@link #install} a query is answered as by one that is not there: with null.
 */
public final class SettingsAnswers extends ContentProvider {
    /** It gives no answer now. */
    public volatile boolean dead;

    public static SettingsAnswers install() { return Robolectric.setupContentProvider(SettingsAnswers.class, Settings.AUTHORITY); }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        if (dead) return null;
        MatrixCursor c = new MatrixCursor(projection);
        String value = Settings.Secure.getString(getContext().getContentResolver(), uri.getLastPathSegment());
        if (value != null) c.addRow(new Object[] {value});
        return c;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return null; }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
