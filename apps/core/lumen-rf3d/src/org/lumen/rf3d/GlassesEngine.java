// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.content.Context;

import java.util.function.Consumer;

/** {@link Glasses} over the chip and the Bluetooth of this projector. */
public final class GlassesEngine implements Glasses {
    private volatile Look look = Look.OFF;

    private GlassesEngine() {}

    /** {@code heard}: each state that is another one than before, on a thread of the engine. Nothing is asked or taken before the first {@link #want}. */
    public static Glasses on(Context app, Consumer<Look> heard) { return new GlassesEngine(); }

    @Override public void want(Wish wish) {}

    @Override public Look look() { return look; }

    @Override public void repair() {}

    @Override public void quiet(long ms) {}
}
