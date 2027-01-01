// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.content.Context;
import android.util.Log;
import android.view.SurfaceControl;

import org.lumen.rf3d.mt7920.Mt7920;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** {@link Glasses} over the chip and the Bluetooth of this projector. */
public final class GlassesEngine {
    private GlassesEngine() {}

    /**
     * Nothing is asked or taken before the first {@link Glasses#want}.
     *
     * @param layer makes an empty layer above the screen, which the engine draws on while the glasses are told, and then removes
     * @param heard each state that is another one than before, on a thread of the engine
     */
    public static Glasses on(Context app, Supplier<SurfaceControl> layer, Consumer<Glasses.Look> heard) {
        Consumer<String> say = words -> Log.i(Link.TAG, words);
        return new Life(new AndroidHost(app, layer), Mt7920.on(app, say), say, heard);
    }
}
