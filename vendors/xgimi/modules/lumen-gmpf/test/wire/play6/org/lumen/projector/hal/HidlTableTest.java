// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import android.os.Looper;
import android.os.RemoteException;
import android.os.Wire;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The last door before the vendor of a HIDL projector: a client may have a mistake, and still nothing leaves that the table of the model does not allow. */
final class HidlTableTest {
    private static final HidlCode LEVEL = new HidlCode(176, "setDlpLumensLevel", "1..10"), SHIFT = new HidlCode(141, "translationKst", "1..4,0..1"), ANY = new HidlCode(195, "setScreenOnOff", null);

    private final HidlWire wire = new HidlWire("xgimi.hardware.gmpf@1.0::IGmpf", true);

    @BeforeEach
    void connected() throws RemoteException {
        wire.ready();
        Wire.LOG.clear();
        Wire.reset(0);
    }

    @AfterEach
    void noMainThread() { Looper.main = null; }

    @Test
    void aValueOutsideTheTableIsNotSent() throws RemoteException {
        for (int bad : new int[] {0, 11, -1, 1000}) assertThrows(IllegalArgumentException.class, () -> wire.i32(LEVEL, bad));
        assertThrows(IllegalArgumentException.class, () -> wire.send(SHIFT, wire.request().i32(5).bool(true), HidlCaller.RET_VOID));
        assertThrows(IllegalArgumentException.class, () -> wire.send(SHIFT, wire.request().i32(4), HidlCaller.RET_VOID));
        assertThrows(IllegalArgumentException.class, () -> wire.send(LEVEL, wire.request().str("10"), HidlCaller.RET_VOID));
        assertThat(Wire.LOG).isEmpty();
        for (int good : new int[] {1, 10}) wire.i32(LEVEL, good);
        wire.i32(ANY, 1000);
        assertThat(Wire.LOG).containsExactly(sent(176, 1), sent(176, 10), sent(195, 1000)).inOrder();
    }

    private static String sent(int code, int value) { return "TX xgimi.hardware.gmpf@1.0::IGmpf " + code + " f0 tok:xgimi.hardware.gmpf@1.0::IGmpf i32:" + value; }

    /** The vendor takes seconds for some calls, and the picture of the app would stand still. */
    @Test
    void theMainThreadSendsNothing() {
        Looper.main = Thread.currentThread();
        assertThrows(RemoteException.class, () -> wire.i32(LEVEL, 5));
        assertThat(Wire.LOG).isEmpty();
    }
}
