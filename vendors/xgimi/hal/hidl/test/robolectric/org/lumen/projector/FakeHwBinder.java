// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.HwBinder;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.IHwInterface;
import android.os.RemoteException;

import java.util.NoSuchElementException;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/** hwbinder in a test: IGmpf/default is the {@link Vendor}, its codes as the vendor's own interface numbers them. */
@Implements(value = HwBinder.class, isInAndroidSdk = false)
public class FakeHwBinder {
    private static final int GET_SYSTEM_UI_STATE = 390, SET_SYSTEM_UI_STATE = 391, GET_BOOT_ANIM_STATE = 394, SET_BOOT_ANIM_STATE = 395;
    private static final int GO_TO_BOOT_COMPLETED = 237, CONNECT_FOCUS_MANAGER = 298;

    /** The callback that the app registered. */
    static volatile HwBinder callback;

    @Implementation protected static void __staticInitializer__() {}

    @Implementation protected void __constructor__() {}

    @Implementation protected static IHwBinder getService(String descriptor, String name, boolean retry) {
        if (Vendor.up && "xgimi.hardware.gmpf@1.0::IGmpf".equals(descriptor)) return new Service();
        throw new NoSuchElementException(descriptor);
    }

    /** The vendor reports a focus event. */
    static void event(int type, String value) {
        HwParcel q = new HwParcel();
        q.writeInt32(type);
        q.writeString(value);
        try {
            callback.onTransact(1, q, new HwParcel(), 0);
        } catch (RemoteException e) {
            throw new AssertionError(e);
        }
    }

    private static final class Service implements IHwBinder {
        @Override public void transact(int code, HwParcel request, HwParcel reply, int flags) throws RemoteException {
            FakeHwParcel q = Shadow.extract(request), r = Shadow.extract(reply);
            Vendor.Fate f = Vendor.asked(code + "(" + q.arguments() + ")");
            if (f == Vendor.Fate.LOST) throw new RemoteException("lost");
            r.refused = f == Vendor.Fate.REFUSED;
            if (q.first() != null && !r.refused) Vendor.written(code, q.first());
            switch (code) {
                case SET_SYSTEM_UI_STATE: Vendor.systemUi = q.readInt32(); break;
                case SET_BOOT_ANIM_STATE: Vendor.bootAnim = q.readInt32(); break;
                case GET_SYSTEM_UI_STATE: r.writeInt32(Vendor.systemUi); break;
                case GET_BOOT_ANIM_STATE: r.writeInt32(Vendor.bootAnim); break;
                case GO_TO_BOOT_COMPLETED: r.writeInt32(1); break;
                case CONNECT_FOCUS_MANAGER: q.readInt32(); callback = (HwBinder) q.readStrongBinder(); break;
                default: r.writeInt32(Vendor.ANSWERS.getOrDefault(String.valueOf(code), 0));
            }
        }

        @Override public IHwInterface queryLocalInterface(String descriptor) { return null; }

        @Override public boolean linkToDeath(DeathRecipient recipient, long cookie) {
            Vendor.DEATHS.add(() -> recipient.serviceDied(cookie));
            return true;
        }

        @Override public boolean unlinkToDeath(DeathRecipient recipient) { return true; }
    }
}
