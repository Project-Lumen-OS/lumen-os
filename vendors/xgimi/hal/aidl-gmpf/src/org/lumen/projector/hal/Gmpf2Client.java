// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.RemoteException;

/**
 * Gmpf2Client of the Z9X HB: the shared IGmpf2 client (Gmpf2Base) over the HB AIDL managers (DisplayManager,
 * GmTvManager, SystemManager, ProjectorFocusManager; one connection state with GmpfClient), with HbCodes and HbRules.
 * setKstPrepare type 0 (manual keystone) stays refused (vendors/xgimi/hal-tables/gmpf-aidl/banned.tsv); type 2 is the zoom session of Gmpf2Base.
 */
public final class Gmpf2Client extends Gmpf2Base<GmpfCall> {
    /** Z9X public API (the IGmpf2 descriptor); on the HB the Z9X IGmpf2 methods are spread over the managers. */
    public static final String IGMPF2 = "xgimi.hardware.gmpf.IGmpf2";

    public Gmpf2Client() {
        super(new AidlWire(), HbCodes.CODES, HbRules.RULES);
    }

    /** The calls are there on every model of the line, the row is not. */
    @Override public boolean hasDynamicBlack() { return AidlFeatures.on(AidlFeatures.F.DYNAMIC_BLACK) && super.hasDynamicBlack(); }

    /** DISPLAY 185 setKstPrepare(enter, 0): refused, nothing sent. */
    public boolean setKstPrepare(boolean enter) throws RemoteException {
        throw new NotOnHbException("setKstPrepare(" + enter + ", 0) (not used on the HB)");
    }
}
