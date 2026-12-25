// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.hal.GmpfFirmware;
import org.lumen.menu.FeatureId;

/**
 * The colour uniformity adjustment: DisplayManager 217..223 (ColorUniformity: the parcels as DisplayManagerWrapper sends them), each behind
 * the firmware guard: the X50 v1.2.64 and v1.3.38 and the TITAN v1.2.99 hashes have them, the X50 v1.2.54 has not.
 */
final class UniformityGmpf extends Gmpf implements UniformityHal {
    private void uniformityGuard(String what) throws RemoteException {
        firmwareGuard(FeatureId.KEYSTONE_COLOR_UNIFORMITY, GmpfFirmware.COLOR_UNIFORMITY, GmpfIface.DISPLAY, what);
    }

    private static ColorUniformity.Reader reader(Parcel p) { return new ColorUniformity.Reader(p::readInt); }

    private static void send(Parcel p, int[] w) { for (int x : w) p.writeInt(x); }

    @Override public int[] uniformityInfo() throws RemoteException {
        uniformityGuard("uniformityInfo");
        return call(GmpfCall.GET_USER_COLOR_UNIFORMITY_INFO, null, p -> ColorUniformity.info(reader(p)));
    }

    @Override public int[] uniformityCell(int mode, int row, int col) throws RemoteException {
        uniformityGuard("uniformityCell");
        return call(GmpfCall.GET_USER_COLOR_UNIFORMITY_CELL, p -> { p.writeInt(mode); p.writeInt(row); p.writeInt(col); },
                p -> ColorUniformity.cell(reader(p)));
    }

    @Override public boolean uniformityCellSet(int mode, int row, int col, int[] rgb) throws RemoteException {
        uniformityGuard("uniformityCellSet");
        int[] w = ColorUniformity.cellWords(mode, row, col, rgb);
        return call(GmpfCall.SET_USER_COLOR_UNIFORMITY_CELL, p -> send(p, w), p -> p.readInt() == 0);
    }

    @Override public ColorUniformity.Grid uniformityGrid(int mode) throws RemoteException {
        uniformityGuard("uniformityGrid");
        return call(GmpfCall.GET_USER_COLOR_UNIFORMITY_GRID, p -> p.writeInt(mode), p -> ColorUniformity.grid(reader(p)));
    }

    @Override public boolean uniformityGridSet(int mode, int[][] values) throws RemoteException {
        uniformityGuard("uniformityGridSet");
        int[] w = ColorUniformity.gridWords(mode, values);
        return call(GmpfCall.SET_USER_COLOR_UNIFORMITY_GRID, p -> send(p, w), p -> p.readInt() == 0);
    }

    @Override public int uniformityMode(int mode) throws RemoteException {
        uniformityGuard("uniformityMode");
        return call(GmpfCall.SWITCH_USER_COLOR_UNIFORMITY_MODE, p -> p.writeInt(mode), Parcel::readInt);
    }

    @Override public int uniformityReset(int mode, int scope) throws RemoteException {
        uniformityGuard("uniformityReset");
        return call(GmpfCall.RESET_USER_COLOR_UNIFORMITY, p -> { p.writeInt(mode); p.writeInt(scope); }, Parcel::readInt);
    }

    /** DisplayManager 207 (stock GmTrapzoidUtils.isTrapzoid, the colour uniformity entry): a read, every X50 firmware. */
    @Override public boolean[] keystoneAdjusted(int kstMode) throws RemoteException {
        firmwareGuard(null, GmpfFirmware.KEYSTONE_ADJUSTED, GmpfIface.DISPLAY, "keystoneAdjusted");
        return call(GmpfCall.IS_KEYSTONE_ADJUSTED, p -> p.writeInt(kstMode), p -> ColorUniformity.adjusted(reader(p)));
    }

    /** DisplayManager 57: disp_width and disp_height of the OutputTimingInfo (the fields after user_timing_idx). */
    @Override public int[] outputSize() throws RemoteException {
        int[] v = outputTiming();
        return new int[]{v[2], v[3]};
    }
}
