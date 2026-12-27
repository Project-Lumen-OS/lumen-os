// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.filesaccess;

import android.content.Context;

import org.lumen.system.StartProvider;

/**
 * Starts FilesAccess at every start of the projector app's process. Not exported, not direct boot aware (package facts and
 * the app's own storage need the unlocked user).
 */
public final class FilesAccessStart extends StartProvider {
    @Override protected void start(Context c) { FilesAccess.start(c); }
}
