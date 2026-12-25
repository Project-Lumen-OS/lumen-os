// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;

/** An app that may not read or write the settings. */
final class Refusing extends ContextWrapper {
    Refusing(Context app) { super(app); }

    @Override public ContentResolver getContentResolver() { throw new SecurityException("refused"); }
}
