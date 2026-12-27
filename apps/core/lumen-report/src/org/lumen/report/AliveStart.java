// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.content.Context;

import org.lumen.system.StartProvider;

/**
 * Starts AliveWatch at every start of the projector app's process. Not exported, not direct boot aware (the files of the
 * watch need the unlocked user).
 */
public final class AliveStart extends StartProvider {
    @Override protected void start(Context c) { AliveWatch.start(c); }
}
