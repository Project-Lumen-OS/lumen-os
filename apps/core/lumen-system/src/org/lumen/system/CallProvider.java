// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;

/** A provider by which one Lumen app answers another in {@link #call}, and that has no rows. Who may ask is for each to check there. */
public abstract class CallProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) { return null; }

    @Override public String getType(Uri uri) { return null; }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override public int delete(Uri uri, String where, String[] args) { return 0; }

    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { return 0; }
}
