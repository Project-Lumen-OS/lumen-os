// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.RemoteException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.FakeHwBinder;
import org.lumen.projector.FakeHwParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** What the table of a HIDL model allows is all that its transport sends: hal/codes.tsv, the last column. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class HidlValuesTest {
    /** Without a vendor a call that may go ends at the missing connection, and one that may not is refused before that. */
    private final HidlWire wire = new HidlWire(GmpfClient.IGMPF, false);

    @Test public void theZoomMotorGetsTheStepsOfTheStockOnly() {
        for (int mode : new int[] {5, 11, 12, 13}) goes(() -> wire.i32I32RetI32(HalCodes.GMPF_ZOOM_CONTROL, mode, 10));
        for (int mode : new int[] {-1, 0, 1, 4, 6, 10, 14}) refused(() -> wire.i32I32RetI32(HalCodes.GMPF_ZOOM_CONTROL, mode, 10));
        refused(() -> wire.i32I32RetI32(HalCodes.GMPF_ZOOM_CONTROL, 5, 11));
        refused(() -> wire.i32RetI32(HalCodes.GMPF_ZOOM_CONTROL, 5));
    }

    @Test public void theSleepOfTheVendorHasTheFormsOfTheStock() {
        for (int mode : new int[] {0, 1}) for (int type : new int[] {0, 1}) goes(() -> wire.i32I32(HalCodes.GMPF_GO_TO_SLEEP, mode, type));
        refused(() -> wire.i32I32(HalCodes.GMPF_GO_TO_SLEEP, 2, 1));
        refused(() -> wire.i32I32(HalCodes.GMPF_GO_TO_SLEEP, 4, 2));
    }

    @Test public void aTextIsNoValueOfATable() {
        assertThat(new HidlRequest(GmpfClient.IGMPF).i32(1).str("x").words()).isNull();
        assertThat(new HidlRequest(GmpfClient.IGMPF).i8(-1).bool(true).f32(1f).words()).isEqualTo(new int[] {-1, 1, 0x3f800000});
    }

    private interface Call { void send() throws RemoteException; }

    private static void goes(Call c) { assertThrows(RemoteException.class, () -> offMain(c)); }
    private static void refused(Call c) { assertThrows(IllegalArgumentException.class, () -> offMain(c)); }

    /** The transport takes no call of the main thread, where a test runs. */
    private static void offMain(Call c) throws Exception {
        Exception[] thrown = new Exception[1];
        Thread t = new Thread(() -> { try { c.send(); } catch (Exception e) { thrown[0] = e; } });
        t.start();
        t.join();
        if (thrown[0] != null) throw thrown[0];
    }
}
