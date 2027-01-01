// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.content.Context;
import android.util.Log;
import android.view.WindowManager;

import org.lumen.rf3d.mt7920.Mt7920;

import java.util.function.Consumer;

/** {@link Glasses} over the chip and the Bluetooth of this projector. */
public final class GlassesEngine {
    private GlassesEngine() {}

    /**
     * Nothing is asked or taken before the first {@link Glasses#want}.
     *
     * @param window of two by two pixels that takes neither keys nor touches: there the engine draws an empty picture while the glasses are told
     * @param heard  each state that is another one than before, on a thread of the engine
     */
    public static Glasses on(Context app, WindowManager.LayoutParams window, Consumer<Glasses.Look> heard) {
        Consumer<String> say = words -> Log.i(Link.TAG, words);
        return new Life(new AndroidHost(app, window), Mt7920.on(app, say), say, heard);
    }
}
