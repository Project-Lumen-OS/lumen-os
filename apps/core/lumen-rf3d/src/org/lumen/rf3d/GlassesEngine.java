// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.content.Context;
import android.util.Log;

import org.lumen.rf3d.mt7920.Mt7920;

import java.util.function.Consumer;

/** {@link Glasses} over the chip and the Bluetooth of this projector. */
public final class GlassesEngine {
    private GlassesEngine() {}

    /** {@code heard}: each state that is another one than before, on a thread of the engine. Nothing is asked or taken before the first {@link Glasses#want}. */
    public static Glasses on(Context app, Consumer<Glasses.Look> heard) {
        Consumer<String> say = words -> Log.i(Link.TAG, words);
        return new Life(new AndroidHost(app), Mt7920.on(app, say), say, heard);
    }
}
