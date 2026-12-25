// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.Hal;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The vendor wake flag of the Play 6: IGmpf 645 getCecWakeUpState / 646 setCecWakeUp (devices/dragon_healthy/hal/
 * codes.tsv), the stock calls of its newsettings SignalRepository (isDeviceAutoStart, setDeviceAutoStart, setCEC). The
 * vendor hdmi_cec.mt5889.so drops a received {@code <Standby>} while it is off (GmTvManagerListenerForCEC::gmTvEvent:
 * opcode 0x36 and getCecWakeUpState() == 0 = return). Each call runs on p6-hal and is waited for here, at most
 * {@link #WAIT_MS}: never call it on p6-hal or the main thread (lumen-cec CecVendorWake has its own).
 */
public final class Play6CecWake implements CecWakeFlag.Vendor {
    public static final Play6CecWake INSTANCE = new Play6CecWake();
    static final long WAIT_MS = 2_000;

    private Play6CecWake() {}

    @Override public boolean read() throws Exception {
        return call((g, g2) -> g.getCecWakeUp());
    }

    @Override public void write(boolean on) throws Exception {
        call((g, g2) -> {
            g.setCecWakeUp(on);
            return Boolean.TRUE;
        });
    }

    private static boolean call(Hal.Query<Boolean> q) throws Exception {
        final Boolean[] out = {null};
        final Throwable[] err = {null};
        final CountDownLatch done = new CountDownLatch(1);
        boolean queued = Hal.runDelayed((g, g2) -> {
            try {
                out[0] = q.run(g, g2);
            } catch (Throwable t) {
                err[0] = t;
            } finally {
                done.countDown();
            }
        }, 0, done::countDown);
        if (!queued) throw new IllegalStateException("HAL refused the call");
        if (!done.await(WAIT_MS, TimeUnit.MILLISECONDS)) throw new IllegalStateException("no HAL answer in " + WAIT_MS + " ms");
        if (err[0] != null) throw new Exception(err[0]);
        if (out[0] == null) throw new IllegalStateException("HAL not connected");
        return out[0];
    }
}
