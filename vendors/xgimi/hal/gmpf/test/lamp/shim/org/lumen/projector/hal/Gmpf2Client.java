// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

public class Gmpf2Client {
    public boolean boost, dynamicBlack;
    public boolean isBoost() throws android.os.RemoteException { return boost; }
    public boolean getDynamicBlack() throws android.os.RemoteException { return dynamicBlack; }
}
