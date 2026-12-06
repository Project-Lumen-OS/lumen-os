// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.RemoteException;

/** Host fake of the lamp calls: IGmpf 177 / 176 lamp level and 196 light on, each can fail for the next N calls. */
public class GmpfClient {
    public int level = 8;
    public boolean screenOn = true;
    public int failGet, failSet, failScreen;
    /** The next N 176 calls change the level and then fail (the reply is lost). */
    public int failSetAfterApply;
    public final java.util.ArrayList<Integer> writes = new java.util.ArrayList<>();

    public int getLampLevel() throws RemoteException {
        if (failGet > 0) { failGet--; throw new RemoteException("177 failed"); }
        return level;
    }
    public void setLampLevel(int l) throws RemoteException {
        if (failSet > 0) { failSet--; throw new RemoteException("176 failed"); }
        level = l;
        writes.add(l);
        if (failSetAfterApply > 0) { failSetAfterApply--; throw new RemoteException("176 reply lost"); }
    }
    public boolean getScreenOn() throws RemoteException {
        if (failScreen > 0) { failScreen--; throw new RemoteException("196 failed"); }
        return screenOn;
    }
}
