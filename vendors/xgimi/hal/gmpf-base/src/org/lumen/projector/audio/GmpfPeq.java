// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import org.lumen.projector.Hal;
import org.lumen.projector.hal.GmpfBase;

import java.util.function.Consumer;

/**
 * The equalizer over a gmpf client: IGmpf 50 sets one of the 13 filters, 51 turns them on. Never 45 to 49: they set the
 * limiter and the volume. What the projectors differ in is who has the filters, and the sound mode.
 */
public abstract class GmpfPeq implements PeqEngine.Vendor {
    /** HAL thread: {@link PeqEngine.Calls#gate}. */
    abstract PeqEngine.Gate gate(GmpfBase<?> g, boolean user, String why);

    /** HAL thread: {@link PeqEngine.Calls#mode}. */
    int mode(GmpfBase<?> g, String why) { return PeqProfile.ANY_MODE; }

    /** HAL thread, right after a call of Lumen that may have turned the filters off (27, 42, 61). */
    public static void afterVendorCall(GmpfBase<?> g, String why) {
        PeqEngine e = PeqEngine.get();
        if (e != null) e.afterVendorCall(((GmpfPeq) e.vendor).calls(g), why);
    }

    @Override public final void post(Consumer<PeqEngine.Calls> job, long ms) { Hal.runDelayed((g, g2) -> job.accept(calls(g)), ms); }

    @Override public final boolean ready() { return Hal.isHandshakeDone(); }

    @Override public final void onConnected(Runnable r) { Hal.addConnectedListener(r); }

    private PeqEngine.Calls calls(GmpfBase<?> g) {
        return new PeqEngine.Calls() {
            @Override public int band(int band, int gainTenthDb, int hz, int qTenth) throws Exception { return g.setPeqBand(band, gainTenthDb, hz, qTenth); }

            @Override public int enable(boolean on) throws Exception { return g.setPeqEnabled(on); }

            @Override public PeqEngine.Gate gate(boolean user, String why) { return GmpfPeq.this.gate(g, user, why); }

            @Override public int mode(String why) { return GmpfPeq.this.mode(g, why); }
        };
    }
}
